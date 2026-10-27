package com.mub.myunfinishedbusiness.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Per-user authoritative index state row, locked with PESSIMISTIC_WRITE during
 * ledger transactions to serialize sequence assignment and price derivation.
 */
@Entity
@Table(name = "user_index_state")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserIndexState {

    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "current_price", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal currentPrice = User.DEFAULT_INITIAL_INDEX;

    @Column(name = "last_sequence", nullable = false)
    @Builder.Default
    private long lastSequence = 0L;

    @Column(name = "all_time_high", precision = 12, scale = 2)
    private BigDecimal allTimeHigh;

    @Column(name = "all_time_low", precision = 12, scale = 2)
    private BigDecimal allTimeLow;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
