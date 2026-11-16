package com.mub.myunfinishedbusiness.job;

import com.mub.myunfinishedbusiness.ai.JournalAnalysisException;
import com.mub.myunfinishedbusiness.ai.JournalAnalysisService;
import com.mub.myunfinishedbusiness.scoring.ValidatedJournalExtraction;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Executes claimed evaluation jobs outside any database transaction boundary so
 * database connections and locks are never held during provider HTTP I/O.
 */
@Service
@RequiredArgsConstructor
public class EvaluationJobRunner {

    private static final Logger log = LoggerFactory.getLogger(EvaluationJobRunner.class);

    private final EvaluationJobService jobService;
    private final JournalAnalysisService journalAnalysisService;

    /**
     * Claims a bounded batch of due or lease-expired jobs and executes each sequentially.
     *
     * @return number of claimed jobs processed in this pass
     */
    public int runDueJobsBatch() {
        List<EvaluationJobService.ClaimedEvaluationJob> claimed = jobService.claimNextBatch();
        for (EvaluationJobService.ClaimedEvaluationJob claim : claimed) {
            executeClaim(claim);
        }
        return claimed.size();
    }

    /**
     * Runs one already-claimed job: loads a read-only snapshot, calls the configured AI analyzer
     * with no active transaction, then commits ledger + completion or failure backoff.
     */
    public void executeClaim(EvaluationJobService.ClaimedEvaluationJob claim) {
        try {
            EvaluationJobService.ExecutionSnapshot snapshot = jobService.loadSnapshotForExecution(claim);
            if (!snapshot.runnable()) {
                if (snapshot.obsolete()) {
                    jobService.reconcileNonPendingCheckIn(claim);
                }
                return;
            }

            ValidatedJournalExtraction extraction = journalAnalysisService.analyzeCheckIn(
                snapshot.user(),
                snapshot.checkIn()
            );
            jobService.completeClaimedJob(claim, extraction);
        } catch (JournalAnalysisException ex) {
            log.warn("Evaluation job {} failed ({} / {}): {}",
                claim.jobId(), ex.getFailureType(), ex.getErrorCode(), ex.getMessage());
            jobService.failClaimedJob(claim, ex);
        } catch (RuntimeException ex) {
            log.error("Unexpected failure processing evaluation job {}: {}",
                claim.jobId(), ex.getClass().getSimpleName());
            jobService.failClaimedJob(
                claim,
                new JournalAnalysisException(
                    JournalAnalysisException.FailureType.TRANSIENT,
                    JournalAnalysisException.ErrorCode.SERVER_ERROR,
                    "Unexpected evaluation processing failure."
                )
            );
        }
    }
}
