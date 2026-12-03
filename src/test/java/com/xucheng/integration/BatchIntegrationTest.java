package com.xucheng.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.xucheng.application.BatchService;
import com.xucheng.application.DocumentService;
import com.xucheng.application.TaskClaimService;
import com.xucheng.application.TaskSubmissionService;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.persistence.BatchRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.worker.BatchCompletionScheduler;
import com.xucheng.worker.TaskExecutionEngine;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(properties = {
        "xucheng.worker.enabled=false",
        "xucheng.storage.root=target/test-batch"
})
class BatchIntegrationTest {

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
    private DocumentService documentService;
    @Autowired
    private BatchService batchService;
    @Autowired
    private TaskClaimService claimService;
    @Autowired
    private TaskExecutionEngine engine;
    @Autowired
    private TaskSubmissionService submissionService;
    @Autowired
    private TaskRepository taskRepository;
    @Autowired
    private BatchRepository batchRepository;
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
    void batchProcessesAllDocumentsThenSummarizes() {
        String doc1 = upload("first document about durable tasks");
        String doc2 = upload("second document about pipelines and recovery");

        BatchService.BatchView created = batchService.create("default", "smoke-batch", List.of(doc1, doc2));
        assertEquals("PROCESSING", created.status());
        assertEquals(2, created.total());
        assertEquals(2, created.items().size());

        List<ClaimedTask> claimed = claimService.claim("worker-a", 5);
        assertEquals(2, claimed.size());
        for (ClaimedTask task : claimed) {
            engine.execute(task);
        }

        BatchCompletionScheduler scheduler = new BatchCompletionScheduler(
                batchRepository, batchService, submissionService, taskRepository);
        scheduler.scanOnce();

        BatchService.BatchView afterChildren = batchService.view(created.batchId());
        assertEquals("PROCESSING", afterChildren.status(), "batch waits for the summary task");

        ClaimedTask summary = claimService.claim("worker-a", 5).get(0);
        engine.execute(summary);

        BatchService.BatchView done = batchService.view(created.batchId());
        assertEquals("COMPLETED", done.status());
        assertNotNull(done.result(), "summary result must be persisted on the batch");
        assertEquals(2, done.completed());
    }

    private String upload(String text) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        return documentService.upload("default",
                new MockMultipartFile("file", "doc.md", "text/markdown", content)).document().id();
    }
}