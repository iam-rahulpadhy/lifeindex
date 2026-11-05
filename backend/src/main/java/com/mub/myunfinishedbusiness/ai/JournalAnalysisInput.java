package com.mub.myunfinishedbusiness.ai;

import com.mub.myunfinishedbusiness.entity.DailyCheckIn;
import com.mub.myunfinishedbusiness.entity.DailyGoal;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * Minimized, identity-free daily reflection payload sent to {@link JournalAnalyzer}.
 * Excludes user identity (username, email, user ID), secrets, index prices, and prior history.
 */
public record JournalAnalysisInput(
    LocalDate localDate,
    String journalText,
    int totalGoals,
    int completedGoals,
    List<String> committedGoalDescriptions,
    boolean restOrContextFlag,
    String contextNote,
    List<String> userTags
) {
    public static final int MAX_JOURNAL_CHARS = 5000;
    public static final int MAX_CONTEXT_NOTE_CHARS = 500;

    public JournalAnalysisInput {
        journalText = boundText(journalText, MAX_JOURNAL_CHARS);
        contextNote = boundText(contextNote, MAX_CONTEXT_NOTE_CHARS);
        committedGoalDescriptions = committedGoalDescriptions == null
            ? List.of()
            : committedGoalDescriptions.stream()
                .map(s -> boundText(s, 200))
                .filter(s -> !s.isEmpty())
                .limit(10)
                .toList();
        userTags = userTags == null
            ? List.of()
            : userTags.stream()
                .map(s -> boundText(s, 40))
                .filter(s -> !s.isEmpty())
                .distinct()
                .limit(10)
                .toList();
        if (totalGoals < 0 || completedGoals < 0 || completedGoals > totalGoals) {
            throw new IllegalArgumentException("Invalid goal counts in JournalAnalysisInput.");
        }
    }

    public static JournalAnalysisInput fromCheckIn(DailyCheckIn checkIn) {
        List<DailyGoal> goals = checkIn.getGoals() != null ? checkIn.getGoals() : List.of();
        int total = goals.size();
        int completed = (int) goals.stream().filter(DailyGoal::isCompleted).count();
        List<String> descriptions = goals.stream()
            .map(DailyGoal::getDescription)
            .toList();
        List<String> tags = checkIn.getTags() == null
            ? List.of()
            : Arrays.stream(checkIn.getTags().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        return new JournalAnalysisInput(
            checkIn.getLocalDate(),
            checkIn.getJournalText(),
            total,
            completed,
            descriptions,
            checkIn.isRestOrContext(),
            checkIn.getContextNote(),
            tags
        );
    }

    private static String boundText(String raw, int maxChars) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        return trimmed.length() <= maxChars ? trimmed : trimmed.substring(0, maxChars);
    }
}
