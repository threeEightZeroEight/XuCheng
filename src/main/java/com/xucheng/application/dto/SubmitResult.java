package com.xucheng.application.dto;

import com.xucheng.domain.TaskRecord;

public record SubmitResult(boolean created, TaskRecord task) {
}