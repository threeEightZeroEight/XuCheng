package com.xucheng.application;

import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.ErrorCode;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.OutboxRepository;
import com.xucheng.persistence.TaskAttemptRepository;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.persistence.TaskStepRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional boundary for all execution-time state changes. Every write is fenced by the
 * task's {@code lease_generation}; a zero update count means the lease was lost and the caller
 * must abandon writing. Task-level state changes additionally consult the domain state machine
 * before attempting the conditional update.
 */
@Service
public class TaskExecutionService {

    private final TaskRepository taskRepository;
    private final TaskStepRepository stepRepository;
    private final TaskEventRepository eventRepository;
    private final TaskAttemptRepository attemptRepository;
    private final OutboxRepository outboxRepository;
    private final RetryPolicy retryPolicy;
    private final JsonSupport json;
    private final Clock clock;

    public TaskExecutionService(TaskRepository taskRepository, TaskStepRepository stepRepository,
            TaskEventRepository eventRepository, TaskAttemptRepository attemptRepository,
            OutboxRepository outboxRepository, RetryPolicy retryPolicy, JsonSupport json, Clock clock) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.eventRepository = eventRepository;
        this.attemptRepository = attemptRepository;
        this.outboxRepository = outboxRepository;
        this.retryPolicy = retryPolicy;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public boolean beginStep(ClaimedTask claimed, String stepKey) {
        Instant now = clock.instant();
        int updated = stepRepository.markRunning(claimed.task().id(), stepKey, claimed.leaseGeneration(), now);
        if (updated == 0) {
            return false;
        }
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.STEP_STARTED,
                TaskStatus.RUNNING, TaskStatus.RUNNING, stepDetail(stepKey), now);
        return true;
    }

    @Transactional
    public boolean completeStep(ClaimedTask claimed, String stepKey, String outputJson, String progressJson) {
        Instant now = clock.instant();
        int updated = stepRepository.markSucceeded(claimed.task().id(), stepKey, claimed.leaseGeneration(),
                outputJson, now);
        if (updated == 0) {
            return false;
        }
        taskRepository.updateProgress(claimed.task().id(), claimed.leaseGeneration(), progressJson, now);
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.STEP_SUCCEEDED,
                TaskStatus.RUNNING, TaskStatus.RUNNING, stepDetail(stepKey), now);
        return true;
    }

    @Transactional
    public boolean failStep(ClaimedTask claimed, String stepKey, String errorCode, String errorMessage) {
        Instant now = clock.instant();
        int updated = stepRepository.markFailed(claimed.task().id(), stepKey, claimed.leaseGeneration(),
                errorCode, errorMessage, now);
        if (updated == 0) {
            return false;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("step", stepKey);
        detail.put("errorCode", errorCode);
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.STEP_FAILED,
                TaskStatus.RUNNING, TaskStatus.RUNNING, json.toJson(detail), now);
        return true;
    }

    @Transactional
    public void succeed(ClaimedTask claimed, String resultJson, String progressJson) {
        if (!canTransitionTo(claimed.task().id(), TaskStatus.SUCCEEDED)) {
            return;
        }
        Instant now = clock.instant();
        int updated = taskRepository.markSucceeded(claimed.task().id(), claimed.leaseGeneration(),
                resultJson, progressJson, now);
        if (updated == 0) {
            return;
        }
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.TASK_SUCCEEDED,
                TaskStatus.RUNNING, TaskStatus.SUCCEEDED, null, now);
        attemptRepository.finish(claimed.attemptId(), "SUCCEEDED", null, null, now);
        enqueueOutbox(claimed, EventType.TASK_SUCCEEDED.code(), resultJson, now);
    }

    @Transactional
    public void retryLater(ClaimedTask claimed, String errorCode, String errorMessage) {
        Instant now = clock.instant();
        if (convergeIfCancelled(claimed, now)) {
            return;
        }
        if (!canTransitionTo(claimed.task().id(), TaskStatus.RETRY_WAIT)) {
            return;
        }
        Duration delay = retryPolicy.delayFor(claimed.attemptNo());
        Instant availableAt = now.plus(delay);
        int updated = taskRepository.scheduleRetry(claimed.task().id(), claimed.leaseGeneration(),
                availableAt, errorCode, errorMessage, now);
        if (updated == 0) {
            convergeIfCancelled(claimed, now);
            return;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("errorCode", errorCode);
        detail.put("attemptNo", claimed.attemptNo());
        detail.put("availableAt", availableAt.toString());
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.RETRY_SCHEDULED,
                TaskStatus.RUNNING, TaskStatus.RETRY_WAIT, json.toJson(detail), now);
        attemptRepository.finish(claimed.attemptId(), "RETRY_WAIT", errorCode, errorMessage, now);
    }

    @Transactional
    public void fail(ClaimedTask claimed, String errorCode, String errorMessage) {
        Instant now = clock.instant();
        if (convergeIfCancelled(claimed, now)) {
            return;
        }
        if (!canTransitionTo(claimed.task().id(), TaskStatus.FAILED)) {
            return;
        }
        int updated = taskRepository.markFailed(claimed.task().id(), claimed.leaseGeneration(),
                errorCode, errorMessage, now);
        if (updated == 0) {
            convergeIfCancelled(claimed, now);
            return;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("errorCode", errorCode);
        detail.put("attemptNo", claimed.attemptNo());
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.TASK_FAILED,
                TaskStatus.RUNNING, TaskStatus.FAILED, json.toJson(detail), now);
        attemptRepository.finish(claimed.attemptId(), "FAILED", errorCode, errorMessage, now);
        enqueueOutbox(claimed, EventType.TASK_FAILED.code(), null, now);
    }

    @Transactional
    public void cancel(ClaimedTask claimed) {
        if (!canTransitionTo(claimed.task().id(), TaskStatus.CANCELLED)) {
            return;
        }
        Instant now = clock.instant();
        int updated = taskRepository.markCancelled(claimed.task().id(), claimed.leaseGeneration(), now);
        if (updated == 0) {
            return;
        }
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.TASK_CANCELLED,
                TaskStatus.CANCEL_REQUESTED, TaskStatus.CANCELLED, null, now);
        attemptRepository.finish(claimed.attemptId(), "CANCELLED", null, null, now);
    }

    @Transactional
    public void abandonForCrash(ClaimedTask claimed, String stepKey) {
        Instant now = clock.instant();
        taskRepository.forceExpireLeaseForCrash(claimed.task().id(), claimed.leaseGeneration(), now);
        eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.SIMULATED_CRASH,
                TaskStatus.RUNNING, TaskStatus.RUNNING, stepDetail(stepKey), now);
        attemptRepository.finish(claimed.attemptId(), "CRASHED", ErrorCode.SIMULATED_CRASH.code(),
                "Simulated worker crash after step checkpoint", now);
    }

    private boolean convergeIfCancelled(ClaimedTask claimed, Instant now) {
        TaskRecord current = taskRepository.findById(claimed.task().id()).orElse(null);
        if (current == null) {
            return true;
        }
        if (current.status() == TaskStatus.CANCEL_REQUESTED || current.status() == TaskStatus.CANCELLED) {
            int updated = taskRepository.markCancelled(claimed.task().id(), claimed.leaseGeneration(), now);
            if (updated > 0) {
                eventRepository.append(claimed.task().id(), claimed.attemptId(), EventType.TASK_CANCELLED,
                        TaskStatus.CANCEL_REQUESTED, TaskStatus.CANCELLED, null, now);
                attemptRepository.finish(claimed.attemptId(), "CANCELLED", null, null, now);
            }
            return true;
        }
        return false;
    }

    private boolean canTransitionTo(String taskId, TaskStatus target) {
        return taskRepository.findById(taskId)
                .map(task -> task.status().canTransitionTo(target))
                .orElse(false);
    }

    private void enqueueOutbox(ClaimedTask claimed, String eventType, String resultJson, Instant now) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("taskId", claimed.task().id());
        payload.put("taskType", claimed.task().taskType());
        payload.put("eventType", eventType);
        payload.put("occurredAt", now.toString());
        if (resultJson != null && !resultJson.isBlank()) {
            payload.put("result", json.toMap(resultJson));
        }
        outboxRepository.insert(UUID.randomUUID().toString(), claimed.task().id(), eventType,
                json.toJson(payload), now, now);
    }

    private String stepDetail(String stepKey) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("step", stepKey);
        return json.toJson(detail);
    }
}