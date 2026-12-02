package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.ts;

import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TaskAttemptRepository {

    private final JdbcTemplate jdbc;

    public TaskAttemptRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void start(String id, String taskId, int attemptNo, String workerId, long leaseGeneration,
            String status, Instant startedAt) {
        jdbc.update("INSERT INTO task_attempts (id, task_id, attempt_no, worker_id, lease_generation, status, "
                        + "started_at) VALUES (?,?,?,?,?,?,?)",
                id, taskId, attemptNo, workerId, leaseGeneration, status, ts(startedAt));
    }

    public void finish(String id, String status, String errorCode, String errorMessage, Instant finishedAt) {
        jdbc.update("UPDATE task_attempts SET status=?, error_code=?, error_message=?, finished_at=? WHERE id=?",
                status, errorCode, errorMessage, ts(finishedAt), id);
    }
}