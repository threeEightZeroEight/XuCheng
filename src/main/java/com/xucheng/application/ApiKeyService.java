package com.xucheng.application;

import com.xucheng.persistence.ApiKeyRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies tenant API keys. Only the SHA-256 hash (and a short prefix) of a key is
 * stored; the raw key is returned to the caller once and never persisted.
 */
@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeyRepository;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public ApiKeyService(ApiKeyRepository apiKeyRepository, Clock clock) {
        this.apiKeyRepository = apiKeyRepository;
        this.clock = clock;
    }

    public record Issued(String tenantId, String apiKey) {
    }

    public Issued createTenant(String name) {
        String rawKey = "xk_" + randomToken();
        return createTenantWithKey(name, rawKey);
    }

    public Issued createTenantWithKey(String name, String rawKey) {
        String tenantId = UUID.randomUUID().toString();
        String tenantName = name == null || name.isBlank() ? "tenant-" + tenantId.substring(0, 8) : name;
        apiKeyRepository.insertTenant(tenantId, tenantName, clock.instant());
        String prefix = rawKey.length() <= 10 ? rawKey : rawKey.substring(0, 10);
        apiKeyRepository.insertKey(UUID.randomUUID().toString(), tenantId, prefix, sha256Hex(rawKey),
                tenantName, clock.instant());
        return new Issued(tenantId, rawKey);
    }

    public Optional<String> resolveTenant(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }
        return apiKeyRepository.findTenantIdByKeyHash(sha256Hex(rawKey.trim()));
    }

    public long tenantCount() {
        return apiKeyRepository.countTenants();
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}