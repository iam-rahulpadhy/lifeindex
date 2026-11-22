package com.mub.myunfinishedbusiness.job;

import com.mub.myunfinishedbusiness.scoring.ScoringEngine;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@ConfigurationProperties(prefix = "app.milestone")
@Getter
@Setter
public class MilestoneProperties {

    private boolean schedulerEnabled = true;
    private long pollIntervalMs = 60_000;
    private int batchSize = 20;
    private BigDecimal completedBonusPercent = new BigDecimal("2.0000");
    private BigDecimal missedPenaltyPercent = new BigDecimal("-1.0000");

    @PostConstruct
    void validateBounds() {
        if (batchSize <= 0 || pollIntervalMs <= 0) {
            throw new IllegalStateException("Milestone batchSize and pollIntervalMs must be positive.");
        }
        if (completedBonusPercent == null
            || completedBonusPercent.compareTo(BigDecimal.ZERO) <= 0
            || completedBonusPercent.compareTo(ScoringEngine.MILESTONE_MAX_PERCENT) > 0) {
            throw new IllegalStateException("Milestone completedBonusPercent must be within (0, 5.0000].");
        }
        if (missedPenaltyPercent == null
            || missedPenaltyPercent.compareTo(ScoringEngine.MILESTONE_MIN_PERCENT) < 0
            || missedPenaltyPercent.compareTo(BigDecimal.ZERO) > 0) {
            throw new IllegalStateException("Milestone missedPenaltyPercent must be within [-5.0000, 0].");
        }
    }
}
