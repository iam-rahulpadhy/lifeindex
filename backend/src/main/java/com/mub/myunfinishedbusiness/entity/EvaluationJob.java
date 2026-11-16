package com.mub.myunfinishedbusiness.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
    name = "evaluation_job",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_evaluation_job_checkin", columnNames = "checkin_id"),
        @UniqueConstraint(name = "uk_evaluation_job_user_date", columnNames = {"user_id", "local_date"})
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvaluationJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "checkin_id", nullable = false, updatable = false)
    private UUID checkInId;

    @Column(name = "local_date", nullable = false, updatable = false)
    private LocalDate localDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private EvaluationJobStatus status = EvaluationJobStatus.PENDING;

    @Column(name = "attempts", nullable = false)
    @Builder.Default
    private int attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    @Builder.Default
    private int maxAttempts = 5;

    @Column(name = "available_at", nullable = false)
    private LocalDateTime availableAt;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "claim_token")
    private UUID claimToken;

    @Column(name = "claim_generation", nullable = false)
    @Builder.Default
    private long claimGeneration = 0L;

    @Column(name = "error_code", length = 40)
    private String errorCode;

    @Column(name = "error_message", length = 300)
    private String errorMessage;

    @Column(name = "growth_event_id")
    private UUID growthEventId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
