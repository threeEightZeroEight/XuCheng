package com.xucheng.domain;

import java.util.List;

/**
 * Contract for a registered task type. A handler declares an ordered list of stable step keys
 * and executes one step at a time. The engine owns checkpointing, retries and recovery; the
 * handler only performs business work and reports retryable vs non-retryable failures.
 */
public interface TaskHandler {

    String taskType();

    List<String> stepKeys();

    StepResult executeStep(String stepKey, TaskContext context) throws TaskExecutionException;

    Object assembleResult(TaskContext context);
}