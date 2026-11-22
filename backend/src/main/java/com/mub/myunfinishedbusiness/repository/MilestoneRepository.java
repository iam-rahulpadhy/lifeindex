package com.mub.myunfinishedbusiness.repository;

import com.mub.myunfinishedbusiness.entity.Milestone;
import com.mub.myunfinishedbusiness.entity.MilestoneStatus;
import com.mub.myunfinishedbusiness.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MilestoneRepository extends JpaRepository<Milestone, UUID> {

    interface DueMilestoneCandidate {
        UUID getId();
        UUID getUserId();
    }

  List<Milestone> findByUserOrderByTargetDateAsc(User user);

    List<Milestone> findByUserAndSettledAtIsNull(User user);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Milestone m WHERE m.id = :id AND m.user = :user")
    Optional<Milestone> findByIdAndUserForUpdate(@Param("id") UUID id, @Param("user") User user);

    /**
     * Queries unsettled milestones whose deadline (end of target_date in user's timezone)
     * has elapsed, ordered oldest-due first so downtime recovery replays chronologically.
     */
    @Query("""
        SELECT m.id AS id, m.user.id AS userId
        FROM Milestone m
        WHERE m.settledAt IS NULL
          AND m.appliedEventId IS NULL
          AND m.dueAtUtc IS NOT NULL
          AND m.dueAtUtc <= :nowUtc
          AND m.status IN :statuses
        ORDER BY m.dueAtUtc ASC, m.createdAt ASC
        """)
    List<DueMilestoneCandidate> findDueUnsettledCandidates(
        @Param("nowUtc") LocalDateTime nowUtc,
        @Param("statuses") Collection<MilestoneStatus> statuses,
        Pageable pageable
    );
}
