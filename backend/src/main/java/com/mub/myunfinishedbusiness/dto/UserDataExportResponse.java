package com.mub.myunfinishedbusiness.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record UserDataExportResponse(
    LocalDateTime exportedAt,
    ProfileExport profile,
    StockSummaryResponse indexSummary,
    List<DailyCheckInResponse> checkIns,
    List<MilestoneDto> milestones,
    List<GrowthEventResponse> growthEvents,
    List<DailyLedgerResponse> legacyLedger,
    String privacyAndRetentionNotice
) {
    public record ProfileExport(
        UUID id,
        String username,
        String email,
        String displayName,
        String bio,
        String quotation,
        String timezone,
        BigDecimal initialIndex,
        boolean aiAnalysisOptIn,
        LocalDateTime aiOptInAt,
        boolean milestonePenaltyOptIn,
        boolean demoAccount,
        LocalDateTime createdAt
    ) {}
}
