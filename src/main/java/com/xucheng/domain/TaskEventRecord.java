package com.xucheng.domain;

import java.time.Instant;

public record TaskEventRecord(
        long id,
        String taskId,
        String attemptId,
        String eventType,
        String fromStatus,
        String toStatus,
        String detailJson,
        Instant occurredAt) {
}