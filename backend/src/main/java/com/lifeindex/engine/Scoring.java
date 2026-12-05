package com.lifeindex.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Pure Java: an illustrative personal-progress index, not a measure of human worth. */
public final class Scoring {
    public static final String VERSION = "simple-v4";
    public record Result(double baseline, double progress, double adjustment, double goals, double percent, BigDecimal next) {}
    public static Result calculate(BigDecimal price, int assessment, boolean rest, boolean ambiguous,
                            List<Integer> goalProgress, List<Integer> recent) {
        if (assessment < -2 || assessment > 2 || goalProgress.stream().anyMatch(p -> p == null || p < 0 || p > 100) || (ambiguous && assessment != 0)) throw new IllegalArgumentException("Invalid scoring input");
        double baseline = recent.stream().mapToInt(Integer::intValue).average().orElse(0);
        double progress = ambiguous ? 0 : 0.5 * assessment;
        // Recovery/context days are excluded from adaptation, but not from explicit progress or goals.
        double adjustment = rest || ambiguous || recent.isEmpty() ? 0 : 0.25 * (assessment - baseline);
        double goals = goalProgress.isEmpty() ? 0 : 2 * goalProgress.stream().mapToInt(Integer::intValue).average().orElseThrow() / 100 - 1;
        double percent = Math.max(-3, Math.min(3, progress + adjustment + goals));
        BigDecimal next = price.multiply(BigDecimal.ONE.add(BigDecimal.valueOf(percent).movePointLeft(2)))
            .setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("1.00")).min(new BigDecimal("1000000000.00"));
        return new Result(baseline, progress, adjustment, goals, percent, next);
    }
}
