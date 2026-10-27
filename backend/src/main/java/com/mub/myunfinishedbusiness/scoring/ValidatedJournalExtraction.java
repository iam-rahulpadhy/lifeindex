package com.mub.myunfinishedbusiness.scoring;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Validated, structured journal analysis consumed by the deterministic scoring engine.
 * Contains no model-supplied price or goal completion overrides.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ValidatedJournalExtraction(
    int progressAssessment,
    List<String> summaryPoints,
    String evidenceExplanation,
    boolean restOrContext,
    boolean ambiguousOrInsufficient,
    List<String> tags,
    String provider,
    String model,
    String promptVersion
) {
    public static final int MIN_PROGRESS = -2;
    public static final int MAX_PROGRESS = 2;

    public ValidatedJournalExtraction {
        if (progressAssessment < MIN_PROGRESS || progressAssessment > MAX_PROGRESS) {
            throw new IllegalArgumentException(
                "progressAssessment must be between " + MIN_PROGRESS + " and " + MAX_PROGRESS
            );
        }
        summaryPoints = summaryPoints == null
            ? List.of()
            : summaryPoints.stream()
                .map(s -> s == null ? "" : s.trim())
                .filter(s -> !s.isEmpty())
                .toList();

        evidenceExplanation = evidenceExplanation == null ? "" : evidenceExplanation.trim();
        if (evidenceExplanation.length() > 1000) {
            throw new IllegalArgumentException("evidenceExplanation cannot exceed 1000 characters.");
        }
        if (progressAssessment != 0 && !ambiguousOrInsufficient && evidenceExplanation.isEmpty()) {
            throw new IllegalArgumentException(
                "Non-zero progressAssessment must be grounded in evidenceExplanation."
            );
        }

        tags = tags == null
            ? List.of()
            : tags.stream()
                .map(t -> t == null ? "" : t.trim())
                .filter(t -> !t.isEmpty())
                .distinct()
                .toList();
    }

    public static ValidatedJournalExtraction synthetic(
        int progressAssessment,
        List<String> summaryPoints,
        String evidenceExplanation,
        boolean restOrContext,
        boolean ambiguousOrInsufficient,
        List<String> tags
    ) {
        return new ValidatedJournalExtraction(
            progressAssessment,
            summaryPoints,
            evidenceExplanation,
            restOrContext,
            ambiguousOrInsufficient,
            tags,
            "synthetic",
            "deterministic-v1",
            "v1"
        );
    }
}
