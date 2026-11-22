package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.job.EvaluationJobRunner;
import com.mub.myunfinishedbusiness.job.EvaluationJobService;
import com.mub.myunfinishedbusiness.job.MilestoneDeadlineProcessor;
import com.mub.myunfinishedbusiness.repository.EvaluationJobRepository;
import com.mub.myunfinishedbusiness.repository.GrowthEventRepository;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.jwt.expiration-ms=604800000")
@Import(Phase6MilestonePostgresTests.PgMilestoneTestConfig.class)
class Phase6MilestonePostgresTests {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-14T10:00:00Z"));

    @TestConfiguration
    static class PgMilestoneTestConfig {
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
    @Autowired private MilestoneRepository milestoneRepository;
    @Autowired private GrowthEventRepository growthEventRepository;
    @Autowired private EvaluationJobRepository evaluationJobRepository;
    @Autowired private GrowthLedgerService growthLedgerService;
    @Autowired private MilestoneDeadlineProcessor milestoneDeadlineProcessor;
    @Autowired private EvaluationJobService evaluationJobService;
    @Autowired private EvaluationJobRunner evaluationJobRunner;

    @BeforeEach
    void reset() {
        evaluationJobRepository.deleteAllInBatch();
        milestoneRepository.deleteAllInBatch();
        TEST_INSTANT.set(Instant.parse("2026-12-14T10:00:00Z"));
    }

    @Test
    void concurrentMilestoneAndDailyEvaluationAndRepeatSchedulerSerializeOnPostgres() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "p6pg_" + suffix;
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

        MvcResult mRes = mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"PG Milestone\",\"targetDate\":\"2026-12-14\",\"isCompleted\":false}"))
            .andExpect(status().isCreated())
            .andReturn();
        String mId = objectMapper.readTree(mRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(put("/api/milestones/" + mId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"PG Milestone\",\"targetDate\":\"2026-12-14\",\"isCompleted\":true}"))
            .andExpect(status().isOk());

        TEST_INSTANT.set(Instant.parse("2026-12-15T18:00:00Z"));
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[]}"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Solid focus and testing.\",\"restOrContext\":false}"))
            .andExpect(status().isAccepted());

        EvaluationJobService.ClaimedEvaluationJob claim = evaluationJobService.claimNextBatch(20).stream()
            .filter(c -> c.userId().equals(user.getId()))
            .findFirst()
            .orElseThrow();

        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            Future<?> daily = pool.submit(() -> {
                try { gate.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                evaluationJobRunner.executeClaim(claim);
            });
            Future<Integer> msWorker1 = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return milestoneDeadlineProcessor.processDueMilestones();
            });
            Future<Integer> msWorker2 = pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return milestoneDeadlineProcessor.processDueMilestones();
            });

            gate.countDown();
            daily.get(15, TimeUnit.SECONDS);
            int totalSettled = msWorker1.get(15, TimeUnit.SECONDS) + msWorker2.get(15, TimeUnit.SECONDS);
            assertThat(totalSettled).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);
        assertThat(events).hasSize(2);
        assertThat(events).extracting(GrowthEvent::getSequenceNumber).containsExactly(1L, 2L);
        assertThat(growthLedgerService.verifyReplay(user).matches()).isTrue();
    }
}
