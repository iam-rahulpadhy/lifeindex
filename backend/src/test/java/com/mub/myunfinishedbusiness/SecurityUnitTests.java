package com.mub.myunfinishedbusiness;

import com.mub.myunfinishedbusiness.ai.AiProperties;
import com.mub.myunfinishedbusiness.dto.ForgotPasswordRequest;
import com.mub.myunfinishedbusiness.dto.ResetPasswordRequest;
import com.mub.myunfinishedbusiness.entity.PasswordResetToken;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.PasswordResetTokenRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.security.JwtTokenProvider;
import com.mub.myunfinishedbusiness.security.SecurityConfig;
import com.mub.myunfinishedbusiness.service.AuthService;
import com.mub.myunfinishedbusiness.service.DemoSandboxService;
import com.mub.myunfinishedbusiness.service.EmailService;
import com.mub.myunfinishedbusiness.service.UserService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SecurityUnitTests {

    @Test
    void jwtSecretValidationRejectsBlankPlaceholdersAndShortKeys() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-15T06:00:00Z"), ZoneOffset.UTC);

        JwtTokenProvider blank = new JwtTokenProvider(clock);
        ReflectionTestUtils.setField(blank, "jwtSecret", "");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(blank, "validateConfiguration"))
            .isInstanceOf(IllegalStateException.class);

        JwtTokenProvider placeholder = new JwtTokenProvider(clock);
        ReflectionTestUtils.setField(placeholder, "jwtSecret", "CHANGE_THIS_TO_A_STRONG_512BIT_SECRET_BEFORE_PRODUCTION");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(placeholder, "validateConfiguration"))
            .isInstanceOf(IllegalStateException.class);

        JwtTokenProvider shortSecret = new JwtTokenProvider(clock);
        ReflectionTestUtils.setField(shortSecret, "jwtSecret", "short-random-secret");
        ReflectionTestUtils.setField(shortSecret, "requireStrongSecret", true);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(shortSecret, "validateConfiguration"))
            .isInstanceOf(IllegalStateException.class);

        JwtTokenProvider valid = new JwtTokenProvider(clock);
        ReflectionTestUtils.setField(valid, "jwtSecret", "x9K2mP7qR4vW8yZ1aC5dF9hJ3kL6nQ0sT2uV5wX8zB1cE4gH7jK0");
        ReflectionTestUtils.setField(valid, "jwtExpirationMs", 3600_000L);
        ReflectionTestUtils.setField(valid, "requireStrongSecret", true);
        ReflectionTestUtils.invokeMethod(valid, "validateConfiguration");

        String token = valid.generateToken("alice");
        assertThat(valid.validateToken(token)).isTrue();
        assertThat(valid.extractUsername(token)).isEqualTo("alice");
    }

    @Test
    void corsParserRejectsWildcardsAndParsesExplicitOrigins() {
        assertThatThrownBy(() -> SecurityConfig.parseExplicitOrigins("*"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SecurityConfig.parseExplicitOrigins("https://*.example.com"))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SecurityConfig.parseExplicitOrigins("  "))
            .isInstanceOf(IllegalStateException.class);

        assertThat(SecurityConfig.parseExplicitOrigins("http://localhost:5173, https://lifeindex.example"))
            .containsExactly("http://localhost:5173", "https://lifeindex.example");
    }

    @Test
    void passwordResetUsesSecureHashedOneTimeTokensExpiryAndThrottling() {
        UserRepository userRepo = mock(UserRepository.class);
        UserIndexStateRepository stateRepo = mock(UserIndexStateRepository.class);
        DailyCheckInRepository checkInRepo = mock(DailyCheckInRepository.class);
        MilestoneRepository milestoneRepo = mock(MilestoneRepository.class);
        PasswordResetTokenRepository tokenRepo = mock(PasswordResetTokenRepository.class);
        JavaMailSender mailSender = mock(JavaMailSender.class);
        AuthenticationManager authManager = mock(AuthenticationManager.class);

        AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2026-12-15T06:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return currentInstant.get(); }
        };

        EmailService emailService = new EmailService(mailSender);
        ReflectionTestUtils.setField(emailService, "passwordResetEnabled", true);
        ReflectionTestUtils.setField(emailService, "mailHost", "smtp.example.com");
        ReflectionTestUtils.setField(emailService, "fromEmail", "noreply@lifeindex.example");

        JwtTokenProvider jwtProvider = new JwtTokenProvider(mutableClock);
        ReflectionTestUtils.setField(jwtProvider, "jwtSecret", "x9K2mP7qR4vW8yZ1aC5dF9hJ3kL6nQ0sT2uV5wX8zB1cE4gH7jK0");
        ReflectionTestUtils.setField(jwtProvider, "jwtExpirationMs", 3600_000L);

        AuthService authService = new AuthService(
            userRepo,
            stateRepo,
            checkInRepo,
            milestoneRepo,
            mock(DemoSandboxService.class),
            mock(UserService.class),
            new BCryptPasswordEncoder(),
            jwtProvider,
            authManager,
            tokenRepo,
            emailService,
            new AiProperties(),
            mutableClock
        );
        ReflectionTestUtils.setField(authService, "tokenTtlMinutes", 15L);
        ReflectionTestUtils.setField(authService, "cooldownSeconds", 60L);
        ReflectionTestUtils.setField(authService, "maxRequestsPerWindow", 3);
        ReflectionTestUtils.setField(authService, "rateLimitWindowMinutes", 15L);

        User user = User.builder()
            .username("alice")
            .email("alice@example.com")
            .passwordHash("old-hash")
            .role(User.Role.USER)
            .build();

        when(userRepo.findByEmailIgnoreCase("alice@example.com")).thenReturn(Optional.of(user));
        when(userRepo.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());
        when(tokenRepo.findByUser(user)).thenReturn(Optional.empty());

        // Unknown email does not throw (generic response) and sends no mail
        ForgotPasswordRequest unknownReq = new ForgotPasswordRequest();
        unknownReq.setEmail("missing@example.com");
        authService.requestPasswordReset(unknownReq, "127.0.0.10");
        verify(mailSender, never()).send(any(SimpleMailMessage.class));

        // Known email creates hashed token and sends raw token by email
        ForgotPasswordRequest knownReq = new ForgotPasswordRequest();
        knownReq.setEmail("alice@example.com");
        authService.requestPasswordReset(knownReq, "127.0.0.1");

        ArgumentCaptor<PasswordResetToken> savedTokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepo).save(savedTokenCaptor.capture());
        PasswordResetToken savedToken = savedTokenCaptor.getValue();

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mailCaptor.capture());
        String mailText = mailCaptor.getValue().getText();
        assertThat(mailText).isNotNull();
        String rawToken = mailText.lines()
            .filter(line -> line.length() >= 40 && !line.contains(" "))
            .findFirst()
            .orElseThrow();

        // Raw token must NOT equal stored SHA-256 hash
        assertThat(savedToken.getTokenHash()).hasSize(64);
        assertThat(savedToken.getTokenHash()).isNotEqualTo(rawToken);

        // Cooldown prevents duplicate mail within 60s
        when(tokenRepo.findByUser(user)).thenReturn(Optional.of(savedToken));
        authService.requestPasswordReset(knownReq, "127.0.0.1");
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));

        // Throttling triggers 429 when exceeding maxRequestsPerWindow (3)
        authService.requestPasswordReset(knownReq, "127.0.0.1");
        assertThatThrownBy(() -> authService.requestPasswordReset(knownReq, "127.0.0.1"))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));

        // Reset works once, updates password, and marks token used
        when(tokenRepo.findByTokenHash(savedToken.getTokenHash())).thenReturn(Optional.of(savedToken));
        ResetPasswordRequest resetReq = new ResetPasswordRequest();
        resetReq.setToken(rawToken);
        resetReq.setNewPassword("BrandNewPassword123");
        authService.resetPassword(resetReq, "127.0.0.2");

        assertThat(savedToken.isUsed()).isTrue();
        verify(userRepo).save(user);

        // Reusing the same token must fail
        assertThatThrownBy(() -> authService.resetPassword(resetReq, "127.0.0.2"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Invalid or expired");

        // Expired token must fail
        PasswordResetToken expiredToken = PasswordResetToken.builder()
            .tokenHash(savedToken.getTokenHash())
            .user(user)
            .createdAt(savedToken.getCreatedAt())
            .expiresAt(savedToken.getExpiresAt())
            .build();
        when(tokenRepo.findByTokenHash(savedToken.getTokenHash())).thenReturn(Optional.of(expiredToken));
        currentInstant.set(currentInstant.get().plus(Duration.ofMinutes(20)));
        assertThatThrownBy(() -> authService.resetPassword(resetReq, "127.0.0.2"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Invalid or expired");
    }
}
