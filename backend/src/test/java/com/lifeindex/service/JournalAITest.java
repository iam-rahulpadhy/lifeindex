package com.lifeindex.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lifeindex.model.Goal;
import com.lifeindex.engine.Scoring;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class JournalAITest {
    private final ObjectMapper json = new ObjectMapper();
    private final JournalAI ai = new JournalAI(json, "synthetic", "", "");

    @Test void offlineModeNeverNeedsApiKey() {
        var result = ai.evaluate("Fictional reflection", "", List.of(), false, false);
        assertEquals("synthetic", result.provider());
        assertEquals(0, result.assessment());
    }
    @Test void oldAndNewGoalSnapshotsRoundTrip() throws Exception {
        var old = json.readValue("{\"id\":\"g\",\"position\":1,\"description\":\"Study\",\"completed\":true}", Goal.class);
        assertEquals(100, old.progressPercent().intValue());
        var missed = json.readValue("{\"id\":\"g\",\"position\":1,\"description\":\"Study\",\"completed\":false}", Goal.class);
        assertEquals(0, missed.progressPercent().intValue());
        assertFalse(missed.progressReported());
        assertTrue(missed.withProgress(0).progressReported());
        assertFalse(missed.withProgress(null).progressReported());
        var partial = new Goal("g", 1, "Study", false, 80);
        assertEquals(partial, json.readValue(json.writeValueAsString(partial), Goal.class));
        assertEquals(List.of(80), ai.evaluate("Fictional reflection", "", List.of(partial), false, false).goalProgress());
        assertEquals(List.of(-1, 0), ai.evaluate("Fictional reflection", "", List.of(missed, missed.withProgress(0)), false, false).goalProgress());
    }
    @Test void validStructuredResponse() throws Exception {
        var result = ai.validate(json.readTree("""
            {"assessment":2,"ambiguous":false,"summary":["Completed a goal."],"explanation":"Concrete progress reported.","goalProgress":[]}
            """), 0);
        assertEquals(2, result.assessment());
    }
    @Test void invalidResponseIsRejected() throws Exception {
        for (String assessment : List.of("3", "1.5", "\"2\"")) {
            var value = json.readTree("{\"assessment\":" + assessment + ",\"ambiguous\":false,\"summary\":[\"test\"],\"explanation\":\"test\",\"goalProgress\":[]}");
            assertThrows(ResponseStatusException.class, () -> ai.validate(value, 0));
        }
    }
    @Test void parsesCompletedResponseIgnoringThoughtParts() throws Exception {
        var candidate = json.createObjectNode();
        candidate.put("finishReason", "STOP");
        var parts = candidate.putObject("content").putArray("parts");
        parts.addObject().put("thought", true).put("text", "Internal reasoning");
        parts.addObject().put("text", "{\"assessment\":-1,\"ambiguous\":false,\"summary\":[\"Reported procrastination.\"],\"explanation\":\"An intention was neglected.\",\"goalProgress\":[]}");
        var response = json.createObjectNode();
        response.putArray("candidates").add(candidate);
        assertEquals(-1, ai.parseResponse(response, 0).assessment());
        candidate.put("finishReason", "MAX_TOKENS");
        assertThrows(ResponseStatusException.class, () -> ai.parseResponse(response, 0));
    }
    @Test void eightOfTenHoursProducesPositiveMovement() throws Exception {
        var analysis = ai.validate(json.readTree("""
            {"assessment":2,"ambiguous":false,"summary":["Studied for 8 hours."],"explanation":"Substantial progress toward the 10-hour goal.","goalProgress":[80]}
            """), 1);
        var goal = new Goal("g", 1, "Study for 10 hours", false, 0, false);
        assertFalse(goal.progressReported());
        var confirmed = goal.withProgress(analysis.goalProgress().getFirst());
        assertTrue(confirmed.progressReported());
        assertEquals(80, confirmed.progressPercent().intValue());
        assertEquals(new BigDecimal("101.60"), Scoring.calculate(new BigDecimal("100.00"), analysis.assessment(), false, false,
            List.of(confirmed.progressPercent()), List.of()).next());
        assertEquals(75, confirmed.withProgress(75).progressPercent().intValue());
    }
    @Test void goalSuggestionsMustMatchPlanAndHaveValidIntegerValues() throws Exception {
        for (String values : List.of("[]", "[80,0]", "[101]", "[-2]", "[80.5]", "[\"80\"]", "[null]")) {
            var value = json.readTree("{\"assessment\":2,\"ambiguous\":false,\"summary\":[\"test\"],\"explanation\":\"test\",\"goalProgress\":" + values + "}");
            assertThrows(ResponseStatusException.class, () -> ai.validate(value, 1));
        }
        var unknown = ai.validate(json.readTree("""
            {"assessment":0,"ambiguous":true,"summary":["No evidence."],"explanation":"Progress is unknown.","goalProgress":[-1]}
            """), 1);
        assertEquals(List.of(-1), unknown.goalProgress());
    }
    @Test void externalModeRequiresConsent() {
        var gemini = new JournalAI(json, "gemini", "", "");
        assertThrows(ResponseStatusException.class, () -> gemini.evaluate("test", "", List.of(), false, false));
    }
}
