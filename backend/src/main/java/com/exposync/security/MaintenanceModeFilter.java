package com.exposync.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Blocks all non-health HTTP requests before Spring Security and business controllers
 * when {@code exposync.maintenance.mode} ({@code EXPOSYNC_MAINTENANCE_MODE}) is true.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MaintenanceModeFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED_HEALTH_PATHS = Set.of("/api/v1/health", "/api/v1/health/db");
    private static final String RETRY_AFTER_SECONDS = "300";
    private static final String MAINTENANCE_BODY = """
            {"status":503,"error":"Service Unavailable","code":"MAINTENANCE_MODE","message":"ExpoSync is temporarily unavailable for scheduled maintenance. Please retry shortly."}""";

    private final boolean maintenanceMode;

    public MaintenanceModeFilter(@Value("${exposync.maintenance.mode:false}") boolean maintenanceMode) {
        this.maintenanceMode = maintenanceMode;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!maintenanceMode || isAllowedHealthRequest(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(MAINTENANCE_BODY);
    }

    private static boolean isAllowedHealthRequest(HttpServletRequest request) {
        if (!HttpMethod.GET.matches(request.getMethod())) {
            return false;
        }
        String rawUri = request.getRequestURI();
        if (rawUri == null || rawUri.contains(";") || rawUri.contains("..")) {
            return false;
        }
        String contextPath = request.getContextPath();
        String path = (contextPath != null && !contextPath.isEmpty() && rawUri.startsWith(contextPath))
                ? rawUri.substring(contextPath.length())
                : rawUri;
        return ALLOWED_HEALTH_PATHS.contains(path);
    }
}
