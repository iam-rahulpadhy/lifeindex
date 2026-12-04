package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.ai.AiProperties;
import com.mub.myunfinishedbusiness.ai.GeminiJournalAnalyzer;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisException;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisInput;
import com.mub.myunfinishedbusiness.ai.JournalExtractionValidator;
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
import com.mub.myunfinishedbusiness.scoring.ScoringEngine;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import com.mub.myunfinishedbusiness.service.GrowthLedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "app.jwt.expiration-ms=604800000",
    "app.demo.enabled=true",
    "app.demo.max-sessions-per-ip=50"
})
@Import(Phase7EvidenceAndSandboxTests.Phase7TestConfig.class)
class Phase7EvidenceAndSandboxTests {

    private static final Logger log = LoggerFactory.getLogger(Phase7EvidenceAndSandboxTests.class);

    static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-15T10:00:00Z"));
    static final AtomicInteger GEMINI_SPY_CALLS = new AtomicInteger(0);

    @TestConfiguration
    static class Phase7TestConfig {

        @Bean
        @Primary
        Clock mutableClock() {
            return new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return Clock.fixed(TEST_INSTANT.get(), zone); }
                @Override public Instant instant() { return TEST_INSTANT.get(); }
            };
        }

        @Bean
        @Primary
        GeminiJournalAnalyzer spyGeminiAnalyzer(
            AiProperties aiProperties,
            ObjectMapper objectMapper,
            JournalExtractionValidator validator
        ) {
            return new GeminiJournalAnalyzer(aiProperties, objectMapper, validator) {
                @Override
                public ValidatedJournalExtraction analyze(JournalAnalysisInput input) {
                    GEMINI_SPY_CALLS.incrementAndGet();
                    return super.analyze(input);
                }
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
    @Autowired private JournalExtractionValidator extractionValidator;
    @Autowired private AiProperties aiProperties;

    @BeforeEach
    void resetState() {
        evaluationJobRepository.deleteAllInBatch();
        milestoneRepository.deleteAllInBatch();
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
        GEMINI_SPY_CALLS.set(0);
    }

    @Test
    void isolatedPublicDemoSandboxUsesSyntheticOfflineModeNeverExternalAiAndSupportsReset() throws Exception {
        MvcResult demoRes1 = mockMvc.perform(post("/api/auth/demo")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"timezone\":\"UTC\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.demoAccount").value(true))
            .andExpect(jsonPath("$.aiAnalysisOptIn").value(false))
            .andReturn();

        JsonNode demoJson1 = objectMapper.readTree(demoRes1.getResponse().getContentAsString());
        String demo1Token = demoJson1.get("token").asText();
        String demo1Username = demoJson1.get("username").asText();
        assertThat(demo1Username).startsWith("demo_");

        // Second visitor gets a strictly separate sandbox account
        MvcResult demoRes2 = mockMvc.perform(post("/api/auth/demo")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"timezone\":\"UTC\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.demoAccount").value(true))
            .andReturn();
        String demo2Token = objectMapper.readTree(demoRes2.getResponse().getContentAsString()).get("token").asText();
        String demo2Username = objectMapper.readTree(demoRes2.getResponse().getContentAsString()).get("username").asText();
        assertThat(demo2Username).isNotEqualTo(demo1Username);

        // Seeded workspace passes replay cleanly (4 daily + 1 milestone = 5 events)
        mockMvc.perform(get("/api/stock/replay").header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matches").value(true))
            .andExpect(jsonPath("$.eventCount").value(5));

        // Demo user cannot enable external AI opt-in (409)
        mockMvc.perform(put("/api/auth/profile")
                .header("Authorization", "Bearer " + demo1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"aiAnalysisOptIn\": true}"))
            .andExpect(status().isConflict());

        // Commit today's pre-seeded draft and submit while global AI mode is temporarily forced to gemini
        MvcResult todayRes = mockMvc.perform(get("/api/checkins/today").header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PLAN_DRAFT"))
            .andReturn();
        JsonNode todayJson = objectMapper.readTree(todayRes.getResponse().getContentAsString());
        String demo1TodayId = todayJson.get("id").asText();
        String firstGoalId = todayJson.get("goals").get(0).get("id").asText();

        // Cross-session isolation: demo2 cannot access demo1's check-in
        mockMvc.perform(get("/api/checkins/" + demo1TodayId)
                .header("Authorization", "Bearer " + demo2Token))
            .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + demo1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s"],
                      "journalText": "Implemented synthetic verification test cleanly.",
                      "restOrContext": false,
                      "tags": "demo"
                    }
                    """.formatted(firstGoalId)))
            .andExpect(status().isAccepted());

        String previousMode = aiProperties.getMode();
        aiProperties.setMode("gemini");
        try {
            assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);
        } finally {
            aiProperties.setMode(previousMode);
        }
        assertThat(GEMINI_SPY_CALLS.get()).isZero();

        mockMvc.perform(get("/api/stock/replay").header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matches").value(true))
            .andExpect(jsonPath("$.eventCount").value(6));

        // Reset sandbox restores cleanly to 5 seed events + open PLAN_DRAFT
        mockMvc.perform(post("/api/auth/demo/reset")
                .header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.demoAccount").value(true));

        mockMvc.perform(get("/api/stock/replay").header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matches").value(true))
            .andExpect(jsonPath("$.eventCount").value(5));
        mockMvc.perform(get("/api/checkins/today").header("Authorization", "Bearer " + demo1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PLAN_DRAFT"));
    }

    @Test
    void userDataExportAndCascadeAccountDeletionWorkAcrossEvaluatedEventsAndSettledMilestones() throws Exception {
        String username = "privacy_" + UUID.randomUUID().toString().substring(0, 8);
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

        // Real user cannot reset via demo endpoint
        mockMvc.perform(post("/api/auth/demo/reset").header("Authorization", "Bearer " + token))
            .andExpect(status().isForbidden());

        // Create and settle milestone + evaluated check-in (both FK-linked to growth_event!)
        MvcResult mRes = mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Export Test Milestone\",\"targetDate\":\"2026-12-15\",\"isCompleted\":true}"))
            .andExpect(status().isCreated())
            .andReturn();
        String mId = objectMapper.readTree(mRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"Finish export feature\"}]}"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Built export and delete endpoints.\",\"restOrContext\":false}"))
            .andExpect(status().isAccepted());
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        TEST_INSTANT.set(Instant.parse("2026-12-16T01:00:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(1);

        // Export contains user records + privacy notice, never exposes passwordHash
        MvcResult exportRes = mockMvc.perform(get("/api/users/me/export")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.profile.username").value(username))
            .andExpect(jsonPath("$.profile.passwordHash").doesNotExist())
            .andExpect(jsonPath("$.checkIns.length()").value(1))
            .andExpect(jsonPath("$.milestones.length()").value(1))
            .andExpect(jsonPath("$.growthEvents.length()").value(2))
            .andExpect(jsonPath("$.privacyAndRetentionNotice").isNotEmpty())
            .andReturn();
        assertThat(objectMapper.readTree(exportRes.getResponse().getContentAsString()).get("milestones").get(0).get("id").asText())
            .isEqualTo(mId);

        // Cascade deletion succeeds cleanly with zero FK violations
        mockMvc.perform(delete("/api/users/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isNoContent());

        assertThat(userRepository.findById(userId)).isEmpty();
        assertThat(userIndexStateRepository.findById(userId)).isEmpty();
        assertThat(milestoneRepository.findAll()).noneMatch(m -> m.getUser().getId().equals(userId));
        assertThat(evaluationJobRepository.findAll()).noneMatch(j -> j.getUserId().equals(userId));
        assertThat(growthEventRepository.findAll()).noneMatch(e -> e.getUser().getId().equals(userId));
        assertThat(checkInRepository.findAll()).noneMatch(c -> c.getUser().getId().equals(userId));
    }

    @Test
    void reproducibleVerificationSuiteMeasuresSyntheticSchemaValidationConcurrentDuplicatesAndReplay() throws Exception {
        // 1. Concurrent duplicate submission prevention (8 threads -> 1 accepted, 7 rejected, 1 ledger event)
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = "evidence_" + suffix;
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

        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"Verify concurrency\"}]}"))
            .andExpect(status().isOk());

        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        int acceptedCount = 0;
        int conflictCount = 0;
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            Callable<Integer> submitTask = () -> {
                gate.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/checkins/today/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completedGoalIds\":[],\"journalText\":\"Concurrent race verification.\",\"restOrContext\":false}"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            };
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(submitTask));
            }
            gate.countDown();
            for (Future<Integer> f : futures) {
                int code = f.get(15, TimeUnit.SECONDS);
                if (code == 202) acceptedCount++;
                else if (code == 409) conflictCount++;
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(acceptedCount).isEqualTo(1);
        assertThat(conflictCount).isEqualTo(7);
        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(user)).hasSize(1);

        // 2. Multi-day replay consistency across 5 additional days + 1 milestone completion = 7 total events
        for (int day = 1; day <= 5; day++) {
            TEST_INSTANT.set(Instant.parse("2026-12-" + (15 + day) + "T18:00:00Z"));
            mockMvc.perform(post("/api/checkins/today/plan/commit")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(day == 3 ? "{\"goals\":[]}" : "{\"goals\":[{\"description\":\"Daily task " + day + "\"}]}"))
                .andExpect(status().isOk());
            mockMvc.perform(post("/api/checkins/today/submit")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {
                          "completedGoalIds": [],
                          "journalText": "Synthetic progress report day %d with clear completion evidence.",
                          "restOrContext": %s,
                          "tags": "evidence"
                        }
                        """.formatted(day, day == 2)))
                .andExpect(status().isAccepted());
            assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);
        }

        // Add + settle 1 completed milestone (effectiveDate = 2026-12-21, settled on 2026-12-22)
        TEST_INSTANT.set(Instant.parse("2026-12-21T10:00:00Z"));
        mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Phase 7 Milestone\",\"targetDate\":\"2026-12-21\",\"isCompleted\":true}"))
            .andExpect(status().isCreated());
        TEST_INSTANT.set(Instant.parse("2026-12-22T01:00:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(1);

        List<GrowthEvent> allEvents = growthEventRepository.findByUserOrderBySequenceNumberAsc(user);
        assertThat(allEvents).hasSize(7);
        var replay = growthLedgerService.verifyReplay(user);
        assertThat(replay.matches()).isTrue();
        assertThat(replay.eventCount()).isEqualTo(7);

        // 3. Synthetic schema validation dataset (N = 8: 2 valid, 6 invalid/adversarial rejected)
        JournalAnalysisInput sample = new JournalAnalysisInput(
            LocalDate.of(2026, 12, 15),
            "Completed integration tests and wrote deployment documentation cleanly.",
            2,
            2,
            List.of("Finish tests", "Document deployment"),
            false,
            "",
            List.of("engineering")
        );
        List<String> validPayloads = List.of(
            """
            {"progressAssessment":2,"summaryPoints":["Finished integration tests","Wrote deployment guide"],"evidenceExplanation":"Completed committed engineering goals.","restOrContext":false,"ambiguousOrInsufficient":false,"tags":["engineering"]}
            """,
            """
            {"progressAssessment":0,"summaryPoints":["Rested for recovery","Logged health context"],"evidenceExplanation":"Appropriate recovery day noted in journal.","restOrContext":true,"ambiguousOrInsufficient":false,"tags":["rest"]}
            """
        );
        List<String> invalidPayloads = List.of(
            "{malformed json",
            """
            {"progressAssessment":"2","summaryPoints":["A","B"],"evidenceExplanation":"Test.","restOrContext":false,"ambiguousOrInsufficient":false}
            """,
            """
            {"progressAssessment":3,"summaryPoints":["A","B"],"evidenceExplanation":"Test.","restOrContext":false,"ambiguousOrInsufficient":false}
            """,
            """
            {"progressAssessment":1,"summaryPoints":["A","B"],"evidenceExplanation":"Test.","restOrContext":false,"ambiguousOrInsufficient":false,"stockPrice":150.00}
            """,
            """
            {"progressAssessment":-1,"summaryPoints":["A","B"],"evidenceExplanation":"Indicates clinical depression.","restOrContext":false,"ambiguousOrInsufficient":false}
            """,
            """
            {"progressAssessment":2,"summaryPoints":["A","B"],"evidenceExplanation":"Unclear entry.","restOrContext":false,"ambiguousOrInsufficient":true}
            """
        );

        int validAccepted = 0;
        for (String payload : validPayloads) {
            ValidatedJournalExtraction ex = extractionValidator.parseAndValidate(
                payload, sample, "synthetic-test", ScoringEngine.VERSION_V1, "journal-extract-v1"
            );
            assertThat(ex).isNotNull();
            validAccepted++;
        }

        int invalidRejected = 0;
        for (String badPayload : invalidPayloads) {
            assertThatThrownBy(() -> extractionValidator.parseAndValidate(
                badPayload, sample, "synthetic-test", ScoringEngine.VERSION_V1, "journal-extract-v1"
            )).isInstanceOf(JournalAnalysisException.class);
            invalidRejected++;
        }

        assertThat(validAccepted).isEqualTo(2);
        assertThat(invalidRejected).isEqualTo(6);
        log.info(
            "PHASE7_EVIDENCE_SUMMARY: concurrentAccepted={}/8, replayMatches={}, replayEvents={}, schemaValidAccepted={}/2, schemaInvalidRejected={}/6",
            acceptedCount, replay.matches(), replay.eventCount(), validAccepted, invalidRejected
        );
    }
}
