package com.xucheng.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.application.RetryPolicy;
import com.xucheng.application.TaskClaimService;
import com.xucheng.application.TaskQueryService;
import com.xucheng.application.TaskSubmissionService;
import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.application.exception.IdempotencyConflictException;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.StepRecord;
import com.xucheng.domain.StepStatus;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.ReportSinkRepository;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.support.JsonSupport;
import com.xucheng.worker.LeaseRecoveryScheduler;
import com.xucheng.worker.TaskExecutionEngine;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(properties = {
        "xucheng.worker.enabled=false",
        "xucheng.demo.allow-fault-injection=true",
        "xucheng.retry.base-delay=50ms",
        "xucheng.retry.max-delay=100ms"
})
class TaskEngineIntegrationTest {

    private static final String DB_URL;
    private static final String DB_USER;
    private static final String DB_PASSWORD;
    private static MySQLContainer<?> container;

    static {
        String externalUrl = System.getenv("XUCHENG_TEST_DB_URL");
        if (externalUrl != null && !externalUrl.isBlank()) {
            DB_URL = externalUrl;
            DB_USER = System.getenv().getOrDefault("XUCHENG_TEST_DB_USER", "xucheng");
            DB_PASSWORD = System.getenv().getOrDefault("XUCHENG_TEST_DB_PASSWORD", "xucheng");
        } else {
            container = new MySQLContainer<>("mysql:8.0").withDatabaseName("xucheng");
            container.start();
            DB_URL = container.getJdbcUrl()
                    + "?useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true";
            DB_USER = container.getUsername();
            DB_PASSWORD = container.getPassword();
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> DB_URL);
        registry.add("spring.datasource.username", () -> DB_USER);
        registry.add("spring.datasource.password", () -> DB_PASSWORD);
    }

    @AfterAll
    static void stopContainer() {
        if (container != null) {
            container.stop();
        }
    }

    @Autowired
    private TaskSubmissionService submissionService;
    @Autowired
    private TaskClaimService claimService;
    @Autowired
    private TaskExecutionEngine engine;
    @Autowired
    private TaskQueryService queryService;
    @Autowired
    private ReportSinkRepository reportSink;
    @Autowired
    private TaskRepository taskRepository;
    @Autowired
    private TaskEventRepository eventRepository;
    @Autowired
    private RetryPolicy retryPolicy;
    @Autowired
    private JsonSupport json;
    @Autowired
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM outbox_events");
        jdbc.execute("DELETE FROM task_events");
        jdbc.execute("DELETE FROM task_attempts");
        jdbc.execute("DELETE FROM task_steps");
        jdbc.execute("DELETE FROM simulated_reports");
        jdbc.execute("DELETE FROM tasks");
    }

    private CreateTaskCommand normalCommand(String key) {
        return new CreateTaskCommand("research_report",
                Map.of("topic", "主题-" + key, "sections", List.of("现状", "方案", "风险")),
                3, 5, null, key, "local");
    }

    @Test
    void idempotentSubmissionReturnsSameTaskAndRejectsDifferentPayload() {
        String key = "idem-" + UUID.randomUUID();
        SubmitResult first = submissionService.submit(normalCommand(key));
        assertTrue(first.created());
        assertEquals(TaskStatus.QUEUED, first.task().status());

        SubmitResult replay = submissionService.submit(normalCommand(key));
        assertFalse(replay.created());
        assertEquals(first.task().id(), replay.task().id());

        CreateTaskCommand differentPayload = new CreateTaskCommand("research_report",
                Map.of("topic", "另一个主题", "sections", List.of("x")), 3, 5, null, key, "local");
        assertThrows(IdempotencyConflictException.class, () -> submissionService.submit(differentPayload));
    }

    @Test
    void claimIsMutuallyExclusiveAndIncrementsFencingToken() {
        SubmitResult submitted = submissionService.submit(normalCommand("claim-" + UUID.randomUUID()));

        List<ClaimedTask> first = claimService.claim("worker-a", 5);
        assertEquals(1, first.size());
        assertEquals(1L, first.get(0).leaseGeneration());
        assertEquals(1, first.get(0).attemptNo());

        List<ClaimedTask> second = claimService.claim("worker-b", 5);
        assertTrue(second.isEmpty(), "a claimed (RUNNING) task must not be claimable again");

        TaskRecord task = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.RUNNING, task.status());
        assertEquals(1L, task.leaseGeneration());
    }

    @Test
    void executionCheckpointsAllStepsAndSucceeds() {
        SubmitResult submitted = submissionService.submit(normalCommand("exec-" + UUID.randomUUID()));
        ClaimedTask claimed = claimService.claim("worker-a", 5).get(0);

        engine.execute(claimed);

        TaskRecord task = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.SUCCEEDED, task.status());
        assertNotNull(task.resultJson());

        List<StepRecord> steps = queryService.steps(submitted.task().id());
        assertEquals(3, steps.size());
        assertTrue(steps.stream().allMatch(step -> step.status() == StepStatus.SUCCEEDED));

        Long outbox = jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?", Long.class, task.id());
        assertEquals(1L, outbox);
    }

    @Test
    void commitThenTimeoutRetriesAndDeduplicatesSideEffect() throws InterruptedException {
        String key = "ctt-" + UUID.randomUUID();
        CreateTaskCommand command = new CreateTaskCommand("research_report",
                Map.of("topic", "幂等演示", "sections", List.of("现状")),
                3, 5, Map.of("step", "save_report", "commitThenTimeout", true), key, "local");
        SubmitResult submitted = submissionService.submit(command);

        ClaimedTask firstAttempt = claimService.claim("worker-a", 5).get(0);
        engine.execute(firstAttempt);

        TaskRecord afterTimeout = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.RETRY_WAIT, afterTimeout.status());
        assertEquals(1L, countReports(), "side effect should have been committed exactly once");

        Thread.sleep(150);
        List<ClaimedTask> retry = claimService.claim("worker-b", 5);
        assertEquals(1, retry.size());
        assertEquals(2, retry.get(0).attemptNo());
        engine.execute(retry.get(0));

        TaskRecord completed = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.SUCCEEDED, completed.status());
        assertEquals(1L, countReports(), "retry must not create a duplicate report");

        Integer collectAttempts = jdbc.queryForObject(
                "SELECT attempt_count FROM task_steps WHERE task_id = ? AND step_key = 'collect_sources'",
                Integer.class, submitted.task().id());
        assertEquals(1, collectAttempts, "checkpointed steps must not be re-executed on retry");
    }

    @Test
    void expiredLeaseIsRecoveredAndTaskCanBeReclaimed() throws InterruptedException {
        SubmitResult submitted = submissionService.submit(normalCommand("rec-" + UUID.randomUUID()));
        ClaimedTask claimed = claimService.claim("worker-a", 5).get(0);

        taskRepository.forceExpireLeaseForCrash(submitted.task().id(), claimed.leaseGeneration(), Instant.now());

        LeaseRecoveryScheduler recovery = new LeaseRecoveryScheduler(
                taskRepository, eventRepository, retryPolicy, json, clock);
        recovery.recoverExpiredLeases();

        TaskRecord recovered = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.RETRY_WAIT, recovered.status());

        Thread.sleep(150);
        List<ClaimedTask> reclaimed = claimService.claim("worker-b", 5);
        assertEquals(1, reclaimed.size());
        assertEquals(2, reclaimed.get(0).attemptNo());
    }

    @Test
    void reportSinkDeduplicatesByIdempotencyKey() {
        String key = "sink-" + UUID.randomUUID();
        String first = reportSink.createOrGet(key, "标题", Instant.now());
        String second = reportSink.createOrGet(key, "另一个标题", Instant.now());
        assertEquals(first, second);
    }

    private long countReports() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM simulated_reports", Long.class);
        return count == null ? 0 : count;
    }
}