package com.xucheng.domain;

public enum BatchStatus {
    PROCESSING,
    COMPLETED,
    PARTIALLY_FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == PARTIALLY_FAILED;
    }
}