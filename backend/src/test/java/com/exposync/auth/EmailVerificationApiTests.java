package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EmailVerificationApiTests {
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final VerificationMail mail = mock(VerificationMail.class);
    private final org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new EmailVerificationController(verification, mail)).build();

    @Test
    void eligibleAndUnknownResendRequestsHaveIdenticalPublicResponses() throws Exception {
        when(mail.enabled()).thenReturn(true);
        var first = resend("pending@example.test", 202);
        var second = resend("unknown@example.test", 202);
        assertThat(first.getContentAsString()).isEqualTo(second.getContentAsString()).isEmpty();
        verify(mail, times(2)).enqueue(any(Runnable.class));
        verifyNoInteractions(verification);
    }

    @Test
    void resendLimitsEachRemoteAddressWithoutLookingUpTheAccount() throws Exception {
        for (int attempt = 0; attempt < 10; attempt++) resend("pending@example.test", 202);
        resend("unknown@example.test", 429);
        verifyNoInteractions(verification);
    }

    @Test
    void verifyReturnsNoSecretOrAccountDetails() throws Exception {
        String fixture = "a".repeat(43);
        when(verification.verify(fixture)).thenReturn(true, false);
        for (int expected : new int[] {204, 400}) {
            mvc.perform(post("/api/v1/auth/email/verify").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"" + fixture + "\"}"))
                    .andExpect(status().is(expected))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().string(""));
        }
    }

    @Test
    void duplicateRegistrationHasTheSameResponseAsNewRegistration() throws Exception {
        var identity = mock(IdentityAccounts.class);
        var registration = MockMvcBuilders.standaloneSetup(new AuthController(mock(AuthService.class), identity,
                mock(JdbcClient.class), new MockEnvironment())).build();
        doNothing().doThrow(DuplicateKeyException.class).when(identity)
                .register(any(), anyString(), anyString(), anyString(), isNull(), anyString());
        for (int attempt = 0; attempt < 2; attempt++) {
            registration.perform(post("/api/v1/auth/register/college").contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"displayName":"Fixture","organizationName":"Fixture College",
                                     "email":"pending@example.test","password":"fixture-passphrase"}
                                    """))
                    .andExpect(status().isAccepted()).andExpect(content().string(""));
        }
    }

    private org.springframework.mock.web.MockHttpServletResponse resend(String email, int expected) throws Exception {
        return mvc.perform(post("/api/v1/auth/email/resend").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().is(expected)).andReturn().getResponse();
    }
}
