package com.mub.myunfinishedbusiness.service;

import com.mub.myunfinishedbusiness.ai.AiProperties;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisService;
import com.mub.myunfinishedbusiness.dto.AuthFeaturesResponse;
import com.mub.myunfinishedbusiness.dto.AuthRequest;
import com.mub.myunfinishedbusiness.dto.AuthResponse;
import com.mub.myunfinishedbusiness.dto.ForgotPasswordRequest;
import com.mub.myunfinishedbusiness.dto.ResetPasswordRequest;
import com.mub.myunfinishedbusiness.dto.UpdateProfileRequest;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.Milestone;
import com.mub.myunfinishedbusiness.entity.PasswordResetToken;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.entity.UserIndexState;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.PasswordResetTokenRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.zone.ZoneRulesException;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class AuthService {

  private static final int RESET_TOKEN_BYTES = 32;
  private static final int MAX_RATE_LIMIT_BUCKETS = 10_000;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final UserIndexStateRepository userIndexStateRepository;
    private final DailyCheckInRepository dailyCheckInRepository;
    private final MilestoneRepository milestoneRepository;
    private final DemoSandboxService demoSandboxService;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final AuthenticationManager authenticationManager;
    private final PasswordResetTokenRepository tokenRepository;
    private final EmailService emailService;
    private final AiProperties aiProperties;
    private final Clock clock;

  @Value("${app.default-timezone:UTC}")
  private String defaultTimezone = "UTC";

    @Value("${app.demo.enabled:true}")
    private boolean demoEnabled = true;

    @Value("${app.demo.max-sessions-per-ip:10}")
    private int demoMaxSessionsPerIp = 10;

    @Value("${app.demo.retention-hours:24}")
    private long demoRetentionHours = 24;

  @Value("${app.password-reset.token-ttl-minutes:15}")
  private long tokenTtlMinutes = 15;

  @Value("${app.password-reset.cooldown-seconds:60}")
  private long cooldownSeconds = 60;

  @Value("${app.password-reset.max-requests-per-window:5}")
  private int maxRequestsPerWindow = 5;

  @Value("${app.password-reset.rate-limit-window-minutes:15}")
  private long rateLimitWindowMinutes = 15;

  private final Map<String, Deque<Instant>> rateLimitWindows = new ConcurrentHashMap<>();

    public AuthFeaturesResponse getAuthFeatures() {
        return new AuthFeaturesResponse(
            emailService.isPasswordResetConfigured(),
            demoEnabled,
            aiProperties.getMode(),
            aiProperties.isExternalModeConfigured(),
            aiProperties.activeProviderLabel(),
            JournalAnalysisService.PRIVACY_NOTICE
        );
    }

    /**
     * Provisions an isolated per-session synthetic demo user with deterministic offline data.
     * Never exposes shared demo accounts or triggers external AI calls.
     */
    @Transactional
    public AuthResponse createDemoSandbox(String rawTimezone, String clientIp) {
        if (!demoEnabled) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Public synthetic demo sandbox is disabled."
            );
        }

        String ipKey = "demo-ip:" + (StringUtils.hasText(clientIp) ? clientIp : "unknown");
        enforceRateLimit(ipKey, demoMaxSessionsPerIp, Duration.ofMinutes(rateLimitWindowMinutes));

        cleanupExpiredDemoAccounts(LocalDateTime.now(clock).minusHours(Math.max(1L, demoRetentionHours)));

        String validatedTimezone = validateAndNormalizeTimezone(
            StringUtils.hasText(rawTimezone) ? rawTimezone : defaultTimezone
        );

        String suffix = generateSecureHex(5);
        String username = "demo_" + suffix;
        User demoUser = User.builder()
            .username(username)
            .displayName("Demo Explorer")
            .bio("Synthetic Growth Sandbox")
            .quotation("Steady effort compounds safely.")
            .customDisciplines("Deep Work,System Design,Movement")
            .passwordHash(passwordEncoder.encode(generateSecureToken()))
            .role(User.Role.USER)
            .initialIndex(User.DEFAULT_INITIAL_INDEX)
            .timezone(validatedTimezone)
            .aiAnalysisOptIn(false)
            .milestonePenaltyOptIn(false)
            .demoAccount(true)
            .build();

        userRepository.saveAndFlush(demoUser);
        userIndexStateRepository.saveAndFlush(UserIndexState.builder()
            .userId(demoUser.getId())
            .currentPrice(demoUser.getInitialIndex())
            .lastSequence(0L)
            .updatedAt(LocalDateTime.now(clock))
            .build());

        demoSandboxService.seedSyntheticWorkspace(demoUser);

        String token = tokenProvider.generateToken(demoUser.getUsername());
        return buildAuthResponse(token, demoUser);
    }

    @Transactional
    public AuthResponse resetDemoSandbox(String username) {
        User user = userRepository.findByUsername(username)
            .orElseThrow(() -> new IllegalArgumentException("User not found."));
        demoSandboxService.resetDemoWorkspace(user);
        return buildAuthResponse(tokenProvider.generateToken(user.getUsername()), user);
    }

    @Transactional
    public AuthResponse register(AuthRequest request) {
        String username = request.getUsername().trim();
        if (userRepository.existsByUsername(username)) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Username '" + username + "' is already taken."
            );
        }

    String displayName = StringUtils.hasText(request.getDisplayName())
        ? request.getDisplayName().trim()
        : username;

    String validatedTimezone = validateAndNormalizeTimezone(
        StringUtils.hasText(request.getTimezone()) ? request.getTimezone() : defaultTimezone);

    User user = User.builder()
        .username(username)
        .email(normalizedEmail)
        .displayName(displayName)
        .passwordHash(passwordEncoder.encode(request.getPassword()))
        .role(User.Role.USER)
        .initialIndex(User.DEFAULT_INITIAL_INDEX)
        .timezone(validatedTimezone)
        .build();

    userRepository.save(user);
    userIndexStateRepository.save(UserIndexState.builder()
        .userId(user.getId())
        .currentPrice(user.getInitialIndex())
        .lastSequence(0L)
        .updatedAt(LocalDateTime.now(clock))
        .build());

    String token = tokenProvider.generateToken(user.getUsername());
    return buildAuthResponse(token, user);
  }

  public AuthResponse login(AuthRequest request) {
    String username = request.getUsername().trim();
    Authentication auth = authenticationManager.authenticate(
        new UsernamePasswordAuthenticationToken(username, request.getPassword()));

    String token = tokenProvider.generateToken(auth);
    User user = userRepository.findByUsername(username).orElseThrow();
    return buildAuthResponse(token, user);
  }

  @Transactional(readOnly = true)
  public AuthResponse getCurrentProfile(String username) {
    User user = userRepository.findByUsername(username)
        .orElseThrow(() -> new IllegalArgumentException("User not found."));
    return buildAuthResponse(null, user);
  }

  @Transactional
  public void requestPasswordReset(ForgotPasswordRequest request, String clientIp) {
    ensurePasswordResetEnabled();

    String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);
    String ipKey = "forgot-ip:" + (StringUtils.hasText(clientIp) ? clientIp : "unknown");
    String emailKey = "forgot-email:" + normalizedEmail;

    enforceRateLimit(ipKey, maxRequestsPerWindow, Duration.ofMinutes(rateLimitWindowMinutes));
    enforceRateLimit(emailKey, maxRequestsPerWindow, Duration.ofMinutes(rateLimitWindowMinutes));

    User user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
    if (user == null) {
      return;
    }

    LocalDateTime now = LocalDateTime.now(clock);
    var existing = tokenRepository.findByUser(user);
    if (existing.isPresent()) {
      PasswordResetToken current = existing.get();
      if (!current.isUsed()
          && current.getCreatedAt() != null
          && current.getCreatedAt().plusSeconds(cooldownSeconds).isAfter(now)) {
        return;
      }
      tokenRepository.delete(current);
      tokenRepository.flush();
    }

    String rawToken = generateSecureToken();
    PasswordResetToken resetToken = PasswordResetToken.builder()
        .tokenHash(sha256Hex(rawToken))
        .user(user)
        .createdAt(now)
        .expiresAt(now.plusMinutes(tokenTtlMinutes))
        .build();

    tokenRepository.save(resetToken);
    emailService.sendPasswordResetToken(user.getEmail(), rawToken);
  }

  @Transactional
  public void resetPassword(ResetPasswordRequest request, String clientIp) {
    ensurePasswordResetEnabled();

    String ipKey = "reset-ip:" + (StringUtils.hasText(clientIp) ? clientIp : "unknown");
    enforceRateLimit(ipKey, maxRequestsPerWindow, Duration.ofMinutes(rateLimitWindowMinutes));

    String tokenHash = sha256Hex(request.getToken().trim());
    PasswordResetToken resetToken = tokenRepository.findByTokenHash(tokenHash)
        .orElseThrow(() -> new IllegalArgumentException("Invalid or expired reset token."));

    LocalDateTime now = LocalDateTime.now(clock);
    if (resetToken.isUsed() || resetToken.isExpired(now)) {
      tokenRepository.delete(resetToken);
      throw new IllegalArgumentException("Invalid or expired reset token.");
    }

    User user = resetToken.getUser();
    user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
    userRepository.save(user);

        if (request.getDisplayName() != null) {
            user.setDisplayName(request.getDisplayName().trim().isEmpty() ? null : request.getDisplayName().trim());
        }
        if (request.getBio() != null) {
            user.setBio(request.getBio().trim().isEmpty() ? null : request.getBio().trim());
        }
        if (request.getQuotation() != null) {
            user.setQuotation(request.getQuotation().trim().isEmpty() ? null : request.getQuotation().trim());
        }
        if (request.getCaptureButtonName() != null) {
            user.setCaptureButtonName(request.getCaptureButtonName().trim().isEmpty() ? null : request.getCaptureButtonName().trim());
        }
        if (request.getCustomDisciplines() != null) {
            user.setCustomDisciplines(request.getCustomDisciplines().trim().isEmpty() ? null : request.getCustomDisciplines().trim());
        }
        if (request.getTimezone() != null) {
            String validatedTz = validateAndNormalizeTimezone(request.getTimezone());
            if (!validatedTz.equals(user.getTimezone())) {
                LocalDate newLocalDate = clock.instant().atZone(ZoneId.of(validatedTz)).toLocalDate();
                if (dailyCheckInRepository.existsByUserAndStatusNotAndLocalDateAfter(
                        user, DailyCheckInStatus.PLAN_DRAFT, newLocalDate)) {
                    throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Cannot change to a timezone whose local date precedes an already committed check-in."
                    );
                }
                userIndexStateRepository.findByUserIdForUpdate(user.getId());
                user.setTimezone(validatedTz);
                for (Milestone unsettled : milestoneRepository.findByUserAndSettledAtIsNull(user)) {
                    unsettled.setDueAtUtc(MilestoneService.computeDueAtUtc(unsettled.getTargetDate(), validatedTz));
                    milestoneRepository.save(unsettled);
                }
            }
        }

        if (request.getAiAnalysisOptIn() != null) {
            boolean optedIn = request.getAiAnalysisOptIn();
            if (user.isDemoAccount() && optedIn) {
                throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "External AI opt-in is disabled for synthetic demo sandbox accounts."
                );
            }
            if (optedIn && !user.isAiAnalysisOptIn()) {
                user.setAiOptInAt(LocalDateTime.now(clock));
            } else if (!optedIn) {
                user.setAiOptInAt(null);
            }
            user.setAiAnalysisOptIn(optedIn);
        }

        if (request.getMilestonePenaltyOptIn() != null) {
            user.setMilestonePenaltyOptIn(request.getMilestonePenaltyOptIn());
        }

    if (request.getDisplayName() != null) {
      user.setDisplayName(request.getDisplayName().trim().isEmpty() ? null : request.getDisplayName().trim());
    }
    if (request.getBio() != null) {
      user.setBio(request.getBio().trim().isEmpty() ? null : request.getBio().trim());
    }
    if (request.getQuotation() != null) {
      user.setQuotation(request.getQuotation().trim().isEmpty() ? null : request.getQuotation().trim());
    }
    if (request.getCaptureButtonName() != null) {
      user.setCaptureButtonName(
          request.getCaptureButtonName().trim().isEmpty() ? null : request.getCaptureButtonName().trim());
    }
    if (request.getCustomDisciplines() != null) {
      user.setCustomDisciplines(
          request.getCustomDisciplines().trim().isEmpty() ? null : request.getCustomDisciplines().trim());
    }
    if (request.getTimezone() != null) {
      String validatedTz = validateAndNormalizeTimezone(request.getTimezone());
      if (!validatedTz.equals(user.getTimezone())) {
        LocalDate newLocalDate = clock.instant().atZone(ZoneId.of(validatedTz)).toLocalDate();
        if (dailyCheckInRepository.existsByUserAndStatusNotAndLocalDateAfter(
            user, DailyCheckInStatus.PLAN_DRAFT, newLocalDate)) {
          throw new ResponseStatusException(
              HttpStatus.CONFLICT,
              "Cannot change to a timezone whose local date precedes an already committed check-in.");
        }
        user.setTimezone(validatedTz);
      }
    }

    if (request.getAiAnalysisOptIn() != null) {
      boolean optedIn = request.getAiAnalysisOptIn();
      if (optedIn && !user.isAiAnalysisOptIn()) {
        user.setAiOptInAt(LocalDateTime.now(clock));
      } else if (!optedIn) {
        user.setAiOptInAt(null);
      }
      user.setAiAnalysisOptIn(optedIn);
    }

    userRepository.save(user);
    return buildAuthResponse(tokenProvider.generateToken(user.getUsername()), user);
  }

  static String validateAndNormalizeTimezone(String rawTimezone) {
    if (!StringUtils.hasText(rawTimezone)) {
      throw new IllegalArgumentException("Timezone is required.");
    }
    String trimmed = rawTimezone.trim();
    try {
      return ZoneId.of(trimmed).getId();
    } catch (ZoneRulesException ex) {
      throw new IllegalArgumentException("Invalid IANA timezone identifier: " + trimmed);
    }
  }

  private void ensurePasswordResetEnabled() {
    if (!emailService.isPasswordResetConfigured()) {
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "Password reset is disabled because email delivery is not configured.");
    }
  }

  private void enforceRateLimit(String bucketKey, int limit, Duration window) {
    if (rateLimitWindows.size() > MAX_RATE_LIMIT_BUCKETS) {
      rateLimitWindows.clear();
    }
    Instant now = clock.instant();
    Instant cutoff = now.minus(window);
    Deque<Instant> timestamps = rateLimitWindows.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
    synchronized (timestamps) {
      while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
        timestamps.removeFirst();
      }
      if (timestamps.size() >= limit) {
        throw new ResponseStatusException(
            HttpStatus.TOO_MANY_REQUESTS,
            "Too many requests. Please wait before trying again.");
      }
      timestamps.addLast(now);
    }
  }

    private static String generateSecureHex(int bytesLen) {
        byte[] bytes = new byte[bytesLen];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private void cleanupExpiredDemoAccounts(LocalDateTime cutoff) {
        var expired = userRepository.findByDemoAccountTrueAndCreatedAtBefore(cutoff);
        int limit = Math.min(expired.size(), 10);
        for (int i = 0; i < limit; i++) {
            userService.deleteUserCascade(expired.get(i));
        }
    }

    private static AuthResponse buildAuthResponse(String token, User user) {
        return AuthResponse.builder()
            .token(token)
            .username(user.getUsername())
            .displayName(user.getDisplayName())
            .bio(user.getBio())
            .quotation(user.getQuotation())
            .captureButtonName(user.getCaptureButtonName())
            .customDisciplines(user.getCustomDisciplines())
            .timezone(user.getTimezone())
            .aiAnalysisOptIn(user.isAiAnalysisOptIn())
            .aiOptInAt(user.getAiOptInAt() != null ? user.getAiOptInAt().toString() : null)
            .milestonePenaltyOptIn(user.isMilestonePenaltyOptIn())
            .demoAccount(user.isDemoAccount())
            .role(user.getRole().name())
            .build();
    }
  }

  private static AuthResponse buildAuthResponse(String token, User user) {
    return AuthResponse.builder()
        .token(token)
        .username(user.getUsername())
        .displayName(user.getDisplayName())
        .bio(user.getBio())
        .quotation(user.getQuotation())
        .captureButtonName(user.getCaptureButtonName())
        .customDisciplines(user.getCustomDisciplines())
        .timezone(user.getTimezone())
        .aiAnalysisOptIn(user.isAiAnalysisOptIn())
        .aiOptInAt(user.getAiOptInAt() != null ? user.getAiOptInAt().toString() : null)
        .role(user.getRole().name())
        .build();
  }
}
