package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.repository.DailyCheckInRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase2CheckInWorkflowTests {

    private static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-15T22:30:00Z"));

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
    private UserRepository userRepository;

    @Autowired
    private DailyCheckInRepository checkInRepository;

    private String registerUser(String prefix, String timezone) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = prefix + "_" + suffix;
        String body = """
            {
              "username": "%s",
              "email": "%s@example.com",
              "displayName": "Test User",
              "timezone": "%s",
              "password": "StrongPassword123"
            }
            """.formatted(username, username, timezone);

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.timezone").value(timezone))
            .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void fullMorningToEveningFlowLocksPlanAndSnapshotWithoutFakePriceMovement() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T14:00:00Z"));
        String token = registerUser("flow", "UTC");

        // Initial unpersisted draft for server date
        mockMvc.perform(get("/api/checkins/today")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.localDate").value("2026-12-15"))
            .andExpect(jsonPath("$.status").value("PLAN_DRAFT"))
            .andExpect(jsonPath("$.persisted").value(false));

        // Cannot save evening reflection before plan commit
        mockMvc.perform(put("/api/checkins/today/evening")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Early\",\"restOrContext\":false}"))
            .andExpect(status().isConflict());

        // Save draft plan with 2 goals -> stable IDs created
        MvcResult draft1 = mockMvc.perform(put("/api/checkins/today/plan")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "goals": [
                        {"description": "Deep work 90m"},
                        {"description": "Evening run"}
                      ]
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PLAN_DRAFT"))
            .andExpect(jsonPath("$.goals.length()").value(2))
            .andReturn();

        JsonNode draft1Json = objectMapper.readTree(draft1.getResponse().getContentAsString());
        String goal1Id = draft1Json.get("goals").get(0).get("id").asText();

        // Edit draft: keep goal1 ID (updated text), drop goal2, add goal3
        MvcResult draft2 = mockMvc.perform(put("/api/checkins/today/plan")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "goals": [
                        {"id": "%s", "description": "Deep work 2h"},
                        {"description": "Read 20 pages"}
                      ]
                    }
                    """.formatted(goal1Id)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.goals.length()").value(2))
            .andExpect(jsonPath("$.goals[0].id").value(goal1Id))
            .andExpect(jsonPath("$.goals[0].description").value("Deep work 2h"))
            .andReturn();

        String goal3Id = objectMapper.readTree(draft2.getResponse().getContentAsString())
            .get("goals").get(1).get("id").asText();
        assertThat(goal3Id).isNotEqualTo(goal1Id);

        // Commit morning plan
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PLAN_COMMITTED"))
            .andExpect(jsonPath("$.planCommittedAt").isNotEmpty());

        // Attempt to edit locked plan fails with 409 Conflict
        mockMvc.perform(put("/api/checkins/today/plan")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"Tampered goal\"}]}"))
            .andExpect(status().isConflict());

        // Attempt to re-commit fails with 409 Conflict
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isConflict());

        // Unknown goal ID in evening reflection is rejected
        mockMvc.perform(put("/api/checkins/today/evening")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s"],
                      "journalText": "Draft note",
                      "restOrContext": false
                    }
                    """.formatted(UUID.randomUUID())))
            .andExpect(status().isBadRequest());

        // Save evening draft with partial journal & goal completion
        mockMvc.perform(put("/api/checkins/today/evening")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s"],
                      "journalText": "",
                      "restOrContext": true,
                      "contextNote": "Recovering from mild cold",
                      "tags": "focus, recovery"
                    }
                    """.formatted(goal1Id)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PLAN_COMMITTED"))
            .andExpect(jsonPath("$.goals[0].completed").value(true))
            .andExpect(jsonPath("$.goals[1].completed").value(false))
            .andExpect(jsonPath("$.restOrContext").value(true))
            .andExpect(jsonPath("$.tags").value("focus,recovery"));

        // Final submit requires non-blank journal text
        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isBadRequest());

        // Submit final evening reflection -> locks snapshot as PENDING_EVALUATION
        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s"],
                      "journalText": "Finished deep work block and rested appropriately.",
                      "restOrContext": true,
                      "contextNote": "Recovering from mild cold",
                      "tags": "focus, recovery"
                    }
                    """.formatted(goal1Id)))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING_EVALUATION"))
            .andExpect(jsonPath("$.submittedAt").isNotEmpty())
            .andExpect(jsonPath("$.evaluationStateLabel").value("Queued for Evaluation — Index Unchanged"))
            .andExpect(jsonPath("$.evaluationJob.status").value("PENDING"));

        // Attempt to edit or duplicate submit after lock fails with 409
        mockMvc.perform(put("/api/checkins/today/evening")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s", "%s"],
                      "journalText": "Attempted post-submit mutation",
                      "restOrContext": false
                    }
                    """.formatted(goal1Id, goal3Id)))
            .andExpect(status().isConflict());

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isConflict());

        // Stock summary MUST remain at 100.00 (no fake price movement)
        mockMvc.perform(get("/api/stock/summary")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentPrice").value(100.00))
            .andExpect(jsonPath("$.totalEntries").value(0));
    }

    @Test
    void emptyNoGoalsPlanAndRestContextAreAllowedWithoutPenalty() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
        String token = registerUser("emptyplan", "UTC");

        // Commit explicit empty plan
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\": []}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PLAN_COMMITTED"))
            .andExpect(jsonPath("$.goals.length()").value(0));

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": [],
                      "journalText": "Scheduled rest day; walked outdoors.",
                      "restOrContext": true,
                      "contextNote": "Planned recovery day",
                      "tags": "rest"
                    }
                    """))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING_EVALUATION"))
            .andExpect(jsonPath("$.goals.length()").value(0));
    }

    @Test
    void clientCannotSupplyScorePriceUserIdOrLocalDateOverride() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
        String token = registerUser("tamper", "UTC");

        mockMvc.perform(put("/api/checkins/today/plan")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[],\"closingPrice\":150.00}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Ok\",\"restOrContext\":false,\"score\":2,\"localDate\":\"2099-01-01\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void crossUserCheckInAccessIsDenied() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
        String tokenA = registerUser("owner", "UTC");
        String tokenB = registerUser("other", "UTC");

        MvcResult created = mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"Private goal\"}]}"))
            .andExpect(status().isOk())
            .andReturn();

        String checkInId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(get("/api/checkins/" + checkInId)
                .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/checkins")
                .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void timezoneBoundariesDetermineServerLocalDateAndRejectBackwardRollback() throws Exception {
        // 2026-12-15T22:30:00Z -> New York is 2026-12-15 17:30, Tokyo is 2026-12-16 07:30
        TEST_INSTANT.set(Instant.parse("2026-12-15T22:30:00Z"));

        String nyToken = registerUser("nyuser", "America/New_York");
        String tokyoToken = registerUser("tyouser", "Asia/Tokyo");

        mockMvc.perform(get("/api/checkins/today")
                .header("Authorization", "Bearer " + nyToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.localDate").value("2026-12-15"))
            .andExpect(jsonPath("$.timezone").value("America/New_York"));

        mockMvc.perform(get("/api/checkins/today")
                .header("Authorization", "Bearer " + tokyoToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.localDate").value("2026-12-16"))
            .andExpect(jsonPath("$.timezone").value("Asia/Tokyo"));

        // Invalid timezone is rejected
        mockMvc.perform(put("/api/auth/profile")
                .header("Authorization", "Bearer " + tokyoToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"timezone\":\"Invalid/Zone\"}"))
            .andExpect(status().isBadRequest());

        // Commit Tokyo 2026-12-16 plan, then attempt rolling back timezone to America/New_York (2026-12-15)
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + tokyoToken))
            .andExpect(status().isOk());

        mockMvc.perform(put("/api/auth/profile")
                .header("Authorization", "Bearer " + tokyoToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"timezone\":\"America/New_York\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void concurrentPlanCommitAndDoubleSubmissionAllowOnlyOneWinner() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T12:00:00Z"));
        String token = registerUser("concurrent", "UTC");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Concurrent plan commit on empty DB row
            CountDownLatch commitLatch = new CountDownLatch(1);
            Callable<Integer> commitTask = () -> {
                commitLatch.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/checkins/today/plan/commit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goals\":[{\"description\":\"Single commit\"}]}"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            };
            Future<Integer> c1 = pool.submit(commitTask);
            Future<Integer> c2 = pool.submit(commitTask);
            commitLatch.countDown();

            List<Integer> commitStatuses = List.of(c1.get(10, TimeUnit.SECONDS), c2.get(10, TimeUnit.SECONDS));
            assertThat(commitStatuses).containsExactlyInAnyOrder(200, 409);

            // Concurrent evening submit on committed check-in
            CountDownLatch submitLatch = new CountDownLatch(1);
            Callable<Integer> submitTask = () -> {
                submitLatch.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/checkins/today/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "completedGoalIds": [],
                              "journalText": "Concurrent submit test.",
                              "restOrContext": false
                            }
                            """))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            };
            Future<Integer> s1 = pool.submit(submitTask);
            Future<Integer> s2 = pool.submit(submitTask);
            submitLatch.countDown();

            List<Integer> submitStatuses = new ArrayList<>();
            submitStatuses.add(s1.get(10, TimeUnit.SECONDS));
            submitStatuses.add(s2.get(10, TimeUnit.SECONDS));
            assertThat(submitStatuses).containsExactlyInAnyOrder(202, 409);

            // Strictly one row exists for this user
            long checkInCount = checkInRepository.findByUserOrderByLocalDateDesc(
                userRepository.findAll().stream()
                    .filter(u -> u.getUsername().startsWith("concurrent_"))
                    .findFirst()
                    .orElseThrow()
            ).size();
            assertThat(checkInCount).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}
