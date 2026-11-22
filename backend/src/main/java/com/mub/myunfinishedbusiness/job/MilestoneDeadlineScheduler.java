package com.mub.myunfinishedbusiness.job;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Lightweight scheduler invoking bounded milestone deadline settlement.
 */
@Component
@ConditionalOnProperty(prefix = "app.milestone", name = "scheduler-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class MilestoneDeadlineScheduler {

    private static final Logger log = LoggerFactory.getLogger(MilestoneDeadlineScheduler.class);

    private final MilestoneDeadlineProcessor processor;

    @Scheduled(fixedDelayString = "${app.milestone.poll-interval-ms:60000}")
    public void pollDueMilestones() {
        try {
            int settled = processor.processDueMilestones();
            if (settled > 0) {
                log.debug("Milestone scheduler settled {} due milestone(s).", settled);
            }
        } catch (RuntimeException ex) {
            log.error("Milestone scheduler tick failed cleanly ({}): will retry on next poll.",
                ex.getClass().getSimpleName());
        }
    }
}
