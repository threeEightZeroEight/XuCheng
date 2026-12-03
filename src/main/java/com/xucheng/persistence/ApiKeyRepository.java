package com.xucheng.persistence;

import static com.xucheng.persistence.SqlTypes.ts;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ApiKeyRepository {

    private final JdbcTemplate jdbc;

    public ApiKeyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertTenant(String id, String name, Instant now) {
        jdbc.update("INSERT INTO tenants (id, name, created_at) VALUES (?,?,?)", id, name, ts(now));
    }

    public void insertKey(String id, String tenantId, String keyPrefix, String keyHash, String label, Instant now) {
        jdbc.update("INSERT INTO api_keys (id, tenant_id, key_prefix, key_hash, label, revoked, created_at) "
                        + "VALUES (?,?,?,?,?,0,?)",
                id, tenantId, keyPrefix, keyHash, label, ts(now));
    }

    public Optional<String> findTenantIdByKeyHash(String keyHash) {
        List<String> rows = jdbc.queryForList(
                "SELECT tenant_id FROM api_keys WHERE key_hash = ? AND revoked = 0", String.class, keyHash);
        return rows.stream().findFirst();
    }

    public long countTenants() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM tenants", Long.class);
        return count == null ? 0 : count;
    }
}