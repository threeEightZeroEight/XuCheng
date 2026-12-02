package com.xucheng.domain;

public enum TaskStatus {
    QUEUED,
    RUNNING,
    RETRY_WAIT,
    SUCCEEDED,
    FAILED,
    CANCEL_REQUESTED,
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    public boolean isClaimable() {
        return this == QUEUED || this == RETRY_WAIT;
    }

    public boolean canTransitionTo(TaskStatus target) {
        return switch (this) {
            case QUEUED -> target == RUNNING || target == CANCELLED;
            case RUNNING -> target == SUCCEEDED || target == RETRY_WAIT
                    || target == FAILED || target == CANCEL_REQUESTED || target == CANCELLED;
            case RETRY_WAIT -> target == RUNNING || target == CANCELLED;
            case CANCEL_REQUESTED -> target == CANCELLED || target == FAILED;
            case SUCCEEDED, FAILED, CANCELLED -> false;
        };
    }
}