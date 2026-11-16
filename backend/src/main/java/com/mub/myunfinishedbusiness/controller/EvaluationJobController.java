package com.mub.myunfinishedbusiness.controller;

import com.mub.myunfinishedbusiness.dto.EvaluationJobResponse;
import com.mub.myunfinishedbusiness.job.EvaluationJobService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Authenticated polling and retry endpoints for durable asynchronous daily evaluations.
 * All operations enforce per-user resource ownership.
 */
@RestController
@RequestMapping("/api/evaluation-jobs")
@RequiredArgsConstructor
public class EvaluationJobController {

    private final EvaluationJobService evaluationJobService;

    @GetMapping("/{id}")
    public ResponseEntity<EvaluationJobResponse> getJobStatus(@PathVariable UUID id) {
        return ResponseEntity.ok(evaluationJobService.getJobForCurrentUser(id));
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<EvaluationJobResponse> retryFailedJob(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(evaluationJobService.retryFailedJobForCurrentUser(id));
    }
}
