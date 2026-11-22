package com.mub.myunfinishedbusiness.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.mub.myunfinishedbusiness.entity.MilestoneStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
public class MilestoneDto {
    private String id;
    private String title;
    private LocalDate targetDate;
    @JsonProperty("isCompleted")
    private boolean isCompleted;
    private MilestoneStatus status;
    private LocalDateTime completedAt;
    private String excuseNote;
    private LocalDateTime excusedAt;
    private LocalDateTime cancelledAt;
    private LocalDateTime dueAtUtc;
    private LocalDateTime settledAt;
    private String appliedEventId;
    private BigDecimal appliedPercent;
    private boolean locked;
    private LocalDateTime createdAt;
}
