package com.xucheng.domain;

/**
 * Thrown to simulate an abrupt worker exit after a step checkpoint has been committed.
 * The engine treats this specially: it expires the lease and abandons execution without
 * writing a terminal state, so the recovery scheduler must resurrect the task.
 */
public class SimulatedCrashException extends RuntimeException {

    public SimulatedCrashException(String stepKey) {
        super("Simulated worker crash after checkpoint of step '" + stepKey + "'");
    }
}