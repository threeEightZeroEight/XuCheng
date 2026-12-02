package com.xucheng.application;

import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.application.exception.IdempotencyConflictException;
import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.config.XuchengProperties;
import com.xucheng.domain.DemoOptions;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.handler.TaskHandlerRegistry;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.persistence.TaskStepRepository;
import com.xucheng.support.JsonSupport;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskSubmissionService {

    private final TaskRepository taskRepository;
    private final TaskStepRepository stepRepository;
    private final TaskEventRepository eventRepository;
    private final TaskHandlerRegistry handlerRegistry;
    private final JsonSupport json;
    private final XuchengProperties properties;
    private final Clock clock;

    public TaskSubmissionService(TaskRepository taskRepository, TaskStepRepository stepRepository,
            TaskEventRepository eventRepository, TaskHandlerRegistry handlerRegistry, JsonSupport json,
            XuchengProperties properties, Clock clock) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.eventRepository = eventRepository;
        this.handlerRegistry = handlerRegistry;
        this.json = json;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public SubmitResult submit(CreateTaskCommand command) {
        if (command.taskType() == null || command.taskType().isBlank()) {
            throw new InvalidTaskRequestException("taskType is required");
        }
        if (command.payload() == null) {
            throw new InvalidTaskRequestException("payload is required");
        }
        if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
            throw new InvalidTaskRequestException("Idempotency-Key header is required");
        }
        String taskType = command.taskType().trim();
        var handler = handlerRegistry.require(taskType);

        int maxAttempts = command.maxAttempts() == null
                ? properties.getRetry().getDefaultMaxAttempts() : command.maxAttempts();
        if (maxAttempts < 1 || maxAttempts > 20) {
            throw new InvalidTaskRequestException("maxAttempts must be between 1 and 20");
        }
        int priority = command.priority() == null ? 5 : command.priority();

        String payloadHash = payloadHash(taskType, command.payload(), maxAttempts, priority);
        String scope = command.clientScope() == null || command.clientScope().isBlank()
                ? "local" : command.clientScope();

        Optional<TaskRecord> existing = taskRepository.findByScopeAndKey(scope, command.idempotencyKey());
        if (existing.isPresent()) {
            return resolveExisting(existing.get(), payloadHash);
        }

        Map<String, Object> storedPayload = buildStoredPayload(command);
        String payloadJson = json.toJson(storedPayload);
        int size = payloadJson.getBytes(StandardCharsets.UTF_8).length;
        if (size > properties.getTask().getMaxPayloadBytes()) {
            throw new InvalidTaskRequestException("payload exceeds max size of "
                    + properties.getTask().getMaxPayloadBytes() + " bytes");
        }

        Instant now = clock.instant();
        String taskId = UUID.randomUUID().toString();
        TaskRecord task = new TaskRecord(
                taskId, taskId, taskType, TaskStatus.QUEUED, payloadJson, payloadHash, null, null,
                command.idempotencyKey(), scope, 0, maxAttempts, priority, now, null, 0L, null, null,
                null, null, null, null, now, now, null, null);

        try {
            taskRepository.insert(task);
        } catch (DuplicateKeyException race) {
            TaskRecord concurrent = taskRepository.findByScopeAndKey(scope, command.idempotencyKey())
                    .orElseThrow(() -> race);
            return resolveExisting(concurrent, payloadHash);
        }

        Map<String, Object> accepted = new LinkedHashMap<>();
        accepted.put("taskType", taskType);
        accepted.put("maxAttempts", maxAttempts);
        eventRepository.append(taskId, null, EventType.TASK_ACCEPTED, null, TaskStatus.QUEUED,
                json.toJson(accepted), now);

        int order = 0;
        for (String stepKey : handler.stepKeys()) {
            stepRepository.createPending(UUID.randomUUID().toString(), taskId, stepKey, order++,
                    taskId + ":" + stepKey, "{}", now);
        }
        return new SubmitResult(true, task);
    }

    private SubmitResult resolveExisting(TaskRecord existing, String payloadHash) {
        if (existing.payloadHash().equals(payloadHash)) {
            return new SubmitResult(false, existing);
        }
        throw new IdempotencyConflictException("The idempotency key was already used with a different payload");
    }

    private Map<String, Object> buildStoredPayload(CreateTaskCommand command) {
        Map<String, Object> payload = new LinkedHashMap<>(command.payload());
        if (command.demo() != null && !command.demo().isEmpty()
                && properties.getDemo().isAllowFaultInjection()) {
            payload.put(DemoOptions.PAYLOAD_KEY, command.demo());
        }
        return payload;
    }

    private String payloadHash(String taskType, Map<String, Object> payload, int maxAttempts, int priority) {
        Map<String, Object> forHash = new LinkedHashMap<>();
        forHash.put("taskType", taskType);
        forHash.put("payload", payload);
        forHash.put("maxAttempts", maxAttempts);
        forHash.put("priority", priority);
        return json.sha256Hex(json.canonical(forHash));
    }
}