package com.mub.myunfinishedbusiness.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.dto.GrowthEventResponse;
import com.mub.myunfinishedbusiness.dto.ReplayVerificationResponse;
import com.mub.myunfinishedbusiness.dto.StockChartPointResponse;
import com.mub.myunfinishedbusiness.dto.StockSummaryResponse;
import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.DailyGoal;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.entity.Milestone;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.entity.UserIndexState;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.scoring.GoalSnapshot;
import com.mub.myunfinishedbusiness.scoring.ScoringBreakdown;
import com.mub.myunfinishedbusiness.scoring.ScoringEngine;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Authoritative append-only event ledger and replay service.
 *
 * <p>Locking & transaction discipline:
 * <ul>
 *   <li>Every state-mutating evaluation acquires a short PESSIMISTIC_WRITE lock on
 *       {@code user_index_state} first (and then {@code daily_checkins} for daily evaluations).</li>
 *   <li>No external LLM or network I/O is ever performed inside these transactions.</li>
 *   <li>Events are append-only; stored outputs can be deterministically replayed offline.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class GrowthLedgerService {

    private static final int SMA_PERIOD = 7;

    private final GrowthEventRepository growthEventRepository;
    private final UserIndexStateRepository stateRepository;
    private final DailyCheckInRepository checkInRepository;
    private final MilestoneRepository milestoneRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public GrowthEvent applyDailyEvaluation(
        UUID userId,
        UUID checkInId,
        ValidatedJournalExtraction extraction
    ) {
        if (extraction == null) {
            throw new IllegalArgumentException("ValidatedJournalExtraction is required.");
        }

        User user = userRepository.findById(userId)
            .orElseThrow(() -> new EntityNotFoundException("User not found: " + userId));
        UserIndexState state = lockOrInitializeState(user);

        String idempotencyKey = dailyIdempotencyKey(checkInId);
        Optional<GrowthEvent> existing = growthEventRepository.findByUserAndIdempotencyKey(user, idempotencyKey);
        if (existing.isPresent()) {
            return existing.get();
        }

        DailyCheckIn checkIn = checkInRepository.findByIdAndUserForUpdate(checkInId, user)
            .orElseThrow(() -> new EntityNotFoundException("Check-in not found: " + checkInId));

        if (checkIn.getStatus() != DailyCheckInStatus.PENDING_EVALUATION) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Check-in " + checkInId + " is not pending evaluation (status=" + checkIn.getStatus() + ")."
            );
        }

        List<DailyGoal> goals = checkIn.getGoals();
        int totalGoals = goals.size();
        int completedGoals = (int) goals.stream().filter(DailyGoal::isCompleted).count();
        GoalSnapshot goalSnapshot = new GoalSnapshot(totalGoals, completedGoals, checkIn.isRestOrContext());

        List<Integer> priorProgress = loadPriorDailyProgress(user);
        ScoringBreakdown breakdown = ScoringEngine.evaluateDaily(
            state.getCurrentPrice(),
            extraction,
            goalSnapshot,
            priorProgress
        );

        long nextSequence = state.getLastSequence() + 1L;
        LocalDateTime now = utcNow();

        GrowthEvent event = GrowthEvent.builder()
            .user(user)
            .sequenceNumber(nextSequence)
            .eventType(GrowthEventType.DAILY_EVALUATION)
            .sourceId(checkInId)
            .idempotencyKey(idempotencyKey)
            .effectiveDate(checkIn.getLocalDate())
            .appliedAt(now)
            .scoringVersion(breakdown.scoringVersion())
            .progressAssessment(extraction.progressAssessment())
            .restOrContext(extraction.restOrContext() || checkIn.isRestOrContext())
            .ambiguousOrInsufficient(extraction.ambiguousOrInsufficient())
            .goalsTotal(totalGoals)
            .goalsCompleted(completedGoals)
            .baseline(breakdown.baseline())
            .progressComponent(breakdown.progressComponent())
            .baselineComponent(breakdown.baselineComponent())
            .goalComponent(breakdown.goalComponent())
            .milestoneComponent(breakdown.milestoneComponent())
            .appliedPercent(breakdown.appliedPercent())
            .oldPrice(breakdown.oldPrice())
            .priceDelta(breakdown.priceDelta())
            .newPrice(breakdown.newPrice())
            .extractionJson(serializeExtraction(extraction))
            .createdAt(now)
            .build();

        GrowthEvent saved = growthEventRepository.saveAndFlush(event);
        updateStateAfterEvent(state, nextSequence, breakdown.newPrice(), now);

        checkIn.setStatus(DailyCheckInStatus.EVALUATED);
        checkIn.setUpdatedAt(now);
        checkInRepository.saveAndFlush(checkIn);

        return saved;
    }

    @Transactional
    public GrowthEvent applyMilestoneEvent(
        UUID userId,
        UUID milestoneId,
        GrowthEventType eventType,
        LocalDate effectiveDate,
        BigDecimal milestonePercent
    ) {
        if (eventType != GrowthEventType.MILESTONE_COMPLETED
            && eventType != GrowthEventType.MILESTONE_MISSED) {
            throw new IllegalArgumentException("Invalid milestone eventType: " + eventType);
        }

        User user = userRepository.findById(userId)
            .orElseThrow(() -> new EntityNotFoundException("User not found: " + userId));
        UserIndexState state = lockOrInitializeState(user);

        String idempotencyKey = milestoneIdempotencyKey(milestoneId, eventType);
        Optional<GrowthEvent> existing = growthEventRepository.findByUserAndIdempotencyKey(user, idempotencyKey);
        if (existing.isPresent()) {
            if (existing.get().getEventType() != eventType) {
                throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Milestone already has a conflicting applied ledger event."
                );
            }
            return existing.get();
        }

        ScoringBreakdown breakdown = ScoringEngine.evaluateMilestone(
            ScoringEngine.VERSION_V1,
            state.getCurrentPrice(),
            milestonePercent
        );

        long nextSequence = state.getLastSequence() + 1L;
        LocalDateTime now = utcNow();

        GrowthEvent event = GrowthEvent.builder()
            .user(user)
            .sequenceNumber(nextSequence)
            .eventType(eventType)
            .sourceId(milestoneId)
            .idempotencyKey(idempotencyKey)
            .effectiveDate(effectiveDate)
            .appliedAt(now)
            .scoringVersion(breakdown.scoringVersion())
            .restOrContext(false)
            .ambiguousOrInsufficient(false)
            .milestoneComponent(breakdown.milestoneComponent())
            .appliedPercent(breakdown.appliedPercent())
            .oldPrice(breakdown.oldPrice())
            .priceDelta(breakdown.priceDelta())
            .newPrice(breakdown.newPrice())
            .createdAt(now)
            .build();

        GrowthEvent saved = growthEventRepository.saveAndFlush(event);
        updateStateAfterEvent(state, nextSequence, breakdown.newPrice(), now);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<GrowthEventResponse> getCurrentUserEvents() {
        User user = currentUser();
        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);
        List<UUID> milestoneIds = events.stream()
            .filter(e -> e.getEventType() == GrowthEventType.MILESTONE_COMPLETED
                || e.getEventType() == GrowthEventType.MILESTONE_MISSED)
            .map(GrowthEvent::getSourceId)
            .distinct()
            .toList();
        Map<UUID, String> milestoneTitles = new LinkedHashMap<>();
        if (!milestoneIds.isEmpty()) {
            for (Milestone m : milestoneRepository.findAllById(milestoneIds)) {
                milestoneTitles.put(m.getId(), m.getTitle());
            }
        }
        return events.stream()
            .map(e -> {
                String sourceTitle = (e.getEventType() == GrowthEventType.MILESTONE_COMPLETED
                    || e.getEventType() == GrowthEventType.MILESTONE_MISSED)
                    ? milestoneTitles.get(e.getSourceId())
                    : null;
                return GrowthEventResponse.from(e, deserializeExtractionNullable(e.getExtractionJson()), sourceTitle);
            })
            .toList();
    }

    @Transactional(readOnly = true)
    public ReplayVerificationResponse verifyCurrentUserReplay() {
        return verifyReplay(currentUser());
    }

    @Transactional(readOnly = true)
    public ReplayVerificationResponse verifyReplay(User user) {
        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);
        BigDecimal runningPrice = effectiveInitialIndex(user).setScale(2, ScoringEngine.ROUNDING);
        long expectedSequence = 1L;
        List<Integer> priorDailyProgress = new ArrayList<>();
        List<String> discrepancies = new ArrayList<>();

        for (GrowthEvent event : events) {
            if (event.getSequenceNumber() != expectedSequence) {
                discrepancies.add("Sequence gap at seq=" + event.getSequenceNumber() + ", expected=" + expectedSequence);
            }
            if (event.getOldPrice().compareTo(runningPrice) != 0) {
                discrepancies.add("Seq " + event.getSequenceNumber() + ": oldPrice=" + event.getOldPrice() + " != runningPrice=" + runningPrice);
            }

            ScoringBreakdown replayed;
            if (event.getEventType() == GrowthEventType.DAILY_EVALUATION) {
                ValidatedJournalExtraction extraction = deserializeExtractionRequired(event.getExtractionJson(), event);
                int totalGoals = event.getGoalsTotal() != null ? event.getGoalsTotal() : 0;
                int completedGoals = event.getGoalsCompleted() != null ? event.getGoalsCompleted() : 0;
                GoalSnapshot snapshot = new GoalSnapshot(totalGoals, completedGoals, event.isRestOrContext());

                replayed = ScoringEngine.evaluateDaily(
                    event.getScoringVersion(),
                    runningPrice,
                    extraction,
                    snapshot,
                    priorDailyProgress
                );

                compareNullableDecimal("baseline", event.getBaseline(), replayed.baseline(), event.getSequenceNumber(), discrepancies);
                compareNullableDecimal("progressComponent", event.getProgressComponent(), replayed.progressComponent(), event.getSequenceNumber(), discrepancies);
                compareNullableDecimal("baselineComponent", event.getBaselineComponent(), replayed.baselineComponent(), event.getSequenceNumber(), discrepancies);
                compareNullableDecimal("goalComponent", event.getGoalComponent(), replayed.goalComponent(), event.getSequenceNumber(), discrepancies);

                if (event.getProgressAssessment() != null) {
                    priorDailyProgress.add(event.getProgressAssessment());
                }
            } else {
                replayed = ScoringEngine.evaluateMilestone(
                    event.getScoringVersion(),
                    runningPrice,
                    event.getMilestoneComponent()
                );
                compareNullableDecimal("milestoneComponent", event.getMilestoneComponent(), replayed.milestoneComponent(), event.getSequenceNumber(), discrepancies);
            }

            compareNullableDecimal("appliedPercent", event.getAppliedPercent(), replayed.appliedPercent(), event.getSequenceNumber(), discrepancies);
            compareNullableDecimal("priceDelta", event.getPriceDelta(), replayed.priceDelta(), event.getSequenceNumber(), discrepancies);
            compareNullableDecimal("newPrice", event.getNewPrice(), replayed.newPrice(), event.getSequenceNumber(), discrepancies);

            runningPrice = replayed.newPrice();
            expectedSequence++;
        }

        BigDecimal storedPrice = stateRepository.findById(user.getId())
            .map(UserIndexState::getCurrentPrice)
            .orElse(effectiveInitialIndex(user))
            .setScale(2, ScoringEngine.ROUNDING);

        if (storedPrice.compareTo(runningPrice) != 0) {
            discrepancies.add("Stored state price=" + storedPrice + " != replayedFinalPrice=" + runningPrice);
        }

        return new ReplayVerificationResponse(
            discrepancies.isEmpty(),
            events.size(),
            runningPrice,
            storedPrice,
            List.copyOf(discrepancies)
        );
    }

    @Transactional(readOnly = true)
    public StockSummaryResponse getAuthoritativeSummary() {
        User user = currentUser();
        BigDecimal initialIndex = effectiveInitialIndex(user);
        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);

        if (events.isEmpty()) {
            return StockSummaryResponse.builder()
                .currentPrice(initialIndex)
                .dailyChange(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .dailyChangePercent(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP))
                .sevenDaySma(null)
                .allTimeHigh(null)
                .allTimeLow(null)
                .totalEntries(0)
                .build();
        }

        GrowthEvent latest = events.get(events.size() - 1);
        List<StockChartPointResponse> groupedDays = groupEventsByEffectiveDate(events, initialIndex);

        BigDecimal ath = null;
        BigDecimal atl = null;
        for (GrowthEvent event : events) {
            BigDecimal p = event.getNewPrice();
            ath = ath == null ? p : ath.max(p);
            atl = atl == null ? p : atl.min(p);
        }

        BigDecimal sma = null;
        if (groupedDays.size() >= SMA_PERIOD) {
            List<StockChartPointResponse> tail = groupedDays.subList(groupedDays.size() - SMA_PERIOD, groupedDays.size());
            BigDecimal sum = tail.stream()
                .map(StockChartPointResponse::closingPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
            sma = sum.divide(BigDecimal.valueOf(SMA_PERIOD), 2, RoundingMode.HALF_UP);
        }

        return StockSummaryResponse.builder()
            .currentPrice(latest.getNewPrice())
            .dailyChange(latest.getPriceDelta())
            .dailyChangePercent(latest.getAppliedPercent())
            .sevenDaySma(sma)
            .allTimeHigh(ath)
            .allTimeLow(atl)
            .totalEntries(groupedDays.size())
            .build();
    }

    @Transactional(readOnly = true)
    public List<StockChartPointResponse> getAuthoritativeChart(String range) {
        User user = currentUser();
        BigDecimal initialIndex = effectiveInitialIndex(user);
        List<GrowthEvent> allEvents = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);
        List<StockChartPointResponse> grouped = groupEventsByEffectiveDate(allEvents, initialIndex);

        ZoneId userZone = ZoneId.of(StringUtils.hasText(user.getTimezone()) ? user.getTimezone() : "UTC");
        LocalDate end = LocalDate.now(clock.withZone(userZone));
        String normalizedRange = range == null ? "ALL" : range.trim().toUpperCase();

        LocalDate cutoff = switch (normalizedRange) {
            case "1W" -> end.minusWeeks(1);
            case "1M" -> end.minusMonths(1);
            default -> null;
        };

        if (cutoff == null) {
            return grouped;
        }
        return grouped.stream()
            .filter(pt -> !pt.entryDate().isBefore(cutoff))
            .toList();
    }

    /**
     * Groups sequential events into strictly non-decreasing chart dates.
     * Multiple events sharing a chart date collapse to the highest-sequence closing price
     * on that date; if an event has an earlier effectiveDate than a previously plotted event
     * (e.g., a late milestone), it is plotted at the latest sequence date rather than rewritten
     * retroactively, while preserving true effectiveDate, sequenceNumber, and appliedAt.
     */
    static List<StockChartPointResponse> groupEventsByEffectiveDate(
        List<GrowthEvent> orderedEvents,
        BigDecimal initialIndex
    ) {
        if (orderedEvents.isEmpty()) {
            return List.of();
        }

        Map<LocalDate, List<GrowthEvent>> byChartDate = new LinkedHashMap<>();
        LocalDate latestChartDate = null;
        for (GrowthEvent event : orderedEvents) {
            LocalDate chartDate = event.getEffectiveDate();
            if (latestChartDate != null && chartDate.isBefore(latestChartDate)) {
                chartDate = latestChartDate;
            }
            latestChartDate = chartDate;
            byChartDate.computeIfAbsent(chartDate, d -> new ArrayList<>()).add(event);
        }

        List<StockChartPointResponse> points = new ArrayList<>(byChartDate.size());
        BigDecimal prevClose = initialIndex;

        for (Map.Entry<LocalDate, List<GrowthEvent>> entry : byChartDate.entrySet()) {
            LocalDate date = entry.getKey();
            List<GrowthEvent> dayEvents = entry.getValue();
            GrowthEvent closingEvent = dayEvents.get(dayEvents.size() - 1);
            BigDecimal closePrice = closingEvent.getNewPrice();
            BigDecimal pct = prevClose.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
                : closePrice.subtract(prevClose)
                    .divide(prevClose, 6, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(4, RoundingMode.HALF_UP);

            points.add(new StockChartPointResponse(
                date,
                closePrice,
                pct,
                dayEvents.size(),
                closingEvent.getSequenceNumber(),
                closingEvent.getAppliedAt()
            ));
            prevClose = closePrice;
        }
        return points;
    }

    private UserIndexState lockOrInitializeState(User user) {
        Optional<UserIndexState> locked = stateRepository.findByUserIdForUpdate(user.getId());
        if (locked.isPresent()) {
            return locked.get();
        }
        BigDecimal initial = effectiveInitialIndex(user);
        UserIndexState created = UserIndexState.builder()
            .userId(user.getId())
            .currentPrice(initial)
            .lastSequence(0L)
            .updatedAt(utcNow())
            .build();
        stateRepository.saveAndFlush(created);
        return stateRepository.findByUserIdForUpdate(user.getId()).orElse(created);
    }

    private void updateStateAfterEvent(
        UserIndexState state,
        long newSequence,
        BigDecimal newPrice,
        LocalDateTime now
    ) {
        state.setLastSequence(newSequence);
        state.setCurrentPrice(newPrice);
        state.setAllTimeHigh(state.getAllTimeHigh() == null ? newPrice : state.getAllTimeHigh().max(newPrice));
        state.setAllTimeLow(state.getAllTimeLow() == null ? newPrice : state.getAllTimeLow().min(newPrice));
        state.setUpdatedAt(now);
        stateRepository.saveAndFlush(state);
    }

    private List<Integer> loadPriorDailyProgress(User user) {
        List<GrowthEvent> recentDesc = growthEventRepository.findByUserAndEventTypeOrderBySequenceNumberDesc(
            user,
            GrowthEventType.DAILY_EVALUATION,
            PageRequest.of(0, ScoringEngine.BASELINE_MAX_WINDOW)
        );
        List<Integer> chronological = new ArrayList<>(recentDesc.size());
        for (int i = recentDesc.size() - 1; i >= 0; i--) {
            Integer assessment = recentDesc.get(i).getProgressAssessment();
            if (assessment != null) {
                chronological.add(assessment);
            }
        }
        return chronological;
    }

    private String serializeExtraction(ValidatedJournalExtraction extraction) {
        try {
            return objectMapper.writeValueAsString(extraction);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize validated journal extraction.", e);
        }
    }

    private ValidatedJournalExtraction deserializeExtractionNullable(String json) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, ValidatedJournalExtraction.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private ValidatedJournalExtraction deserializeExtractionRequired(String json, GrowthEvent event) {
        if (!StringUtils.hasText(json)) {
            return new ValidatedJournalExtraction(
                event.getProgressAssessment() != null ? event.getProgressAssessment() : 0,
                List.of(),
                "Recorded assessment",
                event.isRestOrContext(),
                event.isAmbiguousOrInsufficient(),
                List.of(),
                null,
                null,
                event.getScoringVersion()
            );
        }
        try {
            return objectMapper.readValue(json, ValidatedJournalExtraction.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt extraction_json on event seq=" + event.getSequenceNumber(), e);
        }
    }

    private static void compareNullableDecimal(
        String field,
        BigDecimal stored,
        BigDecimal replayed,
        long seq,
        List<String> discrepancies
    ) {
        if (stored == null && replayed == null) {
            return;
        }
        if (stored == null || replayed == null || stored.compareTo(replayed) != 0) {
            discrepancies.add("Seq " + seq + " " + field + ": stored=" + stored + " != replayed=" + replayed);
        }
    }

    public static String dailyIdempotencyKey(UUID checkInId) {
        return "DAILY:" + checkInId;
    }

    public static String milestoneIdempotencyKey(UUID milestoneId, GrowthEventType eventType) {
        return "MILESTONE:" + milestoneId;
    }

    private static BigDecimal effectiveInitialIndex(User user) {
        return user.getInitialIndex() != null ? user.getInitialIndex() : User.DEFAULT_INITIAL_INDEX;
    }

    private User currentUser() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("Authenticated user not found"));
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }
}
