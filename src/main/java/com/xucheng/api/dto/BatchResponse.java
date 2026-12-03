package com.xucheng.api.dto;

import java.time.Instant;
import java.util.List;

public record BatchResponse(
        String batchId,
        String name,
        String status,
        int total,
        int completed,
        int failed,
        List<BatchItemResponse> items,
        Object result,
        Instant createdAt) {
}