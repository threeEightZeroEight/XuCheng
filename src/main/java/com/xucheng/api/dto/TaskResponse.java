package com.xucheng.api.dto;

import java.time.Instant;

public record TaskResponse(
        String taskId,
        String taskType,
        String status,
        Object progress,
        Object result,
        int attemptCount,
        int maxAttempts,
        String errorCode,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        String statusUrl) {
}