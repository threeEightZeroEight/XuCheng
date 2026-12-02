package com.xucheng.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DemoOptionsTest {

    @Test
    void defaultsWhenDemoAbsent() {
        DemoOptions options = DemoOptions.fromPayload(Map.of("topic", "x"));
        assertEquals("save_report", options.step());
        assertFalse(options.failPermanent());
        assertTrue(options.targets("save_report"));
        assertFalse(options.targets("collect_sources"));
    }

    @Test
    void parsesAllSwitches() {
        Map<String, Object> demo = new HashMap<>();
        demo.put("step", "collect_sources");
        demo.put("delayMs", 1500);
        demo.put("failBeforeEffect", true);
        demo.put("commitThenTimeout", true);
        demo.put("failPermanent", true);
        demo.put("crashAfterStep", true);
        Map<String, Object> payload = new HashMap<>();
        payload.put(DemoOptions.PAYLOAD_KEY, demo);

        DemoOptions options = DemoOptions.fromPayload(payload);
        assertEquals("collect_sources", options.step());
        assertEquals(1500L, options.delayMs());
        assertTrue(options.failBeforeEffect());
        assertTrue(options.commitThenTimeout());
        assertTrue(options.failPermanent());
        assertTrue(options.crashAfterStep());
    }

    @Test
    void toleratesStringNumbers() {
        DemoOptions options = DemoOptions.fromPayload(Map.of(
                DemoOptions.PAYLOAD_KEY, Map.of("delayMs", "250", "step", "save_report")));
        assertEquals(250L, options.delayMs());
    }
}