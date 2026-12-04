package com.xucheng.persistence;

import java.time.Instant;

public record OutboxAdminRecord(
        String id,
        String aggregateId,
        String eventType,
        String status,
        int attemptCount,
        Instant availableAt,
        String lastError) {
}