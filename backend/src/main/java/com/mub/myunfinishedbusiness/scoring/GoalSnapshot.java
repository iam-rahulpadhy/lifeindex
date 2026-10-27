package com.mub.myunfinishedbusiness.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Authoritative goal-completion snapshot derived strictly from committed backend goals.
 */
public record GoalSnapshot(
    int totalGoals,
    int completedGoals,
    boolean restOrContext
) {
    public GoalSnapshot {
        if (totalGoals < 0) {
            throw new IllegalArgumentException("totalGoals cannot be negative.");
        }
        if (completedGoals < 0 || completedGoals > totalGoals) {
            throw new IllegalArgumentException("completedGoals must be between 0 and totalGoals.");
        }
    }

    public boolean hasGoals() {
        return totalGoals > 0;
    }

    public BigDecimal completionRatio() {
        if (totalGoals == 0) {
            return BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(completedGoals)
            .divide(BigDecimal.valueOf(totalGoals), 6, RoundingMode.HALF_UP);
    }
}
