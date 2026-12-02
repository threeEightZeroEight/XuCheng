package com.xucheng.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI xuchengOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Xucheng API")
                .version("v1")
                .description("Durable background task execution and recovery service. "
                        + "Tasks are persisted in MySQL and executed by background workers with "
                        + "leases, checkpoints and at-least-once semantics."));
    }
}