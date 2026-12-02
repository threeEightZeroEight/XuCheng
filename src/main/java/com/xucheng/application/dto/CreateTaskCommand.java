package com.xucheng.application.dto;

import java.util.Map;

public record CreateTaskCommand(
        String taskType,
        Map<String, Object> payload,
        Integer maxAttempts,
        Integer priority,
        Map<String, Object> demo,
        String idempotencyKey,
        String clientScope) {
}