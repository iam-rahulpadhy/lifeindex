package com.mub.myunfinishedbusiness.job;

import com.mub.myunfinishedbusiness.ai.JournalAnalysisException;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import com.mub.myunfinishedbusiness.dto.EvaluationJobResponse;
import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.EvaluationJob;
import com.mub.myunfinishedbusiness.entity.EvaluationJobStatus;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.EvaluationJobRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.service.GrowthLedgerService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Transactional queue operations and fencing logic for PostgreSQL-backed daily evaluations.
 *
 * <p>Lock ordering invariant across competing transactions:
 * {@code user_index_state} -> {@code evaluation_job} -> {@code daily_checkins}.
 * External AI I/O never executes inside a database transaction.</p>
 */
@Service
@RequiredArgsConstructor
public class EvaluationJobService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationJobService.class);

    public record ClaimedEvaluationJob(
        UUID jobId,
        UUID userId,
        UUID checkInId,
        UUID claimToken,
        long claimGeneration,
        int attempts,
        int maxAttempts
    ) {}

    public record ExecutionSnapshot(
        boolean runnable,
        boolean obsolete,
        User user,
        DailyCheckIn checkIn
    ) {
        static ExecutionSnapshot ready(User user, DailyCheckIn checkIn) {
            return new ExecutionSnapshot(true, false, user, checkIn);
        }

        static ExecutionSnapshot obsoleteCheckIn() {
            return new ExecutionSnapshot(false, true, null, null);
        }

        static ExecutionSnapshot staleClaim() {
            return new ExecutionSnapshot(false, false, null, null);
        }
    }

    public enum CompletionOutcome {
        COMPLETED,
        CANCELLED,
        FENCED
    }

    private final EvaluationJobRepository jobRepository;
    private final EvaluationProperties properties;
    private final UserRepository userRepository;
    private final UserIndexStateRepository userIndexStateRepository;
    private final DailyCheckInRepository checkInRepository;
    private final GrowthEventRepository growthEventRepository;
    private final GrowthLedgerService growthLedgerService;
    private final Clock clock;

    /**
     * Enqueues a unique evaluation job for a freshly submitted check-in within the
     * caller's active transaction.
     */
    @Transactional
    public EvaluationJob enqueueForSubmittedCheckIn(User user, DailyCheckIn checkIn, LocalDateTime now) {
        EvaluationJob job = EvaluationJob.builder()
            .userId(user.getId())
            .checkInId(checkIn.getId())
            .localDate(checkIn.getLocalDate())
            .status(EvaluationJobStatus.PENDING)
            .attempts(0)
            .maxAttempts(properties.getMaxAttempts())
            .availableAt(now)
            .claimGeneration(0L)
            .createdAt(now)
            .updatedAt(now)
            .build();
        return jobRepository.saveAndFlush(job);
    }

    /**
     * Claims up to {@code app.evaluation.batch-size} due PENDING or expired-lease PROCESSING jobs
     * using {@code FOR UPDATE SKIP LOCKED}, incrementing fencing tokens and committing before I/O.
     */
    @Transactional
    public List<ClaimedEvaluationJob> claimNextBatch() {
        return claimNextBatch(properties.getBatchSize());
    }

    @Transactional
    public List<ClaimedEvaluationJob> claimNextBatch(int batchLimit) {
        int effectiveLimit = Math.max(1, batchLimit);
        LocalDateTime now = utcNow();
        List<EvaluationJob> candidates = jobRepository.findDueOrExpiredForClaim(now, effectiveLimit);
        if (candidates.isEmpty()) {
            return List.of();
        }

        List<ClaimedEvaluationJob> claimed = new ArrayList<>(candidates.size());
        for (EvaluationJob job : candidates) {
            if (job.getStatus() == EvaluationJobStatus.PROCESSING && job.getAttempts() >= job.getMaxAttempts()) {
                job.setStatus(EvaluationJobStatus.FAILED);
                job.setLeaseUntil(null);
                job.setClaimToken(null);
                job.setErrorCode("LEASE_EXPIRED_MAX_ATTEMPTS");
                job.setErrorMessage("Evaluation lease expired after reaching maximum retry attempts.");
                job.setUpdatedAt(now);
                jobRepository.save(job);
                continue;
            }

            UUID claimToken = UUID.randomUUID();
            long nextGeneration = job.getClaimGeneration() + 1L;
            int nextAttempt = job.getAttempts() + 1;

            job.setStatus(EvaluationJobStatus.PROCESSING);
            job.setAttempts(nextAttempt);
            job.setClaimToken(claimToken);
            job.setClaimGeneration(nextGeneration);
            job.setLeaseUntil(now.plusSeconds(properties.getLeaseSeconds()));
            if (job.getStartedAt() == null) {
                job.setStartedAt(now);
            }
            job.setUpdatedAt(now);
            jobRepository.save(job);

            claimed.add(new ClaimedEvaluationJob(
                job.getId(),
                job.getUserId(),
                job.getCheckInId(),
                claimToken,
                nextGeneration,
                nextAttempt,
                job.getMaxAttempts()
            ));
        }
        jobRepository.flush();
        return claimed;
    }

    /**
     * Loads a detached, goal-initialized snapshot inside a short read-only transaction
     * so external provider I/O executes with no database connection or lock held.
     */
    @Transactional(readOnly = true)
    public ExecutionSnapshot loadSnapshotForExecution(ClaimedEvaluationJob claim) {
        EvaluationJob job = jobRepository.findById(claim.jobId()).orElse(null);
        if (!isHeldBy(job, claim)) {
            return ExecutionSnapshot.staleClaim();
        }
        User user = userRepository.findById(claim.userId()).orElse(null);
        if (user == null) {
            return ExecutionSnapshot.obsoleteCheckIn();
        }
        DailyCheckIn checkIn = checkInRepository.findWithGoalsByIdAndUser(claim.checkInId(), user).orElse(null);
        if (checkIn == null || checkIn.getStatus() != DailyCheckInStatus.PENDING_EVALUATION) {
            return ExecutionSnapshot.obsoleteCheckIn();
        }
        // Materialize goal collection while session is open; avoid user lazy associations.
        checkIn.getGoals().size();
        return ExecutionSnapshot.ready(user, checkIn);
    }

    /**
     * Marks a still-held job CANCELLED or COMPLETED if the underlying check-in left
     * PENDING_EVALUATION while the job was queued/processing.
     */
    @Transactional
    public void reconcileNonPendingCheckIn(ClaimedEvaluationJob claim) {
        EvaluationJob job = jobRepository.findByIdForUpdate(claim.jobId()).orElse(null);
        if (!isHeldBy(job, claim)) {
            return;
        }
        LocalDateTime now = utcNow();
        Optional<GrowthEvent> existingEvent = userRepository.findById(claim.userId())
            .flatMap(u -> growthEventRepository.findByUserAndIdempotencyKey(
                u, GrowthLedgerService.dailyIdempotencyKey(claim.checkInId())
            ));
        if (existingEvent.isPresent()) {
            job.setStatus(EvaluationJobStatus.COMPLETED);
            job.setGrowthEventId(existingEvent.get().getId());
            job.setLeaseUntil(null);
            job.setClaimToken(null);
            job.setErrorCode(null);
            job.setErrorMessage(null);
            job.setCompletedAt(now);
            job.setUpdatedAt(now);
            jobRepository.saveAndFlush(job);
            return;
        }
        job.setStatus(EvaluationJobStatus.CANCELLED);
        job.setLeaseUntil(null);
        job.setClaimToken(null);
        job.setErrorCode("CHECKIN_NOT_PENDING");
        job.setErrorMessage("Check-in is no longer pending evaluation.");
        job.setUpdatedAt(now);
        jobRepository.saveAndFlush(job);
    }

    /**
     * Atomically verifies fencing ownership, applies the deterministic ledger movement,
     * and marks the evaluation job COMPLETED in a single short transaction.
     */
    @Transactional
    public CompletionOutcome completeClaimedJob(
        ClaimedEvaluationJob claim,
        ValidatedJournalExtraction extraction
    ) {
        // Consistent lock order: user_index_state -> evaluation_job -> daily_checkins
        userIndexStateRepository.findByUserIdForUpdate(claim.userId());

        EvaluationJob job = jobRepository.findByIdForUpdate(claim.jobId()).orElse(null);
        if (!isHeldBy(job, claim)) {
            log.warn("Fenced stale completion attempt for evaluation job {} (claim generation {}).",
                claim.jobId(), claim.claimGeneration());
            return CompletionOutcome.FENCED;
        }

        LocalDateTime now = utcNow();
        User user = userRepository.findById(claim.userId()).orElse(null);
        DailyCheckIn checkIn = user != null
            ? checkInRepository.findByIdAndUserForUpdate(claim.checkInId(), user).orElse(null)
            : null;

        if (checkIn == null || checkIn.getStatus() == DailyCheckInStatus.ABANDONED) {
            job.setStatus(EvaluationJobStatus.CANCELLED);
            job.setLeaseUntil(null);
            job.setClaimToken(null);
            job.setErrorCode("CHECKIN_ABANDONED");
            job.setErrorMessage("Check-in was abandoned before evaluation completed.");
            job.setUpdatedAt(now);
            jobRepository.saveAndFlush(job);
            return CompletionOutcome.CANCELLED;
        }

        GrowthEvent event = growthLedgerService.applyDailyEvaluation(claim.userId(), claim.checkInId(), extraction);

        job.setStatus(EvaluationJobStatus.COMPLETED);
        job.setGrowthEventId(event.getId());
        job.setLeaseUntil(null);
        job.setClaimToken(null);
        job.setErrorCode(null);
        job.setErrorMessage(null);
        job.setCompletedAt(now);
        job.setUpdatedAt(now);
        jobRepository.saveAndFlush(job);
        return CompletionOutcome.COMPLETED;
    }

    /**
     * Records a failure on a currently held job, rescheduling with bounded exponential backoff
     * + jitter (honoring Retry-After up to maxBackoffSeconds) or failing permanently.
     */
    @Transactional
    public boolean failClaimedJob(ClaimedEvaluationJob claim, JournalAnalysisException ex) {
        EvaluationJob job = jobRepository.findByIdForUpdate(claim.jobId()).orElse(null);
        if (!isHeldBy(job, claim)) {
            log.warn("Fenced stale failure update for evaluation job {} (claim generation {}).",
                claim.jobId(), claim.claimGeneration());
            return false;
        }

        LocalDateTime now = utcNow();
        DailyCheckInStatus checkInStatus = checkInRepository.findById(claim.checkInId())
            .map(DailyCheckIn::getStatus)
            .orElse(null);
        if (checkInStatus == null || checkInStatus == DailyCheckInStatus.ABANDONED) {
            job.setStatus(EvaluationJobStatus.CANCELLED);
            job.setLeaseUntil(null);
            job.setClaimToken(null);
            job.setErrorCode("CHECKIN_ABANDONED");
            job.setErrorMessage("Check-in was abandoned.");
            job.setUpdatedAt(now);
            jobRepository.saveAndFlush(job);
            return true;
        }

        String safeCode = sanitize(ex.getErrorCode() != null ? ex.getErrorCode().name() : "UNKNOWN", 40);
        String safeMessage = sanitize(ex.getMessage(), 300);

        job.setLeaseUntil(null);
        job.setClaimToken(null);
        job.setErrorCode(safeCode);
        job.setErrorMessage(safeMessage);
        job.setUpdatedAt(now);

        if (!ex.isTransient() || job.getAttempts() >= job.getMaxAttempts()) {
            job.setStatus(EvaluationJobStatus.FAILED);
        } else {
            long delaySeconds = computeBackoffSeconds(job.getAttempts(), ex.getRetryAfterSeconds());
            job.setStatus(EvaluationJobStatus.PENDING);
            job.setAvailableAt(now.plusSeconds(delaySeconds));
        }

        jobRepository.saveAndFlush(job);
        return true;
    }

    /**
     * Cancels a queued or processing job when its parent check-in is abandoned.
     * Caller must acquire {@code user_index_state} before invoking to preserve global lock order.
     */
    @Transactional
    public void cancelForAbandonedCheckIn(UUID userId, UUID checkInId, LocalDateTime now) {
        jobRepository.findByCheckInIdForUpdate(checkInId)
            .filter(job -> job.getUserId().equals(userId))
            .ifPresent(job -> {
                if (job.getStatus() == EvaluationJobStatus.COMPLETED) {
                    throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Evaluated check-ins cannot be abandoned."
                    );
                }
                if (job.getStatus() != EvaluationJobStatus.CANCELLED) {
                    job.setStatus(EvaluationJobStatus.CANCELLED);
                    job.setLeaseUntil(null);
                    job.setClaimToken(null);
                    job.setErrorCode("CHECKIN_ABANDONED");
                    job.setErrorMessage("Check-in was abandoned.");
                    job.setUpdatedAt(now);
                    jobRepository.saveAndFlush(job);
                }
            });
    }

    @Transactional(readOnly = true)
    public EvaluationJobResponse getJobForCurrentUser(UUID jobId) {
        User user = currentUserReadOnly();
        EvaluationJob job = jobRepository.findByIdAndUserId(jobId, user.getId())
            .orElseThrow(() -> new EntityNotFoundException("Evaluation job not found: " + jobId));
        return EvaluationJobResponse.from(job);
    }

    @Transactional(readOnly = true)
    public EvaluationJobResponse findResponseForCheckIn(UUID checkInId) {
        return jobRepository.findByCheckInId(checkInId)
            .map(EvaluationJobResponse::from)
            .orElse(null);
    }

    @Transactional(readOnly = true)
    public Map<UUID, EvaluationJobResponse> findResponsesByCheckInIds(Collection<UUID> checkInIds) {
        if (checkInIds == null || checkInIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, EvaluationJobResponse> byCheckIn = new LinkedHashMap<>();
        for (EvaluationJob job : jobRepository.findByCheckInIdIn(checkInIds)) {
            byCheckIn.put(job.getCheckInId(), EvaluationJobResponse.from(job));
        }
        return byCheckIn;
    }

    /**
     * Reschedules a FAILED non-applied job for immediate execution without creating a second job
     * or ledger event. Enforces owner scoping (404 across users).
     */
    @Transactional
    public EvaluationJobResponse retryFailedJobForCurrentUser(UUID jobId) {
        User user = currentUserReadOnly();
        userIndexStateRepository.findByUserIdForUpdate(user.getId());

        EvaluationJob job = jobRepository.findByIdForUpdate(jobId)
            .filter(found -> found.getUserId().equals(user.getId()))
            .orElseThrow(() -> new EntityNotFoundException("Evaluation job not found: " + jobId));

        if (growthEventRepository.findByUserAndIdempotencyKey(
            user, GrowthLedgerService.dailyIdempotencyKey(job.getCheckInId())
        ).isPresent()) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "This check-in has already been evaluated and recorded on your ledger."
            );
        }

        if (job.getStatus() != EvaluationJobStatus.FAILED) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Only failed evaluation jobs can be retried (current status: " + job.getStatus() + ")."
            );
        }

        DailyCheckIn checkIn = checkInRepository.findByIdAndUserForUpdate(job.getCheckInId(), user)
            .orElseThrow(() -> new EntityNotFoundException("Check-in not found for job."));
        if (checkIn.getStatus() != DailyCheckInStatus.PENDING_EVALUATION) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Only check-ins pending evaluation can be retried."
            );
        }

        LocalDateTime now = utcNow();
        job.setStatus(EvaluationJobStatus.PENDING);
        job.setAttempts(0);
        job.setAvailableAt(now);
        job.setLeaseUntil(null);
        job.setClaimToken(null);
        job.setErrorCode(null);
        job.setErrorMessage(null);
        job.setUpdatedAt(now);
        return EvaluationJobResponse.from(jobRepository.saveAndFlush(job));
    }

    private long computeBackoffSeconds(int attempts, Long retryAfterSeconds) {
        long base = Math.max(0L, properties.getBaseBackoffSeconds());
        long max = Math.max(base, properties.getMaxBackoffSeconds());

        long exp = base;
        int doublings = Math.max(0, attempts - 1);
        for (int i = 0; i < doublings && exp < max; i++) {
            exp = exp > max / 2L ? max : exp * 2L;
        }

        long jitter = 0L;
        if (exp > 0L) {
            long jitterBound = Math.max(1L, exp / 4L);
            jitter = ThreadLocalRandom.current().nextLong(0L, jitterBound + 1L);
        }
        long delayWithJitter = Math.min(max, exp + jitter);

        if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
            long boundedRetryAfter = Math.min(retryAfterSeconds, max);
            return Math.max(delayWithJitter, boundedRetryAfter);
        }
        return delayWithJitter;
    }

    private static boolean isHeldBy(EvaluationJob job, ClaimedEvaluationJob claim) {
        return job != null
            && job.getStatus() == EvaluationJobStatus.PROCESSING
            && Objects.equals(job.getClaimToken(), claim.claimToken())
            && job.getClaimGeneration() == claim.claimGeneration();
    }

    private User currentUserReadOnly() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("Authenticated user not found."));
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static String sanitize(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String normalized = raw.replaceAll("[\\r\\n\\t]+", " ").trim();
        if (normalized.isEmpty()) {
            return null;
        }
        return normalized.length() <= maxLen ? normalized : normalized.substring(0, maxLen);
    }
}
