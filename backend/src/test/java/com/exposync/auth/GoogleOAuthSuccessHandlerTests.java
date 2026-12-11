package com.exposync.auth;

import com.exposync.user.RoleCode;
import com.exposync.admin.VerificationEvidence;
import com.exposync.admin.AdminService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class GoogleOAuthSuccessHandlerTests {
    private static final String SUBJECT = "fixture-google-subject";
    private static final String SESSION = "fixture-session";
    private static final String CALLBACK = "http://localhost:5173/auth/google/callback?result=";
    private final AuthService.Account account = new AuthService.Account(10, 4L, List.of(RoleCode.STUDENT), false, true);
    private final GoogleOAuthFlow flow = new GoogleOAuthFlow();
    private final AuthService auth = mock(AuthService.class);
    private final AdminService admin = mock(AdminService.class);
    private final IdentityAccounts accounts = mock(IdentityAccounts.class);
    private final GoogleIdentityVerifier verifier = mock(GoogleIdentityVerifier.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final GoogleOAuthSuccessHandler handler;
    private final OAuth2AuthenticationToken authentication;

    GoogleOAuthSuccessHandlerTests() {
        var environment = new MockEnvironment();
        environment.setActiveProfiles("dev");
        handler = new GoogleOAuthSuccessHandler(new GoogleOAuthProperties(environment), flow, verifier, accounts,
                auth, new AuthCookies(environment), admin);
        var principal = mock(OidcUser.class);
        var idToken = mock(OidcIdToken.class);
        when(principal.getIdToken()).thenReturn(idToken);
        when(verifier.verify(idToken, "")).thenReturn(
                new GoogleIdentityVerifier.VerifiedIdentity(SUBJECT, "reader@example.test", "Fixture Reader"));
        authentication = new OAuth2AuthenticationToken(principal, List.of(), "google");
    }

    @Test
    void successfulSignInUsesCookieAndRedirectContainsOnlyResult() throws Exception {
        flow.beginLogin(request);
        when(auth.loginWithGoogle(SUBJECT)).thenReturn(Optional.of(
                new AuthService.Session("fixture-access", "fixture-refresh", account, 600)));

        var response = callback();

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK + "success");
        assertThat(response.getHeader("Set-Cookie")).contains("exposync_refresh=fixture-refresh", "HttpOnly", "SameSite=Lax");
        assertThat(response.getContentAsString()).isEmpty();
        verifyNoInteractions(accounts);
    }

    @Test
    void organizationRegistrationCarriesEvidenceThroughSingleUseCallback() throws Exception {
        var evidence = List.of(new VerificationEvidence.Document("BUSINESS_REGISTRATION", new byte[]{1}, "image/png"));
        flow.beginRegistration(request, RoleCode.INDUSTRY_ADMIN, "Fixture Reader", null, "Fixture Industry", evidence);
        var response = callback();
        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK + "registration-pending");
        assertThat(response.getHeader("Set-Cookie")).isNull();
        verify(accounts).registerGoogle(RoleCode.INDUSTRY_ADMIN,
                new GoogleIdentityVerifier.VerifiedIdentity(SUBJECT, "reader@example.test", "Fixture Reader"),
                "Fixture Reader", null, "Fixture Industry", evidence);
        assertThat(callback().getRedirectedUrl()).isEqualTo(CALLBACK + "error&reason=expired");
        verifyNoInteractions(auth);
    }

    @Test
    void rejectedOrganizationCanOpenRestrictedApplicationWithoutPortalCookie() throws Exception {
        flow.beginLogin(request);
        when(auth.googleUserId(SUBJECT)).thenReturn(Optional.of(42L));
        when(admin.eligibleApplicant(42L)).thenReturn(true);
        String previousSession = request.getSession().getId();
        var response = callback();

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK + "application");
        assertThat(response.getHeader("Set-Cookie")).isNull();
        assertThat(request.getSession().getId()).isNotEqualTo(previousSession);
        request.addHeader("X-ExpoSync-Auth", "1");
        assertThat(ApplicantSession.require(request)).isEqualTo(42L);
        assertThat(callback().getRedirectedUrl()).isEqualTo(CALLBACK + "error&reason=expired");
    }

    @Test
    void revokedSessionCannotLinkAndCallbackIntentCannotBeReplayed() throws Exception {
        flow.beginLink(request, "10", SESSION);
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.empty());

        assertThat(callback().getRedirectedUrl()).isEqualTo(CALLBACK + "error&reason=link");
        assertThat(callback().getRedirectedUrl()).isEqualTo(CALLBACK + "error&reason=expired");
        verifyNoInteractions(accounts);
    }

    @Test
    void duplicateGoogleSubjectReturnsGenericLinkFailureWithoutIssuingCookie() throws Exception {
        flow.beginLink(request, "10", SESSION);
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account));
        doThrow(new DuplicateKeyException("fixture duplicate")).when(accounts).linkGoogle(10, SUBJECT);

        var response = callback();

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK + "error&reason=link");
        assertThat(response.getHeader("Set-Cookie")).isNull();
    }

    private MockHttpServletResponse callback() throws Exception {
        var response = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(request, response, authentication);
        return response;
    }
}
