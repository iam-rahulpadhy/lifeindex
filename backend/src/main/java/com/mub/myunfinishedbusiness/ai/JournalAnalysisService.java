package com.mub.myunfinishedbusiness.ai;

import com.mub.myunfinishedbusiness.ai.JournalAnalysisException.ErrorCode;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisException.FailureType;
import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Selects the configured {@link JournalAnalyzer} and enforces informed privacy opt-in
 * before transmitting private journals to any external LLM provider.
 */
@Service
@RequiredArgsConstructor
public class JournalAnalysisService {

    public static final String PRIVACY_NOTICE =
        "When external AI analysis is enabled and you opt in, only your bounded daily journal text, " +
        "optional context note, tags, and goal counts/descriptions for that day are sent to the configured " +
        "Google Gemini API model. Your username, email, account ID, and historical entries are never sent. " +
        "In synthetic demo mode, analysis runs offline without external API calls.";

    private final AiProperties aiProperties;
    private final GeminiJournalAnalyzer geminiAnalyzer;
    private final SyntheticJournalAnalyzer syntheticAnalyzer;

    public ValidatedJournalExtraction analyzeCheckIn(User user, DailyCheckIn checkIn) {
        if (user == null || checkIn == null) {
            throw new IllegalArgumentException("User and checkIn are required.");
        }

        JournalAnalysisInput input = JournalAnalysisInput.fromCheckIn(checkIn);
        if (user.isDemoAccount()) {
            return syntheticAnalyzer.analyze(input);
        }
        String mode = aiProperties.getMode() == null ? "synthetic" : aiProperties.getMode().trim().toLowerCase();

        return switch (mode) {
            case "synthetic" -> syntheticAnalyzer.analyze(input);
            case "gemini" -> {
                if (!user.isAiAnalysisOptIn()) {
                    throw new JournalAnalysisException(
                        FailureType.PERMANENT,
                        ErrorCode.OPT_IN_REQUIRED,
                        "External AI journal analysis requires explicit user privacy opt-in."
                    );
                }
                yield geminiAnalyzer.analyze(input);
            }
            default -> throw new JournalAnalysisException(
                FailureType.PERMANENT,
                ErrorCode.INVALID_CONFIG,
                "Unsupported AI analysis mode: " + aiProperties.getMode()
            );
        };
    }
}
