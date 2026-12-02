package com.xucheng.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.xucheng.config.XuchengProperties;
import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;

class RetryPolicyTest {

    private XuchengProperties properties(double jitterRatio) {
        XuchengProperties properties = new XuchengProperties();
        properties.getRetry().setBaseDelay(Duration.ofMillis(100));
        properties.getRetry().setMaxDelay(Duration.ofMillis(1000));
        properties.getRetry().setJitterRatio(jitterRatio);
        return properties;
    }

    @Test
    void exponentialGrowthWithoutJitter() {
        RetryPolicy policy = new RetryPolicy(properties(0.0), new Random(1));
        assertEquals(100, policy.delayFor(1).toMillis());
        assertEquals(200, policy.delayFor(2).toMillis());
        assertEquals(400, policy.delayFor(3).toMillis());
        assertEquals(800, policy.delayFor(4).toMillis());
    }

    @Test
    void delayIsCappedAtMax() {
        RetryPolicy policy = new RetryPolicy(properties(0.0), new Random(1));
        assertEquals(1000, policy.delayFor(10).toMillis());
    }

    @Test
    void jitterStaysWithinConfiguredBand() {
        RetryPolicy policy = new RetryPolicy(properties(0.5), new Random(7));
        for (int attempt = 1; attempt <= 4; attempt++) {
            long expectedBase = (long) (100 * Math.pow(2, attempt - 1));
            long delay = policy.delayFor(attempt).toMillis();
            assertTrue(delay >= expectedBase / 2, "delay below lower jitter bound");
            assertTrue(delay <= Math.min(expectedBase * 3 / 2, 1000), "delay above upper jitter bound");
        }
    }
}