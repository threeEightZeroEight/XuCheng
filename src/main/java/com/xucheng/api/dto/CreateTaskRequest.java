package com.xucheng.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

public record CreateTaskRequest(
        @NotBlank(message = "taskType is required") String taskType,
        @NotNull(message = "payload is required") Map<String, Object> payload,
        @Valid Options options) {

    public record Options(Integer maxAttempts, Integer priority, Map<String, Object> demo) {
    }
}