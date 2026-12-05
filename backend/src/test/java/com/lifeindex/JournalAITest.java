package com.lifeindex;

import com.fasterxml.jackson.databind.ObjectMapper;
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
    @Test void validStructuredResponse() throws Exception {
        var result = ai.validate(json.readTree("""
            {"assessment":2,"ambiguous":false,"summary":["Completed a goal."],"explanation":"Concrete progress reported."}
            """));
        assertEquals(2, result.assessment());
    }
    @Test void invalidResponseIsRejected() throws Exception {
        for (String assessment : List.of("3", "1.5", "\"2\"")) {
            var value = json.readTree("{\"assessment\":" + assessment + ",\"ambiguous\":false,\"summary\":[\"test\"],\"explanation\":\"test\"}");
            assertThrows(ResponseStatusException.class, () -> ai.validate(value));
        }
    }
    @Test void externalModeRequiresConsent() {
        var gemini = new JournalAI(json, "gemini", "", "");
        assertThrows(ResponseStatusException.class, () -> gemini.evaluate("test", "", List.of(), false, false));
    }
}
