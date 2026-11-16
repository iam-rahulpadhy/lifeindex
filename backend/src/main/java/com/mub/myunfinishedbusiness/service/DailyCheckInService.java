package com.mub.myunfinishedbusiness.service;

import com.mub.myunfinishedbusiness.dto.DailyCheckInResponse;
import com.mub.myunfinishedbusiness.dto.DailyGoalDraftItem;
import com.mub.myunfinishedbusiness.dto.EvaluationJobResponse;
import com.mub.myunfinishedbusiness.dto.EveningReflectionRequest;
import com.mub.myunfinishedbusiness.dto.MorningPlanRequest;
import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.DailyGoal;
import com.mub.myunfinishedbusiness.entity.EvaluationJob;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.job.EvaluationJobService;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages daily commitment plans and evening journal check-ins.
 * Policy invariants (v1):
 * - At most one check-in per (user, server-derived localDate).
 * - Future entries and backdated mutations are disallowed.
 * - Committed morning plans freeze goal descriptions and membership.
 * - Submitted evening check-ins lock the evaluation input snapshot.
 */
@Service
@RequiredArgsConstructor
public class DailyCheckInService {

    private final DailyCheckInRepository checkInRepository;
    private final UserRepository userRepository;
    private final UserIndexStateRepository userIndexStateRepository;
    private final EvaluationJobService evaluationJobService;
    private final Clock clock;

    @Value("${app.default-timezone:UTC}")
    private String defaultTimezone = "UTC";

    @Transactional(readOnly = true)
    public DailyCheckInResponse getTodayCheckIn() {
        User user = currentUserReadOnly();
        String zoneId = resolveZoneId(user);
        LocalDate localDate = serverLocalDate(zoneId);

        return checkInRepository.findByUserAndLocalDate(user, localDate)
            .map(ci -> DailyCheckInResponse.from(
                ci,
                zoneId,
                evaluationJobService.findResponseForCheckIn(ci.getId())
            ))
            .orElseGet(() -> DailyCheckInResponse.emptyDraft(localDate, zoneId));
    }

    @Transactional(readOnly = true)
    public List<DailyCheckInResponse> getHistory() {
        User user = currentUserReadOnly();
        String zoneId = resolveZoneId(user);
        List<DailyCheckIn> checkIns = checkInRepository.findByUserOrderByLocalDateDesc(user);
        List<UUID> checkInIds = checkIns.stream().map(DailyCheckIn::getId).toList();
        Map<UUID, EvaluationJobResponse> jobsByCheckIn = evaluationJobService.findResponsesByCheckInIds(checkInIds);
        return checkIns.stream()
            .map(ci -> DailyCheckInResponse.from(ci, zoneId, jobsByCheckIn.get(ci.getId())))
            .toList();
    }

    @Transactional(readOnly = true)
    public DailyCheckInResponse getCheckIn(UUID id) {
        User user = currentUserReadOnly();
        String zoneId = resolveZoneId(user);
        DailyCheckIn checkIn = checkInRepository.findWithGoalsByIdAndUser(id, user)
            .orElseThrow(() -> new EntityNotFoundException("Check-in not found: " + id));
        EvaluationJobResponse job = evaluationJobService.findResponseForCheckIn(checkIn.getId());
        return DailyCheckInResponse.from(checkIn, zoneId, job);
    }

    @Transactional
    public DailyCheckInResponse saveMorningPlanDraft(MorningPlanRequest request) {
        User user = currentUserForUpdate();
        String zoneId = resolveZoneId(user);
        LocalDate localDate = serverLocalDate(zoneId);
        LocalDateTime now = utcNow();

        DailyCheckIn checkIn = checkInRepository.findByUserAndLocalDateForUpdate(user, localDate)
            .orElseGet(() -> newDraftCheckIn(user, localDate, now));

        if (checkIn.getStatus() != DailyCheckInStatus.PLAN_DRAFT) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Morning plan is already committed and cannot be edited."
            );
        }

        reconcileDraftGoals(checkIn, request.getGoals(), now);
        checkIn.setUpdatedAt(now);

        DailyCheckIn saved = checkInRepository.saveAndFlush(checkIn);
        return DailyCheckInResponse.from(saved, zoneId);
    }

    @Transactional
    public DailyCheckInResponse commitMorningPlan(MorningPlanRequest optionalRequest) {
        User user = currentUserForUpdate();
        String zoneId = resolveZoneId(user);
        LocalDate localDate = serverLocalDate(zoneId);
        LocalDateTime now = utcNow();

        DailyCheckIn checkIn = checkInRepository.findByUserAndLocalDateForUpdate(user, localDate)
            .orElseGet(() -> newDraftCheckIn(user, localDate, now));

        if (checkIn.getStatus() != DailyCheckInStatus.PLAN_DRAFT) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Morning plan is already committed."
            );
        }

        if (optionalRequest != null) {
            reconcileDraftGoals(checkIn, optionalRequest.getGoals(), now);
        }

        checkIn.setStatus(DailyCheckInStatus.PLAN_COMMITTED);
        checkIn.setPlanCommittedAt(now);
        checkIn.setUpdatedAt(now);

        DailyCheckIn saved = checkInRepository.saveAndFlush(checkIn);
        return DailyCheckInResponse.from(saved, zoneId);
    }

    @Transactional
    public DailyCheckInResponse saveEveningDraft(EveningReflectionRequest request) {
        User user = currentUserForUpdate();
        String zoneId = resolveZoneId(user);
        LocalDate localDate = serverLocalDate(zoneId);
        LocalDateTime now = utcNow();

        DailyCheckIn checkIn = checkInRepository.findByUserAndLocalDateForUpdate(user, localDate)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Commit your morning plan before saving an evening reflection."
            ));

        if (checkIn.getStatus() == DailyCheckInStatus.PLAN_DRAFT) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Commit your morning plan before saving an evening reflection."
            );
        }
        if (checkIn.getStatus() != DailyCheckInStatus.PLAN_COMMITTED) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Today's check-in is locked (" + checkIn.getStatus() + ") and cannot be edited."
            );
        }

        applyEveningFields(checkIn, request, now);
        DailyCheckIn saved = checkInRepository.saveAndFlush(checkIn);
        return DailyCheckInResponse.from(saved, zoneId);
    }

    @Transactional
    public DailyCheckInResponse submitEveningReflection(EveningReflectionRequest optionalRequest) {
        User user = currentUserForUpdate();
        String zoneId = resolveZoneId(user);
        LocalDate localDate = serverLocalDate(zoneId);
        LocalDateTime now = utcNow();

        DailyCheckIn checkIn = checkInRepository.findByUserAndLocalDateForUpdate(user, localDate)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Commit your morning plan before submitting today's reflection."
            ));

        if (checkIn.getStatus() == DailyCheckInStatus.PLAN_DRAFT) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Commit your morning plan before submitting today's reflection."
            );
        }
        if (checkIn.getStatus() != DailyCheckInStatus.PLAN_COMMITTED) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Today's check-in has already been submitted or finalized (" + checkIn.getStatus() + ")."
            );
        }

        if (checkInRepository.existsByUserAndStatusAndIdNot(user, DailyCheckInStatus.PENDING_EVALUATION, checkIn.getId())) {
            String blockingDate = checkInRepository
                .findFirstByUserAndStatusOrderByLocalDateAsc(user, DailyCheckInStatus.PENDING_EVALUATION)
                .map(dc -> dc.getLocalDate().toString())
                .orElse("previous day");
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "An earlier check-in (" + blockingDate + ") is still pending evaluation. Finalize or abandon it before submitting a newer day."
            );
        }

        if (optionalRequest != null) {
            applyEveningFields(checkIn, optionalRequest, now);
        }

        if (!StringUtils.hasText(checkIn.getJournalText())) {
            throw new IllegalArgumentException(
                "Please write a brief evening journal reflection before submitting."
            );
        }

        checkIn.setStatus(DailyCheckInStatus.PENDING_EVALUATION);
        checkIn.setSubmittedAt(now);
        checkIn.setUpdatedAt(now);

        DailyCheckIn saved = checkInRepository.saveAndFlush(checkIn);
        EvaluationJob job = evaluationJobService.enqueueForSubmittedCheckIn(user, saved, now);
        return DailyCheckInResponse.from(saved, zoneId, EvaluationJobResponse.from(job));
    }

    @Transactional
    public DailyCheckInResponse abandonPendingCheckIn(UUID checkInId) {
        User user = currentUserForUpdate();
        String zoneId = resolveZoneId(user);
        LocalDateTime now = utcNow();

        // Consistent lock order with worker completion: user_index_state -> evaluation_job -> daily_checkins
        userIndexStateRepository.findByUserIdForUpdate(user.getId());
        evaluationJobService.cancelForAbandonedCheckIn(user.getId(), checkInId, now);

        DailyCheckIn checkIn = checkInRepository.findByIdAndUserForUpdate(checkInId, user)
            .orElseThrow(() -> new EntityNotFoundException("Check-in not found: " + checkInId));

        if (checkIn.getStatus() != DailyCheckInStatus.PENDING_EVALUATION) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Only a pending evaluation check-in can be abandoned."
            );
        }

        checkIn.setStatus(DailyCheckInStatus.ABANDONED);
        checkIn.setUpdatedAt(now);
        DailyCheckIn saved = checkInRepository.saveAndFlush(checkIn);
        EvaluationJobResponse job = evaluationJobService.findResponseForCheckIn(saved.getId());
        return DailyCheckInResponse.from(saved, zoneId, job);
    }

    private void reconcileDraftGoals(
        DailyCheckIn checkIn,
        List<DailyGoalDraftItem> items,
        LocalDateTime now
    ) {
        Map<UUID, DailyGoal> existingById = new HashMap<>();
        for (DailyGoal goal : checkIn.getGoals()) {
            existingById.put(goal.getId(), goal);
        }

        Set<UUID> seenIds = new HashSet<>();
        List<DailyGoal> reconciled = new ArrayList<>(items.size());

        for (int i = 0; i < items.size(); i++) {
            DailyGoalDraftItem item = items.get(i);
            String description = item.getDescription() != null ? item.getDescription().trim() : "";
            if (description.isEmpty()) {
                throw new IllegalArgumentException("Goal description cannot be blank.");
            }
            if (description.length() > 200) {
                throw new IllegalArgumentException("Goal description cannot exceed 200 characters.");
            }

            if (item.getId() != null) {
                if (!seenIds.add(item.getId())) {
                    throw new IllegalArgumentException("Duplicate goal identifier in draft plan.");
                }
                DailyGoal existing = existingById.get(item.getId());
                if (existing == null) {
                    throw new IllegalArgumentException("Goal does not belong to today's draft plan.");
                }
                existing.setPosition(i);
                existing.setDescription(description);
                reconciled.add(existing);
            } else {
                reconciled.add(DailyGoal.builder()
                    .checkIn(checkIn)
                    .position(i)
                    .description(description)
                    .completed(false)
                    .createdAt(now)
                    .build());
            }
        }

        checkIn.getGoals().clear();
        checkIn.getGoals().addAll(reconciled);
    }

    private void applyEveningFields(
        DailyCheckIn checkIn,
        EveningReflectionRequest request,
        LocalDateTime now
    ) {
        Set<UUID> ownedGoalIds = new HashSet<>();
        for (DailyGoal goal : checkIn.getGoals()) {
            ownedGoalIds.add(goal.getId());
        }

        Set<UUID> completedIds = request.getCompletedGoalIds() != null
            ? new HashSet<>(request.getCompletedGoalIds())
            : Set.of();

        for (UUID completedId : completedIds) {
            if (!ownedGoalIds.contains(completedId)) {
                throw new IllegalArgumentException("Completed goal does not belong to today's committed plan.");
            }
        }

        for (DailyGoal goal : checkIn.getGoals()) {
            goal.setCompleted(completedIds.contains(goal.getId()));
        }

        String normalizedJournal = request.getJournalText() != null ? request.getJournalText().trim() : "";
        String normalizedNote = normalizeOptionalBounded(request.getContextNote(), 500, "Context note");
        String normalizedTags = normalizeTags(request.getTags());

        checkIn.setJournalText(normalizedJournal);
        checkIn.setRestOrContext(request.isRestOrContext());
        checkIn.setContextNote(normalizedNote);
        checkIn.setTags(normalizedTags);
        checkIn.setJournalUpdatedAt(now);
        checkIn.setUpdatedAt(now);
    }

    private static String normalizeOptionalBounded(String raw, int maxLen, String label) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLen) {
            throw new IllegalArgumentException(label + " cannot exceed " + maxLen + " characters.");
        }
        return trimmed;
    }

    private static String normalizeTags(String rawTags) {
        if (!StringUtils.hasText(rawTags)) {
            return null;
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String part : rawTags.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                unique.add(trimmed);
            }
        }
        if (unique.isEmpty()) {
            return null;
        }
        String joined = String.join(",", unique);
        if (joined.length() > 500) {
            throw new IllegalArgumentException("Tags cannot exceed 500 characters.");
        }
        return joined;
    }

    private static DailyCheckIn newDraftCheckIn(User user, LocalDate localDate, LocalDateTime now) {
        return DailyCheckIn.builder()
            .user(user)
            .localDate(localDate)
            .status(DailyCheckInStatus.PLAN_DRAFT)
            .createdAt(now)
            .updatedAt(now)
            .build();
    }

    private User currentUserReadOnly() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("Authenticated user not found"));
    }

    private User currentUserForUpdate() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByUsernameForUpdate(username)
            .orElseThrow(() -> new EntityNotFoundException("Authenticated user not found"));
    }

    private String resolveZoneId(User user) {
        String raw = StringUtils.hasText(user.getTimezone()) ? user.getTimezone() : defaultTimezone;
        return ZoneId.of(raw).getId();
    }

    private LocalDate serverLocalDate(String zoneId) {
        return clock.instant().atZone(ZoneId.of(zoneId)).toLocalDate();
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }
}
