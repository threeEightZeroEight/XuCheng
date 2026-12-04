package com.xucheng.api;

import com.xucheng.application.ApiKeyService;
import com.xucheng.config.XuchengProperties;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Creates a tenant and returns a freshly issued API key (shown once). When auth is enabled the
 * filter already requires a valid key for /api; additionally, if {@code xucheng.auth.admin-token}
 * is set, the request must carry a matching {@code X-Admin-Token}.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final ApiKeyService apiKeyService;
    private final XuchengProperties properties;

    public AdminController(ApiKeyService apiKeyService, XuchengProperties properties) {
        this.apiKeyService = apiKeyService;
        this.properties = properties;
    }

    @PostMapping("/tenants")
    public ResponseEntity<Map<String, Object>> createTenant(
            @RequestHeader(name = "X-Admin-Token", required = false) String adminToken,
            @RequestBody(required = false) Map<String, String> body) {
        String required = properties.getAuth().getAdminToken();
        if (required != null && !required.isBlank() && !required.equals(adminToken)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", Map.of("code", "FORBIDDEN", "message", "admin token required")));
        }
        String name = body == null ? null : body.get("name");
        ApiKeyService.Issued issued = apiKeyService.createTenant(name);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("tenantId", issued.tenantId(), "apiKey", issued.apiKey()));
    }
}