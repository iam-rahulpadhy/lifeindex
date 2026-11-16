package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.dto.ReplayVerificationResponse;
import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyCheckInStatus;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.entity.UserIndexState;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import com.mub.myunfinishedbusiness.service.GrowthLedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.jwt.expiration-ms=2592000000")
@Testcontainers
class Phase3PostgresIntegrationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-01T12:00:00Z"));

    @TestConfiguration
    static class MutableClockConfig {
        @Bean
        @Primary
        Clock testClock() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return this; }
                @Override public Instant instant() { return TEST_INSTANT.get(); }
            };
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private GrowthLedgerService growthLedgerService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserIndexStateRepository stateRepository;

    @Autowired
    private GrowthEventRepository growthEventRepository;

    @Autowired
    private DailyCheckInRepository checkInRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private record RegisteredUser(User user, String token) {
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
                      "displayName": "PG User",
                      "timezone": "UTC",
                      "password": "StrongPassword123"
                    }
                    """.formatted(username, username)))
            .andExpect(status().isCreated())
            .andReturn();

        String token = objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
        User user = userRepository.findByUsername(username).orElseThrow();
        return new RegisteredUser(user, token);
    }

    private UUID commitAndSubmitToday(String token, String goalDesc, boolean completeGoal, String journal) throws Exception {
        MvcResult commitRes = mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"" + goalDesc + "\"}]}"))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode commitJson = objectMapper.readTree(commitRes.getResponse().getContentAsString());
        String goalId = commitJson.get("goals").get(0).get("id").asText();
        String completedArray = completeGoal ? "[\"" + goalId + "\"]" : "[]";

        MvcResult submitRes = mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": %s,
                      "journalText": "%s",
                      "restOrContext": false,
                      "tags": "pg-test"
                    }
                    """.formatted(completedArray, journal)))
            .andExpect(status().isAccepted())
            .andReturn();

        return UUID.fromString(objectMapper.readTree(submitRes.getResponse().getContentAsString()).get("id").asText());
    }

    @Test
    void multiDaySequenceMilestoneNonContaminationChartGroupingAndReplayOnPostgres() throws Exception {
        RegisteredUser alice = registerUser("pg_replay");

        // Evaluate 5 days of +2 progress to build baseline history
        for (int day = 1; day <= 5; day++) {
            TEST_INSTANT.set(Instant.parse(String.format("2026-12-%02dT18:00:00Z", day)));
            UUID checkInId = commitAndSubmitToday(alice.token(), "Goal day " + day, true, "Completed deep focus day " + day);
            growthLedgerService.applyDailyEvaluation(
                alice.user().getId(),
                checkInId,
                ValidatedJournalExtraction.synthetic(
                    2,
                    List.of("Deep focus completed", "Goal achieved"),
                    "Journal describes sustained deep work on day " + day,
                    false,
                    false,
                    List.of("focus")
                )
            );
        }

        // Apply a milestone event on Day 5 (+2.0000%) — must NOT pollute daily baseline for Day 6
        UUID milestoneId = UUID.randomUUID();
        GrowthEvent milestoneEvent = growthLedgerService.applyMilestoneEvent(
            alice.user().getId(),
            milestoneId,
            GrowthEventType.MILESTONE_COMPLETED,
            LocalDate.of(2026, 12, 5),
            new BigDecimal("2.0000")
        );
        assertThat(milestoneEvent.getSequenceNumber()).isEqualTo(6L);

        // Evaluate Day 6 with progress = 0 and 1/1 goals -> baseline = mean(2,2,2,2,2) capped at +1.0000
        // baselineComponent = 0.2 * (0 - 1.0) = -0.2000; goalComponent = +1.5000; total = +1.3000%
        TEST_INSTANT.set(Instant.parse("2026-12-06T18:00:00Z"));
        UUID day6Id = commitAndSubmitToday(alice.token(), "Goal day 6", true, "Light maintenance day.");
        GrowthEvent day6Event = growthLedgerService.applyDailyEvaluation(
            alice.user().getId(),
            day6Id,
            ValidatedJournalExtraction.synthetic(
                0,
                List.of("Maintenance work", "Goal finished"),
                "Steady neutral day with goal completion.",
                false,
                false,
                List.of("steady")
            )
        );
        assertThat(day6Event.getSequenceNumber()).isEqualTo(7L);
        assertThat(day6Event.getBaseline()).isEqualByComparingTo("1.0000");
        assertThat(day6Event.getBaselineComponent()).isEqualByComparingTo("-0.2000");
        assertThat(day6Event.getAppliedPercent()).isEqualByComparingTo("1.3000");

        // Verify deterministic replay matches every event & final stored state
        ReplayVerificationResponse replay = growthLedgerService.verifyReplay(alice.user());
        assertThat(replay.matches()).isTrue();
        assertThat(replay.eventCount()).isEqualTo(7);
        assertThat(replay.discrepancies()).isEmpty();
        assertThat(replay.replayedFinalPrice()).isEqualByComparingTo(day6Event.getNewPrice());

        // Verify HTTP endpoints: summary, grouped chart (6 unique dates from 7 events), events, replay
        mockMvc.perform(get("/api/stock/summary")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentPrice").value(day6Event.getNewPrice().doubleValue()))
            .andExpect(jsonPath("$.totalEntries").value(6));

        mockMvc.perform(get("/api/stock/chart?range=ALL")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(6))
            .andExpect(jsonPath("$[4].entryDate").value("2026-12-05"))
            .andExpect(jsonPath("$[4].eventCount").value(2))
            .andExpect(jsonPath("$[4].latestSequence").value(6));

        mockMvc.perform(get("/api/stock/events")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(7));

        mockMvc.perform(get("/api/stock/replay")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matches").value(true))
            .andExpect(jsonPath("$.eventCount").value(7));
    }

    @Test
    void duplicateAndConcurrentSameUserEvaluationsSerializeCleanlyOnPostgres() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-10T18:00:00Z"));
        RegisteredUser user = registerUser("pg_conc");
        UUID checkInId = commitAndSubmitToday(user.token(), "Concurrent test goal", true, "Completed work cleanly.");
        ValidatedJournalExtraction extraction = ValidatedJournalExtraction.synthetic(
            1, List.of("Work done", "Clear focus"), "Evidence in journal", false, false, List.of("work")
        );

        // Concurrent same-checkIn evaluation must produce strictly 1 event
        ExecutorService samePool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch sameLatch = new CountDownLatch(1);
            Callable<GrowthEvent> sameTask = () -> {
                sameLatch.await(5, TimeUnit.SECONDS);
                return growthLedgerService.applyDailyEvaluation(user.user().getId(), checkInId, extraction);
            };
            Future<GrowthEvent> r1 = samePool.submit(sameTask);
            Future<GrowthEvent> r2 = samePool.submit(sameTask);
            sameLatch.countDown();

            GrowthEvent first = r1.get(15, TimeUnit.SECONDS);
            GrowthEvent second = r2.get(15, TimeUnit.SECONDS);
            assertThat(second.getId()).isEqualTo(first.getId());
            assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(user.user())).hasSize(1);
        } finally {
            samePool.shutdownNow();
        }

        // Concurrent milestone + next-day daily evaluation for the SAME user serialized by PESSIMISTIC_WRITE
        TEST_INSTANT.set(Instant.parse("2026-12-11T18:00:00Z"));
        UUID day2Id = commitAndSubmitToday(user.token(), "Day 2 goal", true, "Steady progress on day 2.");
        UUID milestoneId = UUID.randomUUID();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch latch = new CountDownLatch(1);
            Callable<GrowthEvent> dailyTask = () -> {
                latch.await(5, TimeUnit.SECONDS);
                return growthLedgerService.applyDailyEvaluation(user.user().getId(), day2Id, extraction);
            };
            Callable<GrowthEvent> milestoneTask = () -> {
                latch.await(5, TimeUnit.SECONDS);
                return growthLedgerService.applyMilestoneEvent(
                    user.user().getId(),
                    milestoneId,
                    GrowthEventType.MILESTONE_COMPLETED,
                    LocalDate.of(2026, 12, 11),
                    new BigDecimal("2.0000")
                );
            };
            Future<GrowthEvent> f1 = pool.submit(dailyTask);
            Future<GrowthEvent> f2 = pool.submit(milestoneTask);
            latch.countDown();

            GrowthEvent e1 = f1.get(15, TimeUnit.SECONDS);
            GrowthEvent e2 = f2.get(15, TimeUnit.SECONDS);

            assertThat(List.of(e1.getSequenceNumber(), e2.getSequenceNumber())).containsExactlyInAnyOrder(2L, 3L);
            ReplayVerificationResponse replay = growthLedgerService.verifyReplay(user.user());
            assertThat(replay.matches()).isTrue();
            assertThat(replay.eventCount()).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rollbackLeavesEventsStateAndCheckInUnchangedOnPostgres() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-12T18:00:00Z"));
        RegisteredUser user = registerUser("pg_rb");
        UUID checkInId = commitAndSubmitToday(user.token(), "Rollback goal", true, "Testing atomic rollback.");
        ValidatedJournalExtraction extraction = ValidatedJournalExtraction.synthetic(
            2, List.of("Work done"), "Evidence present", false, false, List.of("rb")
        );

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            growthLedgerService.applyDailyEvaluation(user.user().getId(), checkInId, extraction);
            throw new IllegalStateException("Simulated crash before commit");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(user.user())).isEmpty();
        UserIndexState state = stateRepository.findById(user.user().getId()).orElseThrow();
        assertThat(state.getCurrentPrice()).isEqualByComparingTo("100.00");
        assertThat(state.getLastSequence()).isZero();
        DailyCheckIn checkIn = checkInRepository.findById(checkInId).orElseThrow();
        assertThat(checkIn.getStatus()).isEqualTo(DailyCheckInStatus.PENDING_EVALUATION);
    }

    @Test
    void dailyEvaluationOrderingAbandonAndCrossUserIsolationOnPostgres() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-13T18:00:00Z"));
        RegisteredUser alice = registerUser("pg_alice");
        RegisteredUser bob = registerUser("pg_bob");

        UUID day1Id = commitAndSubmitToday(alice.token(), "Day 1 goal", true, "Submitted day 1.");

        // Bob cannot abandon Alice's pending check-in
        mockMvc.perform(post("/api/checkins/" + day1Id + "/abandon")
                .header("Authorization", "Bearer " + bob.token()))
            .andExpect(status().isNotFound());

        // Advance to next day: Alice cannot submit Day 2 while Day 1 is still PENDING_EVALUATION
        TEST_INSTANT.set(Instant.parse("2026-12-14T18:00:00Z"));
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[]}"))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Day 2 blocked?\",\"restOrContext\":false}"))
            .andExpect(status().isConflict());

        // Abandon Day 1 -> no price change, status = ABANDONED, Day 2 submission now succeeds
        mockMvc.perform(post("/api/checkins/" + day1Id + "/abandon")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ABANDONED"));

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Day 2 unblocked\",\"restOrContext\":false}"))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING_EVALUATION"));

        // Bob remains completely isolated at 100.00 with 0 events
        mockMvc.perform(get("/api/stock/summary")
                .header("Authorization", "Bearer " + bob.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentPrice").value(100.00))
            .andExpect(jsonPath("$.totalEntries").value(0));

        mockMvc.perform(get("/api/stock/events")
                .header("Authorization", "Bearer " + bob.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));

        // Verify no endpoint accepts arbitrary client scoring inputs
        mockMvc.perform(post("/api/stock/evaluate")
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"progressAssessment\":2}"))
            .andExpect(status().isNotFound());
    }
}
