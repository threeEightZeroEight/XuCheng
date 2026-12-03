package com.xucheng.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xucheng.application.ApiKeyService;
import com.xucheng.config.XuchengProperties;
import com.xucheng.domain.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Resolves the tenant for /api requests. When auth is enabled it requires a valid API key
 * ({@code X-API-Key} or {@code Authorization: Bearer}); when disabled it trusts the {@code X-Tenant}
 * header for local development. Also applies per-tenant rate limiting.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyFilter extends OncePerRequestFilter {

    private final ApiKeyService apiKeyService;
    private final XuchengProperties properties;
    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    public ApiKeyFilter(ApiKeyService apiKeyService, XuchengProperties properties, RateLimiter rateLimiter,
            ObjectMapper objectMapper) {
        this.apiKeyService = apiKeyService;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            String tenant;
            if (properties.getAuth().isEnabled()) {
                String key = extractKey(request);
                if (key == null) {
                    writeError(response, 401, ErrorCode.UNAUTHORIZED, "API key is required");
                    return;
                }
                Optional<String> resolved = apiKeyService.resolveTenant(key);
                if (resolved.isEmpty()) {
                    writeError(response, 401, ErrorCode.UNAUTHORIZED, "Invalid API key");
                    return;
                }
                tenant = resolved.get();
            } else {
                String header = request.getHeader("X-Tenant");
                tenant = header == null || header.isBlank() ? TenantContext.DEFAULT : header.trim();
            }

            if (!rateLimiter.allow(tenant)) {
                writeError(response, 429, ErrorCode.RATE_LIMITED, "Rate limit exceeded for tenant " + tenant);
                return;
            }

            TenantContext.set(tenant);
            chain.doFilter(new TenantRequestWrapper(request, tenant), response);
        } finally {
            TenantContext.clear();
        }
    }

    private String extractKey(HttpServletRequest request) {
        String key = request.getHeader("X-API-Key");
        if (key != null && !key.isBlank()) {
            return key.trim();
        }
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            return authorization.substring("Bearer ".length()).trim();
        }
        return null;
    }

    private void writeError(HttpServletResponse response, int status, ErrorCode code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(
                Map.of("error", Map.of("code", code.code(), "message", message))));
    }

    private static final class TenantRequestWrapper extends HttpServletRequestWrapper {
        private final String tenant;

        TenantRequestWrapper(HttpServletRequest request, String tenant) {
            super(request);
            this.tenant = tenant;
        }

        @Override
        public String getHeader(String name) {
            if ("X-Tenant".equalsIgnoreCase(name)) {
                return tenant;
            }
            return super.getHeader(name);
        }
    }
}