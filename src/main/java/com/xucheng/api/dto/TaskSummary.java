package com.xucheng.api.dto;

import java.time.Instant;

public record TaskSummary(
        String taskId,
        String taskType,
        String status,
        Object progress,
        int attemptCount,
        int maxAttempts,
        Instant createdAt,
        Instant completedAt,
        String statusUrl) {
}