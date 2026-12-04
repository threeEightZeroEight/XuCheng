package com.xucheng.api.dto;

import java.time.Instant;

public record OutboxResponse(
        String id,
        String aggregateId,
        String eventType,
        String status,
        int attemptCount,
        Instant availableAt,
        String lastError) {
}