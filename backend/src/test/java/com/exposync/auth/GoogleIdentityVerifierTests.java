package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleIdentityVerifierTests {
    private static final String CLIENT_ID = "fixture-client";
    private final GoogleIdentityVerifier verifier = new GoogleIdentityVerifier();

    @Test
    void acceptsOnlyVerifiedNonExpiredGoogleIdentityForThisAudience() {
        var identity = verifier.verify(token(Map.of()), CLIENT_ID);

        assertThat(identity.subject()).isEqualTo("google-subject");
        assertThat(identity.email()).isEqualTo("person@example.test");
    }

    @Test
    void rejectsWrongIssuerAudienceExpiryAndUnverifiedEmail() {
        assertRejected(Map.of("iss", "https://issuer.example.test"));
        assertRejected(Map.of("aud", List.of("another-client")));
        assertRejected(Map.of("exp", Instant.now().minusSeconds(10).getEpochSecond()));
        assertRejected(Map.of("email_verified", false));
    }

    @Test
    void rejectsAmbiguousMultipleAudienceWithoutMatchingAuthorizedParty() {
        assertRejected(Map.of("aud", List.of(CLIENT_ID, "another-client")));
        assertThat(verifier.verify(token(Map.of("aud", List.of(CLIENT_ID, "another-client"),
                "azp", CLIENT_ID)), CLIENT_ID).subject()).isEqualTo("google-subject");
    }

    @Test
    void rejectsMismatchedAuthorizedPartyEvenWithSingleAudience() {
        assertRejected(Map.of("azp", "another-client"));
        assertThat(verifier.verify(token(Map.of("azp", CLIENT_ID)), CLIENT_ID).subject())
                .isEqualTo("google-subject");
    }

    @Test
    void rejectsDifferentConfiguredClientId() {
        assertThatThrownBy(() -> verifier.verify(token(Map.of()), "different-client"))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    private void assertRejected(Map<String, Object> overrides) {
        assertThatThrownBy(() -> verifier.verify(token(overrides), CLIENT_ID))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    private OidcIdToken token(Map<String, Object> overrides) {
        Instant now = Instant.now();
        Instant expires = Instant.ofEpochSecond(((Number) overrides.getOrDefault(
                "exp", now.plusSeconds(60).getEpochSecond())).longValue());
        Instant issued = expires.isBefore(now) ? expires.minusSeconds(60) : now;
        Map<String, Object> claims = new HashMap<>();
        claims.put("iss", GoogleOAuthProperties.ISSUER);
        claims.put("sub", "google-subject");
        claims.put("aud", List.of(CLIENT_ID));
        claims.put("iat", issued.getEpochSecond());
        claims.put("exp", expires.getEpochSecond());
        claims.put("email", "Person@Example.Test");
        claims.put("email_verified", true);
        claims.put("name", "Fixture Person");
        claims.putAll(overrides);
        return new OidcIdToken("fixture", issued, expires, claims);
    }
}
