package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AuthCookiesTests {
    @Test
    void regularRefreshCookieRemainsStrictWhileOAuthCallbackUsesLax() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev");
        var cookies = new AuthCookies(environment);

        assertThat(cookies.refresh("fixture", Duration.ofMinutes(5)).getSameSite()).isEqualTo("Strict");
        var oauthCookie = cookies.refreshForOAuth("fixture", Duration.ofMinutes(5));
        assertThat(oauthCookie.getSameSite()).isEqualTo("Lax");
        assertThat(oauthCookie.isHttpOnly()).isTrue();
        assertThat(oauthCookie.isSecure()).isFalse();
    }
}
