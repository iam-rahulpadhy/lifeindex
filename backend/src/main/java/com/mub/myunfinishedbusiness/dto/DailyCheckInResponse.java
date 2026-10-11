package com.mub.myunfinishedbusiness.dto;

import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record DailyCheckInResponse(
    UUID id,
    LocalDate localDate,
    String timezone,
    DailyCheckInStatus status,
    boolean persisted,
    List<DailyGoalDto> goals,
    String journalText,
    boolean restOrContext,
    String contextNote,
    String tags,
    LocalDateTime planCommittedAt,
    LocalDateTime journalUpdatedAt,
    LocalDateTime submittedAt,
    String evaluationStateLabel
) {
    public static DailyCheckInResponse emptyDraft(LocalDate localDate, String timezone) {
        return new DailyCheckInResponse(
            null,
            localDate,
            timezone,
            DailyCheckInStatus.PLAN_DRAFT,
            false,
            List.of(),
            "",
            false,
            "",
            "",
            null,
            null,
            null,
            labelFor(DailyCheckInStatus.PLAN_DRAFT)
        );
    }

    public static DailyCheckInResponse from(DailyCheckIn entity, String timezone) {
        List<DailyGoalDto> goalDtos = entity.getGoals().stream()
            .map(g -> new DailyGoalDto(g.getId(), g.getPosition(), g.getDescription(), g.isCompleted()))
            .toList();

        return new DailyCheckInResponse(
            entity.getId(),
            entity.getLocalDate(),
            timezone,
            entity.getStatus(),
            true,
            goalDtos,
            entity.getJournalText() != null ? entity.getJournalText() : "",
            entity.isRestOrContext(),
            entity.getContextNote() != null ? entity.getContextNote() : "",
            entity.getTags() != null ? entity.getTags() : "",
            entity.getPlanCommittedAt(),
            entity.getJournalUpdatedAt(),
            entity.getSubmittedAt(),
            labelFor(entity.getStatus())
        );
    }

    private static String labelFor(DailyCheckInStatus status) {
        return switch (status) {
            case PLAN_DRAFT -> "Morning Plan Draft";
            case PLAN_COMMITTED -> "Plan Committed — Ready for Evening Reflection";
            case PENDING_EVALUATION -> "Pending Evaluation — Index Unchanged";
        };
    }
}
