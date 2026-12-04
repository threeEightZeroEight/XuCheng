package com.xucheng.config;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Restricts CORS to an explicit allow-list. With no configured origins (the default) browsers are
 * limited to same-origin, which is what the bundled console uses.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final XuchengProperties properties;

    public WebConfig(XuchengProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> origins = properties.getCors().getAllowedOrigins();
        if (origins == null) {
            return;
        }
        String[] allowed = origins.stream()
                .filter(origin -> origin != null && !origin.isBlank())
                .toArray(String[]::new);
        if (allowed.length == 0) {
            return;
        }
        registry.addMapping("/api/**")
                .allowedOrigins(allowed)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*");
    }
}