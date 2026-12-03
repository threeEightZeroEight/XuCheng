package com.xucheng.application;

import com.xucheng.application.dto.EventPage;
import com.xucheng.application.dto.TaskPage;
import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.application.exception.TaskNotFoundException;
import com.xucheng.domain.StepRecord;
import com.xucheng.domain.TaskEventRecord;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.persistence.TaskStepRepository;
import com.xucheng.support.CursorCodec;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class TaskQueryService {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final TaskRepository taskRepository;
    private final TaskStepRepository stepRepository;
    private final TaskEventRepository eventRepository;
    private final CursorCodec cursorCodec;

    public TaskQueryService(TaskRepository taskRepository, TaskStepRepository stepRepository,
            TaskEventRepository eventRepository, CursorCodec cursorCodec) {
        this.taskRepository = taskRepository;
        this.stepRepository = stepRepository;
        this.eventRepository = eventRepository;
        this.cursorCodec = cursorCodec;
    }

    public TaskRecord get(String taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    public List<StepRecord> steps(String taskId) {
        get(taskId);
        return stepRepository.findByTask(taskId);
    }

    public TaskPage list(String tenantId, String statusFilter, String cursor, Integer limit) {
        int pageSize = normalizeLimit(limit);
        TaskStatus status = parseStatus(statusFilter);
        CursorCodec.Decoded decoded = cursorCodec.decode(cursor).orElse(null);
        List<TaskRecord> rows = taskRepository.findPage(
                tenantId,
                status == null ? null : status.name(),
                decoded == null ? null : decoded.timestamp(),
                decoded == null ? null : decoded.id(),
                pageSize + 1);
        String nextCursor = null;
        if (rows.size() > pageSize) {
            rows = rows.subList(0, pageSize);
            TaskRecord last = rows.get(rows.size() - 1);
            nextCursor = cursorCodec.encode(last.createdAt(), last.id());
        }
        return new TaskPage(rows, nextCursor);
    }

    public EventPage events(String taskId, String cursor, Integer limit) {
        get(taskId);
        int pageSize = normalizeLimit(limit);
        CursorCodec.Decoded decoded = cursorCodec.decode(cursor).orElse(null);
        List<TaskEventRecord> rows = eventRepository.page(
                taskId,
                decoded == null ? null : decoded.timestamp(),
                decoded == null ? null : Long.parseLong(decoded.id()),
                pageSize + 1);
        String nextCursor = null;
        if (rows.size() > pageSize) {
            rows = rows.subList(0, pageSize);
            TaskEventRecord last = rows.get(rows.size() - 1);
            nextCursor = cursorCodec.encode(last.occurredAt(), Long.toString(last.id()));
        }
        return new EventPage(rows, nextCursor);
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit < 1) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private TaskStatus parseStatus(String statusFilter) {
        if (statusFilter == null || statusFilter.isBlank()) {
            return null;
        }
        try {
            return TaskStatus.valueOf(statusFilter.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidTaskRequestException("Unknown status filter: " + statusFilter);
        }
    }
}