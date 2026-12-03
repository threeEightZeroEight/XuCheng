package com.xucheng.application;

import com.xucheng.application.dto.SubmitResult;
import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Dead-letter handling: FAILED (and CANCELLED) tasks can be batch-retried with tenant isolation.
 * Each retry delegates to {@link TaskRetryService}, which creates a linked child task and preserves
 * the original failure evidence.
 */
@Service
public class DlqService {

    private final TaskRepository taskRepository;
    private final TaskRetryService retryService;

    public DlqService(TaskRepository taskRepository, TaskRetryService retryService) {
        this.taskRepository = taskRepository;
        this.retryService = retryService;
    }

    public record RetryItem(String taskId, String status, String newTaskId, String reason) {
    }

    public record BatchRetryResult(List<RetryItem> items, int retried, int skipped) {
    }

    public BatchRetryResult retryBatch(String tenantId, List<String> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            throw new InvalidTaskRequestException("taskIds must not be empty");
        }
        List<RetryItem> items = new ArrayList<>();
        int retried = 0;
        int skipped = 0;
        for (String taskId : taskIds) {
            TaskRecord task = taskRepository.findById(taskId).orElse(null);
            if (task == null) {
                items.add(new RetryItem(taskId, "SKIPPED", null, "NOT_FOUND"));
                skipped++;
                continue;
            }
            if (!tenantId.equals(task.clientScope())) {
                items.add(new RetryItem(taskId, "SKIPPED", null, "FORBIDDEN"));
                skipped++;
                continue;
            }
            if (task.status() != TaskStatus.FAILED && task.status() != TaskStatus.CANCELLED) {
                items.add(new RetryItem(taskId, "SKIPPED", null, "NOT_FAILED"));
                skipped++;
                continue;
            }
            try {
                SubmitResult result = retryService.retry(taskId);
                if (result.created()) {
                    items.add(new RetryItem(taskId, "RETRIED", result.task().id(), null));
                    retried++;
                } else {
                    items.add(new RetryItem(taskId, "SKIPPED", result.task().id(), "ALREADY_RETRYING"));
                    skipped++;
                }
            } catch (RuntimeException e) {
                items.add(new RetryItem(taskId, "ERROR", null, e.getMessage()));
                skipped++;
            }
        }
        return new BatchRetryResult(items, retried, skipped);
    }
}