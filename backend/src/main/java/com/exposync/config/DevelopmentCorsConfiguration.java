package com.exposync.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@Profile("dev")
public class DevelopmentCorsConfiguration implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/v1/**")
                .allowedOrigins("http://localhost:5173", "http://[::1]:5173")
                .allowedMethods("GET", "POST", "PUT", "PATCH")
                .allowedHeaders("Authorization", "Content-Type", "X-ExpoSync-Auth")
                .allowCredentials(true);
    }
}
