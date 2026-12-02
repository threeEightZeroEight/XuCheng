package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.instant;
import static com.xucheng.persistence.SqlTypes.ts;

import com.xucheng.domain.StepRecord;
import com.xucheng.domain.StepStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class TaskStepRepository {

    private static final String COLUMNS = "id, task_id, step_key, step_order, status, input_json, output_json, "
            + "attempt_count, idempotency_key, started_at, completed_at, error_code, error_message, "
            + "created_at, updated_at";

    private static final RowMapper<StepRecord> ROW_MAPPER = TaskStepRepository::mapStep;

    private final JdbcTemplate jdbc;

    public TaskStepRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<StepRecord> find(String taskId, String stepKey) {
        List<StepRecord> rows = jdbc.query("SELECT " + COLUMNS + " FROM task_steps WHERE task_id=? AND step_key=?",
                ROW_MAPPER, taskId, stepKey);
        return rows.stream().findFirst();
    }

    public List<StepRecord> findByTask(String taskId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM task_steps WHERE task_id=? ORDER BY step_order",
                ROW_MAPPER, taskId);
    }

    public void createPending(String id, String taskId, String stepKey, int stepOrder, String idempotencyKey,
            String inputJson, Instant now) {
        jdbc.update("INSERT IGNORE INTO task_steps (id, task_id, step_key, step_order, status, input_json, "
                        + "attempt_count, idempotency_key, created_at, updated_at) "
                        + "VALUES (?,?,?,?, 'PENDING', ?, 0, ?, ?, ?)",
                id, taskId, stepKey, stepOrder, inputJson, idempotencyKey, ts(now), ts(now));
    }

    public int markRunning(String taskId, String stepKey, long expectedGeneration, Instant now) {
        return jdbc.update("UPDATE task_steps s JOIN tasks t ON s.task_id = t.id "
                        + "SET s.status='RUNNING', s.attempt_count=s.attempt_count+1, "
                        + "s.started_at=COALESCE(s.started_at, ?), s.updated_at=? "
                        + "WHERE s.task_id=? AND s.step_key=? AND t.lease_generation=? AND t.status='RUNNING'",
                ts(now), ts(now), taskId, stepKey, expectedGeneration);
    }

    public int markSucceeded(String taskId, String stepKey, long expectedGeneration, String outputJson, Instant now) {
        return jdbc.update("UPDATE task_steps s JOIN tasks t ON s.task_id = t.id "
                        + "SET s.status='SUCCEEDED', s.output_json=?, s.completed_at=?, s.updated_at=?, "
                        + "s.error_code=NULL, s.error_message=NULL "
                        + "WHERE s.task_id=? AND s.step_key=? AND t.lease_generation=? AND t.status='RUNNING'",
                outputJson, ts(now), ts(now), taskId, stepKey, expectedGeneration);
    }

    public int markFailed(String taskId, String stepKey, long expectedGeneration, String errorCode,
            String errorMessage, Instant now) {
        return jdbc.update("UPDATE task_steps s JOIN tasks t ON s.task_id = t.id "
                        + "SET s.status='FAILED', s.error_code=?, s.error_message=?, s.completed_at=?, s.updated_at=? "
                        + "WHERE s.task_id=? AND s.step_key=? AND t.lease_generation=? AND t.status='RUNNING'",
                errorCode, errorMessage, ts(now), ts(now), taskId, stepKey, expectedGeneration);
    }

    private static StepRecord mapStep(ResultSet rs, int rowNum) throws SQLException {
        return new StepRecord(
                rs.getString("id"),
                rs.getString("task_id"),
                rs.getString("step_key"),
                rs.getInt("step_order"),
                StepStatus.valueOf(rs.getString("status")),
                rs.getString("input_json"),
                rs.getString("output_json"),
                rs.getInt("attempt_count"),
                rs.getString("idempotency_key"),
                instant(rs, "started_at"),
                instant(rs, "completed_at"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }
}