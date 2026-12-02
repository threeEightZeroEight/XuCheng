package com.xucheng.persistence;

import java.time.Instant;

public record PendingOutbox(
        String id,
        String aggregateId,
        String eventType,
        String payloadJson,
        int attemptCount) {
}