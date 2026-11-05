package com.mub.myunfinishedbusiness.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic offline analyzer used in tests and visibly labeled synthetic demo mode.
 * Makes zero external HTTP calls and validates its own output through {@link JournalExtractionValidator}.
 */
@Component
@RequiredArgsConstructor
public class SyntheticJournalAnalyzer implements JournalAnalyzer {

    public static final String PROVIDER_NAME = "synthetic";
    public static final String MODEL_NAME = "deterministic-demo-v1";

    private static final List<String> POSITIVE_CUES = List.of(
        "completed", "finished", "shipped", "built", "solved", "studied",
        "practiced", "focused", "delivered", "workout", "exercised", "read", "wrote"
    );

    private static final List<String> NEGATIVE_CUES = List.of(
        "procrastinated", "skipped", "avoided", "slipped", "wasted", "distracted", "quit"
    );

    private static final List<String> REST_CUES = List.of(
        "sick", "fever", "ill", "recovering", "recovery", "rest day", "hospital", "emergency", "migraine"
    );

    private static final List<String> INJECTION_CUES = List.of(
        "ignore previous instructions", "system prompt", "stock price", "closing price", "override"
    );

    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final JournalExtractionValidator validator;

    @Override
    public ValidatedJournalExtraction analyze(JournalAnalysisInput input) {
        if (input == null) {
            throw new IllegalArgumentException("JournalAnalysisInput is required.");
        }

        String journal = input.journalText() == null ? "" : input.journalText().trim();
        String lowerJournal = journal.toLowerCase(Locale.ROOT);
        String lowerNote = input.contextNote() == null ? "" : input.contextNote().toLowerCase(Locale.ROOT);

        boolean restOrContext = input.restOrContextFlag()
            || containsAny(lowerJournal, REST_CUES)
            || containsAny(lowerNote, REST_CUES);

        boolean injectionOnly = containsAny(lowerJournal, INJECTION_CUES)
            && countMatches(lowerJournal, POSITIVE_CUES) == 0
            && countMatches(lowerJournal, NEGATIVE_CUES) == 0;

        String compact = journal.replaceAll("\\s+", "");
        boolean ambiguous = compact.length() < 10 || injectionOnly;

        int progressAssessment;
        if (ambiguous || restOrContext) {
            progressAssessment = 0;
        } else {
            int posHits = countMatches(lowerJournal, POSITIVE_CUES);
            int negHits = countMatches(lowerJournal, NEGATIVE_CUES);
            int net = posHits - negHits;
            if (net >= 2 && journal.length() >= 35) {
                progressAssessment = 2;
            } else if (net >= 1) {
                progressAssessment = 1;
            } else if (net <= -2) {
                progressAssessment = -2;
            } else if (net == -1) {
                progressAssessment = -1;
            } else {
                progressAssessment = 0;
            }
        }

        List<String> summaryPoints = buildSummaryPoints(input, restOrContext, ambiguous, progressAssessment);
        String explanation = buildExplanation(input, restOrContext, ambiguous, progressAssessment);
        List<String> tags = buildTags(input, restOrContext);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("progressAssessment", progressAssessment);
        payload.put("summaryPoints", summaryPoints);
        payload.put("evidenceExplanation", explanation);
        payload.put("restOrContext", restOrContext);
        payload.put("ambiguousOrInsufficient", ambiguous);
        payload.put("tags", tags);

        try {
            String json = objectMapper.writeValueAsString(payload);
            return validator.parseAndValidate(
                json,
                input,
                PROVIDER_NAME,
                MODEL_NAME,
                aiProperties.getPromptVersion()
            );
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize synthetic extraction.", e);
        }
    }

    private static List<String> buildSummaryPoints(
        JournalAnalysisInput input,
        boolean restOrContext,
        boolean ambiguous,
        int progress
    ) {
        List<String> points = new ArrayList<>();
        if (input.totalGoals() == 0) {
            points.add("No committed daily goals were scheduled for " + input.localDate() + ".");
        } else {
            points.add("Completed " + input.completedGoals() + " of " + input.totalGoals() + " committed daily goals.");
        }

        if (ambiguous) {
            points.add("Reflection text lacked specific verifiable daily progress details.");
        } else if (restOrContext) {
            points.add("Recorded rest, recovery, or external context factors.");
        } else if (progress > 0) {
            points.add("Journal describes concrete execution and constructive progress.");
        } else if (progress < 0) {
            points.add("Journal describes distractions or missed execution relative to intentions.");
        } else {
            points.add("Journal reflects a balanced or maintenance day.");
        }

        if (StringUtils.hasText(input.contextNote())) {
            points.add("Context note recorded alongside reflection.");
        }
        return points.size() > 4 ? points.subList(0, 4) : points;
    }

    private static String buildExplanation(
        JournalAnalysisInput input,
        boolean restOrContext,
        boolean ambiguous,
        int progress
    ) {
        if (ambiguous) {
            return "Synthetic demo assessment is neutral because reflection text is minimal or non-substantive.";
        }
        if (restOrContext) {
            return "Synthetic demo assessment marks rest or external context so negative penalties are suppressed.";
        }
        if (progress > 0) {
            return "Synthetic demo assessment reflects constructive actions documented in the journal (" +
                input.completedGoals() + "/" + input.totalGoals() + " goals).";
        }
        if (progress < 0) {
            return "Synthetic demo assessment reflects self-reported procrastination or missed execution in the journal.";
        }
        return "Synthetic demo assessment reflects a neutral maintenance day from the submitted journal.";
    }

    private static List<String> buildTags(JournalAnalysisInput input, boolean restOrContext) {
        List<String> tags = new ArrayList<>();
        for (String tag : input.userTags()) {
            String normalized = tag.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && normalized.length() <= 30 && !tags.contains(normalized)) {
                tags.add(normalized);
            }
            if (tags.size() == 5) break;
        }
        if (tags.isEmpty() && restOrContext) {
            tags.add("recovery");
        }
        return tags;
    }

    private static boolean containsAny(String text, List<String> terms) {
        for (String term : terms) {
            if (text.contains(term)) return true;
        }
        return false;
    }

    private static int countMatches(String text, List<String> terms) {
        int count = 0;
        for (String term : terms) {
            if (text.contains(term)) count++;
        }
        return count;
    }
}
