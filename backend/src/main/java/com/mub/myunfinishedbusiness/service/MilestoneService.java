package com.mub.myunfinishedbusiness.service;

import com.mub.myunfinishedbusiness.dto.MilestoneDto;
import com.mub.myunfinishedbusiness.dto.MilestoneExcuseRequest;
import com.mub.myunfinishedbusiness.dto.MilestoneRequest;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.entity.Milestone;
import com.mub.myunfinishedbusiness.entity.MilestoneStatus;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.job.MilestoneProperties;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.scoring.ScoringEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Manages deadline-based milestones and their deterministic deadline settlement.
 *
 * <p>Deadline & replay policy (v1):
 * <ul>
 *   <li>Each milestone deadline is the end of {@code targetDate} in the user's IANA timezone
 *       ({@code targetDate.plusDays(1).atStartOfDay(userZone)} converted to UTC {@code dueAtUtc}).</li>
 *   <li>A completed-on-time milestone earns a single fixed bonus ({@code +2.0000%}) once
 *       {@code dueAtUtc <= nowUtc}; it cannot be double-counted at completion and deadline.</li>
 *   <li>An uncompleted milestone produces a modest penalty ({@code -1.0000%}) at deadline ONLY when
 *       the user opted into {@code milestonePenaltyOptIn}; otherwise it settles as MISSED with 0%.</li>
 *   <li>EXCUSED or CANCELLED milestones settled before deadline never emit negative events.</li>
 *   <li>Every milestone transition acquires {@code user_index_state} before {@code milestones},
 *       preventing deadlocks or races with daily evaluation commits.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class MilestoneService {

    private final MilestoneRepository milestoneRepository;
    private final UserRepository userRepository;
    private final UserIndexStateRepository userIndexStateRepository;
    private final GrowthLedgerService growthLedgerService;
    private final MilestoneProperties milestoneProperties;
    private final Clock clock;

    @Value("${app.default-timezone:UTC}")
    private String defaultTimezone = "UTC";

    @Transactional(readOnly = true)
    public List<MilestoneDto> getMilestonesByUsername(String username) {
        User user = findUser(username);
        return milestoneRepository.findByUserOrderByTargetDateAsc(user)
            .stream()
            .map(this::mapToDto)
            .toList();
    }

    @Transactional
    public MilestoneDto createMilestone(String username, MilestoneRequest request) {
        User user = findUser(username);
        String zoneId = resolveZoneId(user);
        LocalDate userLocalDate = serverLocalDate(zoneId);
        LocalDateTime nowUtc = utcNow();

        String title = normalizeTitle(request.getTitle());
        if (request.getTargetDate().isBefore(userLocalDate)) {
            throw new IllegalArgumentException("Milestone target date cannot be in the past.");
        }

        LocalDateTime dueAtUtc = computeDueAtUtc(request.getTargetDate(), zoneId);
        boolean completed = request.isCompleted();

        Milestone milestone = Milestone.builder()
            .user(user)
            .title(title)
            .targetDate(request.getTargetDate())
            .isCompleted(completed)
            .status(completed ? MilestoneStatus.COMPLETED : MilestoneStatus.ACTIVE)
            .completedAt(completed ? nowUtc : null)
            .dueAtUtc(dueAtUtc)
            .build();

        return mapToDto(milestoneRepository.saveAndFlush(milestone));
    }

    @Transactional
    public MilestoneDto updateMilestone(String username, UUID id, MilestoneRequest request) {
        User user = findUser(username);
        String zoneId = resolveZoneId(user);
        LocalDate userLocalDate = serverLocalDate(zoneId);
        LocalDateTime nowUtc = utcNow();

        // Lock order: user_index_state -> milestones
        userIndexStateRepository.findByUserIdForUpdate(user.getId());
        Milestone milestone = milestoneRepository.findByIdAndUserForUpdate(id, user)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone not found"));

        if (milestone.isLocked()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "This milestone has settled and is locked against changes."
            );
        }
        if (milestone.getDueAtUtc() != null && !nowUtc.isBefore(milestone.getDueAtUtc())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Milestone deadline has already passed and cannot be edited or rescheduled."
            );
        }

        String title = normalizeTitle(request.getTitle());
        if (request.getTargetDate().isBefore(userLocalDate)) {
            throw new IllegalArgumentException("Milestone target date cannot be moved into the past.");
        }

        milestone.setTitle(title);
        milestone.setTargetDate(request.getTargetDate());
        milestone.setDueAtUtc(computeDueAtUtc(request.getTargetDate(), zoneId));

        if (request.isCompleted()) {
            if (!milestone.isCompleted() || milestone.getCompletedAt() == null) {
                milestone.setCompletedAt(nowUtc);
            }
            milestone.setCompleted(true);
            milestone.setStatus(MilestoneStatus.COMPLETED);
        } else {
            milestone.setCompleted(false);
            milestone.setCompletedAt(null);
            milestone.setStatus(MilestoneStatus.ACTIVE);
        }

        return mapToDto(milestoneRepository.saveAndFlush(milestone));
    }

    @Transactional
    public MilestoneDto excuseMilestone(String username, UUID id, MilestoneExcuseRequest request) {
        User user = findUser(username);
        LocalDateTime nowUtc = utcNow();

        userIndexStateRepository.findByUserIdForUpdate(user.getId());
        Milestone milestone = milestoneRepository.findByIdAndUserForUpdate(id, user)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone not found"));

        if (milestone.isLocked() || milestone.getStatus() != MilestoneStatus.ACTIVE) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Only an active, unsettled milestone can be excused."
            );
        }
        if (milestone.getDueAtUtc() != null && !nowUtc.isBefore(milestone.getDueAtUtc())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Milestone deadline has already passed; excuses must be recorded before deadline."
            );
        }

        String reason = request != null && StringUtils.hasText(request.getReason())
            ? request.getReason().trim()
            : null;
        if (reason != null && reason.length() > 300) {
            throw new IllegalArgumentException("Excuse note cannot exceed 300 characters.");
        }

        milestone.setStatus(MilestoneStatus.EXCUSED);
        milestone.setCompleted(false);
        milestone.setCompletedAt(null);
        milestone.setExcuseNote(reason);
        milestone.setExcusedAt(nowUtc);
        milestone.setSettledAt(nowUtc);
        milestone.setAppliedPercent(BigDecimal.ZERO.setScale(4, ScoringEngine.ROUNDING));

        return mapToDto(milestoneRepository.saveAndFlush(milestone));
    }

    @Transactional
    public MilestoneDto cancelMilestone(String username, UUID id) {
        User user = findUser(username);
        LocalDateTime nowUtc = utcNow();

        userIndexStateRepository.findByUserIdForUpdate(user.getId());
        Milestone milestone = milestoneRepository.findByIdAndUserForUpdate(id, user)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone not found"));

        if (milestone.isLocked()
            || (milestone.getStatus() != MilestoneStatus.ACTIVE && milestone.getStatus() != MilestoneStatus.COMPLETED)) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "This milestone has already settled or closed and cannot be cancelled."
            );
        }
        if (milestone.getDueAtUtc() != null && !nowUtc.isBefore(milestone.getDueAtUtc())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Milestone deadline has already passed and cannot be cancelled."
            );
        }

        milestone.setStatus(MilestoneStatus.CANCELLED);
        milestone.setCompleted(false);
        milestone.setCompletedAt(null);
        milestone.setCancelledAt(nowUtc);
        milestone.setSettledAt(nowUtc);
        milestone.setAppliedPercent(BigDecimal.ZERO.setScale(4, ScoringEngine.ROUNDING));

        return mapToDto(milestoneRepository.saveAndFlush(milestone));
    }

    @Transactional
    public void deleteMilestone(String username, UUID id) {
        User user = findUser(username);
        LocalDateTime nowUtc = utcNow();

        userIndexStateRepository.findByUserIdForUpdate(user.getId());
        Milestone milestone = milestoneRepository.findByIdAndUserForUpdate(id, user)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone not found"));

        if (milestone.getAppliedEventId() != null
            || milestone.getStatus() == MilestoneStatus.MISSED
            || (milestone.getStatus() == MilestoneStatus.COMPLETED && milestone.getSettledAt() != null)) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Applied or missed milestones are locked and cannot be deleted."
            );
        }
        if ((milestone.getStatus() == MilestoneStatus.ACTIVE || milestone.getStatus() == MilestoneStatus.COMPLETED)
            && milestone.getDueAtUtc() != null
            && !nowUtc.isBefore(milestone.getDueAtUtc())) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Milestone deadline has already passed and cannot be deleted."
            );
        }

        milestoneRepository.delete(milestone);
    }

    /**
     * Atomically settles one due milestone under the per-user {@code user_index_state} lock
     * followed by the {@code milestones} row lock. Idempotent across repeat runs and restarts.
     */
    @Transactional
    public boolean settleDueMilestone(UUID milestoneId, UUID userId) {
        // Lock per-user state first to preserve lock order across daily and milestone commits
        userIndexStateRepository.findByUserIdForUpdate(userId);
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            return false;
        }

        Milestone milestone = milestoneRepository.findByIdAndUserForUpdate(milestoneId, user).orElse(null);
        LocalDateTime nowUtc = utcNow();

        if (milestone == null
            || milestone.getSettledAt() != null
            || milestone.getAppliedEventId() != null
            || milestone.getDueAtUtc() == null
            || milestone.getDueAtUtc().isAfter(nowUtc)) {
            return false;
        }

        if (milestone.getStatus() == MilestoneStatus.EXCUSED || milestone.getStatus() == MilestoneStatus.CANCELLED) {
            milestone.setSettledAt(nowUtc);
            milestone.setAppliedPercent(BigDecimal.ZERO.setScale(4, ScoringEngine.ROUNDING));
            milestoneRepository.saveAndFlush(milestone);
            return false;
        }

        if (milestone.getStatus() == MilestoneStatus.MISSED) {
            milestone.setSettledAt(nowUtc);
            milestoneRepository.saveAndFlush(milestone);
            return false;
        }

        boolean completedOnTime = milestone.isCompleted()
            && milestone.getStatus() == MilestoneStatus.COMPLETED
            && (milestone.getCompletedAt() == null || !milestone.getCompletedAt().isAfter(milestone.getDueAtUtc()));

        if (completedOnTime) {
            GrowthEvent event = growthLedgerService.applyMilestoneEvent(
                userId,
                milestone.getId(),
                GrowthEventType.MILESTONE_COMPLETED,
                milestone.getTargetDate(),
                milestoneProperties.getCompletedBonusPercent()
            );
            milestone.setSettledAt(nowUtc);
            milestone.setAppliedEventId(event.getId());
            milestone.setAppliedPercent(event.getAppliedPercent());
            milestoneRepository.saveAndFlush(milestone);
            return true;
        }

        milestone.setStatus(MilestoneStatus.MISSED);
        milestone.setCompleted(false);
        milestone.setSettledAt(nowUtc);
        if (user.isMilestonePenaltyOptIn()) {
            GrowthEvent event = growthLedgerService.applyMilestoneEvent(
                userId,
                milestone.getId(),
                GrowthEventType.MILESTONE_MISSED,
                milestone.getTargetDate(),
                milestoneProperties.getMissedPenaltyPercent()
            );
            milestone.setAppliedEventId(event.getId());
            milestone.setAppliedPercent(event.getAppliedPercent());
        } else {
            milestone.setAppliedEventId(null);
            milestone.setAppliedPercent(BigDecimal.ZERO.setScale(4, ScoringEngine.ROUNDING));
        }
        milestoneRepository.saveAndFlush(milestone);
        return true;
    }

    /**
     * Computes UTC instant corresponding to the end of {@code targetDate} (exclusive midnight
     * of {@code targetDate + 1}) in the user's IANA timezone.
     */
    public static LocalDateTime computeDueAtUtc(LocalDate targetDate, String zoneId) {
        return targetDate.plusDays(1)
            .atStartOfDay(ZoneId.of(zoneId))
            .withZoneSameInstant(ZoneOffset.UTC)
            .toLocalDateTime();
    }

    private MilestoneDto mapToDto(Milestone milestone) {
        return MilestoneDto.builder()
            .id(milestone.getId().toString())
            .title(milestone.getTitle())
            .targetDate(milestone.getTargetDate())
            .isCompleted(milestone.isCompleted())
            .status(milestone.getStatus())
            .completedAt(milestone.getCompletedAt())
            .excuseNote(milestone.getExcuseNote())
            .excusedAt(milestone.getExcusedAt())
            .cancelledAt(milestone.getCancelledAt())
            .dueAtUtc(milestone.getDueAtUtc())
            .settledAt(milestone.getSettledAt())
            .appliedEventId(milestone.getAppliedEventId() != null ? milestone.getAppliedEventId().toString() : null)
            .appliedPercent(milestone.getAppliedPercent())
            .locked(milestone.isLocked())
            .createdAt(milestone.getCreatedAt())
            .build();
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private static String normalizeTitle(String rawTitle) {
        String trimmed = rawTitle != null ? rawTitle.trim() : "";
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Title is required.");
        }
        if (trimmed.length() > 100) {
            throw new IllegalArgumentException("Title cannot exceed 100 characters.");
        }
        return trimmed;
    }

    private String resolveZoneId(User user) {
        String raw = StringUtils.hasText(user.getTimezone()) ? user.getTimezone() : defaultTimezone;
        return ZoneId.of(raw).getId();
    }

    private LocalDate serverLocalDate(String zoneId) {
        return clock.instant().atZone(ZoneId.of(zoneId)).toLocalDate();
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
