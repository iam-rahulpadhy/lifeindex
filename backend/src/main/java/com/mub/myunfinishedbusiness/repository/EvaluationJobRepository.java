package com.mub.myunfinishedbusiness.repository;

import com.mub.myunfinishedbusiness.entity.EvaluationJob;
import jakarta.persistence.LockModeType;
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
public interface EvaluationJobRepository extends JpaRepository<EvaluationJob, UUID> {

    Optional<EvaluationJob> findByIdAndUserId(UUID id, UUID userId);

    void deleteByUserId(UUID userId);

    Optional<EvaluationJob> findByCheckInId(UUID checkInId);

    List<EvaluationJob> findByCheckInIdIn(Collection<UUID> checkInIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM EvaluationJob j WHERE j.id = :id")
    Optional<EvaluationJob> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM EvaluationJob j WHERE j.checkInId = :checkInId")
    Optional<EvaluationJob> findByCheckInIdForUpdate(@Param("checkInId") UUID checkInId);

    /**
     * Claims due PENDING jobs and expired leased PROCESSING jobs via SKIP LOCKED
     * so concurrent workers never block or claim the same row.
     */
    @Query(value = """
        SELECT *
        FROM evaluation_job
        WHERE (status = 'PENDING' AND available_at <= :now)
           OR (status = 'PROCESSING' AND lease_until IS NOT NULL AND lease_until <= :now)
        ORDER BY available_at ASC, created_at ASC
        LIMIT :limit
        FOR UPDATE SKIP LOCKED
        """, nativeQuery = true)
    List<EvaluationJob> findDueOrExpiredForClaim(
        @Param("now") LocalDateTime now,
        @Param("limit") int limit
    );
}
