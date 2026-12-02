package com.xucheng.handler;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic fake generator used by default. It produces stable output from the inputs so the
 * demo is fully reproducible without any external model.
 */
@Component
@ConditionalOnProperty(prefix = "xucheng.report", name = "generator", havingValue = "fake", matchIfMissing = true)
public class DeterministicReportGenerator implements ReportGenerator {

    @Override
    public DraftReport generate(String topic, List<String> sections, List<ResearchSource> sources) {
        String subject = (topic == null || topic.isBlank()) ? "通用主题" : topic;
        String title = subject + " 调研报告";
        List<ReportSection> result = new ArrayList<>();
        for (String heading : sections) {
            String body = "本节围绕「" + heading + "」展开，依据本地收集的 " + sources.size()
                    + " 条素材整理。重点讨论该主题在 " + heading + " 方面的现状、可选方案与主要风险。";
            result.add(new ReportSection(heading, body));
        }
        if (result.isEmpty()) {
            result.add(new ReportSection("概述", "本节概述「" + subject + "」的整体情况。"));
        }
        return new DraftReport(title, result);
    }
}