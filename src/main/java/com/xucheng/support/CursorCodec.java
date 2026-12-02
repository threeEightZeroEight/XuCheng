package com.xucheng.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Opaque cursor pagination keys built from {@code (timestamp,id)} so growth data never uses
 * deep OFFSET scans. Timestamps keep microsecond precision to match MySQL DATETIME(6).
 */
@Component
public class CursorCodec {

    public record Decoded(Instant timestamp, String id) {
    }

    public String encode(Instant timestamp, String id) {
        long micros = timestamp.getEpochSecond() * 1_000_000L + timestamp.getNano() / 1_000;
        String raw = micros + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public Optional<Decoded> decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Optional.empty();
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int split = raw.indexOf(':');
            if (split <= 0) {
                return Optional.empty();
            }
            long micros = Long.parseLong(raw.substring(0, split));
            String id = raw.substring(split + 1);
            Instant instant = Instant.ofEpochSecond(micros / 1_000_000L, (micros % 1_000_000L) * 1_000L);
            return Optional.of(new Decoded(instant, id));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}