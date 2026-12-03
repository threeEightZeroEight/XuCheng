package com.xucheng.domain;

import java.time.Instant;

public record DocumentRecord(
        String id,
        String tenantId,
        String originalFilename,
        String contentType,
        long sizeBytes,
        String contentHash,
        String storageKey,
        DocumentStatus status,
        String taskId,
        String resultJson,
        String errorCode,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt) {
}