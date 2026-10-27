package com.mub.myunfinishedbusiness.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Pure-Java deterministic adaptive scoring engine (policy v1).
 *
 * <p>Policy v1 invariants:
 * <ul>
 *   <li>Index starts at 100.00 with a positive floor of 1.00 and ceiling of 1,000,000.00.</li>
 *   <li>Daily progress assessment is bounded to [-2, +2]. Ambiguous inputs resolve to 0 progress.</li>
 *   <li>Personal baseline is the mean of up to the last 14 finalized daily progress assessments
 *       once at least 5 prior daily assessments exist; otherwise baseline = 0.0000.</li>
 *   <li>Baseline is capped to [-1.0000, +1.0000]. Baseline component = 0.2 * (progress - baseline),
 *       capped to [-0.3000, +0.3000], and floored at 0.0000 when progress &gt; 0 so sustained
 *       high effort is never penalized on positive days.</li>
 *   <li>Progress component = 0.8 * effectiveProgress.</li>
 *   <li>Goal component = 1.5 * (2 * completionRatio - 1) when goals exist, else 0.0000.</li>
 *   <li>Necessary rest or uncontrollable context suppresses all negative components (clamped &gt;= 0).</li>
 *   <li>Total daily percentage change is clamped to [-3.0000%, +3.0000%].</li>
 *   <li>Prices use 2-decimal precision with HALF_UP rounding; delta = newPrice - oldPrice.</li>
 * </ul>
 */
public final class ScoringEngine {

    public static final String VERSION_V1 = "v1";
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    public static final BigDecimal INITIAL_INDEX = new BigDecimal("100.00");
    public static final BigDecimal PRICE_FLOOR = new BigDecimal("1.00");
    public static final BigDecimal PRICE_CEILING = new BigDecimal("1000000.00");

    public static final int BASELINE_MIN_HISTORY = 5;
    public static final int BASELINE_MAX_WINDOW = 14;
    public static final BigDecimal BASELINE_CAP = new BigDecimal("1.0000");
    public static final BigDecimal BASELINE_COMPONENT_CAP = new BigDecimal("0.3000");

    public static final BigDecimal PROGRESS_WEIGHT = new BigDecimal("0.8");
    public static final BigDecimal BASELINE_WEIGHT = new BigDecimal("0.2");
    public static final BigDecimal GOAL_WEIGHT = new BigDecimal("1.5");

    public static final BigDecimal DAILY_MAX_PERCENT = new BigDecimal("3.0000");
    public static final BigDecimal DAILY_MIN_PERCENT = new BigDecimal("-3.0000");
    public static final BigDecimal MILESTONE_MAX_PERCENT = new BigDecimal("5.0000");
    public static final BigDecimal MILESTONE_MIN_PERCENT = new BigDecimal("-5.0000");

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal ZERO_PCT = BigDecimal.ZERO.setScale(4, ROUNDING);

    private ScoringEngine() {
    }

    public static ScoringBreakdown evaluateDaily(
        BigDecimal oldPrice,
        ValidatedJournalExtraction extraction,
        GoalSnapshot goalSnapshot,
        List<Integer> priorDailyProgress
    ) {
        return evaluateDaily(VERSION_V1, oldPrice, extraction, goalSnapshot, priorDailyProgress);
    }

    public static ScoringBreakdown evaluateDaily(
        String version,
        BigDecimal oldPrice,
        ValidatedJournalExtraction extraction,
        GoalSnapshot goalSnapshot,
        List<Integer> priorDailyProgress
    ) {
        if (!VERSION_V1.equals(version)) {
            throw new IllegalArgumentException("Unsupported scoring version: " + version);
        }
        if (oldPrice == null || oldPrice.compareTo(PRICE_FLOOR) < 0 || oldPrice.compareTo(PRICE_CEILING) > 0) {
            throw new IllegalArgumentException("oldPrice out of valid bounds: " + oldPrice);
        }
        if (extraction == null || goalSnapshot == null || priorDailyProgress == null) {
            throw new IllegalArgumentException("Scoring inputs must not be null.");
        }

        BigDecimal normalizedOldPrice = oldPrice.setScale(2, ROUNDING);
        boolean restOrContext = extraction.restOrContext() || goalSnapshot.restOrContext();
        BigDecimal baseline = computeBaseline(priorDailyProgress);

        int effectiveProgress = extraction.ambiguousOrInsufficient() ? 0 : extraction.progressAssessment();

        BigDecimal progressComponent = PROGRESS_WEIGHT
            .multiply(BigDecimal.valueOf(effectiveProgress))
            .setScale(4, ROUNDING);
        if (restOrContext && progressComponent.compareTo(BigDecimal.ZERO) < 0) {
            progressComponent = ZERO_PCT;
        }

        BigDecimal baselineComponent;
        if (extraction.ambiguousOrInsufficient()) {
            baselineComponent = ZERO_PCT;
        } else {
            BigDecimal diff = BigDecimal.valueOf(effectiveProgress).subtract(baseline);
            BigDecimal rawBaseline = BASELINE_WEIGHT.multiply(diff).setScale(4, ROUNDING);
            rawBaseline = clamp(rawBaseline, BASELINE_COMPONENT_CAP.negate(), BASELINE_COMPONENT_CAP);
            if ((effectiveProgress > 0 || restOrContext) && rawBaseline.compareTo(BigDecimal.ZERO) < 0) {
                baselineComponent = ZERO_PCT;
            } else {
                baselineComponent = rawBaseline;
            }
        }

        BigDecimal goalComponent;
        if (!goalSnapshot.hasGoals()) {
            goalComponent = ZERO_PCT;
        } else {
            BigDecimal scaledCompletion = TWO.multiply(goalSnapshot.completionRatio()).subtract(BigDecimal.ONE);
            goalComponent = GOAL_WEIGHT.multiply(scaledCompletion).setScale(4, ROUNDING);
            if (restOrContext && goalComponent.compareTo(BigDecimal.ZERO) < 0) {
                goalComponent = ZERO_PCT;
            }
        }

        BigDecimal rawTotalPercent = progressComponent
            .add(baselineComponent)
            .add(goalComponent)
            .setScale(4, ROUNDING);
        BigDecimal appliedPercent = clamp(rawTotalPercent, DAILY_MIN_PERCENT, DAILY_MAX_PERCENT);

        PriceTransition transition = applyPercent(normalizedOldPrice, appliedPercent);

        return new ScoringBreakdown(
            VERSION_V1,
            baseline,
            progressComponent,
            baselineComponent,
            goalComponent,
            ZERO_PCT,
            appliedPercent,
            normalizedOldPrice,
            transition.delta(),
            transition.newPrice()
        );
    }

    public static ScoringBreakdown evaluateMilestone(
        String version,
        BigDecimal oldPrice,
        BigDecimal milestonePercent
    ) {
        if (!VERSION_V1.equals(version)) {
            throw new IllegalArgumentException("Unsupported scoring version: " + version);
        }
        if (oldPrice == null || oldPrice.compareTo(PRICE_FLOOR) < 0 || oldPrice.compareTo(PRICE_CEILING) > 0) {
            throw new IllegalArgumentException("oldPrice out of valid bounds: " + oldPrice);
        }
        if (milestonePercent == null) {
            throw new IllegalArgumentException("milestonePercent must not be null.");
        }

        BigDecimal normalizedOldPrice = oldPrice.setScale(2, ROUNDING);
        BigDecimal clampedMilestone = clamp(
            milestonePercent.setScale(4, ROUNDING),
            MILESTONE_MIN_PERCENT,
            MILESTONE_MAX_PERCENT
        );
        PriceTransition transition = applyPercent(normalizedOldPrice, clampedMilestone);

        return new ScoringBreakdown(
            VERSION_V1,
            null,
            null,
            null,
            null,
            clampedMilestone,
            clampedMilestone,
            normalizedOldPrice,
            transition.delta(),
            transition.newPrice()
        );
    }

    static BigDecimal computeBaseline(List<Integer> priorDailyProgress) {
        if (priorDailyProgress.size() < BASELINE_MIN_HISTORY) {
            return ZERO_PCT;
        }
        int startIndex = Math.max(0, priorDailyProgress.size() - BASELINE_MAX_WINDOW);
        List<Integer> window = priorDailyProgress.subList(startIndex, priorDailyProgress.size());
        BigDecimal sum = BigDecimal.ZERO;
        for (Integer value : window) {
            if (value == null || value < ValidatedJournalExtraction.MIN_PROGRESS
                || value > ValidatedJournalExtraction.MAX_PROGRESS) {
                throw new IllegalArgumentException("Prior progress out of bounds: " + value);
            }
            sum = sum.add(BigDecimal.valueOf(value));
        }
        BigDecimal mean = sum.divide(BigDecimal.valueOf(window.size()), 4, ROUNDING);
        return clamp(mean, BASELINE_CAP.negate(), BASELINE_CAP);
    }

    private static PriceTransition applyPercent(BigDecimal oldPrice, BigDecimal appliedPercent) {
        BigDecimal factor = BigDecimal.ONE.add(appliedPercent.divide(HUNDRED, 10, ROUNDING));
        BigDecimal rawNew = oldPrice.multiply(factor).setScale(2, ROUNDING);
        BigDecimal boundedNew = clamp(rawNew, PRICE_FLOOR, PRICE_CEILING).setScale(2, ROUNDING);
        BigDecimal delta = boundedNew.subtract(oldPrice).setScale(2, ROUNDING);
        return new PriceTransition(boundedNew, delta);
    }

    private static BigDecimal clamp(BigDecimal value, BigDecimal min, BigDecimal max) {
        if (value.compareTo(min) < 0) return min;
        if (value.compareTo(max) > 0) return max;
        return value;
    }

    private record PriceTransition(BigDecimal newPrice, BigDecimal delta) {
    }
}
