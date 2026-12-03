package com.xucheng.api.dto;

import java.time.Instant;

public record DocumentResponse(
        String documentId,
        String originalFilename,
        String contentType,
        long sizeBytes,
        String contentHash,
        String status,
        String taskId,
        Object result,
        Instant createdAt,
        String downloadUrl) {
}