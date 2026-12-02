package com.xucheng.handler;

import com.xucheng.config.XuchengProperties;
import com.xucheng.support.JsonSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Optional adapter that generates the report draft through an OpenAI-compatible chat completions
 * endpoint. It is only wired when {@code xucheng.report.generator=openai}; the default build uses
 * the deterministic fake, so a real model is never a startup dependency. The API key is read from
 * configuration/environment and is never logged.
 */
@Component
@ConditionalOnProperty(prefix = "xucheng.report", name = "generator", havingValue = "openai")
public class OpenAiCompatibleReportGenerator implements ReportGenerator {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleReportGenerator.class);

    private final XuchengProperties properties;
    private final JsonSupport json;
    private final HttpClient httpClient;

    public OpenAiCompatibleReportGenerator(XuchengProperties properties, JsonSupport json) {
        this.properties = properties;
        this.json = json;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getReport().getOpenai().getTimeout())
                .build();
    }

    @Override
    public DraftReport generate(String topic, List<String> sections, List<ResearchSource> sources) {
        XuchengProperties.OpenAi config = properties.getReport().getOpenai();
        if (config.getApiKey() == null || config.getApiKey().isBlank()) {
            throw new IllegalStateException(
                    "Real-model generator is enabled but OPENAI_API_KEY (xucheng.report.openai.api-key) is not set");
        }

        Map<String, Object> body = new HashMap<>();
        body.put("model", config.getModel());
        body.put("temperature", 0);
        body.put("messages", List.of(
                Map.of("role", "system", "content",
                        "你是一个严谨的调研报告助手。只输出一个 JSON 对象，不要输出额外文字。"),
                Map.of("role", "user", "content", buildPrompt(topic, sections, sources))));

        try {
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create(trimTrailingSlash(config.getBaseUrl()) + "/chat/completions"))
                    .timeout(config.getTimeout())
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + config.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json.toJson(body)))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Model endpoint returned HTTP " + response.statusCode());
            }
            return parseDraft(topic, sections, extractContent(response.body()));
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("OpenAI-compatible report generation failed: {}", e.getMessage());
            throw new IllegalStateException("Failed to call the model endpoint: " + e.getMessage(), e);
        }
    }

    private String buildPrompt(String topic, List<String> sections, List<ResearchSource> sources) {
        StringBuilder sb = new StringBuilder();
        sb.append("请围绕主题「").append(topic == null ? "" : topic).append("」撰写调研报告。\n");
        sb.append("建议章节：").append(String.join("、", sections)).append("。\n");
        sb.append("可参考的资料摘要：\n");
        for (ResearchSource source : sources) {
            sb.append("- ").append(source.title()).append("：").append(source.snippet()).append('\n');
        }
        sb.append("请严格输出如下 JSON 结构：")
                .append("{\"title\":\"报告标题\",\"sections\":[{\"heading\":\"章节名\",\"body\":\"正文\"}]}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private String extractContent(String responseBody) {
        Object parsed = json.parse(responseBody);
        if (parsed instanceof Map<?, ?> root) {
            Object choices = root.get("choices");
            if (choices instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> choice) {
                Object message = choice.get("message");
                if (message instanceof Map<?, ?> msg && msg.get("content") instanceof String content) {
                    return content;
                }
            }
        }
        throw new IllegalStateException("Unexpected model response shape");
    }

    @SuppressWarnings("unchecked")
    private DraftReport parseDraft(String topic, List<String> requestedSections, String content) {
        try {
            Object parsed = json.parse(stripCodeFence(content));
            if (parsed instanceof Map<?, ?> map && map.get("sections") instanceof List<?> sectionList) {
                String title = map.get("title") instanceof String t && !t.isBlank()
                        ? t : topic + " 调研报告";
                List<ReportSection> result = new ArrayList<>();
                for (Object item : sectionList) {
                    if (item instanceof Map<?, ?> section) {
                        String heading = section.get("heading") == null ? "" : section.get("heading").toString();
                        String bodyText = section.get("body") == null ? "" : section.get("body").toString();
                        result.add(new ReportSection(heading, bodyText));
                    }
                }
                if (!result.isEmpty()) {
                    return new DraftReport(title, result);
                }
            }
        } catch (RuntimeException e) {
            log.warn("Model response was not valid JSON; falling back to plain text");
        }
        List<ReportSection> fallback = new ArrayList<>();
        for (String heading : requestedSections) {
            fallback.add(new ReportSection(heading, content));
        }
        if (fallback.isEmpty()) {
            fallback.add(new ReportSection("概述", content));
        }
        return new DraftReport(topic + " 调研报告", fallback);
    }

    private String stripCodeFence(String content) {
        if (content == null) {
            return "";
        }
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstNewline >= 0 && lastFence > firstNewline) {
                return trimmed.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return trimmed;
    }

    private String trimTrailingSlash(String url) {
        return url != null && url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}