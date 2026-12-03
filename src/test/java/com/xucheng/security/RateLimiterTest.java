package com.xucheng.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.config.XuchengProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private XuchengProperties properties(int rate) {
        XuchengProperties properties = new XuchengProperties();
        properties.getAuth().setRateLimitPerSecond(rate);
        return properties;
    }

    @Test
    void disabledAlwaysAllows() {
        RateLimiter limiter = new RateLimiter(properties(0), clock);
        for (int i = 0; i < 20; i++) {
            assertTrue(limiter.allow("tenant"));
        }
    }

    @Test
    void enforcesLimitWithinWindow() {
        RateLimiter limiter = new RateLimiter(properties(2), clock);
        assertTrue(limiter.allow("tenant"));
        assertTrue(limiter.allow("tenant"));
        assertFalse(limiter.allow("tenant"));
    }

    @Test
    void tenantsAreIndependent() {
        RateLimiter limiter = new RateLimiter(properties(1), clock);
        assertTrue(limiter.allow("a"));
        assertTrue(limiter.allow("b"));
        assertFalse(limiter.allow("a"));
    }
}