package com.exposync.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.jwt.Jwt;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class GoogleOAuthAuthorizationTests {
    @Test
    void authorizationRequestIncludesStateNonceAndS256Pkce() {
        var registration = registration();
        var repository = new InMemoryClientRegistrationRepository(registration);
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(repository, "/api/v1/oauth2/authorization");
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        var request = new MockHttpServletRequest("GET", "/api/v1/oauth2/authorization/google");
        request.setServletPath("/api/v1/oauth2/authorization/google");

        var authorization = resolver.resolve(request);

        assertThat(authorization).isNotNull();
        assertThat(authorization.getState()).isNotBlank();
        assertThat(authorization.getAttributes()).containsKey("nonce");
        assertThat(authorization.getAdditionalParameters())
                .containsEntry("code_challenge_method", "S256")
                .containsKey("code_challenge");
    }

    @Test
    void authorizationRequestStateIsSessionBoundAndConsumedOnce() {
        var registration = registration();
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(
                new InMemoryClientRegistrationRepository(registration), "/api/v1/oauth2/authorization");
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        var browser = new MockHttpServletRequest("GET", "/api/v1/oauth2/authorization/google");
        browser.setServletPath("/api/v1/oauth2/authorization/google");
        var authorization = resolver.resolve(browser);
        var repository = new HttpSessionOAuth2AuthorizationRequestRepository();
        var response = new MockHttpServletResponse();
        repository.saveAuthorizationRequest(authorization, browser, response);

        browser.setParameter("state", authorization.getState());
        assertThat(repository.loadAuthorizationRequest(browser)).isEqualTo(authorization);
        assertThat(repository.removeAuthorizationRequest(browser, response)).isEqualTo(authorization);
        assertThat(repository.loadAuthorizationRequest(browser)).isNull();
    }

    @Test
    void mismatchedStateDoesNotLoadTheSavedAuthorizationRequest() {
        var registration = registration();
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(
                new InMemoryClientRegistrationRepository(registration), "/api/v1/oauth2/authorization");
        var browser = new MockHttpServletRequest("GET", "/api/v1/oauth2/authorization/google");
        browser.setServletPath("/api/v1/oauth2/authorization/google");
        var authorization = resolver.resolve(browser);
        var repository = new HttpSessionOAuth2AuthorizationRequestRepository();
        repository.saveAuthorizationRequest(authorization, browser, new MockHttpServletResponse());
        browser.setParameter("state", "attacker-controlled-state");

        assertThat(repository.loadAuthorizationRequest(browser)).isNull();
    }

    @Test
    void oidcProviderRejectsAnIdTokenWithAMismatchedNonce() {
        var registration = registration();
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(
                new InMemoryClientRegistrationRepository(registration), "/api/v1/oauth2/authorization");
        var browser = new MockHttpServletRequest("GET", "/api/v1/oauth2/authorization/google");
        browser.setServletPath("/api/v1/oauth2/authorization/google");
        var authorization = resolver.resolve(browser);
        var callback = OAuth2AuthorizationResponse.success("fixture-code")
                .state(authorization.getState()).redirectUri(authorization.getRedirectUri()).build();
        var login = new OAuth2LoginAuthenticationToken(registration,
                new OAuth2AuthorizationExchange(authorization, callback));
        OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient = request ->
                OAuth2AccessTokenResponse.withToken("fixture-access-token")
                        .tokenType(OAuth2AccessToken.TokenType.BEARER)
                        .expiresIn(300)
                        .additionalParameters(Map.of("id_token", "fixture-id-token"))
                        .build();
        var userService = mock(org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService.class);
        var provider = new OidcAuthorizationCodeAuthenticationProvider(tokenClient, userService);
        Instant now = Instant.now();
        Jwt idToken = Jwt.withTokenValue("fixture-id-token").header("alg", "RS256")
                .issuer(GoogleOAuthProperties.ISSUER).subject("fixture-subject")
                .audience(List.of("fixture-client")).issuedAt(now.minusSeconds(30))
                .expiresAt(now.plusSeconds(60)).claim("nonce", "wrong-nonce")
                .claim("email_verified", true).build();
        provider.setJwtDecoderFactory(client -> token -> idToken);

        assertThatThrownBy(() -> provider.authenticate(login))
                .isInstanceOf(OAuth2AuthenticationException.class);
        verifyNoInteractions(userService);
    }

    @Test
    void oidcProviderValidatesSignatureUsingTheConfiguredJwkSet() throws Exception {
        RSAKey trustedKey = new RSAKeyGenerator(2048).keyID("trusted-key").generate();
        RSAKey untrustedKey = new RSAKeyGenerator(2048).keyID("untrusted-key").generate();
        HttpServer jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwks.createContext("/jwks", exchange -> {
            byte[] body = new JWKSet(trustedKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        jwks.start();
        try {
            ClientRegistration registration = registration(
                    "http://127.0.0.1:" + jwks.getAddress().getPort() + "/jwks");
            var resolver = new DefaultOAuth2AuthorizationRequestResolver(
                    new InMemoryClientRegistrationRepository(registration), "/api/v1/oauth2/authorization");
            resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
            var browser = new MockHttpServletRequest("GET", "/api/v1/oauth2/authorization/google");
            browser.setServletPath("/api/v1/oauth2/authorization/google");
            var authorization = resolver.resolve(browser);

            String nonce = String.valueOf(authorization.getAdditionalParameters().get("nonce"));
            String validToken = signedIdToken(trustedKey, nonce);
            var provider = oidcProvider(validToken);
            provider.setJwtDecoderFactory(
                    new org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory());
            assertThat(provider.authenticate(login(registration, authorization)))
                    .isInstanceOf(OAuth2LoginAuthenticationToken.class);

            String invalidSignature = signedIdToken(untrustedKey, nonce);
            var invalidProvider = oidcProvider(invalidSignature);
            invalidProvider.setJwtDecoderFactory(
                    new org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory());
            assertThatThrownBy(() -> invalidProvider.authenticate(login(registration, authorization)))
                    .isInstanceOf(OAuth2AuthenticationException.class);
        } finally {
            jwks.stop(0);
        }
    }

    private ClientRegistration registration() {
        return registration("https://www.googleapis.com/oauth2/v3/certs");
    }

    private ClientRegistration registration(String jwkSetUri) {
        return ClientRegistration.withRegistrationId("google")
                .clientId("fixture-client")
                .clientSecret("fixture-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost:5173/api/v1/login/oauth2/code/google")
                .scope("openid", "email", "profile")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .userInfoUri("https://openidconnect.googleapis.com/v1/userinfo")
                .userNameAttributeName("sub")
                .jwkSetUri(jwkSetUri)
                .issuerUri(GoogleOAuthProperties.ISSUER)
                .clientName("Google")
                .build();
    }

    private OidcAuthorizationCodeAuthenticationProvider oidcProvider(String idToken) {
        OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient = request ->
                OAuth2AccessTokenResponse.withToken("fixture-access-token")
                        .tokenType(OAuth2AccessToken.TokenType.BEARER)
                        .expiresIn(300)
                        .additionalParameters(Map.of("id_token", idToken))
                        .build();
        return new OidcAuthorizationCodeAuthenticationProvider(tokenClient,
                new GoogleOidcUserService(new GoogleIdentityVerifier()));
    }

    private OAuth2LoginAuthenticationToken login(ClientRegistration registration,
            org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest authorization) {
        var callback = OAuth2AuthorizationResponse.success("fixture-code")
                .state(authorization.getState()).redirectUri(authorization.getRedirectUri()).build();
        return new OAuth2LoginAuthenticationToken(registration,
                new OAuth2AuthorizationExchange(authorization, callback));
    }

    private String signedIdToken(RSAKey key, String nonce) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(GoogleOAuthProperties.ISSUER)
                .subject("fixture-subject").audience("fixture-client")
                .issueTime(Date.from(now.minusSeconds(30))).expirationTime(Date.from(now.plusSeconds(60)))
                .claim("nonce", nonce).claim("email", "person@example.test")
                .claim("email_verified", true).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
