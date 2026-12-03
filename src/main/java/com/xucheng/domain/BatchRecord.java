package com.xucheng.domain;

import java.time.Instant;

public record BatchRecord(
        String id,
        String tenantId,
        String name,
        BatchStatus status,
        int total,
        String summaryTaskId,
        String resultJson,
        Instant createdAt,
        Instant updatedAt) {
}