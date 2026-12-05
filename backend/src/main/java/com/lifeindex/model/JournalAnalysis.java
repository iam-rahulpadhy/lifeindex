package com.lifeindex.model;

import java.util.List;

/** Validated qualitative signals; the scoring engine determines the price. */
public record JournalAnalysis(int assessment, boolean ambiguous, List<String> summary, String explanation, String provider, List<Integer> goalProgress) {}
