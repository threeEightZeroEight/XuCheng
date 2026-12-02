package com.xucheng.domain;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class TaskContext {

    private final TaskRecord task;
    private final Map<String, Object> payload;
    private final DemoOptions demoOptions;
    private final Map<String, Object> stepOutputs = new ConcurrentHashMap<>();

    public TaskContext(TaskRecord task, Map<String, Object> payload, DemoOptions demoOptions) {
        this.task = task;
        this.payload = payload;
        this.demoOptions = demoOptions;
    }

    public String taskId() {
        return task.id();
    }

    public String taskType() {
        return task.taskType();
    }

    public Map<String, Object> payload() {
        return payload;
    }

    public DemoOptions demo() {
        return demoOptions;
    }

    public String idempotencyKeyFor(String stepKey) {
        String businessKey = task.businessKey() != null ? task.businessKey() : task.id();
        return businessKey + ":" + stepKey;
    }

    public void putOutput(String stepKey, Object output) {
        stepOutputs.put(stepKey, output);
    }

    public Object output(String stepKey) {
        return stepOutputs.get(stepKey);
    }

    public boolean hasOutput(String stepKey) {
        return stepOutputs.containsKey(stepKey);
    }
}