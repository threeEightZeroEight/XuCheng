package com.xucheng.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TaskStatusTest {

    @Test
    void terminalStates() {
        assertTrue(TaskStatus.SUCCEEDED.isTerminal());
        assertTrue(TaskStatus.FAILED.isTerminal());
        assertTrue(TaskStatus.CANCELLED.isTerminal());
        assertFalse(TaskStatus.RUNNING.isTerminal());
    }

    @Test
    void claimableStates() {
        assertTrue(TaskStatus.QUEUED.isClaimable());
        assertTrue(TaskStatus.RETRY_WAIT.isClaimable());
        assertFalse(TaskStatus.RUNNING.isClaimable());
        assertFalse(TaskStatus.SUCCEEDED.isClaimable());
    }

    @Test
    void legalAndIllegalTransitions() {
        assertTrue(TaskStatus.QUEUED.canTransitionTo(TaskStatus.RUNNING));
        assertTrue(TaskStatus.QUEUED.canTransitionTo(TaskStatus.CANCELLED));
        assertTrue(TaskStatus.RUNNING.canTransitionTo(TaskStatus.RETRY_WAIT));
        assertTrue(TaskStatus.RUNNING.canTransitionTo(TaskStatus.CANCEL_REQUESTED));
        assertTrue(TaskStatus.CANCEL_REQUESTED.canTransitionTo(TaskStatus.CANCELLED));
        assertTrue(TaskStatus.RUNNING.canTransitionTo(TaskStatus.CANCELLED));
        assertTrue(TaskStatus.CANCEL_REQUESTED.canTransitionTo(TaskStatus.FAILED));
        assertFalse(TaskStatus.SUCCEEDED.canTransitionTo(TaskStatus.RUNNING));
        assertFalse(TaskStatus.CANCELLED.canTransitionTo(TaskStatus.RUNNING));
    }
}