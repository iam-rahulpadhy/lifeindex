package com.mub.myunfinishedbusiness.ai;

/**
 * Classifies AI provider or validation errors as transient (retryable with backoff)
 * or permanent (config/auth/consent/invalid request).
 */
public class JournalAnalysisException extends RuntimeException {

    public enum FailureType {
        TRANSIENT,
        PERMANENT
    }

    public enum ErrorCode {
        TIMEOUT,
        RATE_LIMITED,
        SERVER_ERROR,
        NETWORK_ERROR,
        INVALID_CONFIG,
        AUTH_ERROR,
        BAD_REQUEST,
        INVALID_OUTPUT,
        OPT_IN_REQUIRED
    }

    private final FailureType failureType;
    private final ErrorCode errorCode;
    private final Long retryAfterSeconds;

    public JournalAnalysisException(FailureType failureType, ErrorCode errorCode, String message) {
        this(failureType, errorCode, message, null, null);
    }

    public JournalAnalysisException(
        FailureType failureType,
        ErrorCode errorCode,
        String message,
        Long retryAfterSeconds
    ) {
        this(failureType, errorCode, message, retryAfterSeconds, null);
    }

    public JournalAnalysisException(
        FailureType failureType,
        ErrorCode errorCode,
        String message,
        Throwable cause
    ) {
        this(failureType, errorCode, message, null, cause);
    }

    public JournalAnalysisException(
        FailureType failureType,
        ErrorCode errorCode,
        String message,
        Long retryAfterSeconds,
        Throwable cause
    ) {
        super(message, cause);
        this.failureType = failureType;
        this.errorCode = errorCode;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public FailureType getFailureType() {
        return failureType;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public boolean isTransient() {
        return failureType == FailureType.TRANSIENT;
    }
}
