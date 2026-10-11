package com.mub.myunfinishedbusiness.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(
    name = "daily_checkins",
    uniqueConstraints = @UniqueConstraint(name = "uk_daily_checkins_user_date", columnNames = {"user_id", "local_date"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DailyCheckIn {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "local_date", nullable = false)
    private LocalDate localDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private DailyCheckInStatus status = DailyCheckInStatus.PLAN_DRAFT;

    @Column(name = "plan_committed_at")
    private LocalDateTime planCommittedAt;

    @Column(name = "journal_text", columnDefinition = "TEXT")
    private String journalText;

    @Column(name = "rest_or_context", nullable = false)
    @Builder.Default
    private boolean restOrContext = false;

    @Column(name = "context_note", length = 500)
    private String contextNote;

    @Column(name = "tags", length = 500)
    private String tags;

    @Column(name = "journal_updated_at")
    private LocalDateTime journalUpdatedAt;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "checkIn", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC")
    @Builder.Default
    private List<DailyGoal> goals = new ArrayList<>();
}
