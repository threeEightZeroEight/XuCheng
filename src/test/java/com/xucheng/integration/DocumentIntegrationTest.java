package com.xucheng.integration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.application.DocumentService;
import com.xucheng.application.exception.DocumentNotFoundException;
import java.io.InputStream;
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
        "xucheng.storage.root=target/test-doc-storage"
})
class DocumentIntegrationTest {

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
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("DELETE FROM documents");
    }

    @Test
    void uploadDeduplicatesIdenticalContent() {
        byte[] content = "hello world".getBytes(StandardCharsets.UTF_8);

        DocumentService.UploadResult first = documentService.upload("default",
                new MockMultipartFile("file", "a.txt", "text/plain", content));
        DocumentService.UploadResult second = documentService.upload("default",
                new MockMultipartFile("file", "b.txt", "text/plain", content));

        assertTrue(first.created());
        assertFalse(second.created(), "identical content for the same tenant must be deduplicated");
        assertEquals(first.document().id(), second.document().id());
    }

    @Test
    void downloadReturnsOriginalBytes() throws Exception {
        byte[] content = "round-trip-content".getBytes(StandardCharsets.UTF_8);
        DocumentService.UploadResult uploaded = documentService.upload("default",
                new MockMultipartFile("file", "doc.md", "text/markdown", content));

        try (InputStream in = documentService.openContent(uploaded.document().id())) {
            assertArrayEquals(content, in.readAllBytes());
        }
    }

    @Test
    void listReturnsUploadedDocuments() {
        documentService.upload("default",
                new MockMultipartFile("file", "a.txt", "text/plain", "one".getBytes(StandardCharsets.UTF_8)));
        documentService.upload("default",
                new MockMultipartFile("file", "b.txt", "text/plain", "two".getBytes(StandardCharsets.UTF_8)));

        DocumentService.Page page = documentService.list("default", null, 10);
        assertEquals(2, page.items().size());
    }

    @Test
    void unknownDocumentThrows() {
        assertThrows(DocumentNotFoundException.class, () -> documentService.get("does-not-exist"));
    }
}