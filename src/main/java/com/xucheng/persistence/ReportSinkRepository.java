package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.ts;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stands in for a downstream system that owns the real side effect of creating a report.
 * It deduplicates on the stable idempotency key, so re-running the same step after a crash
 * returns the already-created report instead of creating a duplicate.
 */
@Repository
public class ReportSinkRepository {

    private final JdbcTemplate jdbc;

    public ReportSinkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(String idempotencyKey) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM simulated_reports WHERE idempotency_key = ?",
                Long.class, idempotencyKey);
        return count != null && count > 0;
    }

    public String createOrGet(String idempotencyKey, String title, Instant now) {
        String candidateId = UUID.randomUUID().toString();
        int inserted = jdbc.update("INSERT IGNORE INTO simulated_reports (report_id, idempotency_key, title, created_at) "
                        + "VALUES (?,?,?,?)",
                candidateId, idempotencyKey, title, ts(now));
        if (inserted == 1) {
            return candidateId;
        }
        List<String> existing = jdbc.queryForList(
                "SELECT report_id FROM simulated_reports WHERE idempotency_key = ?", String.class, idempotencyKey);
        return existing.isEmpty() ? candidateId : existing.get(0);
    }
}