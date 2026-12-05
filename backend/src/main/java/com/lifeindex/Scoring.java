package com.lifeindex;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Pure Java: an illustrative personal-progress index, not a measure of human worth. */
final class Scoring {
    record Result(double baseline, double progress, double adjustment, double goals, double percent, BigDecimal next) {}
    static Result calculate(BigDecimal price, int assessment, boolean rest, boolean ambiguous,
                            int completed, int total, List<Integer> recent) {
        if (assessment < -2 || assessment > 2 || completed < 0 || total < completed) throw new IllegalArgumentException("Invalid scoring input");
        double baseline = recent.stream().mapToInt(Integer::intValue).average().orElse(0);
        double progress = rest || ambiguous ? 0 : 0.5 * assessment;
        double adjustment = rest || ambiguous || recent.isEmpty() ? 0 : 0.25 * (assessment - baseline);
        double goals = rest || total == 0 ? 0 : 2.0 * completed / total - 1;
        double percent = Math.max(-3, Math.min(3, progress + adjustment + goals));
        BigDecimal next = price.multiply(BigDecimal.ONE.add(BigDecimal.valueOf(percent).movePointLeft(2)))
            .setScale(2, RoundingMode.HALF_UP).max(new BigDecimal("1.00")).min(new BigDecimal("1000000000.00"));
        return new Result(baseline, progress, adjustment, goals, percent, next);
    }
}
