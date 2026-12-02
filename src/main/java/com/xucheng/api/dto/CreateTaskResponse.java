package com.xucheng.api.dto;

import java.time.Instant;

public record CreateTaskResponse(
        String taskId,
        String status,
        Instant createdAt,
        String statusUrl) {
}