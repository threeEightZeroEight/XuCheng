package com.xucheng.domain;

public record ClaimedTask(TaskRecord task, long leaseGeneration, String attemptId, int attemptNo) {
}