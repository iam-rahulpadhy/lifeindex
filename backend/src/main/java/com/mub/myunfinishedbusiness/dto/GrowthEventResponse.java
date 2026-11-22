package com.mub.myunfinishedbusiness.dto;

import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record GrowthEventResponse(
    UUID id,
    long sequenceNumber,
    GrowthEventType eventType,
    UUID sourceId,
    LocalDate effectiveDate,
    LocalDateTime appliedAt,
    String scoringVersion,
    Integer progressAssessment,
    boolean restOrContext,
    boolean ambiguousOrInsufficient,
    Integer goalsTotal,
    Integer goalsCompleted,
    BigDecimal baseline,
    BigDecimal progressComponent,
    BigDecimal baselineComponent,
    BigDecimal goalComponent,
    BigDecimal milestoneComponent,
    BigDecimal appliedPercent,
    BigDecimal oldPrice,
    BigDecimal priceDelta,
    BigDecimal newPrice,
    List<String> summaryPoints,
    String evidenceExplanation,
    String sourceTitle) {
  public static GrowthEventResponse from(GrowthEvent event, ValidatedJournalExtraction extraction) {
    return from(event, extraction, null);
  }

  public static GrowthEventResponse from(
      GrowthEvent event,
      ValidatedJournalExtraction extraction,
      String sourceTitle) {
    return new GrowthEventResponse(
        event.getId(),
        event.getSequenceNumber(),
        event.getEventType(),
        event.getSourceId(),
        event.getEffectiveDate(),
        event.getAppliedAt(),
        event.getScoringVersion(),
        event.getProgressAssessment(),
        event.isRestOrContext(),
        event.isAmbiguousOrInsufficient(),
        event.getGoalsTotal(),
        event.getGoalsCompleted(),
        event.getBaseline(),
        event.getProgressComponent(),
        event.getBaselineComponent(),
        event.getGoalComponent(),
        event.getMilestoneComponent(),
        event.getAppliedPercent(),
        event.getOldPrice(),
        event.getPriceDelta(),
        event.getNewPrice(),
        extraction != null ? extraction.summaryPoints() : List.of(),
        extraction != null ? extraction.evidenceExplanation() : null,
        sourceTitle);
  }
}
