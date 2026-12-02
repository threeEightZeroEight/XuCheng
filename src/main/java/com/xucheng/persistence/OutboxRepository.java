package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.ts;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OutboxRepository {

    private final JdbcTemplate jdbc;

    public OutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String id, String aggregateId, String eventType, String payloadJson, Instant availableAt,
            Instant now) {
        jdbc.update("INSERT INTO outbox_events (id, aggregate_id, event_type, payload_json, status, "
                        + "attempt_count, available_at, created_at) VALUES (?,?,?,?, 'PENDING', 0, ?, ?)",
                id, aggregateId, eventType, payloadJson, ts(availableAt), ts(now));
    }

    public List<PendingOutbox> lockPending(int limit, Instant now) {
        return jdbc.query("SELECT id, aggregate_id, event_type, payload_json, attempt_count FROM outbox_events "
                        + "WHERE status='PENDING' AND available_at <= ? ORDER BY available_at LIMIT ? "
                        + "FOR UPDATE SKIP LOCKED",
                (rs, rowNum) -> new PendingOutbox(
                        rs.getString("id"),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("payload_json"),
                        rs.getInt("attempt_count")),
                ts(now), limit);
    }

    public void markSent(String id, Instant now) {
        jdbc.update("UPDATE outbox_events SET status='SENT', sent_at=?, last_error=NULL WHERE id=?",
                ts(now), id);
    }

    public void rescheduleOrDead(String id, int newAttemptCount, int maxAttempts, Instant availableAt,
            String lastError, Instant now) {
        String status = newAttemptCount >= maxAttempts ? "DEAD" : "PENDING";
        jdbc.update("UPDATE outbox_events SET status=?, attempt_count=?, available_at=?, last_error=? WHERE id=?",
                status, newAttemptCount, ts(availableAt), lastError, id);
    }
}