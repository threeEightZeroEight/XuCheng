package com.xucheng.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.ApiKeyRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ApiKeyServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void issuedKeyResolvesToTenantAndStoresOnlyHash() {
        ApiKeyRepository repository = mock(ApiKeyRepository.class);
        ApiKeyService service = new ApiKeyService(repository, clock, new XuchengProperties());

        ApiKeyService.Issued issued = service.createTenant("acme");
        assertTrue(issued.apiKey().startsWith("xk_"));

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(repository).insertKey(anyString(), eq(issued.tenantId()), anyString(), hashCaptor.capture(),
                anyString(), any(Instant.class));

        when(repository.findTenantIdByKeyHash(hashCaptor.getValue()))
                .thenReturn(Optional.of(issued.tenantId()));

        assertEquals(Optional.of(issued.tenantId()), service.resolveTenant(issued.apiKey()));
        assertTrue(service.resolveTenant("unknown").isEmpty());
        assertTrue(service.resolveTenant("  ").isEmpty());
    }
}