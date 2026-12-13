package com.exposync.auth;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;

@Component
@Profile("mysql & !provision-admin")
public final class GoogleOAuthProperties {
    public static final String ISSUER = "https://accounts.google.com";
    public static final String CALLBACK_PATH = "/api/v1/login/oauth2/code/google";
    private static final String LOCAL_REDIRECT = "http://localhost:5173" + CALLBACK_PATH;

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final boolean enabled;

    public GoogleOAuthProperties(Environment environment) {
        this.clientId = environment.getProperty("EXPOSYNC_GOOGLE_CLIENT_ID", "").strip();
        this.clientSecret = environment.getProperty("EXPOSYNC_GOOGLE_CLIENT_SECRET", "").strip();
        if (clientId.isEmpty() != clientSecret.isEmpty()) {
            throw new IllegalStateException("Google OAuth requires both client ID and client secret.");
        }
        this.enabled = !clientId.isEmpty();

        boolean development = environment.acceptsProfiles(Profiles.of("dev"));
        String configuredRedirect = environment.getProperty("EXPOSYNC_GOOGLE_REDIRECT_URI", "").strip();
        if (configuredRedirect.isEmpty()) {
            if (!enabled) {
                this.redirectUri = development ? validateRedirect(LOCAL_REDIRECT, true) : null;
                return;
            }
            if (!development) {
                throw new IllegalStateException("Google OAuth requires an explicit HTTPS redirect URI outside development.");
            }
            configuredRedirect = LOCAL_REDIRECT;
        }
        this.redirectUri = validateRedirect(configuredRedirect, development);
    }

    public String clientId() {
        return clientId;
    }

    public String clientSecret() {
        return clientSecret;
    }

    public String redirectUri() {
        return redirectUri;
    }

    public boolean enabled() {
        return enabled;
    }

    public String callbackPage(String result, String reason) {
        String origin = browserOrigin();
        if (origin.isEmpty()) {
            throw new IllegalStateException("Google OAuth redirect URI is not configured.");
        }
        String query = "result=" + result + (reason == null ? "" : "&reason=" + reason);
        return origin + "/auth/google/callback?" + query;
    }

    public String browserOrigin() {
        if (redirectUri == null) {
            return "";
        }
        URI uri = URI.create(redirectUri);
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }

    private static String validateRedirect(String value, boolean development) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Google OAuth redirect URI is invalid.");
        }
        if (!uri.isAbsolute() || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || !CALLBACK_PATH.equals(uri.getPath())) {
            throw new IllegalStateException("Google OAuth redirect URI must use the configured callback path.");
        }
        boolean localDevelopment = development && "http".equals(uri.getScheme())
                && "localhost".equals(uri.getHost()) && uri.getPort() == 5173;
        if (!"https".equals(uri.getScheme()) && !localDevelopment) {
            throw new IllegalStateException("Google OAuth redirect URI must use HTTPS outside localhost development.");
        }
        if (uri.getHost() == null) {
            throw new IllegalStateException("Google OAuth redirect URI must include a host.");
        }
        return uri.toASCIIString();
    }
}
