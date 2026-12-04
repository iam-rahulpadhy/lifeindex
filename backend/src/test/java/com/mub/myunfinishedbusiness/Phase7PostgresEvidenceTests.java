package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.job.EvaluationJobRunner;
import com.mub.myunfinishedbusiness.job.MilestoneDeadlineProcessor;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.EvaluationJobRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.repository.UserIndexStateRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import com.mub.myunfinishedbusiness.service.GrowthLedgerService;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.jwt.expiration-ms=604800000")
@Import(Phase7PostgresEvidenceTests.PgPhase7Config.class)
class Phase7PostgresEvidenceTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-15T10:00:00Z"));

    @TestConfiguration
    static class PgPhase7Config {
        @Bean
        @Primary
        Clock mutableClock() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return Clock.fixed(TEST_INSTANT.get(), zone); }
                @Override public Instant instant() { return TEST_INSTANT.get(); }
            };
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private UserIndexStateRepository userIndexStateRepository;
    @Autowired private DailyCheckInRepository checkInRepository;
    @Autowired private MilestoneRepository milestoneRepository;
    @Autowired private GrowthEventRepository growthEventRepository;
    @Autowired private EvaluationJobRepository evaluationJobRepository;
    @Autowired private EvaluationJobRunner evaluationJobRunner;
    @Autowired private MilestoneDeadlineProcessor milestoneDeadlineProcessor;
    @Autowired private GrowthLedgerService growthLedgerService;

    @BeforeEach
    void reset() {
        evaluationJobRepository.deleteAllInBatch();
        milestoneRepository.deleteAllInBatch();
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
    }

    @Test
    void postgresConcurrentDuplicatePreventionReplayAndForeignKeySafeAccountErasure() throws Exception {
        String username = "p7pg_" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult reg = mockMvc.perform(post("/api/auth/register")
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
        String token = objectMapper.readTree(reg.getResponse().getContentAsString()).get("token").asText();
        User user = userRepository.findByUsername(username).orElseThrow();
        UUID userId = user.getId();

        // 1. 8 concurrent submissions on real Postgres -> 1 accepted (202), 7 conflicts (409)
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"Postgres concurrency\"}]}"))
            .andExpect(status().isOk());

        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        int accepted = 0;
        int conflicts = 0;
        try {
            List<Future<Integer>> results = new ArrayList<>();
            Callable<Integer> task = () -> {
                gate.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/checkins/today/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completedGoalIds\":[],\"journalText\":\"PostgreSQL race evidence test.\",\"restOrContext\":false}"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            };
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(task));
            }
            gate.countDown();
            for (Future<Integer> fut : results) {
                int code = fut.get(15, TimeUnit.SECONDS);
                if (code == 202) accepted++;
                else if (code == 409) conflicts++;
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(accepted).isEqualTo(1);
        assertThat(conflicts).isEqualTo(7);
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        // 2. Settled milestone + replay verification
        mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"PG Milestone\",\"targetDate\":\"2026-12-15\",\"isCompleted\":true}"))
            .andExpect(status().isCreated());
        TEST_INSTANT.set(Instant.parse("2026-12-16T01:00:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(1);

        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);
        assertThat(events).hasSize(2);
        assertThat(growthLedgerService.verifyReplay(user).matches()).isTrue();

        // 3. Account deletion removes linked jobs, milestones, check-ins, events, state, and user cleanly
        mockMvc.perform(delete("/api/users/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isNoContent());
        assertThat(userRepository.findById(userId)).isEmpty();
        assertThat(userIndexStateRepository.findById(userId)).isEmpty();
        assertThat(milestoneRepository.findAll()).noneMatch(m -> m.getUser().getId().equals(userId));
        assertThat(evaluationJobRepository.findAll()).noneMatch(j -> j.getUserId().equals(userId));
        assertThat(checkInRepository.findAll()).noneMatch(c -> c.getUser().getId().equals(userId));
        assertThat(growthEventRepository.findAll()).noneMatch(e -> e.getUser().getId().equals(userId));
    }
}
