package com.xucheng.domain;

import java.time.Instant;

public record BatchItemRecord(
        String id,
        String batchId,
        String documentId,
        String taskId,
        Instant createdAt) {
}