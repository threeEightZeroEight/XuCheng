package com.xucheng.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xucheng.application.ApiKeyService;
import com.xucheng.config.XuchengProperties;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiKeyFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ApiKeyService apiKeyService = mock(ApiKeyService.class);

    private XuchengProperties properties(boolean enabled) {
        XuchengProperties properties = new XuchengProperties();
        properties.getAuth().setEnabled(enabled);
        properties.getAuth().setRateLimitPerSecond(0);
        return properties;
    }

    @Test
    void rejectsMissingKeyWhenEnabled() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter(apiKeyService, properties(true),
                new RateLimiter(properties(true), Clock.systemUTC()), objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tasks");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean[] invoked = {false};
        filter.doFilter(request, response, (req, res) -> invoked[0] = true);

        assertEquals(401, response.getStatus());
        assertFalse(invoked[0]);
    }

    @Test
    void resolvesTenantForValidKey() throws Exception {
        when(apiKeyService.resolveTenant("good-key")).thenReturn(Optional.of("tenant-1"));
        ApiKeyFilter filter = new ApiKeyFilter(apiKeyService, properties(true),
                new RateLimiter(properties(true), Clock.systemUTC()), objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tasks");
        request.addHeader("X-API-Key", "good-key");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String[] resolved = {null};
        filter.doFilter(request, response, (req, res) -> resolved[0] = TenantContext.current());

        assertEquals("tenant-1", resolved[0]);
    }

    @Test
    void fallsBackToTenantHeaderWhenDisabled() throws Exception {
        ApiKeyFilter filter = new ApiKeyFilter(apiKeyService, properties(false),
                new RateLimiter(properties(false), Clock.systemUTC()), objectMapper);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tasks");
        request.addHeader("X-Tenant", "tenant-x");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String[] resolved = {null};
        filter.doFilter(request, response, (req, res) -> resolved[0] = TenantContext.current());

        assertEquals("tenant-x", resolved[0]);
        assertNull(response.getHeader("X-API-Key"));
        assertTrue(response.getStatus() == 200);
    }
}