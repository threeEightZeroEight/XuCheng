package com.xucheng.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.MySQLContainer;

@SpringBootTest(properties = {
        "xucheng.worker.enabled=false",
        "xucheng.demo.allow-fault-injection=true"
})
@AutoConfigureMockMvc
class TaskApiContractTest {

    private static final String VALID_BODY = "{\"taskType\":\"research_report\","
            + "\"payload\":{\"topic\":\"契约测试\",\"sections\":[\"现状\"]},\"options\":{\"maxAttempts\":3}}";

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
    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM outbox_events");
        jdbc.execute("DELETE FROM task_events");
        jdbc.execute("DELETE FROM task_attempts");
        jdbc.execute("DELETE FROM task_steps");
        jdbc.execute("DELETE FROM simulated_reports");
        jdbc.execute("DELETE FROM tasks");
    }

    @Test
    void createRequiresIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/v1/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void createReturns202AndReplayReturns200WithSameTask() throws Exception {
        String key = "api-" + UUID.randomUUID();

        MvcResult created = mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.taskId").exists())
                .andReturn();

        String taskId = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("taskId").asText();

        mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value(taskId));
    }

    @Test
    void sameKeyDifferentPayloadConflicts() throws Exception {
        String key = "api-conflict-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted());

        String differentBody = "{\"taskType\":\"research_report\","
                + "\"payload\":{\"topic\":\"另一个\",\"sections\":[\"x\"]}}";
        mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(differentBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void invalidBodyReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", "api-invalid-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"topic\":\"x\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void unknownTaskReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/tasks/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TASK_NOT_FOUND"))
                .andExpect(jsonPath("$.error.traceId").exists());
    }

    @Test
    void listReturnsItems() throws Exception {
        mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", "api-list-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted());

        mockMvc.perform(get("/api/v1/tasks").param("limit", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items[0].taskId").exists());
    }

    @Test
    void retryNonTerminalTaskConflicts() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/tasks")
                        .header("Idempotency-Key", "api-retry-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andReturn();
        String taskId = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("taskId").asText();

        mockMvc.perform(post("/api/v1/tasks/" + taskId + "/retry"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("TASK_NOT_RETRYABLE"));
    }

    @Test
    void retryUnknownTaskReturns404() throws Exception {
        mockMvc.perform(post("/api/v1/tasks/does-not-exist/retry"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TASK_NOT_FOUND"));
    }
}