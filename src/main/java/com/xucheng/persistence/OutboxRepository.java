package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.instant;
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

    /**
     * Atomically claims a batch of deliverable events by flipping them to {@code PROCESSING} and
     * writing a lease. Must be called inside a transaction so the {@code SKIP LOCKED} rows stay
     * locked until the claim is committed. Stale {@code PROCESSING} rows (lease expired) are
     * reclaimed so a crashed dispatcher does not strand events.
     */
    public List<PendingOutbox> claimPending(int limit, String owner, Instant now, Instant leaseUntil) {
        List<PendingOutbox> candidates = jdbc.query(
                "SELECT id, aggregate_id, event_type, payload_json, attempt_count FROM outbox_events "
                        + "WHERE (status='PENDING' AND available_at <= ?) "
                        + "OR (status='PROCESSING' AND lease_expires_at < ?) "
                        + "ORDER BY available_at LIMIT ? FOR UPDATE SKIP LOCKED",
                (rs, rowNum) -> new PendingOutbox(
                        rs.getString("id"),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("payload_json"),
                        rs.getInt("attempt_count")),
                ts(now), ts(now), limit);
        for (PendingOutbox event : candidates) {
            jdbc.update("UPDATE outbox_events SET status='PROCESSING', locked_by=?, lease_expires_at=? WHERE id=?",
                    owner, ts(leaseUntil), event.id());
        }
        return candidates;
    }

    public void markSent(String id, Instant now) {
        jdbc.update("UPDATE outbox_events SET status='SENT', sent_at=?, locked_by=NULL, lease_expires_at=NULL, "
                        + "last_error=NULL WHERE id=?",
                ts(now), id);
    }

    public void rescheduleOrDead(String id, int newAttemptCount, int maxAttempts, Instant availableAt,
            String lastError, Instant now) {
        String status = newAttemptCount >= maxAttempts ? "DEAD" : "PENDING";
        jdbc.update("UPDATE outbox_events SET status=?, attempt_count=?, available_at=?, last_error=?, "
                        + "locked_by=NULL, lease_expires_at=NULL WHERE id=?",
                status, newAttemptCount, ts(availableAt), lastError, id);
    }

    public long countByStatus(String status) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE status = ?",
                Long.class, status);
        return count == null ? 0 : count;
    }

    public List<OutboxAdminRecord> findPageByStatus(String status, int limit) {
        return jdbc.query("SELECT id, aggregate_id, event_type, status, attempt_count, available_at, last_error "
                        + "FROM outbox_events WHERE status = ? ORDER BY created_at DESC LIMIT ?",
                (rs, rowNum) -> new OutboxAdminRecord(
                        rs.getString("id"),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("status"),
                        rs.getInt("attempt_count"),
                        instant(rs, "available_at"),
                        rs.getString("last_error")),
                status, limit);
    }

    public int redeliver(String id, Instant now) {
        return jdbc.update("UPDATE outbox_events SET status='PENDING', available_at=?, locked_by=NULL, "
                        + "lease_expires_at=NULL, last_error=NULL WHERE id = ? AND status='DEAD'",
                ts(now), id);
    }
}