package com.xucheng.domain;

/**
 * Central catalog of stable, client-visible and internal error codes. Using an enum keeps the
 * error vocabulary in one place instead of scattering magic strings across services and handlers.
 */
public enum ErrorCode {
    VALIDATION_ERROR,
    UNAUTHORIZED,
    RATE_LIMITED,
    IDEMPOTENCY_KEY_REUSED,
    TASK_NOT_FOUND,
    TASK_NOT_RETRYABLE,
    DOCUMENT_NOT_FOUND,
    BATCH_NOT_FOUND,
    INTERNAL_ERROR,

    UNKNOWN_TASK_TYPE,
    UNKNOWN_STEP,
    INVALID_PAYLOAD,
    BUSINESS_RULE_REJECTED,
    DOWNSTREAM_TIMEOUT,
    WORKER_ERROR,
    WORKER_LEASE_EXPIRED,
    SIMULATED_CRASH;

    public String code() {
        return name();
    }
}