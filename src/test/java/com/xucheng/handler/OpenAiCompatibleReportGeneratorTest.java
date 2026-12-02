package com.xucheng.handler;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xucheng.config.XuchengProperties;
import com.xucheng.support.JsonSupport;
import java.util.List;
import org.junit.jupiter.api.Test;

class OpenAiCompatibleReportGeneratorTest {

    private JsonSupport jsonSupport() {
        return new JsonSupport(new ObjectMapper());
    }

    @Test
    void blankApiKeyFailsFastWithoutCallingNetwork() {
        XuchengProperties properties = new XuchengProperties();
        properties.getReport().setGenerator("openai");
        properties.getReport().getOpenai().setApiKey("");

        OpenAiCompatibleReportGenerator generator =
                new OpenAiCompatibleReportGenerator(properties, jsonSupport());

        assertThrows(IllegalStateException.class,
                () -> generator.generate("主题", List.of("现状"), List.of()));
    }
}