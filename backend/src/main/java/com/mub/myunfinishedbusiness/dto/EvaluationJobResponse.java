package com.mub.myunfinishedbusiness.dto;

import com.mub.myunfinishedbusiness.entity.EvaluationJob;
import com.mub.myunfinishedbusiness.entity.EvaluationJobStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record EvaluationJobResponse(
    UUID id,
    UUID checkInId,
    LocalDate localDate,
    EvaluationJobStatus status,
    int attempts,
    int maxAttempts,
    LocalDateTime availableAt,
    String errorCode,
    String errorMessage,
    UUID growthEventId,
    LocalDateTime createdAt,
    LocalDateTime startedAt,
    LocalDateTime completedAt
) {
    public static EvaluationJobResponse from(EvaluationJob job) {
        return new EvaluationJobResponse(
            job.getId(),
            job.getCheckInId(),
            job.getLocalDate(),
            job.getStatus(),
            job.getAttempts(),
            job.getMaxAttempts(),
            job.getAvailableAt(),
            job.getErrorCode(),
            job.getErrorMessage(),
            job.getGrowthEventId(),
            job.getCreatedAt(),
            job.getStartedAt(),
            job.getCompletedAt()
        );
    }
}
