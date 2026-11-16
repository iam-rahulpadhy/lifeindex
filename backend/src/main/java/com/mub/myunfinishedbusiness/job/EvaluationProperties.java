package com.mub.myunfinishedbusiness.job;

import com.mub.myunfinishedbusiness.ai.AiProperties;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.evaluation")
@Getter
@Setter
public class EvaluationProperties {

    private boolean workerEnabled = true;
    private long pollIntervalMs = 3000;
    private int batchSize = 5;
    private long leaseSeconds = 45;
    private int maxAttempts = 5;
    private long baseBackoffSeconds = 5;
    private long maxBackoffSeconds = 300;

    private final AiProperties aiProperties;

    public EvaluationProperties(AiProperties aiProperties) {
        this.aiProperties = aiProperties;
    }

    @PostConstruct
    void validateLeaseBounds() {
        if (batchSize <= 0 || maxAttempts <= 0 || leaseSeconds <= 0) {
            throw new IllegalStateException("Evaluation batchSize, maxAttempts, and leaseSeconds must be positive.");
        }
        long providerBudgetMs = aiProperties.getGemini().getConnectTimeoutMs()
            + aiProperties.getGemini().getRequestTimeoutMs();
        if (leaseSeconds * 1000L <= providerBudgetMs) {
            throw new IllegalStateException(
                "app.evaluation.lease-seconds (" + leaseSeconds + "s) must exceed bounded provider timeout budget (" + providerBudgetMs + "ms)."
            );
        }
    }
}
