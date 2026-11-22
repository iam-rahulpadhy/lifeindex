package com.mub.myunfinishedbusiness.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "milestones")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Milestone {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(updatable = false, nullable = false)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "user_id", nullable = false)
  private User user;

  @Column(nullable = false, length = 100)
  private String title;

  @Column(name = "target_date", nullable = false)
  private LocalDate targetDate;

  @Column(name = "is_completed", nullable = false)
  @Builder.Default
  private boolean isCompleted = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private MilestoneStatus status = MilestoneStatus.ACTIVE;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "excuse_note", length = 300)
    private String excuseNote;

    @Column(name = "excused_at")
    private LocalDateTime excusedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "due_at_utc")
    private LocalDateTime dueAtUtc;

    @Column(name = "settled_at")
    private LocalDateTime settledAt;

    @Column(name = "applied_event_id")
    private UUID appliedEventId;

    @Column(name = "applied_percent", precision = 8, scale = 4)
    private BigDecimal appliedPercent;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

    public boolean isLocked() {
        return settledAt != null
            || appliedEventId != null
            || status == MilestoneStatus.MISSED
            || status == MilestoneStatus.EXCUSED
            || status == MilestoneStatus.CANCELLED;
    }
}
