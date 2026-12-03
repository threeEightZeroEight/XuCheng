package com.xucheng.security;

import com.xucheng.application.ApiKeyService;
import com.xucheng.config.XuchengProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * When auth is enabled and no tenants exist yet, seeds a bootstrap tenant from
 * {@code xucheng.auth.bootstrap-api-key} so operators can start issuing keys.
 */
@Component
public class TenancyBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TenancyBootstrap.class);

    private final ApiKeyService apiKeyService;
    private final XuchengProperties properties;

    public TenancyBootstrap(ApiKeyService apiKeyService, XuchengProperties properties) {
        this.apiKeyService = apiKeyService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.getAuth().isEnabled() || apiKeyService.tenantCount() > 0) {
            return;
        }
        String bootstrapKey = properties.getAuth().getBootstrapApiKey();
        if (bootstrapKey == null || bootstrapKey.isBlank()) {
            log.warn("Auth is enabled but no tenants exist and no bootstrap API key is configured; "
                    + "set xucheng.auth.bootstrap-api-key (env XUCHENG_AUTH_BOOTSTRAP_KEY)");
            return;
        }
        apiKeyService.createTenantWithKey("bootstrap", bootstrapKey);
        log.info("Created bootstrap tenant from configured API key");
    }
}