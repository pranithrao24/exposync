package com.exposync.security;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql & !provision-admin")
public class AccessTokens {
    static final String ISSUER = "exposync";
    static final String AUDIENCE = "exposync-api";
    private final JwtEncoder encoder;
    private final NimbusJwtDecoder decoder;

    public AccessTokens(@Value("${EXPOSYNC_JWT_SECRET}") String value) {
        byte[] bytes = Base64.getDecoder().decode(value);
        if (bytes.length < 32) throw new IllegalArgumentException("The JWT key must contain at least 32 bytes.");
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER), new JwtAudienceValidator(AUDIENCE)));
    }

    public JwtDecoder decoder() {
        return decoder;
    }

    public String issue(long userId, String sessionId, Instant issuedAt) {
        var claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCE))
                .subject(Long.toString(userId)).claim("sid", sessionId)
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(300)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
