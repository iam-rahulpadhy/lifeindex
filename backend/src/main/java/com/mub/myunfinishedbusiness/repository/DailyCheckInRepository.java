package com.mub.myunfinishedbusiness.repository;

import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DailyCheckInRepository extends JpaRepository<DailyCheckIn, UUID> {

    @EntityGraph(attributePaths = "goals")
    Optional<DailyCheckIn> findByUserAndLocalDate(User user, LocalDate localDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT dc FROM DailyCheckIn dc WHERE dc.user = :user AND dc.localDate = :localDate")
    Optional<DailyCheckIn> findByUserAndLocalDateForUpdate(
        @Param("user") User user,
        @Param("localDate") LocalDate localDate
    );

    @EntityGraph(attributePaths = "goals")
    List<DailyCheckIn> findByUserOrderByLocalDateDesc(User user);

    @EntityGraph(attributePaths = "goals")
    Optional<DailyCheckIn> findWithGoalsByIdAndUser(UUID id, User user);

    boolean existsByUserAndLocalDateAfter(User user, LocalDate localDate);

    boolean existsByUserAndStatusNotAndLocalDateAfter(
        User user,
        DailyCheckInStatus status,
        LocalDate localDate
    );
}
