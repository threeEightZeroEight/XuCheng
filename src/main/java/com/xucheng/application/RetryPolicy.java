package com.xucheng.application;

import com.xucheng.config.XuchengProperties;
import java.time.Duration;
import java.util.Random;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Exponential backoff with jitter: delay = min(base * 2^(attempt-1) * jitterFactor, maxDelay).
 * Attempt numbers start at 1 for the first failed attempt. The random source can be injected
 * for deterministic tests.
 */
@Component
public class RetryPolicy {

    private final XuchengProperties properties;
    private final Random random;

    @Autowired
    public RetryPolicy(XuchengProperties properties) {
        this(properties, new Random());
    }

    RetryPolicy(XuchengProperties properties, Random random) {
        this.properties = properties;
        this.random = random;
    }

    public Duration delayFor(int attemptNo) {
        long base = Math.max(1, properties.getRetry().getBaseDelay().toMillis());
        long max = Math.max(base, properties.getRetry().getMaxDelay().toMillis());
        double exponent = Math.max(0, attemptNo - 1);
        double raw = base * Math.pow(2, exponent);
        double jitterRatio = properties.getRetry().getJitterRatio();
        double factor = 1.0 + (random.nextDouble() * 2 - 1) * jitterRatio;
        long delay = Math.round(raw * factor);
        delay = Math.min(delay, max);
        delay = Math.max(delay, 0);
        return Duration.ofMillis(delay);
    }
}