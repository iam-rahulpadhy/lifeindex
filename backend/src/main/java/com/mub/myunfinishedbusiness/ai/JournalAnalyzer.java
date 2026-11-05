package com.mub.myunfinishedbusiness.ai;

import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;

/**
 * Provider abstraction for structured, non-clinical daily journal extraction.
 * Implementations must never supply stock prices, goal completion overrides, or milestone statuses.
 */
public interface JournalAnalyzer {

    ValidatedJournalExtraction analyze(JournalAnalysisInput input);
}
