package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.instant;
import static com.xucheng.persistence.SqlTypes.ts;

import com.xucheng.domain.BatchItemRecord;
import com.xucheng.domain.BatchRecord;
import com.xucheng.domain.BatchStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class BatchRepository {

    private static final String BATCH_COLUMNS = "id, tenant_id, name, status, total, summary_task_id, "
            + "result_json, created_at, updated_at";
    private static final String ITEM_COLUMNS = "id, batch_id, document_id, task_id, created_at";

    private static final RowMapper<BatchRecord> BATCH_MAPPER = BatchRepository::mapBatch;
    private static final RowMapper<BatchItemRecord> ITEM_MAPPER = BatchRepository::mapItem;

    private final JdbcTemplate jdbc;

    public BatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertBatch(BatchRecord batch) {
        jdbc.update("INSERT INTO batches (" + BATCH_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?)",
                batch.id(), batch.tenantId(), batch.name(), batch.status().name(), batch.total(),
                batch.summaryTaskId(), batch.resultJson(), ts(batch.createdAt()), ts(batch.updatedAt()));
    }

    public void insertItem(BatchItemRecord item) {
        jdbc.update("INSERT INTO batch_items (" + ITEM_COLUMNS + ") VALUES (?,?,?,?,?)",
                item.id(), item.batchId(), item.documentId(), item.taskId(), ts(item.createdAt()));
    }

    public Optional<BatchRecord> findById(String batchId) {
        List<BatchRecord> rows = jdbc.query("SELECT " + BATCH_COLUMNS + " FROM batches WHERE id = ?",
                BATCH_MAPPER, batchId);
        return rows.stream().findFirst();
    }

    public List<BatchItemRecord> findItems(String batchId) {
        return jdbc.query("SELECT " + ITEM_COLUMNS + " FROM batch_items WHERE batch_id = ? ORDER BY created_at, id",
                ITEM_MAPPER, batchId);
    }

    public List<BatchRecord> findProcessing(int limit) {
        return jdbc.query("SELECT " + BATCH_COLUMNS + " FROM batches WHERE status = 'PROCESSING' "
                        + "ORDER BY created_at LIMIT ?",
                BATCH_MAPPER, limit);
    }

    public List<BatchRecord> findByTenant(String tenantId, int limit) {
        return jdbc.query("SELECT " + BATCH_COLUMNS + " FROM batches WHERE tenant_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT ?",
                BATCH_MAPPER, tenantId, limit);
    }

    public int setSummaryTask(String batchId, String summaryTaskId, Instant now) {
        return jdbc.update("UPDATE batches SET summary_task_id = ?, updated_at = ? "
                        + "WHERE id = ? AND summary_task_id IS NULL",
                summaryTaskId, ts(now), batchId);
    }

    public int markCompleted(String batchId, String resultJson, Instant now) {
        return jdbc.update("UPDATE batches SET status = 'COMPLETED', result_json = ?, updated_at = ? WHERE id = ?",
                resultJson, ts(now), batchId);
    }

    public int markPartiallyFailed(String batchId, Instant now) {
        return jdbc.update("UPDATE batches SET status = 'PARTIALLY_FAILED', updated_at = ? "
                        + "WHERE id = ? AND status = 'PROCESSING'",
                ts(now), batchId);
    }

    private static BatchRecord mapBatch(ResultSet rs, int rowNum) throws SQLException {
        return new BatchRecord(
                rs.getString("id"),
                rs.getString("tenant_id"),
                rs.getString("name"),
                BatchStatus.valueOf(rs.getString("status")),
                rs.getInt("total"),
                rs.getString("summary_task_id"),
                rs.getString("result_json"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private static BatchItemRecord mapItem(ResultSet rs, int rowNum) throws SQLException {
        return new BatchItemRecord(
                rs.getString("id"),
                rs.getString("batch_id"),
                rs.getString("document_id"),
                rs.getString("task_id"),
                instant(rs, "created_at"));
    }
}