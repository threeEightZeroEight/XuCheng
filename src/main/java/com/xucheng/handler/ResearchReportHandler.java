package com.xucheng.handler;

import com.xucheng.domain.DemoOptions;
import com.xucheng.domain.ErrorCategory;
import com.xucheng.domain.ErrorCode;
import com.xucheng.domain.StepResult;
import com.xucheng.domain.TaskContext;
import com.xucheng.domain.TaskExecutionException;
import com.xucheng.domain.TaskHandler;
import com.xucheng.persistence.ReportSinkRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Example {@code research_report} workflow with three fixed steps:
 * collect_sources -> draft_report -> save_report. The save step performs a simulated external
 * side effect that is deduplicated by the stable step idempotency key.
 */
@Component
public class ResearchReportHandler implements TaskHandler {

    public static final String TASK_TYPE = "research_report";
    private static final String COLLECT = ResearchReportSteps.COLLECT_SOURCES;
    private static final String DRAFT = ResearchReportSteps.DRAFT_REPORT;
    private static final String SAVE = ResearchReportSteps.SAVE_REPORT;

    private final ReportGenerator reportGenerator;
    private final ReportSinkRepository reportSink;
    private final Clock clock;

    public ResearchReportHandler(ReportGenerator reportGenerator, ReportSinkRepository reportSink, Clock clock) {
        this.reportGenerator = reportGenerator;
        this.reportSink = reportSink;
        this.clock = clock;
    }

    @Override
    public String taskType() {
        return TASK_TYPE;
    }

    @Override
    public List<String> stepKeys() {
        return List.of(COLLECT, DRAFT, SAVE);
    }

    @Override
    public StepResult executeStep(String stepKey, TaskContext context) throws TaskExecutionException {
        return switch (stepKey) {
            case COLLECT -> new StepResult(collectSources(context));
            case DRAFT -> new StepResult(draftReport(context));
            case SAVE -> new StepResult(saveReport(context));
            default -> throw new TaskExecutionException(ErrorCode.UNKNOWN_STEP, ErrorCategory.NON_RETRYABLE,
                    "Unknown step: " + stepKey);
        };
    }

    private Map<String, Object> collectSources(TaskContext context) throws TaskExecutionException {
        String topic = asString(context.payload().get("topic"));
        if (topic == null || topic.isBlank()) {
            throw new TaskExecutionException(ErrorCode.INVALID_PAYLOAD, ErrorCategory.NON_RETRYABLE,
                    "payload.topic is required");
        }
        List<ResearchSource> sources = ReportFixtures.sourcesFor(topic);
        List<Map<String, Object>> sourceMaps = new ArrayList<>();
        for (ResearchSource source : sources) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", source.id());
            item.put("title", source.title());
            item.put("snippet", source.snippet());
            sourceMaps.add(item);
        }
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("topic", topic);
        output.put("sourceCount", sources.size());
        output.put("sources", sourceMaps);
        return output;
    }

    private Map<String, Object> draftReport(TaskContext context) throws TaskExecutionException {
        String topic = asString(context.payload().get("topic"));
        List<String> sections = asStringList(context.payload().get("sections"));
        List<ResearchSource> sources = readSources(context.output(COLLECT));
        DraftReport draft = reportGenerator.generate(topic, sections, sources);

        List<Map<String, Object>> sectionMaps = new ArrayList<>();
        for (ReportSection section : draft.sections()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("heading", section.heading());
            item.put("body", section.body());
            sectionMaps.add(item);
        }
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("title", draft.title());
        output.put("sections", sectionMaps);
        return output;
    }

    private Map<String, Object> saveReport(TaskContext context) throws TaskExecutionException {
        String idempotencyKey = context.idempotencyKeyFor(SAVE);
        Map<String, Object> draft = asMap(context.output(DRAFT));
        String title = asString(draft.get("title"));
        DemoOptions demo = context.demo();

        if (demo.targets(SAVE)) {
            if (demo.failPermanent()) {
                throw new TaskExecutionException(ErrorCode.BUSINESS_RULE_REJECTED, ErrorCategory.NON_RETRYABLE,
                        "Report rejected by a business rule (demo)");
            }
            if (demo.failBeforeEffect()) {
                throw new TaskExecutionException(ErrorCode.DOWNSTREAM_TIMEOUT, ErrorCategory.RETRYABLE,
                        "Simulated downstream timeout before committing the side effect");
            }
            if (demo.commitThenTimeout() && !reportSink.exists(idempotencyKey)) {
                reportSink.createOrGet(idempotencyKey, title, clock.instant());
                throw new TaskExecutionException(ErrorCode.DOWNSTREAM_TIMEOUT, ErrorCategory.RETRYABLE,
                        "Simulated timeout after the side effect was committed");
            }
        }

        String reportId = reportSink.createOrGet(idempotencyKey, title, clock.instant());
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("reportId", reportId);
        output.put("title", title);
        return output;
    }

    @Override
    public Object assembleResult(TaskContext context) {
        Map<String, Object> draft = asMap(context.output(DRAFT));
        Map<String, Object> saved = asMap(context.output(SAVE));
        Map<String, Object> collected = asMap(context.output(COLLECT));

        List<String> sourceIds = new ArrayList<>();
        for (Map<String, Object> source : asListOfMaps(collected.get("sources"))) {
            sourceIds.add(asString(source.get("id")));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reportId", saved.get("reportId"));
        result.put("title", draft.get("title"));
        result.put("sections", draft.get("sections"));
        result.put("sourceIds", sourceIds);
        result.put("generatedAt", clock.instant().toString());
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asListOfMaps(Object value) {
        if (value instanceof List<?> list) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    result.add((Map<String, Object>) map);
                }
            }
            return result;
        }
        return List.of();
    }

    private static List<ResearchSource> readSources(Object collected) {
        List<ResearchSource> sources = new ArrayList<>();
        for (Map<String, Object> item : asListOfMaps(asMap(collected).get("sources"))) {
            sources.add(new ResearchSource(asString(item.get("id")), asString(item.get("title")),
                    asString(item.get("snippet"))));
        }
        return sources;
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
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
}