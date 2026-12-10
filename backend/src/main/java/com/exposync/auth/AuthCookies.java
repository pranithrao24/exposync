package com.exposync.auth;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
class AuthCookies {
    private final boolean secure;

    AuthCookies(Environment environment) {
        this.secure = !environment.acceptsProfiles(Profiles.of("dev"));
    }

    ResponseCookie refresh(String value, Duration maxAge) {
        return refresh(value, maxAge, "Strict");
    }

    ResponseCookie refreshForOAuth(String value, Duration maxAge) {
        return refresh(value, maxAge, "Lax");
    }

    private ResponseCookie refresh(String value, Duration maxAge, String sameSite) {
        return ResponseCookie.from(AuthController.COOKIE, value).httpOnly(true).secure(secure)
                .sameSite(sameSite).path("/api/v1/auth").maxAge(maxAge).build();
    }

    ResponseCookie clearRefresh() {
        return refresh("", Duration.ZERO);
    }
}
