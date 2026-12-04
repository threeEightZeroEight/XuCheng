package com.xucheng.application;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.ApiKeyRepository;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Issues and verifies tenant API keys. Only a keyed HMAC-SHA256 fingerprint (with a server-side
 * pepper) and a short prefix are stored; the raw key is returned once and never persisted. Keys are
 * high-entropy, and the pepper means a database leak alone is not enough to reuse them.
 */
@Service
public class ApiKeyService {

    private static final String DEV_PEPPER = "xucheng-dev-pepper-change-me";

    private final ApiKeyRepository apiKeyRepository;
    private final Clock clock;
    private final XuchengProperties properties;
    private final SecureRandom random = new SecureRandom();

    public ApiKeyService(ApiKeyRepository apiKeyRepository, Clock clock, XuchengProperties properties) {
        this.apiKeyRepository = apiKeyRepository;
        this.clock = clock;
        this.properties = properties;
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
        apiKeyRepository.insertKey(UUID.randomUUID().toString(), tenantId, prefix, fingerprint(rawKey),
                tenantName, clock.instant());
        return new Issued(tenantId, rawKey);
    }

    public Optional<String> resolveTenant(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }
        return apiKeyRepository.findTenantIdByKeyHash(fingerprint(rawKey.trim()));
    }

    public long tenantCount() {
        return apiKeyRepository.countTenants();
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String fingerprint(String rawKey) {
        String pepper = properties.getAuth().getKeyPepper();
        String secret = pepper == null || pepper.isBlank() ? DEV_PEPPER : pepper;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(rawKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 not available", e);
        }
    }
}