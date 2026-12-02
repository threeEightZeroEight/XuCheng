package com.xucheng.outbox;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HmacSignerTest {

    private final HmacSigner signer = new HmacSigner();

    @Test
    void verifiesValidSignature() {
        String secret = "s3cret";
        String timestamp = "1700000000";
        String body = "{\"taskId\":\"abc\"}";
        String signature = signer.sign(secret, timestamp, body);
        assertTrue(signer.verify(secret, timestamp, body, signature));
    }

    @Test
    void rejectsTamperedBody() {
        String secret = "s3cret";
        String timestamp = "1700000000";
        String signature = signer.sign(secret, timestamp, "{\"a\":1}");
        assertFalse(signer.verify(secret, timestamp, "{\"a\":2}", signature));
    }

    @Test
    void rejectsDifferentTimestamp() {
        String secret = "s3cret";
        String signature = signer.sign(secret, "1700000000", "{}");
        assertFalse(signer.verify(secret, "1700000001", "{}", signature));
    }

    @Test
    void rejectsWrongSecretOrMissingSignature() {
        String signature = signer.sign("right", "1", "{}");
        assertFalse(signer.verify("wrong", "1", "{}", signature));
        assertFalse(signer.verify("right", "1", "{}", null));
    }
}