package com.xucheng.outbox;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.PendingOutbox;

/**
 * Delivers a single outbox event to a downstream webhook. Implementations must throw when delivery
 * fails so the dispatcher can reschedule with backoff. Kept as an interface so delivery failures
 * can be exercised deterministically in tests.
 */
public interface WebhookSender {

    void deliver(XuchengProperties.Webhook config, PendingOutbox event) throws Exception;
}