package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.instant;
import static com.xucheng.persistence.SqlTypes.ts;

import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class TaskRepository {

    private static final String COLUMNS = "id, business_key, task_type, status, payload_json, payload_hash, result_json, "
            + "progress_json, idempotency_key, client_scope, attempt_count, max_attempts, priority, "
            + "available_at, lease_owner, lease_generation, lease_expires_at, heartbeat_at, "
            + "cancel_requested_at, parent_task_id, error_code, error_message, created_at, updated_at, "
            + "started_at, completed_at";

    private static final RowMapper<TaskRecord> ROW_MAPPER = TaskRepository::mapTask;

    private final JdbcTemplate jdbc;

    public TaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(TaskRecord task) {
        jdbc.update("INSERT INTO tasks (" + COLUMNS + ") VALUES "
                        + "(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                task.id(), task.businessKey(), task.taskType(), task.status().name(), task.payloadJson(),
                task.payloadHash(), task.resultJson(), task.progressJson(), task.idempotencyKey(),
                task.clientScope(), task.attemptCount(), task.maxAttempts(), task.priority(),
                ts(task.availableAt()), task.leaseOwner(), task.leaseGeneration(), ts(task.leaseExpiresAt()),
                ts(task.heartbeatAt()), ts(task.cancelRequestedAt()), task.parentTaskId(), task.errorCode(),
                task.errorMessage(), ts(task.createdAt()), ts(task.updatedAt()), ts(task.startedAt()),
                ts(task.completedAt()));
    }

    public Optional<TaskRecord> findById(String id) {
        List<TaskRecord> rows = jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE id = ?", ROW_MAPPER, id);
        return rows.stream().findFirst();
    }

    public Optional<TaskRecord> findByScopeAndKey(String scope, String key) {
        List<TaskRecord> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM tasks WHERE client_scope = ? AND idempotency_key = ?",
                ROW_MAPPER, scope, key);
        return rows.stream().findFirst();
    }

    public Optional<TaskRecord> findByIdForUpdate(String id) {
        List<TaskRecord> rows = jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE id = ? FOR UPDATE",
                ROW_MAPPER, id);
        return rows.stream().findFirst();
    }

    public Optional<TaskRecord> findLatestByParent(String parentTaskId) {
        List<TaskRecord> rows = jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE parent_task_id = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT 1",
                ROW_MAPPER, parentTaskId);
        return rows.stream().findFirst();
    }

    public List<TaskRecord> findChildrenForUpdate(String parentTaskId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE parent_task_id = ? FOR UPDATE",
                ROW_MAPPER, parentTaskId);
    }

    public List<TaskRecord> lockClaimableBatch(int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM tasks "
                        + "WHERE status IN ('QUEUED','RETRY_WAIT') AND available_at <= NOW(6) "
                        + "ORDER BY priority ASC, available_at, created_at, id LIMIT ? FOR UPDATE SKIP LOCKED",
                ROW_MAPPER, limit);
    }

    public int markClaimed(String id, String workerId, long newGeneration, Instant leaseExpiresAt, Instant now) {
        return jdbc.update("UPDATE tasks SET status='RUNNING', lease_owner=?, lease_generation=?, "
                        + "lease_expires_at=?, heartbeat_at=?, attempt_count=attempt_count+1, "
                        + "started_at=COALESCE(started_at, ?), updated_at=? "
                        + "WHERE id=? AND status IN ('QUEUED','RETRY_WAIT')",
                workerId, newGeneration, ts(leaseExpiresAt), ts(now), ts(now), ts(now), id);
    }

    public int renewLeasesWithinRuntime(String workerId, Instant expiresAt, Instant now, Instant startedAfter) {
        return jdbc.update("UPDATE tasks t JOIN task_attempts a ON a.task_id = t.id AND a.status='RUNNING' "
                        + "SET t.heartbeat_at=?, t.lease_expires_at=?, t.updated_at=? "
                        + "WHERE t.lease_owner=? AND t.status='RUNNING' AND a.started_at > ?",
                ts(now), ts(expiresAt), ts(now), workerId, ts(startedAfter));
    }

    public int updateProgress(String id, long expectedGeneration, String progressJson, Instant now) {
        return jdbc.update("UPDATE tasks SET progress_json=?, updated_at=? "
                        + "WHERE id=? AND lease_generation=? AND status='RUNNING'",
                progressJson, ts(now), id, expectedGeneration);
    }

    public int markSucceeded(String id, long expectedGeneration, String resultJson, String progressJson, Instant now) {
        return jdbc.update("UPDATE tasks SET status='SUCCEEDED', result_json=?, progress_json=?, completed_at=?, "
                        + "updated_at=?, lease_owner=NULL, lease_expires_at=NULL, heartbeat_at=NULL "
                        + "WHERE id=? AND lease_generation=? AND status='RUNNING'",
                resultJson, progressJson, ts(now), ts(now), id, expectedGeneration);
    }

    public int scheduleRetry(String id, long expectedGeneration, Instant availableAt, String errorCode,
            String errorMessage, Instant now) {
        return jdbc.update("UPDATE tasks SET status='RETRY_WAIT', available_at=?, error_code=?, error_message=?, "
                        + "updated_at=?, lease_owner=NULL, lease_expires_at=NULL, heartbeat_at=NULL "
                        + "WHERE id=? AND lease_generation=? AND status='RUNNING'",
                ts(availableAt), errorCode, errorMessage, ts(now), id, expectedGeneration);
    }

    public int markFailed(String id, long expectedGeneration, String errorCode, String errorMessage, Instant now) {
        return jdbc.update("UPDATE tasks SET status='FAILED', error_code=?, error_message=?, completed_at=?, "
                        + "updated_at=?, lease_owner=NULL, lease_expires_at=NULL, heartbeat_at=NULL "
                        + "WHERE id=? AND lease_generation=? AND status IN ('RUNNING','CANCEL_REQUESTED')",
                errorCode, errorMessage, ts(now), ts(now), id, expectedGeneration);
    }

    public int cancelIfClaimable(String id, Instant now) {
        return jdbc.update("UPDATE tasks SET status='CANCELLED', completed_at=?, updated_at=?, cancel_requested_at=? "
                        + "WHERE id=? AND status IN ('QUEUED','RETRY_WAIT')",
                ts(now), ts(now), ts(now), id);
    }

    public int requestCancelIfRunning(String id, Instant now) {
        return jdbc.update("UPDATE tasks SET status='CANCEL_REQUESTED', cancel_requested_at=?, updated_at=? "
                        + "WHERE id=? AND status='RUNNING'",
                ts(now), ts(now), id);
    }

    public int markCancelled(String id, long expectedGeneration, Instant now) {
        return jdbc.update("UPDATE tasks SET status='CANCELLED', completed_at=?, updated_at=?, "
                        + "lease_owner=NULL, lease_expires_at=NULL, heartbeat_at=NULL "
                        + "WHERE id=? AND lease_generation=? AND status IN ('RUNNING','CANCEL_REQUESTED')",
                ts(now), ts(now), id, expectedGeneration);
    }

    public List<TaskRecord> findExpiredLeases(Instant now, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM tasks "
                        + "WHERE status='RUNNING' AND lease_expires_at IS NOT NULL AND lease_expires_at < ? "
                        + "ORDER BY lease_expires_at LIMIT ?",
                ROW_MAPPER, ts(now), limit);
    }

    public int expireLeaseToRetry(String id, long expectedGeneration, Instant availableAt, Instant now) {
        return jdbc.update("UPDATE tasks SET status='RETRY_WAIT', available_at=?, error_code='WORKER_LEASE_EXPIRED', "
                        + "error_message='Worker lease expired; task rescheduled', updated_at=?, "
                        + "lease_owner=NULL, lease_expires_at=NULL, heartbeat_at=NULL "
                        + "WHERE id=? AND lease_generation=? AND status='RUNNING'",
                ts(availableAt), ts(now), id, expectedGeneration);
    }

    public int expireLeaseToFailed(String id, long expectedGeneration, Instant now) {
        return jdbc.update("UPDATE tasks SET status='FAILED', error_code='WORKER_LEASE_EXPIRED', "
                        + "error_message='Worker lease expired and no attempts remain', completed_at=?, updated_at=?, "
                        + "lease_owner=NULL, lease_expires_at=NULL, heartbeat_at=NULL "
                        + "WHERE id=? AND lease_generation=? AND status='RUNNING'",
                ts(now), ts(now), id, expectedGeneration);
    }

    public int forceExpireLeaseForCrash(String id, long expectedGeneration, Instant now) {
        return jdbc.update("UPDATE tasks SET lease_expires_at=?, lease_owner=CONCAT('crashed:', COALESCE(lease_owner,'')), "
                        + "updated_at=? WHERE id=? AND lease_generation=? AND status='RUNNING'",
                ts(now.minusSeconds(1)), ts(now), id, expectedGeneration);
    }

    public long countByStatus(TaskStatus status) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM tasks WHERE status = ?", Long.class, status.name());
        return count == null ? 0 : count;
    }

    public List<TaskRecord> findPage(String status, Instant cursorCreatedAt, String cursorId, int limit) {
        if (status != null && cursorCreatedAt != null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE status=? AND "
                            + "(created_at < ? OR (created_at = ? AND id < ?)) "
                            + "ORDER BY created_at DESC, id DESC LIMIT ?",
                    ROW_MAPPER, status, ts(cursorCreatedAt), ts(cursorCreatedAt), cursorId, limit);
        }
        if (status != null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE status=? "
                            + "ORDER BY created_at DESC, id DESC LIMIT ?",
                    ROW_MAPPER, status, limit);
        }
        if (cursorCreatedAt != null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM tasks WHERE "
                            + "(created_at < ? OR (created_at = ? AND id < ?)) "
                            + "ORDER BY created_at DESC, id DESC LIMIT ?",
                    ROW_MAPPER, ts(cursorCreatedAt), ts(cursorCreatedAt), cursorId, limit);
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM tasks ORDER BY created_at DESC, id DESC LIMIT ?",
                ROW_MAPPER, limit);
    }

    private static TaskRecord mapTask(ResultSet rs, int rowNum) throws SQLException {
        return new TaskRecord(
                rs.getString("id"),
                rs.getString("business_key"),
                rs.getString("task_type"),
                TaskStatus.valueOf(rs.getString("status")),
                rs.getString("payload_json"),
                rs.getString("payload_hash"),
                rs.getString("result_json"),
                rs.getString("progress_json"),
                rs.getString("idempotency_key"),
                rs.getString("client_scope"),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts"),
                rs.getInt("priority"),
                instant(rs, "available_at"),
                rs.getString("lease_owner"),
                rs.getLong("lease_generation"),
                instant(rs, "lease_expires_at"),
                instant(rs, "heartbeat_at"),
                instant(rs, "cancel_requested_at"),
                rs.getString("parent_task_id"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"),
                instant(rs, "started_at"),
                instant(rs, "completed_at"));
    }
}