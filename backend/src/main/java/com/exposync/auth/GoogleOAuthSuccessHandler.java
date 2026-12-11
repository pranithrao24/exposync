package com.exposync.auth;

import com.exposync.admin.AdminService;
import com.exposync.auth.GoogleOAuthFlow.Intent;
import com.exposync.auth.GoogleOAuthFlow.Type;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Duration;

@Component
@Profile("mysql & !provision-admin")
public class GoogleOAuthSuccessHandler implements AuthenticationSuccessHandler {
    private final GoogleOAuthProperties properties;
    private final GoogleOAuthFlow flow;
    private final GoogleIdentityVerifier identityVerifier;
    private final IdentityAccounts identity;
    private final AuthService auth;
    private final AuthCookies cookies;
    private final AdminService admin;

    public GoogleOAuthSuccessHandler(GoogleOAuthProperties properties, GoogleOAuthFlow flow,
                                     GoogleIdentityVerifier identityVerifier, IdentityAccounts identity,
                                     AuthService auth, AuthCookies cookies, AdminService admin) {
        this.properties = properties;
        this.flow = flow;
        this.identityVerifier = identityVerifier;
        this.identity = identity;
        this.auth = auth;
        this.cookies = cookies;
        this.admin = admin;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        if (!(authentication instanceof OAuth2AuthenticationToken oauth)
                || !(oauth.getPrincipal() instanceof OidcUser oidcUser)) {
            redirect(response, "error", "identity");
            return;
        }

        GoogleIdentityVerifier.VerifiedIdentity google;
        try {
            google = identityVerifier.verify(oidcUser.getIdToken(), properties.clientId());
        } catch (OAuth2AuthenticationException invalidIdentity) {
            flow.clear(request);
            redirect(response, "error", "identity");
            return;
        }

        Intent intent = flow.consume(request);
        if (intent == null) {
            redirect(response, "error", "expired");
            return;
        }

        switch (intent.type()) {
            case LOGIN -> login(request, response, google);
            case REGISTRATION -> register(response, intent, google);
            case LINK -> link(response, intent, google);
        }
    }

    private void login(HttpServletRequest request, HttpServletResponse response,
                       GoogleIdentityVerifier.VerifiedIdentity google) throws IOException {
        var session = auth.loginWithGoogle(google.subject());
        if (session.isEmpty()) {
            var applicant = auth.googleUserId(google.subject()).filter(admin::eligibleApplicant);
            if (applicant.isPresent()) {
                ApplicantSession.open(request, applicant.get());
                redirect(response, "application", null);
            } else {
                redirect(response, "error", "account");
            }
            return;
        }
        ApplicantSession.clear(request);
        var authenticated = session.get();
        response.addHeader(HttpHeaders.SET_COOKIE, cookies.refreshForOAuth(authenticated.refreshToken(),
                Duration.ofSeconds(authenticated.remainingSeconds())).toString());
        redirect(response, "success", null);
    }

    private void register(HttpServletResponse response, Intent intent,
                          GoogleIdentityVerifier.VerifiedIdentity google) throws IOException {
        try {
            identity.registerGoogle(intent.role(), google, intent.displayName(),
                    intent.collegeId(), intent.organizationName(), intent.evidence());
            redirect(response, "registration-pending", null);
        } catch (DuplicateKeyException | ResponseStatusException rejected) {
            redirect(response, "error", "registration");
        }
    }

    private void link(HttpServletResponse response, Intent intent,
                      GoogleIdentityVerifier.VerifiedIdentity google) throws IOException {
        if (auth.accessAccount(intent.userId(), intent.sessionId()).isEmpty()) {
            redirect(response, "error", "link");
            return;
        }
        try {
            identity.linkGoogle(Long.parseLong(intent.userId()), google.subject());
            redirect(response, "linked", null);
        } catch (DuplicateKeyException | ResponseStatusException | NumberFormatException rejected) {
            redirect(response, "error", "link");
        }
    }

    private void redirect(HttpServletResponse response, String result, String reason) throws IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.sendRedirect(properties.callbackPage(result, reason));
    }
}
