package com.xucheng.application;

import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.domain.DocumentRecord;
import com.xucheng.domain.TaskRecord;
import com.xucheng.handler.DocumentPipelineHandler;
import com.xucheng.persistence.TaskRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Submits a {@code document_pipeline} task for a document. If the document already has an active
 * processing task, that task is returned instead of creating a duplicate.
 */
@Service
public class DocumentProcessingService {

    private final DocumentService documentService;
    private final TaskSubmissionService submissionService;
    private final TaskRepository taskRepository;

    public DocumentProcessingService(DocumentService documentService, TaskSubmissionService submissionService,
            TaskRepository taskRepository) {
        this.documentService = documentService;
        this.submissionService = submissionService;
        this.taskRepository = taskRepository;
    }

    public TaskRecord process(String documentId) {
        DocumentRecord document = documentService.get(documentId);
        if (document.taskId() != null) {
            Optional<TaskRecord> existing = taskRepository.findById(document.taskId());
            if (existing.isPresent() && !existing.get().status().isTerminal()) {
                return existing.get();
            }
        }

        String idempotencyKey = "doc-process-" + documentId + "-"
                + UUID.randomUUID().toString().substring(0, 8);
        CreateTaskCommand command = new CreateTaskCommand(
                DocumentPipelineHandler.TASK_TYPE,
                Map.of("documentId", documentId),
                3,
                5,
                null,
                idempotencyKey,
                document.tenantId());
        SubmitResult result = submissionService.submit(command);
        documentService.markProcessing(documentId, result.task().id());
        return result.task();
    }
}