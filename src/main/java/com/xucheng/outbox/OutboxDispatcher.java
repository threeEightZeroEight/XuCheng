package com.xucheng.outbox;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.OutboxRepository;
import com.xucheng.persistence.PendingOutbox;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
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
 * the same transaction as the task state change, then delivered here with HMAC signatures. This
 * avoids both "DB committed but notification lost" and "notification sent but DB rolled back".
 */
@Component
@ConditionalOnProperty(name = "xucheng.worker.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final OutboxRepository outboxRepository;
    private final HmacSigner hmacSigner;
    private final XuchengProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public OutboxDispatcher(OutboxRepository outboxRepository, HmacSigner hmacSigner,
            XuchengProperties properties, Clock clock, PlatformTransactionManager transactionManager) {
        this.outboxRepository = outboxRepository;
        this.hmacSigner = hmacSigner;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${xucheng.outbox.dispatch-interval:1000ms}")
    public void dispatch() {
        Instant now = clock.instant();
        List<PendingOutbox> batch = transactionTemplate.execute(status ->
                outboxRepository.lockPending(16, now));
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
                delivered = send(config, event);
                if (!delivered) {
                    error = "non-2xx response";
                }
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

    private boolean send(XuchengProperties.Webhook config, PendingOutbox event) throws Exception {
        String timestamp = Long.toString(clock.instant().getEpochSecond());
        String signature = hmacSigner.sign(config.getSecret(), timestamp, event.payloadJson());
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.getUrl()))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("X-Xucheng-Signature", signature)
                .header("X-Xucheng-Timestamp", timestamp)
                .header("X-Xucheng-Event", event.eventType())
                .POST(HttpRequest.BodyPublishers.ofString(event.payloadJson()))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        return response.statusCode() >= 200 && response.statusCode() < 300;
    }
}