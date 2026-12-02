package com.xucheng.application;

import com.xucheng.application.dto.SubmitResult;
import com.xucheng.application.exception.TaskNotFoundException;
import com.xucheng.application.exception.TaskNotRetryableException;
import com.xucheng.domain.DemoOptions;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.handler.TaskHandlerRegistry;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.persistence.TaskStepRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manual retry: a failed/cancelled task can be retried by creating a brand-new task that links to
 * the original via {@code parent_task_id}. The original record and its failure evidence are never
 * modified. If an in-flight retry child already exists, it is returned instead of creating another.
 */
@Service
public class TaskRetryService {

    private final TaskRepository taskRepository;
    private final TaskStepRepository stepRepository;
    private final TaskEventRepository eventRepository;
    private final TaskHandlerRegistry handlerRegistry;
    private final JsonSupport json;
    private final Clock clock;

    public TaskRetryService(TaskRepository taskRepository, TaskStepRepository stepRepository,
            TaskEventRepository eventRepository, TaskHandlerRegistry handlerRegistry, JsonSupport json,
            Clock clock) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.eventRepository = eventRepository;
        this.handlerRegistry = handlerRegistry;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public SubmitResult retry(String originalTaskId) {
        TaskRecord original = taskRepository.findByIdForUpdate(originalTaskId)
                .orElseThrow(() -> new TaskNotFoundException(originalTaskId));
        if (original.status() != TaskStatus.FAILED && original.status() != TaskStatus.CANCELLED) {
            throw new TaskNotRetryableException(
                    "Only FAILED or CANCELLED tasks can be retried; current status is " + original.status());
        }

        Optional<TaskRecord> activeChild = taskRepository.findChildrenForUpdate(originalTaskId).stream()
                .filter(child -> !child.status().isTerminal())
                .findFirst();
        if (activeChild.isPresent()) {
            return new SubmitResult(false, activeChild.get());
        }

        var handler = handlerRegistry.require(original.taskType());

        Map<String, Object> retryPayload = new LinkedHashMap<>(json.toMap(original.payloadJson()));
        retryPayload.remove(DemoOptions.PAYLOAD_KEY);
        String payloadJson = json.toJson(retryPayload);

        Map<String, Object> forHash = new LinkedHashMap<>();
        forHash.put("taskType", original.taskType());
        forHash.put("payload", retryPayload);
        String payloadHash = json.sha256Hex(json.canonical(forHash));

        Instant now = clock.instant();
        String businessKey = original.businessKey() != null ? original.businessKey() : original.id();
        String newTaskId = UUID.randomUUID().toString();
        String idempotencyKey = "retry-" + original.id() + "-"
                + UUID.randomUUID().toString().substring(0, 8);

        TaskRecord task = new TaskRecord(
                newTaskId, businessKey, original.taskType(), TaskStatus.QUEUED, payloadJson, payloadHash, null, null,
                idempotencyKey, original.clientScope(), 0, original.maxAttempts(), original.priority(),
                now, null, 0L, null, null, null, original.id(), null, null, now, now, null, null);
        taskRepository.insert(task);

        Map<String, Object> retryDetail = new LinkedHashMap<>();
        retryDetail.put("newTaskId", newTaskId);
        retryDetail.put("originalStatus", original.status().name());
        eventRepository.append(original.id(), null, EventType.TASK_RETRY_REQUESTED, original.status(),
                original.status(), json.toJson(retryDetail), now);

        Map<String, Object> accepted = new LinkedHashMap<>();
        accepted.put("taskType", original.taskType());
        accepted.put("parentTaskId", original.id());
        eventRepository.append(newTaskId, null, EventType.TASK_ACCEPTED, null, TaskStatus.QUEUED,
                json.toJson(accepted), now);

        int order = 0;
        for (String stepKey : handler.stepKeys()) {
            stepRepository.createPending(UUID.randomUUID().toString(), newTaskId, stepKey, order++,
                    businessKey + ":" + stepKey, "{}", now);
        }
        return new SubmitResult(true, task);
    }
}