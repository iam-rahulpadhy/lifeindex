package com.mub.myunfinishedbusiness.repository;

import com.mub.myunfinishedbusiness.entity.UserIndexState;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserIndexStateRepository extends JpaRepository<UserIndexState, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM UserIndexState s WHERE s.userId = :userId")
    Optional<UserIndexState> findByUserIdForUpdate(@Param("userId") UUID userId);

    void deleteByUserId(UUID userId);
}
