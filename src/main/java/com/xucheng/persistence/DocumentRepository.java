package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.instant;
import static com.xucheng.persistence.SqlTypes.ts;

import com.xucheng.domain.DocumentRecord;
import com.xucheng.domain.DocumentStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentRepository {

    private static final String COLUMNS = "id, tenant_id, original_filename, content_type, size_bytes, "
            + "content_hash, storage_key, status, task_id, result_json, error_code, error_message, "
            + "created_at, updated_at";

    private static final RowMapper<DocumentRecord> ROW_MAPPER = DocumentRepository::map;

    private final JdbcTemplate jdbc;

    public DocumentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(DocumentRecord doc) {
        jdbc.update("INSERT INTO documents (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                doc.id(), doc.tenantId(), doc.originalFilename(), doc.contentType(), doc.sizeBytes(),
                doc.contentHash(), doc.storageKey(), doc.status().name(), doc.taskId(), doc.resultJson(),
                doc.errorCode(), doc.errorMessage(), ts(doc.createdAt()), ts(doc.updatedAt()));
    }

    public Optional<DocumentRecord> findById(String id) {
        List<DocumentRecord> rows = jdbc.query("SELECT " + COLUMNS + " FROM documents WHERE id = ?",
                ROW_MAPPER, id);
        return rows.stream().findFirst();
    }

    public Optional<DocumentRecord> findByTenantAndHash(String tenantId, String contentHash) {
        List<DocumentRecord> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM documents WHERE tenant_id = ? AND content_hash = ?",
                ROW_MAPPER, tenantId, contentHash);
        return rows.stream().findFirst();
    }

    public List<DocumentRecord> findPage(String tenantId, Instant cursorCreatedAt, String cursorId, int limit) {
        if (cursorCreatedAt != null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM documents WHERE tenant_id = ? AND "
                            + "(created_at < ? OR (created_at = ? AND id < ?)) "
                            + "ORDER BY created_at DESC, id DESC LIMIT ?",
                    ROW_MAPPER, tenantId, ts(cursorCreatedAt), ts(cursorCreatedAt), cursorId, limit);
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM documents WHERE tenant_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?",
                ROW_MAPPER, tenantId, limit);
    }

    public int markProcessing(String id, String taskId, Instant now) {
        return jdbc.update("UPDATE documents SET status='PROCESSING', task_id=?, updated_at=? WHERE id=?",
                taskId, ts(now), id);
    }

    public int markReady(String id, String resultJson, Instant now) {
        return jdbc.update("UPDATE documents SET status='READY', result_json=?, error_code=NULL, "
                        + "error_message=NULL, updated_at=? WHERE id=?",
                resultJson, ts(now), id);
    }

    public int markFailed(String id, String errorCode, String errorMessage, Instant now) {
        return jdbc.update("UPDATE documents SET status='FAILED', error_code=?, error_message=?, updated_at=? "
                        + "WHERE id=?",
                errorCode, errorMessage, ts(now), id);
    }

    private static DocumentRecord map(ResultSet rs, int rowNum) throws SQLException {
        return new DocumentRecord(
                rs.getString("id"),
                rs.getString("tenant_id"),
                rs.getString("original_filename"),
                rs.getString("content_type"),
                rs.getLong("size_bytes"),
                rs.getString("content_hash"),
                rs.getString("storage_key"),
                DocumentStatus.valueOf(rs.getString("status")),
                rs.getString("task_id"),
                rs.getString("result_json"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }
}