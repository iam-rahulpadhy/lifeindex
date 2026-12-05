package com.lifeindex.model;

/** Distinguishes unreported progress from an explicit zero. Old snapshots remain readable. */
public record Goal(String id, int position, String description, boolean completed, Integer progressPercent, Boolean progressReported) {
    public Goal {
        progressPercent = progressPercent == null ? (completed ? 100 : 0) : progressPercent;
        if (progressPercent < 0 || progressPercent > 100) throw new IllegalArgumentException("Invalid goal progress");
        completed = progressPercent == 100;
        // Legacy unfinished drafts cannot distinguish untouched zero from a deliberate zero.
        progressReported = progressReported == null ? progressPercent > 0 : progressReported;
        if (!progressReported && progressPercent != 0) throw new IllegalArgumentException("Unreported progress must be zero");
    }
    public Goal(String id, int position, String description, boolean completed, Integer progressPercent) {
        this(id, position, description, completed, progressPercent, true);
    }
    public Goal withProgress(Integer percent) {
        return new Goal(id, position, description, false, percent == null ? 0 : percent, percent != null);
    }
}
