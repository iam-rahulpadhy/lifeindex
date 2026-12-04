package com.mub.myunfinishedbusiness.repository;

import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface GrowthEventRepository extends JpaRepository<GrowthEvent, UUID> {

    Optional<GrowthEvent> findByUserAndIdempotencyKey(User user, String idempotencyKey);

    List<GrowthEvent> findByUserOrderBySequenceNumberAsc(User user);

    List<GrowthEvent> findByUserAndEffectiveDateBetweenOrderBySequenceNumberAsc(
        User user, LocalDate start, LocalDate end
    );

    List<GrowthEvent> findByUserAndEventTypeOrderBySequenceNumberDesc(
        User user, GrowthEventType eventType, Pageable pageable
    );

    void deleteByUser(User user);
}
