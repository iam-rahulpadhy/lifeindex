package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.ai.AiProperties;
import com.mub.myunfinishedbusiness.ai.GeminiJournalAnalyzer;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisException;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisService;
import com.mub.myunfinishedbusiness.ai.SyntheticJournalAnalyzer;
import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.EvaluationJob;
import com.mub.myunfinishedbusiness.entity.EvaluationJobStatus;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.entity.UserIndexState;
import com.mub.myunfinishedbusiness.job.EvaluationJobRunner;
import com.mub.myunfinishedbusiness.job.EvaluationJobService;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.EvaluationJobRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "app.evaluation.worker-enabled=false",
    "app.evaluation.batch-size=5",
    "app.evaluation.lease-seconds=20",
    "app.evaluation.max-attempts=3",
    "app.evaluation.base-backoff-seconds=5",
    "app.evaluation.max-backoff-seconds=120",
    "app.ai.gemini.connect-timeout-ms=1000",
    "app.ai.gemini.request-timeout-ms=5000"
})
@Import(Phase5EvaluationQueuePostgresTests.QueueTestConfig.class)
class Phase5EvaluationQueuePostgresTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-15T09:00:00Z"));
    static final AtomicReference<BiFunction<User, DailyCheckIn, ValidatedJournalExtraction>> ANALYZER_OVERRIDE =
        new AtomicReference<>();
    static final AtomicInteger ANALYZER_CALL_COUNT = new AtomicInteger(0);

    @TestConfiguration
    static class QueueTestConfig {

        @Bean
        @Primary
        Clock mutableClock() {
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneOffset.UTC;
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return Clock.fixed(TEST_INSTANT.get(), zone);
                }

                @Override
                public Instant instant() {
                    return TEST_INSTANT.get();
                }
            };
        }

        @Bean
        @Primary
        JournalAnalysisService controllableJournalAnalysisService(
            AiProperties aiProperties,
            GeminiJournalAnalyzer geminiAnalyzer,
            SyntheticJournalAnalyzer syntheticAnalyzer
        ) {
            return new JournalAnalysisService(aiProperties, geminiAnalyzer, syntheticAnalyzer) {
                @Override
                public ValidatedJournalExtraction analyzeCheckIn(User user, DailyCheckIn checkIn) {
                    ANALYZER_CALL_COUNT.incrementAndGet();
                    BiFunction<User, DailyCheckIn, ValidatedJournalExtraction> custom = ANALYZER_OVERRIDE.get();
                    if (custom != null) {
                        return custom.apply(user, checkIn);
                    }
                    return super.analyzeCheckIn(user, checkIn);
                }
            };
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private UserIndexStateRepository userIndexStateRepository;
    @Autowired private DailyCheckInRepository checkInRepository;
    @Autowired private GrowthEventRepository growthEventRepository;
    @Autowired private EvaluationJobRepository evaluationJobRepository;
    @Autowired private EvaluationJobService evaluationJobService;
    @Autowired private EvaluationJobRunner evaluationJobRunner;
    @Autowired private PlatformTransactionManager transactionManager;

    private record RegisteredUser(User user, String token) {}
    private record SubmittedCheckIn(UUID checkInId, UUID jobId) {}

    @BeforeEach
    void resetTestControls() {
        evaluationJobRepository.deleteAllInBatch();
        TEST_INSTANT.set(Instant.parse("2026-12-15T09:00:00Z"));
        ANALYZER_OVERRIDE.set(null);
        ANALYZER_CALL_COUNT.set(0);
    }

    private RegisteredUser registerUser(String prefix) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = prefix + "_" + suffix;
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "%s",
                      "email": "%s@example.com",
                      "password": "StrongPassword123",
                      "timezone": "UTC"
                    }
                    """.formatted(username, username)))
            .andExpect(status().isCreated())
            .andReturn();

        String token = objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
        User user = userRepository.findByUsername(username).orElseThrow();
        return new RegisteredUser(user, token);
    }

    private SubmittedCheckIn commitAndSubmitToday(String token, String goalDesc, String journal) throws Exception {
        MvcResult commitRes = mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"" + goalDesc + "\"}]}"))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode commitJson = objectMapper.readTree(commitRes.getResponse().getContentAsString());
        String goalId = commitJson.get("goals").get(0).get("id").asText();

        MvcResult submitRes = mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s"],
                      "journalText": "%s",
                      "restOrContext": false,
                      "tags": "phase5"
                    }
                    """.formatted(goalId, journal)))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING_EVALUATION"))
            .andExpect(jsonPath("$.evaluationJob.status").value("PENDING"))
            .andReturn();

        JsonNode submitJson = objectMapper.readTree(submitRes.getResponse().getContentAsString());
        return new SubmittedCheckIn(
            UUID.fromString(submitJson.get("id").asText()),
            UUID.fromString(submitJson.get("evaluationJob").get("id").asText())
        );
    }

    private ValidatedJournalExtraction syntheticExtraction(int progress) {
        return new ValidatedJournalExtraction(
            progress,
            List.of("Completed committed goal cleanly", "Maintained steady focus"),
            "Completed planned focus block and logged clear evidence.",
            false,
            false,
            List.of("phase5"),
            "test-fake",
            "fake-v1",
            "prompt-v1"
        );
    }

    @Test
    void submitReturns202EnqueuesUniqueJobEnforcesCrossUserIsolationAndUpdatesPriceOnlyAfterCommit() throws Exception {
        RegisteredUser alice = registerUser("p5_alice");
        RegisteredUser bob = registerUser("p5_bob");

        SubmittedCheckIn aliceSub = commitAndSubmitToday(alice.token(), "Finish Postgres migration", "Implemented queue cleanly.");

        // Duplicate submission rejected (409) and DB retains strictly 1 evaluation_job row
        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Duplicate?\",\"restOrContext\":false}"))
            .andExpect(status().isConflict());
        assertThat(evaluationJobRepository.findByCheckInId(aliceSub.checkInId())).isPresent();

        // Index stays strictly at 100.00 before worker commits
        mockMvc.perform(get("/api/stock/summary").header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentPrice").value(100.00))
            .andExpect(jsonPath("$.totalEntries").value(0));

        // Cross-user isolation: Bob gets 404 on Alice's job polling and retry endpoints
        mockMvc.perform(get("/api/evaluation-jobs/" + aliceSub.jobId())
                .header("Authorization", "Bearer " + bob.token()))
            .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/evaluation-jobs/" + aliceSub.jobId() + "/retry")
                .header("Authorization", "Bearer " + bob.token()))
            .andExpect(status().isNotFound());

        // Worker runs outside TX -> analyzes & commits ledger + COMPLETED status
        int processed = evaluationJobRunner.runDueJobsBatch();
        assertThat(processed).isEqualTo(1);

        mockMvc.perform(get("/api/evaluation-jobs/" + aliceSub.jobId())
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.attempts").value(1))
            .andExpect(jsonPath("$.growthEventId").isNotEmpty())
            .andExpect(jsonPath("$.completedAt").isNotEmpty());

        mockMvc.perform(get("/api/checkins/today").header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("EVALUATED"))
            .andExpect(jsonPath("$.evaluationJob.status").value("COMPLETED"));

        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(alice.user())).hasSize(1);
        mockMvc.perform(get("/api/stock/summary").header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalEntries").value(1));
    }

    @Test
    void concurrentSkipLockedClaimsNeverBlockOrDoubleClaimOnPostgres() throws Exception {
        RegisteredUser u1 = registerUser("p5_skip1");
        RegisteredUser u2 = registerUser("p5_skip2");
        SubmittedCheckIn s1 = commitAndSubmitToday(u1.token(), "Task A", "Completed Task A.");
        SubmittedCheckIn s2 = commitAndSubmitToday(u2.token(), "Task B", "Completed Task B.");

        LocalDateTime now = LocalDateTime.ofInstant(TEST_INSTANT.get(), ZoneOffset.UTC);
        TransactionTemplate requiresNewTx = new TransactionTemplate(transactionManager);
        requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        CountDownLatch tx1Locked = new CountDownLatch(1);
        CountDownLatch tx2Done = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<UUID> f1 = pool.submit(() -> requiresNewTx.execute(status -> {
                List<EvaluationJob> locked = evaluationJobRepository.findDueOrExpiredForClaim(now, 1);
                assertThat(locked).hasSize(1);
                tx1Locked.countDown();
                try {
                    assertThat(tx2Done.await(5, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return locked.get(0).getId();
            }));

            Future<UUID> f2 = pool.submit(() -> {
                assertThat(tx1Locked.await(5, TimeUnit.SECONDS)).isTrue();
                try {
                    return requiresNewTx.execute(status -> {
                        // SKIP LOCKED skips TX1's locked row without blocking and returns the second job
                        List<EvaluationJob> locked = evaluationJobRepository.findDueOrExpiredForClaim(now, 1);
                        assertThat(locked).hasSize(1);
                        return locked.get(0).getId();
                    });
                } finally {
                    tx2Done.countDown();
                }
            });

            UUID claimedByTx1 = f1.get(10, TimeUnit.SECONDS);
            UUID claimedByTx2 = f2.get(10, TimeUnit.SECONDS);
            assertThat(claimedByTx1).isNotEqualTo(claimedByTx2);
            assertThat(List.of(claimedByTx1, claimedByTx2))
                .containsExactlyInAnyOrder(s1.jobId(), s2.jobId());

            // Now race two workers to claim a third job simultaneously; strictly 1 wins
            RegisteredUser u3 = registerUser("p5_race3");
            SubmittedCheckIn s3 = commitAndSubmitToday(u3.token(), "Task C", "Completed Task C.");

            // Claim the earlier two cleanly first so only s3 remains PENDING
            evaluationJobService.claimNextBatch(2);
            CountDownLatch claimRaceGate = new CountDownLatch(1);
            Callable<List<EvaluationJobService.ClaimedEvaluationJob>> raceClaim = () -> {
                claimRaceGate.await(5, TimeUnit.SECONDS);
                return evaluationJobService.claimNextBatch(5);
            };
            Future<List<EvaluationJobService.ClaimedEvaluationJob>> r1 = pool.submit(raceClaim);
            Future<List<EvaluationJobService.ClaimedEvaluationJob>> r2 = pool.submit(raceClaim);
            claimRaceGate.countDown();

            List<EvaluationJobService.ClaimedEvaluationJob> winnerA = r1.get(10, TimeUnit.SECONDS);
            List<EvaluationJobService.ClaimedEvaluationJob> winnerB = r2.get(10, TimeUnit.SECONDS);
            assertThat(winnerA.size() + winnerB.size()).isEqualTo(1);
            UUID wonJobId = winnerA.isEmpty() ? winnerB.get(0).jobId() : winnerA.get(0).jobId();
            assertThat(wonJobId).isEqualTo(s3.jobId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void transientFailureRespectsExponentialBackoffAndRetryAfterThenCompletesOnce() throws Exception {
        RegisteredUser carol = registerUser("p5_retry_after");
        SubmittedCheckIn sub = commitAndSubmitToday(carol.token(), "Run experiments", "Good progress today.");

        ANALYZER_OVERRIDE.set((u, ci) -> {
            throw new JournalAnalysisException(
                JournalAnalysisException.FailureType.TRANSIENT,
                JournalAnalysisException.ErrorCode.RATE_LIMITED,
                "Rate limited by upstream provider",
                25L
            );
        });

        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);
        EvaluationJob afterAttempt1 = evaluationJobRepository.findById(sub.jobId()).orElseThrow();
        assertThat(afterAttempt1.getStatus()).isEqualTo(EvaluationJobStatus.PENDING);
        assertThat(afterAttempt1.getAttempts()).isEqualTo(1);
        assertThat(afterAttempt1.getErrorCode()).isEqualTo("RATE_LIMITED");
        assertThat(afterAttempt1.getLeaseUntil()).isNull();
        assertThat(afterAttempt1.getClaimToken()).isNull();

        LocalDateTime t0 = LocalDateTime.ofInstant(TEST_INSTANT.get(), ZoneOffset.UTC);
        assertThat(afterAttempt1.getAvailableAt()).isAfterOrEqualTo(t0.plusSeconds(25));
        assertThat(afterAttempt1.getAvailableAt()).isBeforeOrEqualTo(t0.plusSeconds(120));

        // Before Retry-After elapses (+10s), worker cannot claim the job yet
        TEST_INSTANT.set(TEST_INSTANT.get().plus(Duration.ofSeconds(10)));
        assertThat(evaluationJobRunner.runDueJobsBatch()).isZero();
        assertThat(ANALYZER_CALL_COUNT.get()).isEqualTo(1);

        // Once Retry-After elapses (+30s total), provider recovers and job completes cleanly
        TEST_INSTANT.set(TEST_INSTANT.get().plus(Duration.ofSeconds(20)));
        ANALYZER_OVERRIDE.set((u, ci) -> syntheticExtraction(2));
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        EvaluationJob completed = evaluationJobRepository.findById(sub.jobId()).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(EvaluationJobStatus.COMPLETED);
        assertThat(completed.getAttempts()).isEqualTo(2);
        assertThat(completed.getErrorCode()).isNull();
        assertThat(completed.getGrowthEventId()).isNotNull();
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(carol.user())).hasSize(1);
        assertThat(ANALYZER_CALL_COUNT.get()).isEqualTo(2);
    }

    @Test
    void permanentFailureGoesToFailedAndRetryReschedulesWithoutDuplicateEvent() throws Exception {
        RegisteredUser dave = registerUser("p5_perm");
        SubmittedCheckIn sub = commitAndSubmitToday(dave.token(), "Write docs", "Completed outline.");

        ANALYZER_OVERRIDE.set((u, ci) -> {
            throw new JournalAnalysisException(
                JournalAnalysisException.FailureType.PERMANENT,
                JournalAnalysisException.ErrorCode.AUTH_ERROR,
                "Invalid AI provider key"
            );
        });

        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);
        EvaluationJob failed = evaluationJobRepository.findById(sub.jobId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(EvaluationJobStatus.FAILED);
        assertThat(failed.getAttempts()).isEqualTo(1);
        assertThat(failed.getErrorCode()).isEqualTo("AUTH_ERROR");
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(dave.user())).isEmpty();

        // Scheduler ticks do not auto-retry FAILED jobs
        assertThat(evaluationJobRunner.runDueJobsBatch()).isZero();

        // User retries via POST /api/evaluation-jobs/{id}/retry -> 202 PENDING
        mockMvc.perform(post("/api/evaluation-jobs/" + sub.jobId() + "/retry")
                .header("Authorization", "Bearer " + dave.token()))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.attempts").value(0))
            .andExpect(jsonPath("$.errorCode").doesNotExist());

        ANALYZER_OVERRIDE.set((u, ci) -> syntheticExtraction(1));
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        EvaluationJob completed = evaluationJobRepository.findById(sub.jobId()).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(EvaluationJobStatus.COMPLETED);
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(dave.user())).hasSize(1);

        // Retrying an already completed job MUST return 409 and never emit another event
        mockMvc.perform(post("/api/evaluation-jobs/" + sub.jobId() + "/retry")
                .header("Authorization", "Bearer " + dave.token()))
            .andExpect(status().isConflict());
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(dave.user())).hasSize(1);
    }

    @Test
    void leaseExpiryAndStaleWorkerFencingPreventOverwriteAndDuplicateEvents() throws Exception {
        // Case A: Stale worker finishes AFTER reclaiming worker completed
        RegisteredUser eve = registerUser("p5_fence_complete");
        SubmittedCheckIn eveSub = commitAndSubmitToday(eve.token(), "Deep work", "Strong focus block.");

        List<EvaluationJobService.ClaimedEvaluationJob> claim1List = evaluationJobService.claimNextBatch();
        assertThat(claim1List).hasSize(1);
        EvaluationJobService.ClaimedEvaluationJob staleClaim = claim1List.get(0);
        assertThat(staleClaim.claimGeneration()).isEqualTo(1L);

        // Advance beyond 20s lease so Worker 2 reclaims
        TEST_INSTANT.set(TEST_INSTANT.get().plus(Duration.ofSeconds(25)));
        ANALYZER_OVERRIDE.set((u, ci) -> syntheticExtraction(2));
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        EvaluationJob reclaimedCompleted = evaluationJobRepository.findById(eveSub.jobId()).orElseThrow();
        assertThat(reclaimedCompleted.getStatus()).isEqualTo(EvaluationJobStatus.COMPLETED);
        assertThat(reclaimedCompleted.getClaimGeneration()).isEqualTo(2L);
        assertThat(reclaimedCompleted.getAttempts()).isEqualTo(2);

        // Stale Worker 1 now attempts BOTH late completion and late failure -> fenced out cleanly
        assertThat(evaluationJobService.completeClaimedJob(staleClaim, syntheticExtraction(-2)))
            .isEqualTo(EvaluationJobService.CompletionOutcome.FENCED);
        assertThat(evaluationJobService.failClaimedJob(
            staleClaim,
            new JournalAnalysisException(JournalAnalysisException.FailureType.TRANSIENT, JournalAnalysisException.ErrorCode.TIMEOUT, "Late timeout")
        )).isFalse();

        // Reclaimed worker's state and single GrowthEvent remain intact
        EvaluationJob untouched = evaluationJobRepository.findById(eveSub.jobId()).orElseThrow();
        assertThat(untouched.getStatus()).isEqualTo(EvaluationJobStatus.COMPLETED);
        assertThat(untouched.getClaimGeneration()).isEqualTo(2L);
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(eve.user())).hasSize(1);

        // Case B: Stale worker fails WHILE Worker 2 currently holds an active lease
        RegisteredUser frank = registerUser("p5_fence_fail");
        SubmittedCheckIn frankSub = commitAndSubmitToday(frank.token(), "Read chapter", "Finished chapter 4.");

        EvaluationJobService.ClaimedEvaluationJob frankClaim1 = evaluationJobService.claimNextBatch().get(0);
        TEST_INSTANT.set(TEST_INSTANT.get().plus(Duration.ofSeconds(25)));
        EvaluationJobService.ClaimedEvaluationJob frankClaim2 = evaluationJobService.claimNextBatch().get(0);
        assertThat(frankClaim2.claimGeneration()).isEqualTo(2L);

        // Stale fail MUST return false and leave claim2 active in PROCESSING
        boolean staleFailApplied = evaluationJobService.failClaimedJob(
            frankClaim1,
            new JournalAnalysisException(JournalAnalysisException.FailureType.PERMANENT, JournalAnalysisException.ErrorCode.AUTH_ERROR, "Stale error")
        );
        assertThat(staleFailApplied).isFalse();

        EvaluationJob activeForWorker2 = evaluationJobRepository.findById(frankSub.jobId()).orElseThrow();
        assertThat(activeForWorker2.getStatus()).isEqualTo(EvaluationJobStatus.PROCESSING);
        assertThat(activeForWorker2.getClaimToken()).isEqualTo(frankClaim2.claimToken());

        assertThat(evaluationJobService.completeClaimedJob(frankClaim2, syntheticExtraction(1)))
            .isEqualTo(EvaluationJobService.CompletionOutcome.COMPLETED);
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(frank.user())).hasSize(1);
    }

    @Test
    void crashAfterProviderReturnBeforeCommitRollsBackAtomicallyAndRecoversAfterLeaseExpiry() throws Exception {
        RegisteredUser grace = registerUser("p5_crash");
        SubmittedCheckIn sub = commitAndSubmitToday(grace.token(), "Fix race bug", "Reproduced and patched cleanly.");

        // 1. Worker claims job in committed TX1 and obtains external extraction outside TX
        EvaluationJobService.ClaimedEvaluationJob claim = evaluationJobService.claimNextBatch().get(0);
        EvaluationJobService.ExecutionSnapshot snapshot = evaluationJobService.loadSnapshotForExecution(claim);
        assertThat(snapshot.runnable()).isTrue();
        ValidatedJournalExtraction extraction = syntheticExtraction(2);

        // 2. Simulate JVM/DB crash inside completion TX right after ledger apply before commit
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> txTemplate.executeWithoutResult(status -> {
            evaluationJobService.completeClaimedJob(claim, extraction);
            throw new IllegalStateException("Simulated crash after ledger insert before DB commit");
        })).isInstanceOf(IllegalStateException.class);

        // 3. Verify atomic rollback: zero events, price still 100.00, check-in still PENDING_EVALUATION, job still PROCESSING
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(grace.user())).isEmpty();
        UserIndexState rolledBackState = userIndexStateRepository.findById(grace.user().getId()).orElseThrow();
        assertThat(rolledBackState.getCurrentPrice()).isEqualByComparingTo(new BigDecimal("100.00"));
        DailyCheckIn rolledBackCheckIn = checkInRepository.findById(sub.checkInId()).orElseThrow();
        assertThat(rolledBackCheckIn.getStatus()).isEqualTo(DailyCheckInStatus.PENDING_EVALUATION);
        EvaluationJob strandedJob = evaluationJobRepository.findById(sub.jobId()).orElseThrow();
        assertThat(strandedJob.getStatus()).isEqualTo(EvaluationJobStatus.PROCESSING);
        assertThat(strandedJob.getGrowthEventId()).isNull();

        // 4. Advance clock past lease expiry (simulating restart recovery) -> recovery worker claims & commits cleanly
        TEST_INSTANT.set(TEST_INSTANT.get().plus(Duration.ofSeconds(25)));
        ANALYZER_OVERRIDE.set((u, ci) -> extraction);
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        EvaluationJob recovered = evaluationJobRepository.findById(sub.jobId()).orElseThrow();
        assertThat(recovered.getStatus()).isEqualTo(EvaluationJobStatus.COMPLETED);
        assertThat(recovered.getAttempts()).isEqualTo(2);
        assertThat(recovered.getGrowthEventId()).isNotNull();
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(grace.user())).hasSize(1);
        assertThat(checkInRepository.findById(sub.checkInId()).orElseThrow().getStatus())
            .isEqualTo(DailyCheckInStatus.EVALUATED);
        assertThat(userIndexStateRepository.findById(grace.user().getId()).orElseThrow().getCurrentPrice())
            .isGreaterThan(new BigDecimal("100.00"));
    }

    @Test
    void abandoningCheckInCancelsJobAndFencesInFlightWorker() throws Exception {
        RegisteredUser hank = registerUser("p5_abandon");
        SubmittedCheckIn sub = commitAndSubmitToday(hank.token(), "Plan task", "Started, abandoning day.");

        EvaluationJobService.ClaimedEvaluationJob inFlightClaim = evaluationJobService.claimNextBatch().get(0);

        // User abandons while worker is mid-I/O
        mockMvc.perform(post("/api/checkins/" + sub.checkInId() + "/abandon")
                .header("Authorization", "Bearer " + hank.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ABANDONED"))
            .andExpect(jsonPath("$.evaluationJob.status").value("CANCELLED"));

        // In-flight worker completes I/O and attempts commit -> fenced cleanly, zero events emitted
        assertThat(evaluationJobService.completeClaimedJob(inFlightClaim, syntheticExtraction(2)))
            .isEqualTo(EvaluationJobService.CompletionOutcome.FENCED);
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(hank.user())).isEmpty();
        assertThat(userIndexStateRepository.findById(hank.user().getId()).orElseThrow().getCurrentPrice())
            .isEqualByComparingTo(new BigDecimal("100.00"));
    }
}
