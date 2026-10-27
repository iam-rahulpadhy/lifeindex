package com.mub.myunfinishedbusiness.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Append-only immutable growth event record.
 * Never updated or deleted during normal operation; used for deterministic
 * replay.
 */
@Entity
@Immutable
@Table(name = "growth_event", uniqueConstraints = {
    @UniqueConstraint(name = "uk_growth_event_user_seq", columnNames = { "user_id", "sequence_number" }),
    @UniqueConstraint(name = "uk_growth_event_user_idempotency", columnNames = { "user_id", "idempotency_key" })
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class GrowthEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(updatable = false, nullable = false)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", nullable = false, updatable = false)
  private User user;

  @Column(name = "sequence_number", nullable = false, updatable = false)
  private long sequenceNumber;

  @Enumerated(EnumType.STRING)
  @Column(name = "event_type", nullable = false, length = 30, updatable = false)
  private GrowthEventType eventType;

  @Column(name = "source_id", nullable = false, updatable = false)
  private UUID sourceId;

  @Column(name = "idempotency_key", nullable = false, length = 120, updatable = false)
  private String idempotencyKey;

  @Column(name = "effective_date", nullable = false, updatable = false)
  private LocalDate effectiveDate;

  @Column(name = "applied_at", nullable = false, updatable = false)
  private LocalDateTime appliedAt;

  @Column(name = "scoring_version", nullable = false, length = 20, updatable = false)
  private String scoringVersion;

  @Column(name = "progress_assessment", updatable = false)
  private Integer progressAssessment;

  @Column(name = "rest_or_context", nullable = false, updatable = false)
  private boolean restOrContext;

  @Column(name = "ambiguous_or_insufficient", nullable = false, updatable = false)
  private boolean ambiguousOrInsufficient;

  @Column(name = "goals_total", updatable = false)
  private Integer goalsTotal;

  @Column(name = "goals_completed", updatable = false)
  private Integer goalsCompleted;

  @Column(name = "baseline", precision = 8, scale = 4, updatable = false)
  private BigDecimal baseline;

  @Column(name = "progress_component", precision = 8, scale = 4, updatable = false)
  private BigDecimal progressComponent;

  @Column(name = "baseline_component", precision = 8, scale = 4, updatable = false)
  private BigDecimal baselineComponent;

  @Column(name = "goal_component", precision = 8, scale = 4, updatable = false)
  private BigDecimal goalComponent;

  @Column(name = "milestone_component", precision = 8, scale = 4, updatable = false)
  private BigDecimal milestoneComponent;

  @Column(name = "applied_percent", nullable = false, precision = 8, scale = 4, updatable = false)
  private BigDecimal appliedPercent;

  @Column(name = "old_price", nullable = false, precision = 12, scale = 2, updatable = false)
  private BigDecimal oldPrice;

  @Column(name = "price_delta", nullable = false, precision = 12, scale = 2, updatable = false)
  private BigDecimal priceDelta;

  @Column(name = "new_price", nullable = false, precision = 12, scale = 2, updatable = false)
  private BigDecimal newPrice;

  @Column(name = "extraction_json", columnDefinition = "TEXT", updatable = false)
  private String extractionJson;

  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;
}
