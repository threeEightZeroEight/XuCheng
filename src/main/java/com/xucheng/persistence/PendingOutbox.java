package com.xucheng.persistence;


public record PendingOutbox(
        String id,
        String aggregateId,
        String eventType,
        String payloadJson,
        int attemptCount) {
}