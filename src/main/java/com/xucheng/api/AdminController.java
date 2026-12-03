package com.xucheng.api;

import com.xucheng.application.ApiKeyService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Creates a tenant and returns a freshly issued API key (shown once). When auth is enabled this
 * endpoint itself requires a valid key (e.g. the bootstrap key) because the filter guards /api.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final ApiKeyService apiKeyService;

    public AdminController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @PostMapping("/tenants")
    public ResponseEntity<Map<String, Object>> createTenant(@RequestBody(required = false) Map<String, String> body) {
        String name = body == null ? null : body.get("name");
        ApiKeyService.Issued issued = apiKeyService.createTenant(name);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("tenantId", issued.tenantId(), "apiKey", issued.apiKey()));
    }
}