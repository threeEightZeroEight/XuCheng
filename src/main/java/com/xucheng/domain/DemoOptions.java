package com.xucheng.domain;

import java.util.Map;

/**
 * Fault-injection switches for the local demo. They are read from the reserved {@code __demo}
 * key inside a task payload and are only honoured when fault injection is enabled in config.
 */
public record DemoOptions(
        String step,
        Long delayMs,
        boolean failBeforeEffect,
        boolean commitThenTimeout,
        boolean failPermanent,
        boolean crashAfterStep) {

    public static final String PAYLOAD_KEY = "__demo";
    private static final String DEFAULT_STEP = "save_report";

    public static DemoOptions none() {
        return new DemoOptions(DEFAULT_STEP, null, false, false, false, false);
    }

    public static DemoOptions fromPayload(Map<String, Object> payload) {
        if (payload == null) {
            return none();
        }
        Object raw = payload.get(PAYLOAD_KEY);
        if (!(raw instanceof Map<?, ?> map)) {
            return none();
        }
        String step = map.get("step") instanceof String s && !s.isBlank() ? s : DEFAULT_STEP;
        Long delayMs = asLong(map.get("delayMs"));
        boolean failBeforeEffect = asBool(map.get("failBeforeEffect"));
        boolean commitThenTimeout = asBool(map.get("commitThenTimeout"));
        boolean failPermanent = asBool(map.get("failPermanent"));
        boolean crashAfterStep = asBool(map.get("crashAfterStep"));
        return new DemoOptions(step, delayMs, failBeforeEffect, commitThenTimeout, failPermanent, crashAfterStep);
    }

    public boolean targets(String stepKey) {
        return stepKey.equals(step);
    }

    private static Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean asBool(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value instanceof String text && Boolean.parseBoolean(text.trim());
    }
}