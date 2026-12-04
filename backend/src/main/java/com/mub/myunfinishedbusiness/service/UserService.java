package com.mub.myunfinishedbusiness.service;

import com.mub.myunfinishedbusiness.ai.JournalAnalysisService;
import com.mub.myunfinishedbusiness.dto.UserDataExportResponse;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.DailyLedgerRepository;
import com.mub.myunfinishedbusiness.repository.EvaluationJobRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.PasswordResetTokenRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class UserService {

    public static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
        "image/png",
        "image/jpeg",
        "image/webp"
    );

    private static final String PRIVACY_AND_RETENTION_NOTICE =
        JournalAnalysisService.PRIVACY_NOTICE +
        " All stored check-ins, goals, milestones, growth events, and profile settings belong exclusively " +
        "to your account and are deleted immediately when you erase your account.";

    private final UserRepository userRepository;
    private final UserIndexStateRepository userIndexStateRepository;
    private final EvaluationJobRepository evaluationJobRepository;
    private final MilestoneRepository milestoneRepository;
    private final DailyCheckInRepository dailyCheckInRepository;
    private final GrowthEventRepository growthEventRepository;
    private final DailyLedgerRepository dailyLedgerRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final DailyCheckInService dailyCheckInService;
    private final MilestoneService milestoneService;
    private final GrowthLedgerService growthLedgerService;
    private final LedgerService ledgerService;
    private final Clock clock;

    @Transactional
    public void updateAvatar(String username, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Avatar file must not be empty.");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("Avatar must be 2MB or smaller.");
        }

        String declaredType = file.getContentType();
        if (StringUtils.hasText(declaredType)) {
            String normalizedDeclared = declaredType.trim().toLowerCase(Locale.ROOT);
            if (!ALLOWED_MIME_TYPES.contains(normalizedDeclared) && !"image/jpg".equals(normalizedDeclared)) {
                throw new IllegalArgumentException("Only PNG, JPEG, and WebP images are allowed.");
            }
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to read uploaded avatar.");
        }

        if (bytes.length == 0 || bytes.length > MAX_AVATAR_BYTES) {
            throw new IllegalArgumentException("Avatar must be between 1 byte and 2MB.");
        }

        String verifiedMimeType = detectSafeRasterImageType(bytes);
        if (verifiedMimeType == null) {
            throw new IllegalArgumentException("Avatar content must be a valid PNG, JPEG, or WebP image.");
        }

        User user = userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("User not found."));

        user.setAvatar(bytes);
        user.setAvatarContentType(verifiedMimeType);
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> getAvatar(String username) {
        User user = userRepository.findByUsername(username).orElse(null);
        if (user == null
            || user.getAvatar() == null
            || user.getAvatarContentType() == null
            || !ALLOWED_MIME_TYPES.contains(user.getAvatarContentType())) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok()
            .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
            .header(HttpHeaders.CONTENT_TYPE, user.getAvatarContentType())
            .header("X-Content-Type-Options", "nosniff")
            .header("Content-Security-Policy", "default-src 'none'; sandbox")
            .body(user.getAvatar());
    }

    @Transactional(readOnly = true)
    public UserDataExportResponse exportCurrentUserData(String username) {
        User user = userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("User not found."));

        UserDataExportResponse.ProfileExport profile = new UserDataExportResponse.ProfileExport(
            user.getId(),
            user.getUsername(),
            user.getEmail(),
            user.getDisplayName(),
            user.getBio(),
            user.getQuotation(),
            user.getTimezone(),
            user.getInitialIndex(),
            user.isAiAnalysisOptIn(),
            user.getAiOptInAt(),
            user.isMilestonePenaltyOptIn(),
            user.isDemoAccount(),
            user.getCreatedAt()
        );

        return new UserDataExportResponse(
            LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
            profile,
            growthLedgerService.getAuthoritativeSummary(),
            dailyCheckInService.getHistory(),
            milestoneService.getMilestonesByUsername(username),
            growthLedgerService.getCurrentUserEvents(),
            ledgerService.getAllEntries(),
            PRIVACY_AND_RETENTION_NOTICE
        );
    }

    /**
     * Permanently deletes the authenticated user and all dependent records in foreign-key order.
     */
    @Transactional
    public void deleteCurrentUserAccount(String username) {
        User user = userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("User not found."));
        deleteUserCascade(user);
    }

    @Transactional
    public void deleteUserCascade(User user) {
        userIndexStateRepository.findByUserIdForUpdate(user.getId());

        evaluationJobRepository.deleteByUserId(user.getId());
        evaluationJobRepository.flush();

        milestoneRepository.deleteByUser(user);
        milestoneRepository.flush();

        dailyCheckInRepository.deleteByUser(user);
        dailyCheckInRepository.flush();

        growthEventRepository.deleteByUser(user);
        growthEventRepository.flush();

        dailyLedgerRepository.deleteByUser(user);
        dailyLedgerRepository.flush();

        passwordResetTokenRepository.deleteByUser(user);
        passwordResetTokenRepository.flush();

        userIndexStateRepository.deleteByUserId(user.getId());
        userIndexStateRepository.flush();

        userRepository.delete(user);
        userRepository.flush();
    }

    static String detectSafeRasterImageType(byte[] data) {
        if (data.length >= 8
            && (data[0] & 0xFF) == 0x89
            && data[1] == 0x50
            && data[2] == 0x4E
            && data[3] == 0x47
            && data[4] == 0x0D
            && data[5] == 0x0A
            && data[6] == 0x1A
            && data[7] == 0x0A) {
            return "image/png";
        }
        if (data.length >= 3
            && (data[0] & 0xFF) == 0xFF
            && (data[1] & 0xFF) == 0xD8
            && (data[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (data.length >= 12
            && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
            && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "image/webp";
        }
        return null;
    }
}
