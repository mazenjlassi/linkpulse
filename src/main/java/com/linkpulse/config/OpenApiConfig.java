package com.linkpulse.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI linkPulseOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("LinkPulse API")
                        .version("1.0.0")
                        .description("""
                                Real-time URL shortener and analytics platform.
                                Create short links, share them, and track clicks with Redis-backed caching and
                                asynchronous click processing. Authenticate via /api/auth/login and use the
                                returned access token as a Bearer token.
                                """)
                        .license(new License().name("MIT")))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .name("bearerAuth")
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
