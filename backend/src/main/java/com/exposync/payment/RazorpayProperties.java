package com.exposync.payment;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.net.URI;

@Component
@Profile("mysql & !provision-admin")
public final class RazorpayProperties {
    public static final String DEFAULT_API_BASE_URL = "https://api.razorpay.com/v1";

    private final String keyId;
    private final String keySecret;
    private final String webhookSecret;
    private final String apiBaseUrl;
    private final boolean enabled;
    private final boolean webhookEnabled;

    public RazorpayProperties(Environment environment) {
        this.keyId = environment.getProperty("EXPOSYNC_RAZORPAY_KEY_ID", "").strip();
        this.keySecret = environment.getProperty("EXPOSYNC_RAZORPAY_KEY_SECRET", "").strip();
        this.webhookSecret = environment.getProperty("EXPOSYNC_RAZORPAY_WEBHOOK_SECRET", "").strip();
        if (keyId.isEmpty() != keySecret.isEmpty()) {
            throw new IllegalStateException("Razorpay Test Mode requires both key ID and key secret.");
        }
        if (!keyId.isEmpty() && (!keyId.startsWith("rzp_test_") || keyId.length() <= "rzp_test_".length())) {
            throw new IllegalStateException("Only Razorpay Test Mode keys (rzp_test_*) are permitted.");
        }
        this.enabled = !keyId.isEmpty();
        this.webhookEnabled = !webhookSecret.isEmpty();

        String configuredBaseUrl = environment.getProperty("EXPOSYNC_RAZORPAY_API_BASE_URL", DEFAULT_API_BASE_URL).strip();
        if (configuredBaseUrl.isEmpty()) {
            configuredBaseUrl = DEFAULT_API_BASE_URL;
        }
        this.apiBaseUrl = validateBaseUrl(configuredBaseUrl, environment.acceptsProfiles(Profiles.of("dev")));
    }

    public String keyId() {
        return keyId;
    }

    public String keySecret() {
        return keySecret;
    }

    public String webhookSecret() {
        return webhookSecret;
    }

    public String apiBaseUrl() {
        return apiBaseUrl;
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean webhookEnabled() {
        return webhookEnabled;
    }

    private static String validateBaseUrl(String rawUrl, boolean development) {
        URI uri;
        try {
            uri = URI.create(rawUrl);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Razorpay API base URL is invalid.");
        }
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalStateException("Razorpay API base URL must be a clean absolute URL.");
        }
        String host = uri.getHost();
        boolean trustedProductionHost = "https".equalsIgnoreCase(uri.getScheme())
                && "api.razorpay.com".equalsIgnoreCase(host);
        boolean localDevelopment = development && "http".equalsIgnoreCase(uri.getScheme())
                && ("127.0.0.1".equals(host) || "localhost".equals(host));
        if (!trustedProductionHost && !localDevelopment) {
            throw new IllegalStateException(
                    "Razorpay API base URL must target https://api.razorpay.com (or loopback HTTP in dev).");
        }
        String normalized = uri.toASCIIString();
        return normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
    }
}
