package com.xucheng.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(properties = {
        "xucheng.worker.enabled=false",
        "xucheng.storage.root=target/test-tenancy"
})
@AutoConfigureMockMvc
class TenancyIsolationTest {

    private static final String VALID_BODY = "{\"taskType\":\"research_report\","
            + "\"payload\":{\"topic\":\"租户隔离\",\"sections\":[\"现状\"]}}";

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
    private MockMvc mockMvc;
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
    void documentsAreIsolatedByTenant() throws Exception {
        byte[] content = "tenant-a-document".getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", content))
                        .header("X-Tenant", "tenant-a"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/documents").header("X-Tenant", "tenant-b"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/v1/documents").header("X-Tenant", "tenant-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void taskListIsIsolatedByTenant() throws Exception {
        mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", "iso-" + UUID.randomUUID())
                        .header("X-Tenant", "tenant-a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted());

        mockMvc.perform(get("/api/v1/tasks").header("X-Tenant", "tenant-b"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/v1/tasks").header("X-Tenant", "tenant-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].taskId").exists());
    }
}