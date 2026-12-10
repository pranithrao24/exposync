package com.exposync.auth;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class GoogleIdentityVerifier {
    public VerifiedIdentity verify(OidcIdToken token, String expectedClientId) {
        if (token == null || token.getIssuer() == null
                || !GoogleOAuthProperties.ISSUER.equals(token.getIssuer().toString())
                || token.getSubject() == null || !token.getSubject().matches("[A-Za-z0-9._~-]{1,255}")
                || token.getExpiresAt() == null || !token.getExpiresAt().isAfter(Instant.now())
                || token.getAudience() == null || !token.getAudience().contains(expectedClientId)
                || ((token.getAudience().size() > 1 || token.getClaimAsString("azp") != null)
                    && !expectedClientId.equals(token.getClaimAsString("azp")))
                || !Boolean.TRUE.equals(token.getClaims().get("email_verified"))) {
            throw invalidIdentity();
        }
        String email = token.getClaimAsString("email");
        if (email == null || email.isBlank() || email.length() > 254 || !email.contains("@")) {
            throw invalidIdentity();
        }
        return new VerifiedIdentity(token.getSubject(), IdentityAccounts.normalize(email),
                token.getClaimAsString("name"));
    }

    private static OAuth2AuthenticationException invalidIdentity() {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_google_identity"),
                "The Google identity could not be verified.");
    }

    public record VerifiedIdentity(String subject, String email, String name) {}
}
