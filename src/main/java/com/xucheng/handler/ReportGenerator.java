package com.xucheng.handler;

import java.util.List;

/**
 * Pluggable report generation. The default implementation is a deterministic local fake so the
 * service runs with no external model or API key. A real model adapter can replace it without
 * touching the task engine.
 */
public interface ReportGenerator {

    DraftReport generate(String topic, List<String> sections, List<ResearchSource> sources);
}