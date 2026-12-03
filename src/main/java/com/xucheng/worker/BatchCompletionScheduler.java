package com.xucheng.worker;

import com.xucheng.application.BatchService;
import com.xucheng.application.TaskSubmissionService;
import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.domain.BatchRecord;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.handler.BatchSummaryHandler;
import com.xucheng.persistence.BatchRepository;
import com.xucheng.persistence.TaskRepository;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Implements the "dependency edge" of a batch DAG without a general-purpose workflow engine: once
 * every child task of a PROCESSING batch is terminal, it either schedules the summary (all
 * succeeded) or marks the batch PARTIALLY_FAILED.
 */
@Component
@ConditionalOnProperty(name = "xucheng.worker.enabled", havingValue = "true", matchIfMissing = true)
public class BatchCompletionScheduler {

    private static final Logger log = LoggerFactory.getLogger(BatchCompletionScheduler.class);

    private final BatchRepository batchRepository;
    private final BatchService batchService;
    private final TaskSubmissionService submissionService;
    private final TaskRepository taskRepository;

    public BatchCompletionScheduler(BatchRepository batchRepository, BatchService batchService,
            TaskSubmissionService submissionService, TaskRepository taskRepository) {
        this.batchRepository = batchRepository;
        this.batchService = batchService;
        this.submissionService = submissionService;
        this.taskRepository = taskRepository;
    }

    @Scheduled(fixedDelayString = "${xucheng.batch.scan-interval:1000ms}")
    public void scanOnce() {
        for (BatchRecord batch : batchRepository.findProcessing(16)) {
            if (batch.summaryTaskId() != null) {
                TaskRecord summary = taskRepository.findById(batch.summaryTaskId()).orElse(null);
                if (summary != null && summary.status().isTerminal() && summary.status() != TaskStatus.SUCCEEDED) {
                    batchService.markPartiallyFailed(batch.id());
                }
                continue;
            }

            BatchService.Aggregate aggregate = batchService.aggregate(batch.id());
            if (!aggregate.allTerminal()) {
                continue;
            }
            if (aggregate.allSucceeded()) {
                SubmitResult result = submissionService.submit(new CreateTaskCommand(
                        BatchSummaryHandler.TASK_TYPE,
                        Map.of("batchId", batch.id()),
                        3,
                        5,
                        null,
                        "batch-summary-" + batch.id() + "-" + UUID.randomUUID().toString().substring(0, 8),
                        batch.tenantId()));
                batchService.attachedSummaryTask(batch.id(), result.task().id());
                log.info("Batch {} children done; scheduled summary task {}", batch.id(), result.task().id());
            } else {
                batchService.markPartiallyFailed(batch.id());
                log.warn("Batch {} finished with failures", batch.id());
            }
        }
    }
}