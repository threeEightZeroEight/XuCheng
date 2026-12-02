package com.xucheng.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.application.RetryPolicy;
import com.xucheng.application.TaskClaimService;
import com.xucheng.application.TaskExecutionService;
import com.xucheng.application.TaskQueryService;
import com.xucheng.application.TaskRetryService;
import com.xucheng.application.TaskSubmissionService;
import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.application.exception.IdempotencyConflictException;
import com.xucheng.config.XuchengProperties;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.StepRecord;
import com.xucheng.domain.StepStatus;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.outbox.OutboxDispatcher;
import com.xucheng.outbox.WebhookSender;
import com.xucheng.persistence.OutboxRepository;
import com.xucheng.persistence.PendingOutbox;
import com.xucheng.persistence.ReportSinkRepository;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.support.JsonSupport;
import com.xucheng.worker.LeaseRecoveryScheduler;
import com.xucheng.worker.TaskExecutionEngine;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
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
    private TaskRetryService retryService;
    @Autowired
    private TaskExecutionService executionService;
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
    @Autowired
    private OutboxRepository outboxRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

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

    @Test
    void concurrentWorkersNeverDoubleClaim() throws Exception {
        int taskCount = 30;
        for (int i = 0; i < taskCount; i++) {
            submissionService.submit(normalCommand("conc-" + i + "-" + UUID.randomUUID()));
        }

        int workerCount = 8;
        ExecutorService pool = Executors.newFixedThreadPool(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<ClaimedTask>>> futures = new ArrayList<>();
        for (int w = 0; w < workerCount; w++) {
            final String workerId = "worker-" + w;
            futures.add(pool.submit(() -> {
                start.await();
                List<ClaimedTask> all = new ArrayList<>();
                int guard = 0;
                while (guard++ < 200) {
                    List<ClaimedTask> batch = claimService.claim(workerId, 4);
                    if (batch.isEmpty()) {
                        break;
                    }
                    all.addAll(batch);
                }
                return all;
            }));
        }
        start.countDown();

        Map<String, Integer> claimCounts = new HashMap<>();
        int totalClaimed = 0;
        for (Future<List<ClaimedTask>> future : futures) {
            for (ClaimedTask claimed : future.get(60, TimeUnit.SECONDS)) {
                claimCounts.merge(claimed.task().id(), 1, Integer::sum);
                totalClaimed++;
            }
        }
        pool.shutdownNow();

        assertEquals(taskCount, claimCounts.size(), "every queued task should be claimed exactly once");
        assertEquals(taskCount, totalClaimed, "no task should be claimed more than once");
        assertTrue(claimCounts.values().stream().allMatch(count -> count == 1),
                "a task must never be handed to two workers");
    }

    @Test
    void staleLeaseGenerationCannotWriteBack() throws Exception {
        SubmitResult submitted = submissionService.submit(normalCommand("stale-" + UUID.randomUUID()));
        ClaimedTask first = claimService.claim("worker-a", 5).get(0);
        long staleGeneration = first.leaseGeneration();

        taskRepository.forceExpireLeaseForCrash(submitted.task().id(), staleGeneration, Instant.now());
        new LeaseRecoveryScheduler(taskRepository, eventRepository, retryPolicy, json, clock)
                .recoverExpiredLeases();
        Thread.sleep(150);

        ClaimedTask second = claimService.claim("worker-b", 5).get(0);
        assertEquals(2L, second.leaseGeneration());

        int updated = taskRepository.markSucceeded(submitted.task().id(), staleGeneration, "{}", "{}",
                Instant.now());
        assertEquals(0, updated, "a stale lease generation must not overwrite the newer execution");
    }

    @Test
    void outboxRetriesFailedDeliveryThenMarksDead() {
        String outboxId = UUID.randomUUID().toString();
        outboxRepository.insert(outboxId, UUID.randomUUID().toString(), "TASK_SUCCEEDED",
                "{\"taskId\":\"t\"}", Instant.now(), Instant.now());

        XuchengProperties props = new XuchengProperties();
        props.getDemo().getWebhook().setUrl("http://localhost:9/webhook");
        props.getDemo().getWebhook().setSecret("secret");
        props.getDemo().getWebhook().setMaxAttempts(2);
        WebhookSender failingSender = (config, event) -> {
            throw new RuntimeException("downstream boom");
        };
        OutboxDispatcher dispatcher = new OutboxDispatcher(outboxRepository, failingSender, props, clock,
                transactionManager);

        dispatcher.dispatch();
        Map<String, Object> afterFirst = jdbc.queryForMap(
                "SELECT status, attempt_count FROM outbox_events WHERE id = ?", outboxId);
        assertEquals("PENDING", afterFirst.get("status"));
        assertEquals(1, ((Number) afterFirst.get("attempt_count")).intValue());

        jdbc.update("UPDATE outbox_events SET available_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), outboxId);
        dispatcher.dispatch();
        Map<String, Object> afterSecond = jdbc.queryForMap(
                "SELECT status, attempt_count FROM outbox_events WHERE id = ?", outboxId);
        assertEquals("DEAD", afterSecond.get("status"));
        assertEquals(2, ((Number) afterSecond.get("attempt_count")).intValue());
    }

    @Test
    void outboxIsMarkedSentOnSuccessfulDelivery() {
        String outboxId = UUID.randomUUID().toString();
        outboxRepository.insert(outboxId, UUID.randomUUID().toString(), "TASK_SUCCEEDED",
                "{\"taskId\":\"t\"}", Instant.now(), Instant.now());

        XuchengProperties props = new XuchengProperties();
        props.getDemo().getWebhook().setUrl("http://localhost:9/webhook");
        props.getDemo().getWebhook().setMaxAttempts(3);
        WebhookSender okSender = (config, event) -> {
            // delivered
        };
        new OutboxDispatcher(outboxRepository, okSender, props, clock, transactionManager).dispatch();

        String status = jdbc.queryForObject("SELECT status FROM outbox_events WHERE id = ?", String.class, outboxId);
        assertEquals("SENT", status);
    }

    @Test
    void manualRetryCreatesChildAndPreservesOriginal() {
        String key = "retry-" + UUID.randomUUID();
        CreateTaskCommand command = new CreateTaskCommand("research_report",
                Map.of("topic", "重试演示", "sections", List.of("现状")),
                3, 5, Map.of("step", "save_report", "failPermanent", true), key, "local");
        SubmitResult submitted = submissionService.submit(command);
        ClaimedTask claimed = claimService.claim("worker-a", 5).get(0);
        engine.execute(claimed);

        TaskRecord original = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.FAILED, original.status());

        SubmitResult retry = retryService.retry(original.id());
        assertTrue(retry.created());
        assertNotEquals(original.id(), retry.task().id());
        assertEquals(original.id(), retry.task().parentTaskId());
        assertEquals(TaskStatus.QUEUED, retry.task().status());
        assertEquals(TaskStatus.FAILED, queryService.get(original.id()).status(),
                "the original failure evidence must be preserved");

        SubmitResult again = retryService.retry(original.id());
        assertFalse(again.created(), "retrying while a child is active returns the existing child");
        assertEquals(retry.task().id(), again.task().id());

        ClaimedTask child = claimService.claim("worker-b", 10).stream()
                .filter(c -> c.task().id().equals(retry.task().id()))
                .findFirst().orElseThrow();
        engine.execute(child);
        assertEquals(TaskStatus.SUCCEEDED, queryService.get(retry.task().id()).status(),
                "the retried child drops demo fault flags and can succeed");
    }

    @Test
    void cancellationWinsOverRetryableFailure() {
        SubmitResult submitted = submissionService.submit(normalCommand("cancel-fail-" + UUID.randomUUID()));
        ClaimedTask claimed = claimService.claim("worker-a", 5).get(0);

        taskRepository.requestCancelIfRunning(submitted.task().id(), clock.instant());
        boolean recorded = executionService.failStep(claimed, "save_report", "DOWNSTREAM_TIMEOUT", "boom");
        assertFalse(recorded, "step write is rejected once the task is no longer RUNNING");
        executionService.retryLater(claimed, "DOWNSTREAM_TIMEOUT", "boom");

        TaskRecord after = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.CANCELLED, after.status(), "cancel must win over a retryable failure");
        assertNull(after.leaseOwner());
    }

    @Test
    void outboxClaimMarksProcessingAndIsNotReclaimed() {
        String outboxId = UUID.randomUUID().toString();
        outboxRepository.insert(outboxId, "agg", "TASK_SUCCEEDED", "{}", Instant.now(), Instant.now());
        Instant now = clock.instant();

        List<PendingOutbox> first = outboxRepository.claimPending(10, "worker-1", now, now.plusSeconds(60));
        assertEquals(1, first.size());
        assertEquals("PROCESSING", jdbc.queryForObject(
                "SELECT status FROM outbox_events WHERE id = ?", String.class, outboxId));

        List<PendingOutbox> second = outboxRepository.claimPending(10, "worker-2", now, now.plusSeconds(60));
        assertTrue(second.isEmpty(), "a PROCESSING event with a live lease must not be claimed again");
    }

    @Test
    void outboxReclaimsStaleProcessingLease() {
        String outboxId = UUID.randomUUID().toString();
        outboxRepository.insert(outboxId, "agg", "TASK_SUCCEEDED", "{}", Instant.now(), Instant.now());
        Instant now = clock.instant();

        outboxRepository.claimPending(10, "worker-1", now, now.minusSeconds(1));
        List<PendingOutbox> reclaimed = outboxRepository.claimPending(10, "worker-2", now, now.plusSeconds(60));
        assertEquals(1, reclaimed.size(), "a PROCESSING event with an expired lease must be reclaimed");
    }

    @Test
    void manualRetryDoesNotDuplicateCommittedSideEffect() {
        String key = "retry-dedup-" + UUID.randomUUID();
        CreateTaskCommand command = new CreateTaskCommand("research_report",
                Map.of("topic", "副作用去重", "sections", List.of("现状")),
                1, 5, Map.of("step", "save_report", "commitThenTimeout", true), key, "local");
        SubmitResult submitted = submissionService.submit(command);

        ClaimedTask failed = claimService.claim("worker-a", 5).get(0);
        engine.execute(failed);

        TaskRecord original = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.FAILED, original.status());
        assertEquals(1L, countReports(), "first attempt committed the side effect once");

        SubmitResult retry = retryService.retry(original.id());
        assertEquals(original.id(), retry.task().parentTaskId());
        ClaimedTask child = claimService.claim("worker-b", 10).stream()
                .filter(c -> c.task().id().equals(retry.task().id())).findFirst().orElseThrow();
        engine.execute(child);

        assertEquals(TaskStatus.SUCCEEDED, queryService.get(retry.task().id()).status());
        assertEquals(1L, countReports(), "the retry must reuse the already-committed side effect");
    }

    @Test
    void concurrentRetryCreatesOnlyOneActiveChild() throws Exception {
        String key = "retry-conc-" + UUID.randomUUID();
        CreateTaskCommand command = new CreateTaskCommand("research_report",
                Map.of("topic", "并发重试", "sections", List.of("现状")),
                3, 5, Map.of("step", "save_report", "failPermanent", true), key, "local");
        SubmitResult submitted = submissionService.submit(command);
        engine.execute(claimService.claim("worker-a", 5).get(0));
        TaskRecord original = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.FAILED, original.status());

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<SubmitResult>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return retryService.retry(original.id());
            }));
        }
        start.countDown();
        Set<String> childIds = new HashSet<>();
        for (Future<SubmitResult> future : futures) {
            childIds.add(future.get(30, TimeUnit.SECONDS).task().id());
        }
        pool.shutdownNow();

        assertEquals(1, childIds.size(), "all concurrent retries must resolve to the same child");
        Long children = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tasks WHERE parent_task_id = ?", Long.class, original.id());
        assertEquals(1L, children, "exactly one child task must be created for the original");
    }

    @Test
    void leaseRenewalStopsForAttemptsExceedingMaxRuntime() {
        SubmitResult submitted = submissionService.submit(normalCommand("runtime-" + UUID.randomUUID()));
        claimService.claim("worker-a", 5);
        String id = submitted.task().id();

        Instant now = clock.instant();
        Instant startedAfter = now.minusSeconds(600);
        jdbc.update("UPDATE task_attempts SET started_at = NOW(6) - INTERVAL 2 HOUR "
                + "WHERE task_id = ? AND status='RUNNING'", id);
        int stale = taskRepository.renewLeasesWithinRuntime("worker-a", now.plusSeconds(30), now, startedAfter);
        assertEquals(0, stale, "an attempt running longer than maxRuntime must not be renewed");

        jdbc.update("UPDATE task_attempts SET started_at = NOW(6) WHERE task_id = ? AND status='RUNNING'", id);
        int fresh = taskRepository.renewLeasesWithinRuntime("worker-a", now.plusSeconds(30), now, startedAfter);
        assertEquals(1, fresh);
    }

    @Test
    void idempotencyKeyConflictsWhenOptionsDiffer() {
        String key = "idem-opt-" + UUID.randomUUID();
        Map<String, Object> payload = Map.of("topic", "选项幂等", "sections", List.of("现状"));
        submissionService.submit(new CreateTaskCommand("research_report", payload, 3, 5, null, key, "local"));
        CreateTaskCommand differentOptions =
                new CreateTaskCommand("research_report", payload, 5, 5, null, key, "local");
        assertThrows(IdempotencyConflictException.class,
                () -> submissionService.submit(differentOptions));
    }

    @Test
    void higherPriorityIsClaimedFirst() {
        String suffix = UUID.randomUUID().toString();
        SubmitResult low = submissionService.submit(new CreateTaskCommand("research_report",
                Map.of("topic", "low", "sections", List.of("a")), 3, 9, null, "prio-low-" + suffix, "local"));
        SubmitResult high = submissionService.submit(new CreateTaskCommand("research_report",
                Map.of("topic", "high", "sections", List.of("a")), 3, 1, null, "prio-high-" + suffix, "local"));

        List<ClaimedTask> claimed = claimService.claim("worker-a", 1);
        assertEquals(1, claimed.size());
        assertEquals(high.task().id(), claimed.get(0).task().id(),
                "priority 1 must be claimed before priority 9");
        assertNotEquals(low.task().id(), claimed.get(0).task().id());
    }

    private long countReports() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM simulated_reports", Long.class);
        return count == null ? 0 : count;
    }
}