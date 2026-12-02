package com.xucheng.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class CursorCodecTest {

    private final CursorCodec codec = new CursorCodec();

    @Test
    void roundTripsTimestampAndId() {
        Instant timestamp = Instant.ofEpochSecond(1_700_000_000L, 123_456_000L);
        String cursor = codec.encode(timestamp, "abc-123");
        var decoded = codec.decode(cursor);
        assertTrue(decoded.isPresent());
        assertEquals(timestamp, decoded.get().timestamp());
        assertEquals("abc-123", decoded.get().id());
    }

    @Test
    void emptyOrInvalidCursorIsIgnored() {
        assertTrue(codec.decode(null).isEmpty());
        assertTrue(codec.decode("  ").isEmpty());
        assertTrue(codec.decode("not-a-real-cursor").isEmpty());
    }
}