package com.xucheng.api;

import com.xucheng.api.dto.BatchItemResponse;
import com.xucheng.api.dto.BatchResponse;
import com.xucheng.api.dto.CreateBatchRequest;
import com.xucheng.application.BatchService;
import com.xucheng.security.TenantContext;
import jakarta.validation.Valid;
import java.util.List;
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
@RequestMapping("/api/v1/batches")
public class BatchController {

    private final BatchService batchService;

    public BatchController(BatchService batchService) {
        this.batchService = batchService;
    }

    @PostMapping
    public ResponseEntity<BatchResponse> create(
            @RequestHeader(name = "X-Tenant", required = false) String tenant,
            @Valid @RequestBody CreateBatchRequest request) {
        BatchService.BatchView view = batchService.create(tenant, request.name(), request.documentIds());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(view));
    }

    @GetMapping
    public List<BatchResponse> list(@RequestParam(required = false) Integer limit) {
        return batchService.list(TenantContext.current(), limit).stream().map(this::toResponse).toList();
    }

    @GetMapping("/{batchId}")
    public BatchResponse get(@PathVariable String batchId) {
        return toResponse(batchService.view(batchId));
    }

    private BatchResponse toResponse(BatchService.BatchView view) {
        List<BatchItemResponse> items = view.items().stream()
                .map(item -> new BatchItemResponse(item.documentId(), item.taskId(), item.taskStatus(),
                        item.documentStatus()))
                .toList();
        return new BatchResponse(view.batchId(), view.name(), view.status(), view.total(), view.completed(),
                view.failed(), items, view.result(), view.createdAt());
    }
}