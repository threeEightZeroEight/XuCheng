package com.xucheng.outbox;

import com.xucheng.config.XuchengProperties;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local-only webhook receiver used to demonstrate signature + timestamp verification. It rejects
 * requests without a valid HMAC signature or with a stale timestamp, and keeps the last few
 * received events in memory for inspection.
 */
@RestController
@RequestMapping("/api/v1/demo/webhook")
@Profile("local")
public class DemoWebhookController {

    private static final Logger log = LoggerFactory.getLogger(DemoWebhookController.class);
    private static final long MAX_SKEW_SECONDS = 300;
    private static final int MAX_KEPT = 20;

    private final HmacSigner hmacSigner;
    private final XuchengProperties properties;
    private final JsonSupport json;
    private final Clock clock;
    private final List<Map<String, Object>> received = new ArrayList<>();

    public DemoWebhookController(HmacSigner hmacSigner, XuchengProperties properties, JsonSupport json,
            Clock clock) {
        this.hmacSigner = hmacSigner;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> receive(
            @RequestHeader(name = "X-Xucheng-Signature", required = false) String signature,
            @RequestHeader(name = "X-Xucheng-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "X-Xucheng-Event", required = false) String eventType,
            @RequestBody(required = false) String body) {
        String secret = properties.getDemo().getWebhook().getSecret();
        if (signature == null || timestamp == null
                || !hmacSigner.verify(secret, timestamp, body, signature)
                || !isFresh(timestamp)) {
            log.warn("Rejected webhook: invalid signature or stale timestamp");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("status", "rejected", "reason", "invalid signature or timestamp"));
        }

        Map<String, Object> record = new LinkedHashMap<>();
        record.put("eventType", eventType);
        record.put("receivedAt", clock.instant().toString());
        record.put("payload", json.parse(body));
        synchronized (received) {
            received.add(0, record);
            while (received.size() > MAX_KEPT) {
                received.remove(received.size() - 1);
            }
        }
        log.info("Accepted verified webhook event {}", eventType);
        return ResponseEntity.ok(Map.of("status", "received"));
    }

    @GetMapping("/received")
    public Map<String, Object> received() {
        synchronized (received) {
            return Map.of("count", received.size(), "items", new ArrayList<>(received));
        }
    }

    private boolean isFresh(String timestamp) {
        try {
            long sentAt = Long.parseLong(timestamp);
            return Math.abs(clock.instant().getEpochSecond() - sentAt) <= MAX_SKEW_SECONDS;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}