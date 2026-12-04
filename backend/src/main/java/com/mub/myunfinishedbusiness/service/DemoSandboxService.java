package com.mub.myunfinishedbusiness.service;

import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.DailyGoal;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.entity.Milestone;
import com.mub.myunfinishedbusiness.entity.MilestoneStatus;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.entity.UserIndexState;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.DailyLedgerRepository;
import com.mub.myunfinishedbusiness.repository.EvaluationJobRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.scoring.ScoringEngine;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import lombok.RequiredArgsConstructor;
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
 * Seeds and resets isolated per-session synthetic demo workspaces using deterministic
 * offline evaluation only (no shared credentials and no external LLM calls).
 */
@Service
@RequiredArgsConstructor
public class DemoSandboxService {

    private final DailyCheckInRepository checkInRepository;
    private final EvaluationJobRepository evaluationJobRepository;
    private final GrowthEventRepository growthEventRepository;
    private final MilestoneRepository milestoneRepository;
    private final DailyLedgerRepository dailyLedgerRepository;
    private final UserIndexStateRepository stateRepository;
    private final GrowthLedgerService growthLedgerService;
    private final Clock clock;

    @Transactional
    public void seedSyntheticWorkspace(User demoUser) {
        if (!demoUser.isDemoAccount()) {
            throw new IllegalArgumentException("Only demo accounts may be seeded.");
        }

        String zoneId = StringUtils.hasText(demoUser.getTimezone()) ? demoUser.getTimezone() : "UTC";
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(zoneId)));
        LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

        // 4 historical synthetic check-ins ending yesterday
        seedEvaluatedDay(
            demoUser,
            today.minusDays(4),
            nowUtc.minusDays(4),
            List.of("Draft architecture spec", "30m strength session"),
            2,
            false,
            null,
            "focus,systems",
            "Completed the backend ledger design note and maintained a disciplined training block.",
            2,
            List.of("Finished backend architecture draft", "Completed planned 30m workout")
        );

        seedEvaluatedDay(
            demoUser,
            today.minusDays(3),
            nowUtc.minusDays(3),
            List.of("Implement scoring tests", "Read 20 pages"),
            1,
            false,
            null,
            "learning",
            "Wrote core scoring unit tests and reviewed boundary rounding; skipped evening reading due to late meeting.",
            1,
            List.of("Delivered scoring unit test suite", "Deferred reading after late meeting")
        );

        seedEvaluatedDay(
            demoUser,
            today.minusDays(2),
            nowUtc.minusDays(2),
            List.of("Deep study block"),
            0,
            true,
            "Recovering from mild fever",
            "rest",
            "Took a deliberate recovery day to rest and hydrate after mild fever.",
            0,
            List.of("Rest and recovery day noted", "Context protection prevented negative penalty")
        );

        seedEvaluatedDay(
            demoUser,
            today.minusDays(1),
            nowUtc.minusDays(1),
            List.of("Finish Postgres integration tests", "Publish sprint notes"),
            2,
            false,
            null,
            "delivery,focus",
            "Energy returned cleanly; wrapped PostgreSQL test suite and published sprint summary.",
            2,
            List.of("Completed integration test verification", "Published sprint retrospective notes")
        );

        // 1 completed milestone settled yesterday (+2.00%)
        Milestone completedMilestone = milestoneRepository.saveAndFlush(Milestone.builder()
            .user(demoUser)
            .title("Establish Core Growth Index")
            .targetDate(today.minusDays(1))
            .isCompleted(true)
            .status(MilestoneStatus.COMPLETED)
            .completedAt(nowUtc.minusDays(1).minusHours(2))
            .dueAtUtc(MilestoneService.computeDueAtUtc(today.minusDays(1), zoneId))
            .build());
        GrowthEvent milestoneEvent = growthLedgerService.applyMilestoneEvent(
            demoUser.getId(),
            completedMilestone.getId(),
            GrowthEventType.MILESTONE_COMPLETED,
            completedMilestone.getTargetDate(),
            new BigDecimal("2.0000")
        );
        completedMilestone.setSettledAt(nowUtc.minusDays(1));
        completedMilestone.setAppliedEventId(milestoneEvent.getId());
        completedMilestone.setAppliedPercent(milestoneEvent.getAppliedPercent());
        milestoneRepository.saveAndFlush(completedMilestone);

        // 1 upcoming active milestone
        milestoneRepository.saveAndFlush(Milestone.builder()
            .user(demoUser)
            .title("Complete 7-Day Reflection Streak")
            .targetDate(today.plusDays(5))
            .isCompleted(false)
            .status(MilestoneStatus.ACTIVE)
            .dueAtUtc(MilestoneService.computeDueAtUtc(today.plusDays(5), zoneId))
            .build());

        // Open draft for today so visitor can test live morning/evening workflow
        DailyCheckIn todayDraft = DailyCheckIn.builder()
            .user(demoUser)
            .localDate(today)
            .status(DailyCheckInStatus.PLAN_DRAFT)
            .createdAt(nowUtc)
            .updatedAt(nowUtc)
            .build();
        todayDraft.getGoals().add(DailyGoal.builder()
            .checkIn(todayDraft)
            .position(0)
            .description("Ship one meaningful improvement")
            .completed(false)
            .createdAt(nowUtc)
            .build());
        todayDraft.getGoals().add(DailyGoal.builder()
            .checkIn(todayDraft)
            .position(1)
            .description("Log an honest evening reflection")
            .completed(false)
            .createdAt(nowUtc)
            .build());
        checkInRepository.saveAndFlush(todayDraft);
    }

    @Transactional
    public void resetDemoWorkspace(User demoUser) {
        if (!demoUser.isDemoAccount()) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Only synthetic demo sandbox accounts can be reset."
            );
        }

        UserIndexState state = stateRepository.findByUserIdForUpdate(demoUser.getId()).orElse(null);

        // Delete in strict FK-safe order
        evaluationJobRepository.deleteByUserId(demoUser.getId());
        evaluationJobRepository.flush();

        milestoneRepository.deleteByUser(demoUser);
        milestoneRepository.flush();

        checkInRepository.deleteByUser(demoUser);
        checkInRepository.flush();

        growthEventRepository.deleteByUser(demoUser);
        growthEventRepository.flush();

        dailyLedgerRepository.deleteByUser(demoUser);
        dailyLedgerRepository.flush();

        LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (state != null) {
            state.setCurrentPrice(ScoringEngine.INITIAL_INDEX);
            state.setLastSequence(0L);
            state.setAllTimeHigh(null);
            state.setAllTimeLow(null);
            state.setUpdatedAt(nowUtc);
            stateRepository.saveAndFlush(state);
        } else {
            stateRepository.saveAndFlush(UserIndexState.builder()
                .userId(demoUser.getId())
                .currentPrice(ScoringEngine.INITIAL_INDEX)
                .lastSequence(0L)
                .updatedAt(nowUtc)
                .build());
        }

        seedSyntheticWorkspace(demoUser);
    }

    private void seedEvaluatedDay(
        User demoUser,
        LocalDate date,
        LocalDateTime timestamp,
        List<String> goalDescriptions,
        int completedCount,
        boolean restOrContext,
        String contextNote,
        String tags,
        String journalText,
        int progressAssessment,
        List<String> summaryPoints
    ) {
        DailyCheckIn checkIn = DailyCheckIn.builder()
            .user(demoUser)
            .localDate(date)
            .status(DailyCheckInStatus.PENDING_EVALUATION)
            .journalText(journalText)
            .restOrContext(restOrContext)
            .contextNote(contextNote)
            .tags(tags)
            .planCommittedAt(timestamp.minusHours(8))
            .journalUpdatedAt(timestamp)
            .submittedAt(timestamp)
            .createdAt(timestamp.minusHours(8))
            .updatedAt(timestamp)
            .build();

        for (int i = 0; i < goalDescriptions.size(); i++) {
            checkIn.getGoals().add(DailyGoal.builder()
                .checkIn(checkIn)
                .position(i)
                .description(goalDescriptions.get(i))
                .completed(i < completedCount)
                .createdAt(timestamp.minusHours(8))
                .build());
        }

        DailyCheckIn saved = checkInRepository.saveAndFlush(checkIn);
        ValidatedJournalExtraction extraction = ValidatedJournalExtraction.synthetic(
            progressAssessment,
            summaryPoints,
            "Synthetic sandbox seed grounded in committed goals (" + completedCount + "/" + goalDescriptions.size() + ").",
            restOrContext,
            false,
            tags != null ? List.of(tags.split(",")) : List.of()
        );
        growthLedgerService.applyDailyEvaluation(demoUser.getId(), saved.getId(), extraction);
    }
}
