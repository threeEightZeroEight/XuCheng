package com.xucheng.handler;

import com.xucheng.application.DocumentService;
import com.xucheng.domain.DocumentRecord;
import com.xucheng.domain.ErrorCategory;
import com.xucheng.domain.ErrorCode;
import com.xucheng.domain.StepResult;
import com.xucheng.domain.TaskContext;
import com.xucheng.domain.TaskExecutionException;
import com.xucheng.domain.TaskHandler;
import com.xucheng.persistence.DocumentRepository;
import com.xucheng.storage.FileStorage;
import com.xucheng.support.JsonSupport;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Document intelligence pipeline running on the durable engine:
 * extract (bytes -> text) -> chunk -> analyze (summary + keywords) -> index (persist result).
 * Each step is checkpointed, so a crash resumes from the last completed step.
 */
@Component
public class DocumentPipelineHandler implements TaskHandler {

    public static final String TASK_TYPE = "document_pipeline";
    private static final String EXTRACT = "extract";
    private static final String CHUNK = "chunk";
    private static final String ANALYZE = "analyze";
    private static final String INDEX = "index";

    private static final int CHUNK_SIZE = 600;
    private static final int CHUNK_OVERLAP = 80;
    private static final int PREVIEW_CHARS = 200;
    private static final int TOP_KEYWORDS = 8;

    private final DocumentRepository documentRepository;
    private final FileStorage fileStorage;
    private final DocumentTextExtractor textExtractor;
    private final DocumentService documentService;
    private final JsonSupport json;

    public DocumentPipelineHandler(DocumentRepository documentRepository, FileStorage fileStorage,
            DocumentTextExtractor textExtractor, DocumentService documentService, JsonSupport json) {
        this.documentRepository = documentRepository;
        this.fileStorage = fileStorage;
        this.textExtractor = textExtractor;
        this.documentService = documentService;
        this.json = json;
    }

    @Override
    public String taskType() {
        return TASK_TYPE;
    }

    @Override
    public List<String> stepKeys() {
        return List.of(EXTRACT, CHUNK, ANALYZE, INDEX);
    }

    @Override
    public StepResult executeStep(String stepKey, TaskContext context) throws TaskExecutionException {
        return switch (stepKey) {
            case EXTRACT -> new StepResult(extract(context));
            case CHUNK -> new StepResult(chunk(context));
            case ANALYZE -> new StepResult(analyze(context));
            case INDEX -> new StepResult(index(context));
            default -> throw new TaskExecutionException(ErrorCode.UNKNOWN_STEP, ErrorCategory.NON_RETRYABLE,
                    "Unknown step: " + stepKey);
        };
    }

    private Map<String, Object> extract(TaskContext context) throws TaskExecutionException {
        String documentId = asString(context.payload().get("documentId"));
        if (documentId == null || documentId.isBlank()) {
            throw new TaskExecutionException(ErrorCode.INVALID_PAYLOAD, ErrorCategory.NON_RETRYABLE,
                    "payload.documentId is required");
        }
        DocumentRecord document = documentRepository.findById(documentId)
                .orElseThrow(() -> new TaskExecutionException(ErrorCode.INVALID_PAYLOAD,
                        ErrorCategory.NON_RETRYABLE, "document not found: " + documentId));

        byte[] bytes;
        try (InputStream in = fileStorage.load(document.storageKey())) {
            bytes = in.readAllBytes();
        } catch (Exception e) {
            throw new TaskExecutionException(ErrorCode.WORKER_ERROR, ErrorCategory.RETRYABLE,
                    "failed to read stored document: " + e.getMessage());
        }
        String text = textExtractor.extract(bytes, document.contentType(), document.originalFilename());
        if (text.isBlank()) {
            throw new TaskExecutionException(ErrorCode.INVALID_PAYLOAD, ErrorCategory.NON_RETRYABLE,
                    "document produced no extractable text");
        }

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("documentId", documentId);
        output.put("charCount", text.length());
        output.put("text", text);
        return output;
    }

    private Map<String, Object> chunk(TaskContext context) {
        String text = asString(asMap(context.output(EXTRACT)).get("text"));
        List<String> chunks = split(text);
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("chunkCount", chunks.size());
        output.put("chunks", chunks);
        return output;
    }

    private Map<String, Object> analyze(TaskContext context) {
        String text = asString(asMap(context.output(EXTRACT)).get("text"));
        List<String> chunks = asStringList(asMap(context.output(CHUNK)).get("chunks"));

        List<Map<String, Object>> summaries = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            String chunk = chunks.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", i);
            item.put("chars", chunk.length());
            item.put("summary", chunk.length() <= PREVIEW_CHARS ? chunk : chunk.substring(0, PREVIEW_CHARS));
            summaries.add(item);
        }
        List<String> keywords = topKeywords(text);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("keywords", keywords);
        output.put("summaries", summaries);
        output.put("summary", summaries.isEmpty() ? "" : summaries.get(0).get("summary"));
        return output;
    }

    private Map<String, Object> index(TaskContext context) throws TaskExecutionException {
        Map<String, Object> extractOut = asMap(context.output(EXTRACT));
        Map<String, Object> chunkOut = asMap(context.output(CHUNK));
        Map<String, Object> analyzeOut = asMap(context.output(ANALYZE));
        String documentId = asString(extractOut.get("documentId"));
        if (documentId == null) {
            throw new TaskExecutionException(ErrorCode.WORKER_ERROR, ErrorCategory.RETRYABLE,
                    "missing extract output");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", documentId);
        result.put("charCount", extractOut.get("charCount"));
        result.put("chunkCount", chunkOut.get("chunkCount"));
        result.put("keywords", analyzeOut.get("keywords"));
        result.put("summary", analyzeOut.get("summary"));
        result.put("chunks", analyzeOut.get("summaries"));
        documentService.markReady(documentId, json.toJson(result));

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("indexed", true);
        output.put("documentId", documentId);
        return output;
    }

    @Override
    public Object assembleResult(TaskContext context) {
        Map<String, Object> extractOut = asMap(context.output(EXTRACT));
        Map<String, Object> chunkOut = asMap(context.output(CHUNK));
        Map<String, Object> analyzeOut = asMap(context.output(ANALYZE));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documentId", extractOut.get("documentId"));
        result.put("charCount", extractOut.get("charCount"));
        result.put("chunkCount", chunkOut.get("chunkCount"));
        result.put("keywords", analyzeOut.get("keywords"));
        result.put("summary", analyzeOut.get("summary"));
        return result;
    }

    private List<String> split(String text) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return chunks;
        }
        int step = Math.max(1, CHUNK_SIZE - CHUNK_OVERLAP);
        for (int start = 0; start < text.length(); start += step) {
            int end = Math.min(text.length(), start + CHUNK_SIZE);
            chunks.add(text.substring(start, end));
            if (end >= text.length()) {
                break;
            }
        }
        return chunks;
    }

    private List<String> topKeywords(String text) {
        Map<String, Integer> freq = new HashMap<>();
        if (text != null) {
            for (String token : text.toLowerCase().split("[^\\p{L}\\p{N}]+")) {
                if (token.length() >= 4 && token.length() <= 30) {
                    freq.merge(token, 1, Integer::sum);
                }
            }
        }
        return freq.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue())
                .limit(TOP_KEYWORDS)
                .map(Map.Entry::getKey)
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static List<String> asStringList(Object value) {
        if (value instanceof List<?> list) {
            List<String> result = new ArrayList<>();
            for (Object item : list) {
                if (item != null) {
                    result.add(item.toString());
                }
            }
            return result;
        }
        return List.of();
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}