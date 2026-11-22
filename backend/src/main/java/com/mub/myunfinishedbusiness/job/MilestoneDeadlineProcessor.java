package com.mub.myunfinishedbusiness.job;

import com.mub.myunfinishedbusiness.entity.MilestoneStatus;
import com.mub.myunfinishedbusiness.repository.MilestoneRepository;
import com.mub.myunfinishedbusiness.service.MilestoneService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Processes due unsettled milestones sequentially in chronological deadline order.
 * Supports recovery of missed scheduler runs after downtime without introducing a separate
 * general-purpose job framework.
 */
@Service
@RequiredArgsConstructor
public class MilestoneDeadlineProcessor {

    private static final List<MilestoneStatus> DUE_STATUSES = List.of(
        MilestoneStatus.ACTIVE,
        MilestoneStatus.COMPLETED
    );
    private static final int MAX_BATCHES_PER_PASS = 5;

    private final MilestoneRepository milestoneRepository;
    private final MilestoneService milestoneService;
    private final MilestoneProperties properties;
    private final Clock clock;

    /**
     * Queries due unsettled milestones and applies each settlement in its own short transaction.
     *
     * @return count of milestones settled in this pass
     */
    public int processDueMilestones() {
        int settledCount = 0;
        LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

        for (int batch = 0; batch < MAX_BATCHES_PER_PASS; batch++) {
            List<MilestoneRepository.DueMilestoneCandidate> candidates = milestoneRepository.findDueUnsettledCandidates(
                nowUtc,
                DUE_STATUSES,
                PageRequest.of(0, properties.getBatchSize())
            );
            if (candidates.isEmpty()) {
                break;
            }
            int progressedInBatch = 0;
            for (MilestoneRepository.DueMilestoneCandidate candidate : candidates) {
                if (milestoneService.settleDueMilestone(candidate.getId(), candidate.getUserId())) {
                    settledCount++;
                    progressedInBatch++;
                }
            }
            if (candidates.size() < properties.getBatchSize() || progressedInBatch == 0) {
                break;
            }
        }
        return settledCount;
    }
}
