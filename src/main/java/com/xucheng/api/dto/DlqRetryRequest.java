package com.xucheng.api.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record DlqRetryRequest(@NotEmpty(message = "taskIds must not be empty") List<String> taskIds) {
}