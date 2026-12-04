package com.mub.myunfinishedbusiness.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "users", uniqueConstraints = @UniqueConstraint(columnNames = "username"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

  public static final BigDecimal DEFAULT_INITIAL_INDEX = new BigDecimal("100.00");
  public static final String DEFAULT_TIMEZONE = "UTC";

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(updatable = false, nullable = false)
  private UUID id;

  @Column(nullable = false, unique = true, length = 50)
  private String username;

  @Column(unique = true)
  private String email;

  @Column(name = "display_name", nullable = true, length = 100)
  private String displayName;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Column(name = "bio", length = 255)
  private String bio;

  @Column(name = "quotation", length = 255)
  private String quotation;

  @Column(name = "capture_button_name", length = 50)
  private String captureButtonName;

  @Column(name = "custom_disciplines", columnDefinition = "TEXT")
  private String customDisciplines;

  @Column(name = "avatar", columnDefinition = "bytea")
  private byte[] avatar;

  @Column(name = "avatar_content_type", length = 50)
  private String avatarContentType;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private Role role;

  @Column(name = "initial_index", nullable = false, precision = 10, scale = 2)
  @Builder.Default
  private BigDecimal initialIndex = DEFAULT_INITIAL_INDEX;

  @Column(name = "timezone", nullable = false, length = 64)
  @Builder.Default
  private String timezone = DEFAULT_TIMEZONE;

  @Column(name = "ai_analysis_opt_in", nullable = false)
  @Builder.Default
  private boolean aiAnalysisOptIn = false;

  @Column(name = "ai_opt_in_at")
  private LocalDateTime aiOptInAt;

  @Column(name = "milestone_penalty_opt_in", nullable = false)
  @Builder.Default
  private boolean milestonePenaltyOptIn = false;

  @Column(name = "is_demo", nullable = false)
  @Builder.Default
  private boolean demoAccount = false;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  public enum Role {
    USER, ADMIN
  }
}
