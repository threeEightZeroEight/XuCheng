package com.xucheng.domain;

import java.time.Instant;

public record StepRecord(
        String id,
        String taskId,
        String stepKey,
        int stepOrder,
        StepStatus status,
        String inputJson,
        String outputJson,
        int attemptCount,
        String idempotencyKey,
        Instant startedAt,
        Instant completedAt,
        String errorCode,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt) {
}