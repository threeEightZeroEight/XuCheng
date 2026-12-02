package com.xucheng.domain;

/**
 * Central catalog of task/step lifecycle event types written to {@code task_events}.
 */
public enum EventType {
    TASK_ACCEPTED,
    TASK_CLAIMED,
    STEP_STARTED,
    STEP_SUCCEEDED,
    STEP_FAILED,
    RETRY_SCHEDULED,
    LEASE_EXPIRED,
    LEASE_FORCE_EXPIRED,
    CANCEL_REQUESTED,
    TASK_CANCELLED,
    TASK_RETRY_REQUESTED,
    TASK_SUCCEEDED,
    TASK_FAILED,
    SIMULATED_CRASH;

    public String code() {
        return name();
    }
}