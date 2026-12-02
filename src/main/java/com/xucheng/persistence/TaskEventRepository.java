package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.instant;
import static com.xucheng.persistence.SqlTypes.ts;

import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskEventRecord;
import com.xucheng.domain.TaskStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class TaskEventRepository {

    private static final String COLUMNS = "id, task_id, attempt_id, event_type, from_status, to_status, "
            + "detail_json, occurred_at";

    private static final RowMapper<TaskEventRecord> ROW_MAPPER = TaskEventRepository::mapEvent;

    private final JdbcTemplate jdbc;

    public TaskEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void append(String taskId, String attemptId, EventType eventType, TaskStatus fromStatus,
            TaskStatus toStatus, String detailJson, Instant occurredAt) {
        jdbc.update("INSERT INTO task_events (task_id, attempt_id, event_type, from_status, to_status, "
                        + "detail_json, occurred_at) VALUES (?,?,?,?,?,?,?)",
                taskId, attemptId, eventType.name(),
                fromStatus == null ? null : fromStatus.name(),
                toStatus == null ? null : toStatus.name(),
                detailJson, ts(occurredAt));
    }

    public List<TaskEventRecord> page(String taskId, Instant cursorOccurredAt, Long cursorId, int limit) {
        if (cursorOccurredAt != null && cursorId != null) {
            return jdbc.query("SELECT " + COLUMNS + " FROM task_events WHERE task_id=? AND "
                            + "(occurred_at < ? OR (occurred_at = ? AND id < ?)) "
                            + "ORDER BY occurred_at DESC, id DESC LIMIT ?",
                    ROW_MAPPER, taskId, ts(cursorOccurredAt), ts(cursorOccurredAt), cursorId, limit);
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM task_events WHERE task_id=? "
                        + "ORDER BY occurred_at DESC, id DESC LIMIT ?",
                ROW_MAPPER, taskId, limit);
    }

    private static TaskEventRecord mapEvent(ResultSet rs, int rowNum) throws SQLException {
        return new TaskEventRecord(
                rs.getLong("id"),
                rs.getString("task_id"),
                rs.getString("attempt_id"),
                rs.getString("event_type"),
                rs.getString("from_status"),
                rs.getString("to_status"),
                rs.getString("detail_json"),
                instant(rs, "occurred_at"));
    }
}