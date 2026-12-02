package com.xucheng.worker;

import com.xucheng.application.TaskExecutionService;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.DemoOptions;
import com.xucheng.domain.ErrorCode;
import com.xucheng.domain.SimulatedCrashException;

import com.xucheng.domain.StepResult;
import com.xucheng.domain.StepStatus;
import com.xucheng.domain.TaskContext;
import com.xucheng.domain.TaskExecutionException;
import com.xucheng.domain.TaskHandler;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.handler.TaskHandlerRegistry;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.persistence.TaskStepRepository;
import com.xucheng.support.JsonSupport;
import io.micrometer.core.instrument.MeterRegistry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Executes one claimed task step-by-step. The engine is responsible for cancellation checks,
 * skipping already-checkpointed steps, retry classification and (fenced) progress persistence.
 */
@Component
public class TaskExecutionEngine {

    private static final Logger log = LoggerFactory.getLogger(TaskExecutionEngine.class);

    private final TaskHandlerRegistry handlerRegistry;
    private final TaskRepository taskRepository;
    private final TaskStepRepository stepRepository;
    private final TaskExecutionService executionService;
    private final JsonSupport json;
    private final MeterRegistry meterRegistry;

    public TaskExecutionEngine(TaskHandlerRegistry handlerRegistry, TaskRepository taskRepository,
            TaskStepRepository stepRepository, TaskExecutionService executionService, JsonSupport json,
            MeterRegistry meterRegistry) {
        this.handlerRegistry = handlerRegistry;
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.executionService = executionService;
        this.json = json;
        this.meterRegistry = meterRegistry;
    }

    public void execute(ClaimedTask claimed) {
        TaskRecord task = claimed.task();
        TaskHandler handler;
        try {
            handler = handlerRegistry.require(task.taskType());
        } catch (RuntimeException e) {
            executionService.fail(claimed, ErrorCode.UNKNOWN_TASK_TYPE.code(), safe(e.getMessage()));
            return;
        }

        Map<String, Object> payload = json.toMap(task.payloadJson());
        DemoOptions demo = DemoOptions.fromPayload(payload);
        TaskContext ctx = new TaskContext(task, payload, demo);
        List<String> keys = handler.stepKeys();

        for (String key : keys) {
            stepRepository.find(task.id(), key)
                    .filter(step -> step.status() == StepStatus.SUCCEEDED)
                    .ifPresent(step -> ctx.putOutput(key, parseOutput(step.outputJson())));
        }
        int completed = (int) keys.stream().filter(ctx::hasOutput).count();

        for (String stepKey : keys) {
            TaskRecord current = taskRepository.findById(task.id()).orElse(null);
            if (current == null) {
                return;
            }
            if (handleCancelIfRequested(claimed)) {
                return;
            }
            if (current.status() != TaskStatus.RUNNING) {
                return;
            }
            if (ctx.hasOutput(stepKey)) {
                continue;
            }

            if (!executionService.beginStep(claimed, stepKey)) {
                if (!handleCancelIfRequested(claimed)) {
                    log.warn("Lease lost before step {} of task {}", stepKey, task.id());
                }
                return;
            }
            applyDelay(demo, stepKey);
            if (handleCancelIfRequested(claimed)) {
                return;
            }

            StepResult result;
            long startNanos = System.nanoTime();
            try {
                result = handler.executeStep(stepKey, ctx);
            } catch (TaskExecutionException e) {
                recordStepTimer(stepKey, "failed", startNanos);
                handleStepFailure(claimed, task, stepKey, e.getErrorCode(), safe(e.getMessage()), e.isRetryable());
                return;
            } catch (SimulatedCrashException crash) {
                recordStepTimer(stepKey, "crash", startNanos);
                log.warn("Simulated crash after step {} of task {}", stepKey, task.id());
                executionService.abandonForCrash(claimed, stepKey);
                return;
            } catch (RuntimeException unexpected) {
                recordStepTimer(stepKey, "error", startNanos);
                log.error("Unexpected error in step {} of task {}", stepKey, task.id(), unexpected);
                handleStepFailure(claimed, task, stepKey, ErrorCode.WORKER_ERROR.code(), safe(unexpected.getMessage()), true);
                return;
            }
            recordStepTimer(stepKey, "success", startNanos);

            String outputJson = json.toJson(result.output());
            ctx.putOutput(stepKey, result.output());
            completed++;
            String progressJson = progress(stepKey, completed, keys.size(), "running");
            if (!executionService.completeStep(claimed, stepKey, outputJson, progressJson)) {
                if (!handleCancelIfRequested(claimed)) {
                    log.warn("Lease lost while completing step {} of task {}", stepKey, task.id());
                }
                return;
            }

            if (demo.targets(stepKey) && demo.crashAfterStep()) {
                executionService.abandonForCrash(claimed, stepKey);
                return;
            }
        }

        Object resultObject = handler.assembleResult(ctx);

        TaskRecord finalState = taskRepository.findById(task.id()).orElse(null);
        if (finalState == null) {
            return;
        }
        if (finalState.status() == TaskStatus.CANCEL_REQUESTED || finalState.status() == TaskStatus.CANCELLED) {
            executionService.cancel(claimed);
            return;
        }
        if (finalState.status() != TaskStatus.RUNNING) {
            return;
        }

        executionService.succeed(claimed, json.toJson(resultObject), progress(null, keys.size(), keys.size(), "completed"));
    }

    private void handleStepFailure(ClaimedTask claimed, TaskRecord task, String stepKey, String errorCode,
            String errorMessage, boolean retryable) {
        if (handleCancelIfRequested(claimed)) {
            return;
        }
        executionService.failStep(claimed, stepKey, errorCode, errorMessage);
        if (handleCancelIfRequested(claimed)) {
            return;
        }
        if (retryable && claimed.attemptNo() < task.maxAttempts()) {
            executionService.retryLater(claimed, errorCode, errorMessage);
        } else {
            executionService.fail(claimed, errorCode, errorMessage);
        }
    }

    private boolean handleCancelIfRequested(ClaimedTask claimed) {
        TaskRecord current = taskRepository.findById(claimed.task().id()).orElse(null);
        if (current == null) {
            return true;
        }
        if (current.status() == TaskStatus.CANCEL_REQUESTED || current.status() == TaskStatus.CANCELLED) {
            executionService.cancel(claimed);
            return true;
        }
        return false;
    }

    private void recordStepTimer(String stepKey, String status, long startNanos) {
        meterRegistry.timer("xucheng.step.duration", "step", stepKey, "status", status)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    private void applyDelay(DemoOptions demo, String stepKey) {
        if (demo.targets(stepKey) && demo.delayMs() != null && demo.delayMs() > 0) {
            try {
                Thread.sleep(demo.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private String progress(String currentStep, int completedSteps, int totalSteps, String phase) {
        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("phase", phase);
        progress.put("currentStep", currentStep);
        progress.put("completedSteps", completedSteps);
        progress.put("totalSteps", totalSteps);
        return json.toJson(progress);
    }

    private Object parseOutput(String outputJson) {
        if (outputJson == null || outputJson.isBlank()) {
            return Map.of();
        }
        try {
            return json.toMap(outputJson);
        } catch (RuntimeException e) {
            return outputJson;
        }
    }

    private String safe(String message) {
        if (message == null) {
            return "unexpected error";
        }
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}