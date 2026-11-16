package com.mub.myunfinishedbusiness.job;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Single scheduled background poller draining PostgreSQL evaluation jobs in bounded batches.
 * Concurrent multi-instance claims remain safe via SKIP LOCKED and lease fencing.
 */
@Component
@ConditionalOnProperty(prefix = "app.evaluation", name = "worker-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class EvaluationJobWorker {

    private static final Logger log = LoggerFactory.getLogger(EvaluationJobWorker.class);

    private final EvaluationJobRunner runner;

    @Scheduled(fixedDelayString = "${app.evaluation.poll-interval-ms:3000}")
    public void pollAndProcess() {
        try {
            int processed = runner.runDueJobsBatch();
            if (processed > 0) {
                log.debug("Evaluation worker processed {} claimed job(s).", processed);
            }
        } catch (RuntimeException ex) {
            log.error("Evaluation worker tick failed cleanly ({}): worker will retry on next poll.",
                ex.getClass().getSimpleName());
        }
    }
}
