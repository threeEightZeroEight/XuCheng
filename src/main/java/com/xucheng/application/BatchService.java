package com.xucheng.application;

import com.xucheng.application.exception.BatchNotFoundException;
import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.domain.BatchItemRecord;
import com.xucheng.domain.BatchRecord;
import com.xucheng.domain.BatchStatus;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.BatchRepository;
import com.xucheng.persistence.DocumentRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class BatchService {

    private final BatchRepository batchRepository;
    private final DocumentRepository documentRepository;
    private final TaskRepository taskRepository;
    private final DocumentProcessingService documentProcessingService;
    private final JsonSupport json;
    private final Clock clock;

    public BatchService(BatchRepository batchRepository, DocumentRepository documentRepository,
            TaskRepository taskRepository, DocumentProcessingService documentProcessingService,
            JsonSupport json, Clock clock) {
        this.batchRepository = batchRepository;
        this.documentRepository = documentRepository;
        this.taskRepository = taskRepository;
        this.documentProcessingService = documentProcessingService;
        this.json = json;
        this.clock = clock;
    }

    public record ItemView(String documentId, String taskId, String taskStatus, String documentStatus) {
    }

    public record Aggregate(int total, int completed, int failed, boolean allTerminal, boolean allSucceeded,
            List<ItemView> items) {
    }

    public record BatchView(String batchId, String name, String status, int total, int completed, int failed,
            List<ItemView> items, Object result, Instant createdAt) {
    }

    public BatchView create(String tenantId, String name, List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            throw new InvalidTaskRequestException("documentIds must not be empty");
        }
        String tenant = tenantId == null || tenantId.isBlank() ? DocumentService.DEFAULT_TENANT : tenantId.trim();
        Instant now = clock.instant();
        String batchId = UUID.randomUUID().toString();
        batchRepository.insertBatch(new BatchRecord(batchId, tenant, name, BatchStatus.PROCESSING,
                documentIds.size(), null, null, now, now));
        for (String documentId : documentIds) {
            TaskRecord task = documentProcessingService.process(documentId);
            batchRepository.insertItem(new BatchItemRecord(UUID.randomUUID().toString(), batchId, documentId,
                    task.id(), now));
        }
        return view(batchId);
    }

    public BatchView view(String batchId) {
        BatchRecord batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new BatchNotFoundException(batchId));
        Aggregate aggregate = aggregate(batchId);
        return new BatchView(batch.id(), batch.name(), batch.status().name(), batch.total(),
                aggregate.completed(), aggregate.failed(), aggregate.items(),
                json.parse(batch.resultJson()), batch.createdAt());
    }

    public List<BatchView> list(String tenantId, Integer limit) {
        int pageSize = limit == null || limit < 1 ? 20 : Math.min(limit, 100);
        String tenant = tenantId == null || tenantId.isBlank() ? DocumentService.DEFAULT_TENANT : tenantId.trim();
        return batchRepository.findByTenant(tenant, pageSize).stream().map(batch -> view(batch.id())).toList();
    }

    public Aggregate aggregate(String batchId) {
        List<BatchItemRecord> items = batchRepository.findItems(batchId);
        List<ItemView> views = new ArrayList<>();
        int completed = 0;
        int failed = 0;
        boolean allTerminal = !items.isEmpty();
        for (BatchItemRecord item : items) {
            TaskRecord task = taskRepository.findById(item.taskId()).orElse(null);
            String taskStatus = task == null ? "UNKNOWN" : task.status().name();
            String documentStatus = documentRepository.findById(item.documentId())
                    .map(doc -> doc.status().name()).orElse("UNKNOWN");
            if (task == null || !task.status().isTerminal()) {
                allTerminal = false;
            }
            if (task != null && task.status() == TaskStatus.SUCCEEDED) {
                completed++;
            }
            if (task != null && (task.status() == TaskStatus.FAILED || task.status() == TaskStatus.CANCELLED)) {
                failed++;
            }
            views.add(new ItemView(item.documentId(), item.taskId(), taskStatus, documentStatus));
        }
        boolean allSucceeded = allTerminal && failed == 0;
        return new Aggregate(items.size(), completed, failed, allTerminal, allSucceeded, views);
    }

    public Optional<BatchRecord> findBatch(String batchId) {
        return batchRepository.findById(batchId);
    }

    public void attachedSummaryTask(String batchId, String summaryTaskId) {
        batchRepository.setSummaryTask(batchId, summaryTaskId, clock.instant());
    }

    public void markCompleted(String batchId, String resultJson) {
        batchRepository.markCompleted(batchId, resultJson, clock.instant());
    }

    public void markPartiallyFailed(String batchId) {
        batchRepository.markPartiallyFailed(batchId, clock.instant());
    }
}