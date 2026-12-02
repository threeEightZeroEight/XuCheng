package com.xucheng.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xucheng.domain.DemoOptions;
import com.xucheng.domain.StepResult;
import com.xucheng.domain.TaskContext;
import com.xucheng.domain.TaskExecutionException;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.ReportSinkRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ResearchReportHandlerTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private ReportSinkRepository reportSink;
    private ResearchReportHandler handler;

    @BeforeEach
    void setUp() {
        reportSink = Mockito.mock(ReportSinkRepository.class);
        handler = new ResearchReportHandler(new DeterministicReportGenerator(), reportSink, clock);
    }

    @Test
    void saveCreatesReport() throws Exception {
        when(reportSink.createOrGet(anyString(), anyString(), any())).thenReturn("report-1");
        StepResult result = handler.executeStep("save_report", context(DemoOptions.none()));
        Map<?, ?> output = (Map<?, ?>) result.output();
        assertEquals("report-1", output.get("reportId"));
    }

    @Test
    void commitThenTimeoutFailsRetryableAndCommitsSideEffectOnce() {
        when(reportSink.exists(anyString())).thenReturn(false);
        when(reportSink.createOrGet(anyString(), anyString(), any())).thenReturn("report-1");

        TaskExecutionException ex = assertThrows(TaskExecutionException.class,
                () -> handler.executeStep("save_report", context(commitThenTimeout())));
        assertTrue(ex.isRetryable());
        verify(reportSink, times(1)).createOrGet(anyString(), anyString(), any());
    }

    @Test
    void commitThenTimeoutSucceedsWhenSideEffectAlreadyExists() throws Exception {
        when(reportSink.exists(anyString())).thenReturn(true);
        when(reportSink.createOrGet(anyString(), anyString(), any())).thenReturn("report-1");

        StepResult result = handler.executeStep("save_report", context(commitThenTimeout()));
        Map<?, ?> output = (Map<?, ?>) result.output();
        assertEquals("report-1", output.get("reportId"));
    }

    @Test
    void failPermanentThrowsNonRetryableWithoutSideEffect() {
        TaskExecutionException ex = assertThrows(TaskExecutionException.class,
                () -> handler.executeStep("save_report", context(
                        new DemoOptions("save_report", null, false, false, true, false))));
        assertFalse(ex.isRetryable());
        verify(reportSink, never()).createOrGet(anyString(), anyString(), any());
    }

    private DemoOptions commitThenTimeout() {
        return new DemoOptions("save_report", null, false, true, false, false);
    }

    private TaskContext context(DemoOptions demo) {
        TaskRecord task = new TaskRecord(
                "task-1", "task-1", "research_report", TaskStatus.RUNNING, "{}", "hash", null, null,
                "key-1", "local", 0, 3, 5, clock.instant(), null, 0L, null, null, null, null,
                null, null, clock.instant(), clock.instant(), null, null);
        TaskContext context = new TaskContext(task,
                Map.of("topic", "Java 后端任务恢复机制", "sections", List.of("现状", "方案")), demo);
        context.putOutput("draft_report", Map.of("title", "Java 后端任务恢复机制 调研报告", "sections", List.of()));
        return context;
    }
}