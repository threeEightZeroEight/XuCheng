package com.xucheng.application;

import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.application.exception.TaskNotFoundException;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Optional helper for scripted demos: force a running task's lease to expire so the recovery
 * scheduler treats it like a crashed worker. Only meaningful in the local demo.
 */
@Service
public class DemoService {

    private final TaskRepository taskRepository;
    private final TaskEventRepository eventRepository;
    private final JsonSupport json;
    private final Clock clock;

    public DemoService(TaskRepository taskRepository, TaskEventRepository eventRepository, JsonSupport json,
            Clock clock) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public TaskRecord forceExpireLease(String taskId) {
        TaskRecord task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));
        if (task.status() != TaskStatus.RUNNING) {
            throw new InvalidTaskRequestException("Only RUNNING tasks can have their lease expired; was "
                    + task.status());
        }
        Instant now = clock.instant();
        int updated = taskRepository.forceExpireLeaseForCrash(taskId, task.leaseGeneration(), now);
        if (updated > 0) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("reason", "demo forced lease expiry");
            detail.put("leaseGeneration", task.leaseGeneration());
            eventRepository.append(taskId, null, EventType.LEASE_FORCE_EXPIRED, TaskStatus.RUNNING,
                    TaskStatus.RUNNING, json.toJson(detail), now);
        }
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }
}