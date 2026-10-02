package com.mub.myunfinishedbusiness.repository;

import com.mub.myunfinishedbusiness.entity.PasswordResetToken;
import com.mub.myunfinishedbusiness.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {
    Optional<PasswordResetToken> findByTokenHash(String tokenHash);
    Optional<PasswordResetToken> findByUser(User user);
    void deleteByUser(User user);
}
