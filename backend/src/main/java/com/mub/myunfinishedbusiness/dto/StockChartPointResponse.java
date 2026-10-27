package com.mub.myunfinishedbusiness.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Authoritative grouped daily chart point built from finalized growth_event rows.
 * Multiple events sharing an effectiveDate collapse to the highest-sequence closing price
 * while preserving true applied sequence and timestamp metadata.
 */
public record StockChartPointResponse(
    LocalDate entryDate,
    BigDecimal closingPrice,
    BigDecimal percentageChange,
    int eventCount,
    long latestSequence,
    LocalDateTime latestAppliedAt
) {
}
