package com.mub.myunfinishedbusiness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.entity.GrowthEvent;
import com.mub.myunfinishedbusiness.entity.GrowthEventType;
import com.mub.myunfinishedbusiness.entity.Milestone;
import com.mub.myunfinishedbusiness.entity.MilestoneStatus;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.job.EvaluationJobRunner;
import com.mub.myunfinishedbusiness.job.EvaluationJobService;
import com.mub.myunfinishedbusiness.job.MilestoneDeadlineProcessor;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.jwt.expiration-ms=604800000")
@Import(Phase6MilestoneAndExplainabilityTests.MilestoneTestConfig.class)
class Phase6MilestoneAndExplainabilityTests {

    static final AtomicReference<Instant> TEST_INSTANT =
        new AtomicReference<>(Instant.parse("2026-12-15T18:00:00Z"));

    @TestConfiguration
    static class MilestoneTestConfig {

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
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private UserIndexStateRepository userIndexStateRepository;
    @Autowired private MilestoneRepository milestoneRepository;
    @Autowired private GrowthEventRepository growthEventRepository;
    @Autowired private EvaluationJobRepository evaluationJobRepository;
    @Autowired private GrowthLedgerService growthLedgerService;
    @Autowired private MilestoneDeadlineProcessor milestoneDeadlineProcessor;
    @Autowired private EvaluationJobService evaluationJobService;
    @Autowired private EvaluationJobRunner evaluationJobRunner;

    private record RegisteredUser(User user, String token) {}

    @BeforeEach
    void resetState() {
        evaluationJobRepository.deleteAllInBatch();
        milestoneRepository.deleteAllInBatch();
        TEST_INSTANT.set(Instant.parse("2026-12-15T18:00:00Z"));
    }

    private RegisteredUser registerUser(String prefix, String timezone) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String username = prefix + "_" + suffix;
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "username": "%s",
                      "email": "%s@example.com",
                      "password": "StrongPassword123",
                      "timezone": "%s"
                    }
                    """.formatted(username, username, timezone)))
            .andExpect(status().isCreated())
            .andReturn();

        String token = objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
        User user = userRepository.findByUsername(username).orElseThrow();
        return new RegisteredUser(user, token);
    }

    private UUID createMilestone(String token, String title, String targetDate) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "%s",
                      "targetDate": "%s",
                      "isCompleted": false
                    }
                    """.formatted(title, targetDate)))
            .andExpect(status().isCreated())
            .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    @Test
    void completedOnTimeMilestoneSettlesAfterTimezoneDeadlineLocksAndNeverDuplicates() throws Exception {
        // 2026-12-15T18:00:00Z = 2026-12-15 10:00 PST (UTC-08:00)
        TEST_INSTANT.set(Instant.parse("2026-12-15T18:00:00Z"));
        RegisteredUser alice = registerUser("p6_tz", "America/Los_Angeles");
        RegisteredUser bob = registerUser("p6_other", "UTC");

        UUID mId = createMilestone(alice.token(), "Launch Milestone Beta", "2026-12-15");

        // Mark completed before PST midnight (at 2026-12-16T04:00:00Z = 2026-12-15 20:00 PST)
        TEST_INSTANT.set(Instant.parse("2026-12-16T04:00:00Z"));
        mockMvc.perform(put("/api/milestones/" + mId)
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Launch Milestone Beta",
                      "targetDate": "2026-12-15",
                      "isCompleted": true
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.completedAt").isNotEmpty())
            .andExpect(jsonPath("$.locked").value(false));

        // At 2026-12-16T07:59:00Z (23:59 PST), deadline has NOT passed yet -> no event applied yet
        TEST_INSTANT.set(Instant.parse("2026-12-16T07:59:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isZero();
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(alice.user())).isEmpty();

        // Cross 00:00 PST -> 2026-12-16T08:05:00Z -> settles once (+2.00%)
        TEST_INSTANT.set(Instant.parse("2026-12-16T08:05:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(1);

        // Repeat scheduler runs & simulated restart must NOT duplicate the milestone event
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isZero();
        growthLedgerService.applyMilestoneEvent(
            alice.user().getId(), mId, GrowthEventType.MILESTONE_COMPLETED,
            LocalDate.of(2026, 12, 15), new BigDecimal("2.0000")
        );

        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(alice.user());
        assertThat(events).hasSize(1);
        GrowthEvent settledEvent = events.get(0);
        assertThat(settledEvent.getEventType()).isEqualTo(GrowthEventType.MILESTONE_COMPLETED);
        assertThat(settledEvent.getEffectiveDate()).isEqualTo(LocalDate.of(2026, 12, 15));
        assertThat(settledEvent.getAppliedPercent()).isEqualByComparingTo("2.0000");
        assertThat(settledEvent.getNewPrice()).isEqualByComparingTo("102.00");

        // Applied milestone is strictly locked against update, excuse, cancel, or delete
        mockMvc.perform(put("/api/milestones/" + mId)
                .header("Authorization", "Bearer " + alice.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Tamper",
                      "targetDate": "2026-12-20",
                      "isCompleted": false
                    }
                    """))
            .andExpect(status().isConflict());
        mockMvc.perform(post("/api/milestones/" + mId + "/excuse")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isConflict());
        mockMvc.perform(post("/api/milestones/" + mId + "/cancel")
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/milestones/" + mId)
                .header("Authorization", "Bearer " + alice.token()))
            .andExpect(status().isConflict());

        // Cross-user isolation returns 404
        mockMvc.perform(put("/api/milestones/" + mId)
                .header("Authorization", "Bearer " + bob.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Steal\",\"targetDate\":\"2026-12-20\",\"isCompleted\":true}"))
            .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/milestones/" + mId + "/excuse")
                .header("Authorization", "Bearer " + bob.token()))
            .andExpect(status().isNotFound());
    }

    @Test
    void missedMilestoneAppliesNegativeEventOnlyWhenOptedInAndLocksAgainstRetroactiveEdits() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
        RegisteredUser optOutUser = registerUser("p6_no_pen", "UTC");
        RegisteredUser optInUser = registerUser("p6_yes_pen", "UTC");

        // Default is opted out; second user opts into -1% missed-milestone accountability
        mockMvc.perform(put("/api/auth/profile")
                .header("Authorization", "Bearer " + optInUser.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"milestonePenaltyOptIn\": true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.milestonePenaltyOptIn").value(true));

        UUID optOutId = createMilestone(optOutUser.token(), "Stretch Goal", "2026-12-15");
        UUID optInId = createMilestone(optInUser.token(), "Strict Deadline Goal", "2026-12-15");

        // Past deadline -> 2026-12-16T00:05:00Z
        TEST_INSTANT.set(Instant.parse("2026-12-16T00:05:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(2);
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isZero();

        // Opt-out user: settled as MISSED with 0 events and 100.00 price
        Milestone optOutSettled = milestoneRepository.findById(optOutId).orElseThrow();
        assertThat(optOutSettled.getStatus()).isEqualTo(MilestoneStatus.MISSED);
        assertThat(optOutSettled.getAppliedEventId()).isNull();
        assertThat(optOutSettled.isLocked()).isTrue();
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(optOutUser.user())).isEmpty();
        assertThat(userIndexStateRepository.findById(optOutUser.user().getId()).orElseThrow().getCurrentPrice())
            .isEqualByComparingTo("100.00");

        // Opt-in user: settled as MISSED with -1.00% -> 99.00
        Milestone optInSettled = milestoneRepository.findById(optInId).orElseThrow();
        assertThat(optInSettled.getStatus()).isEqualTo(MilestoneStatus.MISSED);
        assertThat(optInSettled.getAppliedEventId()).isNotNull();
        assertThat(optInSettled.getAppliedPercent()).isEqualByComparingTo("-1.0000");
        assertThat(growthEventRepository.findByUserOrderBySequenceNumberAsc(optInUser.user())).hasSize(1);
        assertThat(userIndexStateRepository.findById(optInUser.user().getId()).orElseThrow().getCurrentPrice())
            .isEqualByComparingTo("99.00");

        // Neither user can retroactively complete or delete locked MISSED milestones
        mockMvc.perform(put("/api/milestones/" + optOutId)
                .header("Authorization", "Bearer " + optOutUser.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Retroactive\",\"targetDate\":\"2026-12-15\",\"isCompleted\":true}"))
            .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/milestones/" + optInId)
                .header("Authorization", "Bearer " + optInUser.token()))
            .andExpect(status().isConflict());
    }

    @Test
    void excusedCancelledAndRescheduledMilestonesIncurZeroPenaltyAndRejectPastDates() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-15T10:00:00Z"));
        RegisteredUser user = registerUser("p6_excuse", "UTC");

        mockMvc.perform(put("/api/auth/profile")
                .header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"milestonePenaltyOptIn\": true}"))
            .andExpect(status().isOk());

        // Past targetDate rejected cleanly (400)
        mockMvc.perform(post("/api/milestones")
                .header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Past Goal\",\"targetDate\":\"2026-12-14\",\"isCompleted\":false}"))
            .andExpect(status().isBadRequest());

        UUID excusedId = createMilestone(user.token(), "Heavy Lift", "2026-12-15");
        UUID cancelledId = createMilestone(user.token(), "Dropped Scope", "2026-12-15");
        UUID rescheduledId = createMilestone(user.token(), "Moved Sprint", "2026-12-15");
        UUID lateTamperId = createMilestone(user.token(), "Missed Before Excuse", "2026-12-15");

        // Excuse & cancel & reschedule BEFORE deadline
        mockMvc.perform(post("/api/milestones/" + excusedId + "/excuse")
                .header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Unplanned outage recovery\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("EXCUSED"))
            .andExpect(jsonPath("$.excuseNote").value("Unplanned outage recovery"))
            .andExpect(jsonPath("$.locked").value(true));

        mockMvc.perform(post("/api/milestones/" + cancelledId + "/cancel")
                .header("Authorization", "Bearer " + user.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"))
            .andExpect(jsonPath("$.locked").value(true));

        mockMvc.perform(put("/api/milestones/" + rescheduledId)
                .header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Moved Sprint\",\"targetDate\":\"2026-12-17\",\"isCompleted\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.targetDate").value("2026-12-17"))
            .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Advance just past 2026-12-15 deadline BEFORE scheduler runs
        TEST_INSTANT.set(Instant.parse("2026-12-16T00:01:00Z"));
        // Post-deadline excuse / reschedule attempt on lateTamperId is blocked (409)
        mockMvc.perform(post("/api/milestones/" + lateTamperId + "/excuse")
                .header("Authorization", "Bearer " + user.token()))
            .andExpect(status().isConflict());
        mockMvc.perform(put("/api/milestones/" + lateTamperId)
                .header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Missed Before Excuse\",\"targetDate\":\"2026-12-18\",\"isCompleted\":false}"))
            .andExpect(status().isConflict());

        // Settle due milestones: only lateTamperId was due+missed; excused, cancelled, rescheduled emit 0 events
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(1);
        List<GrowthEvent> eventsAfterDay1 = growthEventRepository.findByUserOrderBySequenceNumberAsc(user.user());
        assertThat(eventsAfterDay1).hasSize(1);
        assertThat(eventsAfterDay1.get(0).getSourceId()).isEqualTo(lateTamperId);
        assertThat(eventsAfterDay1.get(0).getNewPrice()).isEqualByComparingTo("99.00");

        // Complete rescheduled goal on 2026-12-17 -> settles at +2% -> 100.98
        TEST_INSTANT.set(Instant.parse("2026-12-17T14:00:00Z"));
        mockMvc.perform(put("/api/milestones/" + rescheduledId)
                .header("Authorization", "Bearer " + user.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Moved Sprint\",\"targetDate\":\"2026-12-17\",\"isCompleted\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("COMPLETED"));

        TEST_INSTANT.set(Instant.parse("2026-12-18T00:05:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(1);
        List<GrowthEvent> allEvents = growthEventRepository.findByUserOrderBySequenceNumberAsc(user.user());
        assertThat(allEvents).hasSize(2);
        assertThat(allEvents.get(1).getNewPrice()).isEqualByComparingTo("100.98");
    }

    @Test
    void downtimeRecoveryLateMilestoneExplainabilityAndChartReplayConsistency() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-10T09:00:00Z"));
        RegisteredUser carol = registerUser("p6_replay", "UTC");

        // 1. Create a milestone due 2026-12-10 (completed) and another due 2026-12-11 (completed)
        UUID m1 = createMilestone(carol.token(), "Deliver Design Doc", "2026-12-10");
        mockMvc.perform(put("/api/milestones/" + m1)
                .header("Authorization", "Bearer " + carol.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Deliver Design Doc\",\"targetDate\":\"2026-12-10\",\"isCompleted\":true}"))
            .andExpect(status().isOk());

        UUID m2 = createMilestone(carol.token(), "Finish Code Review", "2026-12-11");
        mockMvc.perform(put("/api/milestones/" + m2)
                .header("Authorization", "Bearer " + carol.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Finish Code Review\",\"targetDate\":\"2026-12-11\",\"isCompleted\":true}"))
            .andExpect(status().isOk());

        // 2. Daily check-in evaluated on 2026-12-12 (simulate milestone scheduler having had downtime)
        TEST_INSTANT.set(Instant.parse("2026-12-12T18:00:00Z"));
        MvcResult commitRes = mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + carol.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[{\"description\":\"Goal 1\"},{\"description\":\"Goal 2\"}]}"))
            .andExpect(status().isOk())
            .andReturn();
        String goal1Id = objectMapper.readTree(commitRes.getResponse().getContentAsString())
            .get("goals").get(0).get("id").asText();

        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + carol.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "completedGoalIds": ["%s"],
                      "journalText": "Completed architecture review and implemented core tests.",
                      "restOrContext": false,
                      "tags": "focus"
                    }
                    """.formatted(goal1Id)))
            .andExpect(status().isAccepted());

        assertThat(evaluationJobRunner.runDueJobsBatch()).isEqualTo(1);

        // 3. Scheduler wakes up after downtime at 2026-12-12T20:00:00Z -> recovers both missed runs chronologically
        TEST_INSTANT.set(Instant.parse("2026-12-12T20:00:00Z"));
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isEqualTo(2);
        assertThat(milestoneDeadlineProcessor.processDueMilestones()).isZero();

        // 4. Verify events API carries explanation components, goal counts, and milestone sourceTitle
        MvcResult eventsRes = mockMvc.perform(get("/api/stock/events")
                .header("Authorization", "Bearer " + carol.token()))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode eventsJson = objectMapper.readTree(eventsRes.getResponse().getContentAsString());
        assertThat(eventsJson).hasSize(3);

        // Event 0 = Day 2026-12-12 daily evaluation
        assertThat(eventsJson.get(0).get("sequenceNumber").asLong()).isEqualTo(1L);
        assertThat(eventsJson.get(0).get("eventType").asText()).isEqualTo("DAILY_EVALUATION");
        assertThat(eventsJson.get(0).get("goalsTotal").asInt()).isEqualTo(2);
        assertThat(eventsJson.get(0).get("goalsCompleted").asInt()).isEqualTo(1);
        assertThat(eventsJson.get(0).get("progressComponent").isNumber()).isTrue();
        assertThat(eventsJson.get(0).get("baselineComponent").isNumber()).isTrue();
        assertThat(eventsJson.get(0).get("goalComponent").isNumber()).isTrue();
        assertThat(eventsJson.get(0).get("summaryPoints").size()).isBetween(2, 4);

        // Events 1 & 2 = Late recovered milestones ordered by dueAtUtc ASC with effectiveDate != appliedAt
        assertThat(eventsJson.get(1).get("sequenceNumber").asLong()).isEqualTo(2L);
        assertThat(eventsJson.get(1).get("effectiveDate").asText()).isEqualTo("2026-12-10");
        assertThat(eventsJson.get(1).get("appliedAt").asText()).startsWith("2026-12-12T20:00:00");
        assertThat(eventsJson.get(1).get("sourceTitle").asText()).isEqualTo("Deliver Design Doc");

        assertThat(eventsJson.get(2).get("sequenceNumber").asLong()).isEqualTo(3L);
        assertThat(eventsJson.get(2).get("effectiveDate").asText()).isEqualTo("2026-12-11");
        assertThat(eventsJson.get(2).get("sourceTitle").asText()).isEqualTo("Finish Code Review");

        // 5. Chart collapses non-decreasingly to 2026-12-12 without rewriting past dates
        MvcResult chartRes = mockMvc.perform(get("/api/stock/chart?range=ALL")
                .header("Authorization", "Bearer " + carol.token()))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode chartJson = objectMapper.readTree(chartRes.getResponse().getContentAsString());
        assertThat(chartJson).hasSize(1);
        assertThat(chartJson.get(0).get("entryDate").asText()).isEqualTo("2026-12-12");
        assertThat(chartJson.get(0).get("eventCount").asInt()).isEqualTo(3);

        // 6. Authoritative deterministic replay matches 100%
        mockMvc.perform(get("/api/stock/replay")
                .header("Authorization", "Bearer " + carol.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matches").value(true))
            .andExpect(jsonPath("$.eventCount").value(3));
    }

    @Test
    void concurrentDailyEvaluationAndDueMilestoneSettlementSerializeCleanly() throws Exception {
        TEST_INSTANT.set(Instant.parse("2026-12-14T10:00:00Z"));
        RegisteredUser dave = registerUser("p6_conc", "UTC");

        UUID mId = createMilestone(dave.token(), "Concurrent Milestone", "2026-12-14");
        mockMvc.perform(put("/api/milestones/" + mId)
                .header("Authorization", "Bearer " + dave.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Concurrent Milestone\",\"targetDate\":\"2026-12-14\",\"isCompleted\":true}"))
            .andExpect(status().isOk());

        // Move to next day so milestone is due AND submit today's journal check-in
        TEST_INSTANT.set(Instant.parse("2026-12-15T18:00:00Z"));
        mockMvc.perform(post("/api/checkins/today/plan/commit")
                .header("Authorization", "Bearer " + dave.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"goals\":[]}"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/checkins/today/submit")
                .header("Authorization", "Bearer " + dave.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedGoalIds\":[],\"journalText\":\"Completed full integration work.\",\"restOrContext\":false}"))
            .andExpect(status().isAccepted());

        EvaluationJobService.ClaimedEvaluationJob claim = evaluationJobService.claimNextBatch(20).stream()
            .filter(c -> c.userId().equals(dave.user().getId()))
            .findFirst()
            .orElseThrow();

        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> dailyFuture = pool.submit(() -> {
                try {
                    startGate.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                evaluationJobRunner.executeClaim(claim);
            });
            Future<Integer> milestoneFuture = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return milestoneDeadlineProcessor.processDueMilestones();
            });

            startGate.countDown();
            dailyFuture.get(10, TimeUnit.SECONDS);
            assertThat(milestoneFuture.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        List<GrowthEvent> events = growthEventRepository.findByUserOrderBySequenceNumberAsc(dave.user());
        assertThat(events).hasSize(2);
        assertThat(events).extracting(GrowthEvent::getSequenceNumber).containsExactly(1L, 2L);
        assertThat(growthLedgerService.verifyReplay(dave.user()).matches()).isTrue();
    }
}
