package com.xucheng.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.application.DocumentProcessingService;
import com.xucheng.application.DocumentService;
import com.xucheng.application.TaskClaimService;
import com.xucheng.application.TaskQueryService;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.DocumentRecord;
import com.xucheng.domain.DocumentStatus;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.worker.TaskExecutionEngine;
import java.nio.charset.StandardCharsets;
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
        "xucheng.storage.root=target/test-doc-pipeline"
})
class DocumentPipelineIntegrationTest {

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
    private DocumentProcessingService documentProcessingService;
    @Autowired
    private TaskClaimService claimService;
    @Autowired
    private TaskExecutionEngine engine;
    @Autowired
    private TaskQueryService queryService;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM outbox_events");
        jdbc.execute("DELETE FROM task_events");
        jdbc.execute("DELETE FROM task_attempts");
        jdbc.execute("DELETE FROM task_steps");
        jdbc.execute("DELETE FROM tasks");
        jdbc.execute("DELETE FROM documents");
    }

    @Test
    void processesDocumentThroughPipeline() {
        DocumentService.UploadResult uploaded = uploadSample();

        TaskRecord task = documentProcessingService.process(uploaded.document().id());
        ClaimedTask claimed = claimService.claim("worker-a", 5).stream()
                .filter(c -> c.task().id().equals(task.id()))
                .findFirst().orElseThrow();

        engine.execute(claimed);

        DocumentRecord document = documentService.get(uploaded.document().id());
        assertEquals(DocumentStatus.READY, document.status());
        assertNotNull(document.resultJson());
        assertTrue(document.resultJson().contains("chunkCount"));
        assertTrue(document.resultJson().contains("keywords"));
        assertEquals(TaskStatus.SUCCEEDED, queryService.get(task.id()).status());
    }

    @Test
    void processIsIdempotentWhileActive() {
        DocumentService.UploadResult uploaded = uploadSample();

        TaskRecord first = documentProcessingService.process(uploaded.document().id());
        TaskRecord second = documentProcessingService.process(uploaded.document().id());

        assertEquals(first.id(), second.id(), "an active processing task must be reused");
    }

    private DocumentService.UploadResult uploadSample() {
        String body = "# 文档标题\n\n" + "这是用于管道处理的可恢复任务示例内容。".repeat(60);
        byte[] content = body.getBytes(StandardCharsets.UTF_8);
        return documentService.upload("default",
                new MockMultipartFile("file", "sample.md", "text/markdown", content));
    }
}