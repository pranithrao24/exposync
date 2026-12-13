package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleOAuthPropertiesTests {
    @Test
    void isSafelyDisabledWithoutCredentialsAndUsesLocalProxyCallback() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev");

        var properties = new GoogleOAuthProperties(environment);

        assertThat(properties.enabled()).isFalse();
        assertThat(properties.redirectUri())
                .isEqualTo("http://localhost:5173/api/v1/login/oauth2/code/google");
        assertThat(properties.browserOrigin()).isEqualTo("http://localhost:5173");
    }

    @Test
    void rejectsPartialCredentialsAndNonHttpsProductionRedirects() {
        var partial = new MockEnvironment();
        partial.setActiveProfiles("dev");
        partial.setProperty("EXPOSYNC_GOOGLE_CLIENT_ID", "fixture-client");
        assertThatThrownBy(() -> new GoogleOAuthProperties(partial))
                .isInstanceOf(IllegalStateException.class);

        var production = new MockEnvironment();
        production.setActiveProfiles("mysql");
        production.setProperty("EXPOSYNC_GOOGLE_CLIENT_ID", "fixture-client");
        production.setProperty("EXPOSYNC_GOOGLE_CLIENT_SECRET", "fixture-secret");
        production.setProperty("EXPOSYNC_GOOGLE_REDIRECT_URI",
                "http://example.test/api/v1/login/oauth2/code/google");
        assertThatThrownBy(() -> new GoogleOAuthProperties(production))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void startsCleanlyInProductionWhenGoogleOAuthIsDisabledWithoutRedirectUri() {
        var production = new MockEnvironment();
        production.setActiveProfiles("mysql");

        var properties = new GoogleOAuthProperties(production);

        assertThat(properties.enabled()).isFalse();
        assertThat(properties.redirectUri()).isNull();
        assertThat(properties.browserOrigin()).isEmpty();
    }
}
