package com.xucheng.application;

import com.xucheng.application.exception.TaskNotFoundException;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskCancellationService {

    private final TaskRepository taskRepository;
    private final TaskEventRepository eventRepository;
    private final Clock clock;

    public TaskCancellationService(TaskRepository taskRepository, TaskEventRepository eventRepository, Clock clock) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.clock = clock;
    }

    /**
     * Cancellation semantics (consistent across all states):
     * QUEUED / RETRY_WAIT -> CANCELLED immediately; RUNNING -> CANCEL_REQUESTED (worker stops at the
     * next step boundary); already-terminal or already-requested tasks are returned unchanged so the
     * call is idempotent.
     */
    @Transactional
    public TaskRecord cancel(String taskId) {
        TaskRecord task = taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));
        Instant now = clock.instant();
        switch (task.status()) {
            case QUEUED, RETRY_WAIT -> {
                if (taskRepository.cancelIfClaimable(taskId, now) > 0) {
                    eventRepository.append(taskId, null, EventType.TASK_CANCELLED, task.status(),
                            TaskStatus.CANCELLED, null, now);
                }
            }
            case RUNNING -> {
                if (taskRepository.requestCancelIfRunning(taskId, now) > 0) {
                    eventRepository.append(taskId, null, EventType.CANCEL_REQUESTED, TaskStatus.RUNNING,
                            TaskStatus.CANCEL_REQUESTED, null, now);
                }
            }
            default -> {
                // terminal or already requested: idempotent no-op
            }
        }
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }
}