package com.xucheng.security;

import com.xucheng.config.XuchengProperties;
import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * Simple per-tenant fixed-window rate limiter (one window per second). A limit of 0 disables it.
 * In-memory and best-effort; a distributed limiter (Redis) would be the production upgrade.
 */
@Component
public class RateLimiter {

    private final XuchengProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimiter(XuchengProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    private static final class Window {
        private final long epochSecond;
        private final AtomicInteger count;

        Window(long epochSecond) {
            this.epochSecond = epochSecond;
            this.count = new AtomicInteger(0);
        }
    }

    public boolean allow(String tenantId) {
        int limit = properties.getAuth().getRateLimitPerSecond();
        if (limit <= 0) {
            return true;
        }
        long second = clock.millis() / 1000;
        Window window = windows.compute(tenantId, (key, existing) -> {
            if (existing == null || existing.epochSecond != second) {
                Window fresh = new Window(second);
                fresh.count.incrementAndGet();
                return fresh;
            }
            existing.count.incrementAndGet();
            return existing;
        });
        return window.count.get() <= limit;
    }
}