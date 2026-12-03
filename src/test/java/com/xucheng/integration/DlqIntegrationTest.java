package com.xucheng.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.application.DlqService;
import com.xucheng.application.TaskClaimService;
import com.xucheng.application.TaskQueryService;
import com.xucheng.application.TaskSubmissionService;
import com.xucheng.application.dto.CreateTaskCommand;
import com.xucheng.application.dto.SubmitResult;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.worker.TaskExecutionEngine;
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
        "xucheng.storage.root=target/test-dlq"
})
class DlqIntegrationTest {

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
    private DlqService dlqService;
    @Autowired
    private TaskSubmissionService submissionService;
    @Autowired
    private TaskClaimService claimService;
    @Autowired
    private TaskExecutionEngine engine;
    @Autowired
    private TaskQueryService queryService;
    @Autowired
    private TaskRepository taskRepository;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM outbox_events");
        jdbc.execute("DELETE FROM task_events");
        jdbc.execute("DELETE FROM task_attempts");
        jdbc.execute("DELETE FROM task_steps");
        jdbc.execute("DELETE FROM tasks");
        jdbc.execute("DELETE FROM batch_items");
        jdbc.execute("DELETE FROM batches");
        jdbc.execute("DELETE FROM documents");
    }

    @Test
    void retriesFailedTaskWithinTenant() {
        String failedId = createFailedTask("tenant-a");

        DlqService.BatchRetryResult result = dlqService.retryBatch("tenant-a", List.of(failedId));
        assertEquals(1, result.retried());
        assertEquals(0, result.skipped());
        assertEquals("RETRIED", result.items().get(0).status());
        String childId = result.items().get(0).newTaskId();
        assertNotNull(childId);
        assertEquals(failedId, taskRepository.findById(childId).orElseThrow().parentTaskId());
    }

    @Test
    void rejectsRetryFromAnotherTenant() {
        String failedId = createFailedTask("tenant-a");

        DlqService.BatchRetryResult result = dlqService.retryBatch("tenant-b", List.of(failedId));
        assertEquals(0, result.retried());
        assertEquals(1, result.skipped());
        assertEquals("FORBIDDEN", result.items().get(0).reason());
    }

    @Test
    void skipsNonFailedTask() {
        SubmitResult queued = submissionService.submit(new CreateTaskCommand("research_report",
                Map.of("topic", "queued", "sections", List.of("a")), 3, 5, null,
                "dlq-queued-" + UUID.randomUUID(), "tenant-a"));

        DlqService.BatchRetryResult result = dlqService.retryBatch("tenant-a", List.of(queued.task().id()));
        assertEquals(0, result.retried());
        assertEquals("NOT_FAILED", result.items().get(0).reason());
    }

    @Test
    void failedTasksAreVisibleInTenantScopedView() {
        String failedA = createFailedTask("tenant-a");

        var pageA = queryService.list("tenant-a", "FAILED", null, 20);
        assertTrue(pageA.items().stream().anyMatch(task -> task.id().equals(failedA)));
        var pageB = queryService.list("tenant-b", "FAILED", null, 20);
        assertTrue(pageB.items().isEmpty());
    }

    private String createFailedTask(String tenant) {
        SubmitResult submitted = submissionService.submit(new CreateTaskCommand("research_report",
                Map.of("topic", "dlq-" + tenant, "sections", List.of("a")), 3, 5,
                Map.of("step", "save_report", "failPermanent", true),
                "dlq-" + UUID.randomUUID(), tenant));
        ClaimedTask claimed = claimService.claim("worker-a", 10).stream()
                .filter(c -> c.task().id().equals(submitted.task().id()))
                .findFirst().orElseThrow();
        engine.execute(claimed);
        TaskRecord task = queryService.get(submitted.task().id());
        assertEquals(TaskStatus.FAILED, task.status());
        return task.id();
    }
}