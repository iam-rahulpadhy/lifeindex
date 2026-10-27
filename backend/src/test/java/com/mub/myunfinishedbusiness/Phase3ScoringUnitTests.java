package com.mub.myunfinishedbusiness;

import com.mub.myunfinishedbusiness.scoring.GoalSnapshot;
import com.mub.myunfinishedbusiness.scoring.ScoringBreakdown;
import com.mub.myunfinishedbusiness.scoring.ScoringEngine;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Phase3ScoringUnitTests {

    private static ValidatedJournalExtraction extraction(
        int progress,
        String evidence,
        boolean rest,
        boolean ambiguous
    ) {
        return ValidatedJournalExtraction.synthetic(
            progress,
            List.of("Summary point 1", "Summary point 2"),
            evidence,
            rest,
            ambiguous,
            List.of("focus")
        );
    }

    @Test
    void neutralDayAndEmptyGoalsProduceZeroMovement() {
        ScoringBreakdown result = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(0, "Quiet steady day with no major shifts.", false, false),
            new GoalSnapshot(0, 0, false),
            List.of()
        );

        assertThat(result.baseline()).isEqualByComparingTo("0.0000");
        assertThat(result.progressComponent()).isEqualByComparingTo("0.0000");
        assertThat(result.baselineComponent()).isEqualByComparingTo("0.0000");
        assertThat(result.goalComponent()).isEqualByComparingTo("0.0000");
        assertThat(result.appliedPercent()).isEqualByComparingTo("0.0000");
        assertThat(result.priceDelta()).isEqualByComparingTo("0.00");
        assertThat(result.newPrice()).isEqualByComparingTo("100.00");
    }

    @Test
    void goalsScaleBetweenMinusOnePointFiveAndPlusOnePointFiveWithoutDoubleCounting() {
        ScoringBreakdown allDone = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(0, "Finished planned items.", false, false),
            new GoalSnapshot(3, 3, false),
            List.of()
        );
        assertThat(allDone.goalComponent()).isEqualByComparingTo("1.5000");
        assertThat(allDone.appliedPercent()).isEqualByComparingTo("1.5000");
        assertThat(allDone.newPrice()).isEqualByComparingTo("101.50");

        ScoringBreakdown oneOfThree = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(0, "Completed one of three goals.", false, false),
            new GoalSnapshot(3, 1, false),
            List.of()
        );
        // completionRatio = 0.333333 -> 1.5 * (2*0.333333 - 1) = -0.5000
        assertThat(oneOfThree.goalComponent()).isEqualByComparingTo("-0.5000");
        assertThat(oneOfThree.appliedPercent()).isEqualByComparingTo("-0.5000");
        assertThat(oneOfThree.newPrice()).isEqualByComparingTo("99.50");

        ScoringBreakdown noneDone = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(0, "Missed planned tasks.", false, false),
            new GoalSnapshot(2, 0, false),
            List.of()
        );
        assertThat(noneDone.goalComponent()).isEqualByComparingTo("-1.5000");
        assertThat(noneDone.newPrice()).isEqualByComparingTo("98.50");
    }

    @Test
    void dailyPercentMovementIsClampedToMinus3AndPlus3() {
        // Max positive: progress +2 (+1.6), baseline -1 -> +0.3, goals 1/1 -> +1.5 => raw +3.4 -> +3.0000
        ScoringBreakdown cappedUp = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(2, "Delivered major sprint milestone cleanly.", false, false),
            new GoalSnapshot(1, 1, false),
            List.of(-2, -2, -2, -2, -2)
        );
        assertThat(cappedUp.appliedPercent()).isEqualByComparingTo("3.0000");
        assertThat(cappedUp.newPrice()).isEqualByComparingTo("103.00");

        // Max negative: progress -2 (-1.6), baseline +1 -> -0.3, goals 0/2 -> -1.5 => raw -3.4 -> -3.0000
        ScoringBreakdown cappedDown = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(-2, "Avoided planned work all day without context.", false, false),
            new GoalSnapshot(2, 0, false),
            List.of(2, 2, 2, 2, 2)
        );
        assertThat(cappedDown.appliedPercent()).isEqualByComparingTo("-3.0000");
        assertThat(cappedDown.newPrice()).isEqualByComparingTo("97.00");
    }

    @Test
    void roundingPriceFloorAndOverflowBoundsAreEnforced() {
        // Rounding HALF_UP: 100.50 * (1 + 0.015) = 102.0075 -> 102.01
        ScoringBreakdown halfUp = ScoringEngine.evaluateDaily(
            new BigDecimal("100.50"),
            extraction(0, "Completed goal.", false, false),
            new GoalSnapshot(1, 1, false),
            List.of()
        );
        assertThat(halfUp.newPrice()).isEqualByComparingTo("102.01");
        assertThat(halfUp.priceDelta()).isEqualByComparingTo("1.51");
        assertThat(halfUp.oldPrice().add(halfUp.priceDelta())).isEqualByComparingTo(halfUp.newPrice());

        // Positive price floor = 1.00
        ScoringBreakdown floorCheck = ScoringEngine.evaluateDaily(
            new BigDecimal("1.01"),
            extraction(-2, "Difficult unexcused day.", false, false),
            new GoalSnapshot(1, 0, false),
            List.of()
        );
        assertThat(floorCheck.newPrice()).isEqualByComparingTo("1.00");
        assertThat(floorCheck.priceDelta()).isEqualByComparingTo("-0.01");

        // Upper overflow bound = 1,000,000.00
        ScoringBreakdown ceilingCheck = ScoringEngine.evaluateDaily(
            new BigDecimal("995000.00"),
            extraction(2, "High progress.", false, false),
            new GoalSnapshot(1, 1, false),
            List.of()
        );
        assertThat(ceilingCheck.newPrice()).isEqualByComparingTo("1000000.00");
        assertThat(ceilingCheck.priceDelta()).isEqualByComparingTo("5000.00");
    }

    @Test
    void restAndUncontrollableContextSuppressNegativeComponentsWithoutSuppressingPositiveGoals() {
        ScoringBreakdown sickRestDay = ScoringEngine.evaluateDaily(
            new BigDecimal("105.00"),
            extraction(-2, "Had a fever and stayed in bed.", true, false),
            new GoalSnapshot(3, 0, true),
            List.of(2, 2, 2, 2, 2)
        );
        assertThat(sickRestDay.progressComponent()).isEqualByComparingTo("0.0000");
        assertThat(sickRestDay.baselineComponent()).isEqualByComparingTo("0.0000");
        assertThat(sickRestDay.goalComponent()).isEqualByComparingTo("0.0000");
        assertThat(sickRestDay.appliedPercent()).isEqualByComparingTo("0.0000");
        assertThat(sickRestDay.newPrice()).isEqualByComparingTo("105.00");

        // Rest flag in GoalSnapshot + 2/2 completed goals keeps positive goal credit
        ScoringBreakdown restWithCompletedGoals = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(-1, "Light recovery walk only.", false, false),
            new GoalSnapshot(2, 2, true),
            List.of()
        );
        assertThat(restWithCompletedGoals.progressComponent()).isEqualByComparingTo("0.0000");
        assertThat(restWithCompletedGoals.goalComponent()).isEqualByComparingTo("1.5000");
        assertThat(restWithCompletedGoals.newPrice()).isEqualByComparingTo("101.50");
    }

    @Test
    void baselineAdaptsOnlyAfterMinimumHistoryAndProtectsConsistentHighEffort() {
        // 4 days (< 5 minimum) -> baseline stays 0.0000
        ScoringBreakdown fourDays = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(1, "Solid focus block.", false, false),
            new GoalSnapshot(0, 0, false),
            List.of(2, 2, 2, 2)
        );
        assertThat(fourDays.baseline()).isEqualByComparingTo("0.0000");
        assertThat(fourDays.baselineComponent()).isEqualByComparingTo("0.2000");

        // 10 days of +2 -> raw mean +2 capped to +1.0000; today +1 is positive so baselineComponent = 0.0000
        ScoringBreakdown highEffortProtected = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(1, "Good consistent work.", false, false),
            new GoalSnapshot(0, 0, false),
            List.of(2, 2, 2, 2, 2, 2, 2, 2, 2, 2)
        );
        assertThat(highEffortProtected.baseline()).isEqualByComparingTo("1.0000");
        assertThat(highEffortProtected.baselineComponent()).isEqualByComparingTo("0.0000");
        assertThat(highEffortProtected.progressComponent()).isEqualByComparingTo("0.8000");
        assertThat(highEffortProtected.newPrice()).isEqualByComparingTo("100.80");

        // Window caps at 14 most recent days: 3 old -2s followed by 14 +1s -> window sees only the 14 +1s
        List<Integer> seventeenDays = List.of(-2, -2, -2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1);
        ScoringBreakdown window14 = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(0, "Neutral rest day.", false, false),
            new GoalSnapshot(0, 0, false),
            seventeenDays
        );
        assertThat(window14.baseline()).isEqualByComparingTo("1.0000");
        assertThat(window14.baselineComponent()).isEqualByComparingTo("-0.2000");
    }

    @Test
    void ambiguousInputsAndUngroundedExtractionsAreHandledSafely() {
        ScoringBreakdown ambiguous = ScoringEngine.evaluateDaily(
            new BigDecimal("100.00"),
            extraction(2, "Too vague to ground.", false, true),
            new GoalSnapshot(0, 0, false),
            List.of()
        );
        assertThat(ambiguous.progressComponent()).isEqualByComparingTo("0.0000");
        assertThat(ambiguous.baselineComponent()).isEqualByComparingTo("0.0000");
        assertThat(ambiguous.newPrice()).isEqualByComparingTo("100.00");

        assertThatThrownBy(() -> ValidatedJournalExtraction.synthetic(1, List.of(), "   ", false, false, List.of()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ValidatedJournalExtraction.synthetic(3, List.of(), "Out of range", false, false, List.of()))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
