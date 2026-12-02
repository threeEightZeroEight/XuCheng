package com.xucheng.outbox;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.OutboxRepository;
import com.xucheng.persistence.PendingOutbox;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transactional outbox dispatcher. Completion/failure notifications are written to the outbox in
 * the same transaction as the task state change, then delivered here. This avoids both
 * "DB committed but notification lost" and "notification sent but DB rolled back".
 */
@Component
@ConditionalOnProperty(name = "xucheng.worker.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final OutboxRepository outboxRepository;
    private final WebhookSender webhookSender;
    private final XuchengProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final String dispatcherId = "outbox-" + java.util.UUID.randomUUID().toString().substring(0, 8);

    public OutboxDispatcher(OutboxRepository outboxRepository, WebhookSender webhookSender,
            XuchengProperties properties, Clock clock, PlatformTransactionManager transactionManager) {
        this.outboxRepository = outboxRepository;
        this.webhookSender = webhookSender;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${xucheng.outbox.dispatch-interval:1000ms}")
    public void dispatch() {
        Instant now = clock.instant();
        Instant leaseUntil = now.plusSeconds(60);
        List<PendingOutbox> batch = transactionTemplate.execute(status ->
                outboxRepository.claimPending(16, dispatcherId, now, leaseUntil));
        if (batch == null || batch.isEmpty()) {
            return;
        }
        for (PendingOutbox event : batch) {
            deliverOrReschedule(event);
        }
    }

    private void deliverOrReschedule(PendingOutbox event) {
        XuchengProperties.Webhook config = properties.getDemo().getWebhook();
        boolean delivered;
        String error = null;
        if (config.getUrl() == null || config.getUrl().isBlank()) {
            log.info("No webhook URL configured; treating outbox {} as delivered (no-op)", event.id());
            delivered = true;
        } else {
            try {
                webhookSender.deliver(config, event);
                delivered = true;
            } catch (Exception e) {
                delivered = false;
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        }

        Instant now = clock.instant();
        if (delivered) {
            outboxRepository.markSent(event.id(), now);
        } else {
            int nextAttempt = event.attemptCount() + 1;
            long backoffSeconds = Math.min(60, 1L << Math.min(nextAttempt, 6));
            outboxRepository.rescheduleOrDead(event.id(), nextAttempt, config.getMaxAttempts(),
                    now.plusSeconds(backoffSeconds), error, now);
            log.warn("Webhook delivery failed for outbox {} (attempt {}): {}", event.id(), nextAttempt, error);
        }
    }
}