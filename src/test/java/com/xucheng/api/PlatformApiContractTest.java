package com.xucheng.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(properties = {
        "xucheng.worker.enabled=false",
        "xucheng.storage.root=target/test-platform-api"
})
@AutoConfigureMockMvc
class PlatformApiContractTest {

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
    private ObjectMapper objectMapper;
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
    void documentLifecycle() throws Exception {
        String documentId = uploadDocument();

        mockMvc.perform(get("/api/v1/documents/" + documentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documentId").value(documentId));

        mockMvc.perform(post("/api/v1/documents/" + documentId + "/process"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.taskId").exists());

        mockMvc.perform(get("/api/v1/documents/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("DOCUMENT_NOT_FOUND"));
    }

    @Test
    void batchLifecycle() throws Exception {
        String documentId = uploadDocument();

        MvcResult created = mockMvc.perform(post("/api/v1/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"t\",\"documentIds\":[\"" + documentId + "\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        String batchId = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("batchId").asText();

        mockMvc.perform(get("/api/v1/batches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].batchId").exists());

        mockMvc.perform(get("/api/v1/batches/" + batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchId));
    }

    @Test
    void dlqEndpoints() throws Exception {
        mockMvc.perform(get("/api/v1/dlq"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        mockMvc.perform(post("/api/v1/dlq/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskIds\":[\"nope\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retried").value(0));

        mockMvc.perform(post("/api/v1/dlq/retry")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void adminCreatesTenant() throws Exception {
        mockMvc.perform(post("/api/v1/admin/tenants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"acme\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tenantId").exists())
                .andExpect(jsonPath("$.apiKey").exists());
    }

    @Test
    void uploadRejectsUnsupportedExtension() throws Exception {
        byte[] content = "binary".getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "evil.exe", "application/octet-stream", content)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void outboxEndpointsExposeDeadQueue() throws Exception {
        mockMvc.perform(get("/api/v1/outbox"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
        mockMvc.perform(post("/api/v1/outbox/does-not-exist/redeliver"))
                .andExpect(status().isNotFound());
    }

    private String uploadDocument() throws Exception {
        byte[] content = "platform contract document".getBytes(StandardCharsets.UTF_8);
        MvcResult result = mockMvc.perform(multipart("/api/v1/documents")
                        .file(new MockMultipartFile("file", "doc.md", "text/markdown", content)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("documentId").asText();
    }
}