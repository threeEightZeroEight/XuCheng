package com.xucheng.handler;

import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

/**
 * Turns document bytes into plain text. Text-like inputs are decoded as UTF-8; control characters
 * are stripped and the result is capped to keep step payloads bounded. A richer adapter (PDF/OCR)
 * can replace this without changing the pipeline handler.
 */
@Component
public class DocumentTextExtractor {

    private static final int MAX_CHARS = 200_000;

    public String extract(byte[] bytes, String contentType, String filename) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\t' || (c >= 0x20 && c != 0x7f && c != 0xFFFD)) {
                sb.append(c);
            }
        }
        String cleaned = sb.toString().trim();
        return cleaned.length() > MAX_CHARS ? cleaned.substring(0, MAX_CHARS) : cleaned;
    }
}