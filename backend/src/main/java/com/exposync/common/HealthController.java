package com.exposync.common;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping("/api/v1/health")
    public HealthResponse health() {
        return new HealthResponse("UP", "ExpoSync", "0.1.0");
    }

    public record HealthResponse(String status, String application, String version) {}
}
