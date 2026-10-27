package com.mub.myunfinishedbusiness.scoring;

import java.math.BigDecimal;

/**
 * Deterministic component breakdown and price transition produced by {@link ScoringEngine}.
 */
public record ScoringBreakdown(
    String scoringVersion,
    BigDecimal baseline,
    BigDecimal progressComponent,
    BigDecimal baselineComponent,
    BigDecimal goalComponent,
    BigDecimal milestoneComponent,
    BigDecimal appliedPercent,
    BigDecimal oldPrice,
    BigDecimal priceDelta,
    BigDecimal newPrice
) {
}
