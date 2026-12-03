package com.xucheng.handler;

import com.xucheng.domain.BatchItemRecord;
import com.xucheng.domain.DocumentRecord;
import com.xucheng.domain.ErrorCategory;
import com.xucheng.domain.ErrorCode;
import com.xucheng.domain.StepResult;
import com.xucheng.domain.TaskContext;
import com.xucheng.domain.TaskExecutionException;
import com.xucheng.domain.TaskHandler;
import com.xucheng.persistence.BatchRepository;
import com.xucheng.persistence.DocumentRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The convergence node of a lightweight DAG: runs only after every document child task of a batch
 * has succeeded, aggregates their per-document results, and marks the batch COMPLETED.
 */
@Component
public class BatchSummaryHandler implements TaskHandler {

    public static final String TASK_TYPE = "batch_summary";
    private static final String SUMMARIZE = "summarize";
    private static final int TOP_KEYWORDS = 10;

    private final BatchRepository batchRepository;
    private final DocumentRepository documentRepository;
    private final JsonSupport json;
    private final Clock clock;

    public BatchSummaryHandler(BatchRepository batchRepository, DocumentRepository documentRepository,
            JsonSupport json, Clock clock) {
        this.batchRepository = batchRepository;
        this.documentRepository = documentRepository;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public String taskType() {
        return TASK_TYPE;
    }

    @Override
    public List<String> stepKeys() {
        return List.of(SUMMARIZE);
    }

    @Override
    public StepResult executeStep(String stepKey, TaskContext context) throws TaskExecutionException {
        if (!SUMMARIZE.equals(stepKey)) {
            throw new TaskExecutionException(ErrorCode.UNKNOWN_STEP, ErrorCategory.NON_RETRYABLE,
                    "Unknown step: " + stepKey);
        }
        String batchId = asString(context.payload().get("batchId"));
        if (batchId == null || batchId.isBlank()) {
            throw new TaskExecutionException(ErrorCode.INVALID_PAYLOAD, ErrorCategory.NON_RETRYABLE,
                    "payload.batchId is required");
        }

        List<BatchItemRecord> items = batchRepository.findItems(batchId);
        int documentCount = items.size();
        int completed = 0;
        long totalChars = 0;
        long totalChunks = 0;
        Map<String, Integer> keywordFreq = new HashMap<>();

        for (BatchItemRecord item : items) {
            DocumentRecord document = documentRepository.findById(item.documentId()).orElse(null);
            if (document == null || document.resultJson() == null) {
                continue;
            }
            Object parsed = json.parse(document.resultJson());
            if (parsed instanceof Map<?, ?> map) {
                totalChars += asLong(map.get("charCount"));
                totalChunks += asLong(map.get("chunkCount"));
                Object keywords = map.get("keywords");
                if (keywords instanceof List<?> list) {
                    for (Object kw : list) {
                        if (kw != null) {
                            keywordFreq.merge(kw.toString(), 1, Integer::sum);
                        }
                    }
                }
                completed++;
            }
        }

        List<String> keywords = keywordFreq.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue())
                .limit(TOP_KEYWORDS)
                .map(Map.Entry::getKey)
                .toList();
        String summary = "批次共 " + documentCount + " 篇文档，成功处理 " + completed + " 篇，累计 "
                + totalChars + " 字符 / " + totalChunks + " 分块。";

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchId", batchId);
        result.put("documentCount", documentCount);
        result.put("completed", completed);
        result.put("totalChars", totalChars);
        result.put("totalChunks", totalChunks);
        result.put("keywords", keywords);
        result.put("summary", summary);
        batchRepository.markCompleted(batchId, json.toJson(result), clock.instant());

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("summarized", true);
        output.put("batchId", batchId);
        output.put("documentCount", documentCount);
        output.put("summary", summary);
        return new StepResult(output);
    }

    @Override
    public Object assembleResult(TaskContext context) {
        Map<String, Object> summarize = asMap(context.output(SUMMARIZE));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchId", summarize.get("batchId"));
        result.put("documentCount", summarize.get("documentCount"));
        result.put("summary", summarize.get("summary"));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    private static long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }
}