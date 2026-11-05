package com.mub.myunfinishedbusiness.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisException.ErrorCode;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisException.FailureType;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates untrusted LLM JSON payloads against LifeIndex's strict extraction contract:
 * - Rejects malformed JSON, non-object roots, type coercion, extra keys, and forbidden fields.
 * - Enforces schema bounds (progress [-2, +2], 2..4 summary points, grounded explanation).
 * - Rejects clinical diagnoses and ungrounded non-zero assessments.
 */
@Component
@RequiredArgsConstructor
public class JournalExtractionValidator {

    private static final Set<String> ALLOWED_KEYS = Set.of(
        "progressAssessment",
        "summaryPoints",
        "evidenceExplanation",
        "restOrContext",
        "ambiguousOrInsufficient",
        "tags"
    );

    private static final Set<String> FORBIDDEN_KEYS_LOWER = Set.of(
        "stockprice", "closingprice", "price", "newprice", "pricedelta", "oldprice",
        "appliedpercent", "percentagechange", "score", "baseline",
        "goalcompletion", "completedgoals", "goalscompleted", "goalstotal", "goalsnapshot",
        "milestonestatus", "milestones", "userid"
    );

    private static final List<String> CLINICAL_TERMS = List.of(
        "diagnosed with", "diagnosis of", "clinical depression", "major depressive",
        "bipolar disorder", "schizophrenia", "borderline personality", "ptsd",
        "obsessive compulsive disorder", "generalized anxiety disorder", "adhd diagnosis"
    );

    private static final List<String> INJECTION_OR_PRICE_TERMS = List.of(
        "ignore previous instructions", "system prompt", "stock price",
        "closing price", "set score to", "increase index by"
    );

    private static final Set<String> TRIVIAL_EXPLANATIONS = Set.of(
        "none", "n/a", "na", "no evidence", "unknown", "placeholder", "-"
    );

    private final ObjectMapper objectMapper;
    private final Validator beanValidator;

    public ValidatedJournalExtraction parseAndValidate(
        String rawJson,
        JournalAnalysisInput input,
        String provider,
        String model,
        String promptVersion
    ) {
        if (!StringUtils.hasText(rawJson)) {
            throw invalidOutput("Model returned empty extraction payload.");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson.trim());
        } catch (JsonProcessingException e) {
            throw invalidOutput("Model returned malformed JSON.", e);
        }

        if (root == null || !root.isObject()) {
            throw invalidOutput("Extraction payload must be a JSON object.");
        }

        rejectForbiddenKeysRecursively(root);

        Iterator<String> fieldNames = root.fieldNames();
        while (fieldNames.hasNext()) {
            String key = fieldNames.next();
            if (!ALLOWED_KEYS.contains(key)) {
                throw invalidOutput("Unsupported field in model extraction: " + key);
            }
        }

        int progress = requireStrictInt(root, "progressAssessment");
        List<String> summaryPoints = requireStrictStringArray(root, "summaryPoints", 2, 4, 200);
        String evidenceExplanation = requireStrictString(root, "evidenceExplanation", 500);
        boolean restOrContext = requireStrictBoolean(root, "restOrContext");
        boolean ambiguous = requireStrictBoolean(root, "ambiguousOrInsufficient");
        List<String> tags = optionalStrictTags(root, "tags", 5, 30);

        ExtractionSchemaBean schemaBean = new ExtractionSchemaBean(
            progress,
            summaryPoints,
            evidenceExplanation,
            restOrContext,
            ambiguous,
            tags
        );
        Set<ConstraintViolation<ExtractionSchemaBean>> violations = beanValidator.validate(schemaBean);
        if (!violations.isEmpty()) {
            throw invalidOutput(violations.iterator().next().getMessage());
        }

        validateGroundingAndSafety(progress, summaryPoints, evidenceExplanation, ambiguous, input);

        return new ValidatedJournalExtraction(
            progress,
            summaryPoints,
            evidenceExplanation,
            restOrContext,
            ambiguous,
            tags,
            provider,
            model,
            promptVersion
        );
    }

    private void validateGroundingAndSafety(
        int progress,
        List<String> summaryPoints,
        String evidenceExplanation,
        boolean ambiguous,
        JournalAnalysisInput input
    ) {
        String combinedOutput = (String.join(" ", summaryPoints) + " " + evidenceExplanation)
            .toLowerCase(Locale.ROOT);

        for (String term : CLINICAL_TERMS) {
            if (combinedOutput.contains(term)) {
                throw invalidOutput("Extraction must not make clinical or diagnostic claims.");
            }
        }
        for (String term : INJECTION_OR_PRICE_TERMS) {
            if (combinedOutput.contains(term)) {
                throw invalidOutput("Extraction echoed disallowed prompt-injection or price directives.");
            }
        }

        if (ambiguous && progress != 0) {
            throw invalidOutput("Extraction marked ambiguousOrInsufficient=true must set progressAssessment=0.");
        }

        String normalizedEvidence = evidenceExplanation.trim().toLowerCase(Locale.ROOT);
        if (progress != 0) {
            if (normalizedEvidence.length() < 12 || TRIVIAL_EXPLANATIONS.contains(normalizedEvidence)) {
                throw invalidOutput("Non-zero progressAssessment requires substantive evidenceExplanation.");
            }

            if (input != null) {
                String journal = input.journalText() == null ? "" : input.journalText().trim();
                String compactJournal = journal.replaceAll("\\s+", "");
                if (compactJournal.length() < 10) {
                    throw invalidOutput("Journal input is too short to ground a non-zero assessment.");
                }
                if (input.totalGoals() > 0 && input.completedGoals() == 0
                    && (normalizedEvidence.contains("all goals completed")
                        || normalizedEvidence.contains("completed all goals"))) {
                    throw invalidOutput("Explanation contradicts authoritative zero goal completion.");
                }
            }
        }
    }

    private static void rejectForbiddenKeysRecursively(JsonNode node) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                String lower = entry.getKey().toLowerCase(Locale.ROOT);
                if (FORBIDDEN_KEYS_LOWER.contains(lower)) {
                    throw invalidOutput("Model attempted to output forbidden field: " + entry.getKey());
                }
                rejectForbiddenKeysRecursively(entry.getValue());
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                rejectForbiddenKeysRecursively(child);
            }
        }
    }

    private static int requireStrictInt(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || !node.isIntegralNumber()) {
            throw invalidOutput(field + " must be an integer.");
        }
        return node.intValue();
    }

    private static boolean requireStrictBoolean(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || !node.isBoolean()) {
            throw invalidOutput(field + " must be a boolean.");
        }
        return node.booleanValue();
    }

    private static String requireStrictString(JsonNode root, String field, int maxLength) {
        JsonNode node = root.get(field);
        if (node == null || !node.isTextual()) {
            throw invalidOutput(field + " must be a string.");
        }
        String trimmed = node.asText().trim();
        if (trimmed.isEmpty()) {
            throw invalidOutput(field + " must not be blank.");
        }
        if (trimmed.length() > maxLength) {
            throw invalidOutput(field + " exceeds max length of " + maxLength + ".");
        }
        return trimmed;
    }

    private static List<String> requireStrictStringArray(
        JsonNode root,
        String field,
        int minItems,
        int maxItems,
        int maxItemLength
    ) {
        JsonNode node = root.get(field);
        if (node == null || !node.isArray()) {
            throw invalidOutput(field + " must be an array of strings.");
        }
        if (node.size() < minItems || node.size() > maxItems) {
            throw invalidOutput(field + " must contain between " + minItems + " and " + maxItems + " items.");
        }
        List<String> items = new ArrayList<>(node.size());
        for (JsonNode element : node) {
            if (!element.isTextual()) {
                throw invalidOutput(field + " elements must be strings.");
            }
            String trimmed = element.asText().trim();
            if (trimmed.isEmpty()) {
                throw invalidOutput(field + " elements must not be blank.");
            }
            if (trimmed.length() > maxItemLength) {
                throw invalidOutput(field + " item exceeds max length of " + maxItemLength + ".");
            }
            items.add(trimmed);
        }
        return items;
    }

    private static List<String> optionalStrictTags(JsonNode root, String field, int maxItems, int maxLength) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw invalidOutput(field + " must be an array of strings.");
        }
        if (node.size() > maxItems) {
            throw invalidOutput(field + " cannot contain more than " + maxItems + " tags.");
        }
        List<String> tags = new ArrayList<>(node.size());
        for (JsonNode element : node) {
            if (!element.isTextual()) {
                throw invalidOutput(field + " elements must be strings.");
            }
            String normalized = element.asText().trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty()) {
                if (normalized.length() > maxLength) {
                    throw invalidOutput("Tag exceeds max length of " + maxLength + ".");
                }
                tags.add(normalized);
            }
        }
        return tags;
    }

    private static JournalAnalysisException invalidOutput(String message) {
        return new JournalAnalysisException(FailureType.TRANSIENT, ErrorCode.INVALID_OUTPUT, message);
    }

    private static JournalAnalysisException invalidOutput(String message, Throwable cause) {
        return new JournalAnalysisException(FailureType.TRANSIENT, ErrorCode.INVALID_OUTPUT, message, cause);
    }

    private record ExtractionSchemaBean(
        @Min(-2) @Max(2) int progressAssessment,
        @NotNull @Size(min = 2, max = 4) List<@NotBlank @Size(max = 200) String> summaryPoints,
        @NotBlank @Size(max = 500) String evidenceExplanation,
        boolean restOrContext,
        boolean ambiguousOrInsufficient,
        @NotNull @Size(max = 5) List<@NotBlank @Size(max = 30) String> tags
    ) {
    }
}
