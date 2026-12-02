package com.xucheng.domain;

import java.time.Instant;

public record TaskRecord(
        String id,
        String businessKey,
        String taskType,
        TaskStatus status,
        String payloadJson,
        String payloadHash,
        String resultJson,
        String progressJson,
        String idempotencyKey,
        String clientScope,
        int attemptCount,
        int maxAttempts,
        int priority,
        Instant availableAt,
        String leaseOwner,
        long leaseGeneration,
        Instant leaseExpiresAt,
        Instant heartbeatAt,
        Instant cancelRequestedAt,
        String parentTaskId,
        String errorCode,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt,
        Instant startedAt,
        Instant completedAt) {
}