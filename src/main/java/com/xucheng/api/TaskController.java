package com.xucheng.api;

import com.xucheng.api.dto.CreateTaskRequest;
import com.xucheng.api.dto.CreateTaskResponse;
import com.xucheng.api.dto.EventListResponse;
import com.xucheng.api.dto.EventResponse;
import com.xucheng.api.dto.TaskListResponse;
import com.xucheng.api.dto.TaskResponse;
import com.xucheng.api.dto.TaskSummary;
import com.xucheng.application.TaskCancellationService;
import com.xucheng.application.TaskQueryService;
import com.xucheng.application.TaskRetryService;
import com.xucheng.application.TaskSubmissionService;
import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.EventPage;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.application.dto.TaskPage;
import com.xucheng.domain.StepRecord;
import com.xucheng.domain.TaskEventRecord;
import com.xucheng.domain.TaskRecord;
import com.xucheng.security.TenantContext;
import com.xucheng.support.JsonSupport;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskSubmissionService submissionService;
    private final TaskQueryService queryService;
    private final TaskCancellationService cancellationService;
    private final TaskRetryService retryService;
    private final JsonSupport json;

    public TaskController(TaskSubmissionService submissionService, TaskQueryService queryService,
            TaskCancellationService cancellationService, TaskRetryService retryService, JsonSupport json) {
        this.submissionService = submissionService;
        this.queryService = queryService;
        this.cancellationService = cancellationService;
        this.retryService = retryService;
        this.json = json;
    }

    @PostMapping
    public ResponseEntity<CreateTaskResponse> create(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTaskRequest request) {
        CreateTaskRequest.Options options = request.options();
        CreateTaskCommand command = new CreateTaskCommand(
                request.taskType(),
                request.payload(),
                options == null ? null : options.maxAttempts(),
                options == null ? null : options.priority(),
                options == null ? null : options.demo(),
                idempotencyKey,
                TenantContext.current());
        SubmitResult result = submissionService.submit(command);
        String statusUrl = statusUrl(result.task().id());
        CreateTaskResponse body = new CreateTaskResponse(
                result.task().id(), result.task().status().name(), result.task().createdAt(), statusUrl);
        if (result.created()) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).header(HttpHeaders.LOCATION, statusUrl).body(body);
        }
        return ResponseEntity.ok(body);
    }

    @GetMapping("/{taskId}")
    public TaskResponse get(@PathVariable String taskId) {
        return toResponse(queryService.get(taskId));
    }

    @GetMapping
    public TaskListResponse list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        TaskPage page = queryService.list(TenantContext.current(), status, cursor, limit);
        List<TaskSummary> items = page.items().stream().map(this::toSummary).toList();
        return new TaskListResponse(items, page.nextCursor());
    }

    @PostMapping("/{taskId}/cancel")
    public TaskResponse cancel(@PathVariable String taskId) {
        return toResponse(cancellationService.cancel(taskId));
    }

    @PostMapping("/{taskId}/retry")
    public ResponseEntity<TaskResponse> retry(@PathVariable String taskId) {
        SubmitResult result = retryService.retry(taskId);
        return result.created()
                ? ResponseEntity.status(HttpStatus.ACCEPTED).body(toResponse(result.task()))
                : ResponseEntity.ok(toResponse(result.task()));
    }

    @GetMapping("/{taskId}/events")
    public EventListResponse events(
            @PathVariable String taskId,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        EventPage page = queryService.events(taskId, cursor, limit);
        List<EventResponse> items = page.items().stream().map(this::toEvent).toList();
        return new EventListResponse(items, page.nextCursor());
    }

    @GetMapping("/{taskId}/steps")
    public List<StepRecord> steps(@PathVariable String taskId) {
        return queryService.steps(taskId);
    }

    private TaskResponse toResponse(TaskRecord task) {
        return new TaskResponse(
                task.id(), task.taskType(), task.status().name(),
                json.parse(task.progressJson()), json.parse(task.resultJson()),
                task.attemptCount(), task.maxAttempts(), task.errorCode(), task.errorMessage(),
                task.createdAt(), task.startedAt(), task.completedAt(), statusUrl(task.id()));
    }

    private TaskSummary toSummary(TaskRecord task) {
        return new TaskSummary(
                task.id(), task.taskType(), task.status().name(),
                json.parse(task.progressJson()), task.attemptCount(), task.maxAttempts(),
                task.createdAt(), task.completedAt(), statusUrl(task.id()));
    }

    private EventResponse toEvent(TaskEventRecord event) {
        return new EventResponse(
                event.id(), event.eventType(), event.fromStatus(), event.toStatus(),
                json.parse(event.detailJson()), event.occurredAt());
    }

    private String statusUrl(String taskId) {
        return "/api/v1/tasks/" + taskId;
    }
}