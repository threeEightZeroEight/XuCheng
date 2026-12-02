package com.xucheng.outbox;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.PendingOutbox;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * HTTP implementation of {@link WebhookSender}: POSTs the outbox payload with an HMAC-SHA256
 * signature and a timestamp header. Non-2xx responses are treated as delivery failures.
 */
@Component
public class HttpWebhookSender implements WebhookSender {

    private final HmacSigner hmacSigner;
    private final Clock clock;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public HttpWebhookSender(HmacSigner hmacSigner, Clock clock) {
        this.hmacSigner = hmacSigner;
        this.clock = clock;
    }

    @Override
    public void deliver(XuchengProperties.Webhook config, PendingOutbox event) throws Exception {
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
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Webhook responded with HTTP " + response.statusCode());
        }
    }
}