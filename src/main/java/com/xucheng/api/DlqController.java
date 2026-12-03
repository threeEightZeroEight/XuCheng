package com.xucheng.api;

import com.xucheng.api.dto.DlqRetryRequest;
import com.xucheng.api.dto.DlqRetryResponse;
import com.xucheng.api.dto.TaskListResponse;
import com.xucheng.api.dto.TaskSummary;
import com.xucheng.application.DlqService;
import com.xucheng.application.TaskQueryService;
import com.xucheng.application.dto.TaskPage;
import com.xucheng.domain.TaskRecord;
import com.xucheng.security.TenantContext;
import com.xucheng.support.JsonSupport;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dlq")
public class DlqController {

    private final DlqService dlqService;
    private final TaskQueryService queryService;
    private final JsonSupport json;

    public DlqController(DlqService dlqService, TaskQueryService queryService, JsonSupport json) {
        this.dlqService = dlqService;
        this.queryService = queryService;
        this.json = json;
    }

    @GetMapping
    public TaskListResponse list(
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        TaskPage page = queryService.list(TenantContext.current(), "FAILED", cursor, limit);
        List<TaskSummary> items = page.items().stream().map(this::toSummary).toList();
        return new TaskListResponse(items, page.nextCursor());
    }

    @PostMapping("/retry")
    public DlqRetryResponse retry(@Valid @RequestBody DlqRetryRequest request) {
        DlqService.BatchRetryResult result = dlqService.retryBatch(TenantContext.current(), request.taskIds());
        List<DlqRetryResponse.Item> items = result.items().stream()
                .map(item -> new DlqRetryResponse.Item(item.taskId(), item.status(), item.newTaskId(),
                        item.reason()))
                .toList();
        return new DlqRetryResponse(items, result.retried(), result.skipped());
    }

    private TaskSummary toSummary(TaskRecord task) {
        return new TaskSummary(
                task.id(), task.taskType(), task.status().name(), json.parse(task.progressJson()),
                task.attemptCount(), task.maxAttempts(), task.createdAt(), task.completedAt(),
                "/api/v1/tasks/" + task.id());
    }
}