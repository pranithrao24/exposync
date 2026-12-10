package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailVerificationTests {
    private static final long USER = 42;
    private static final String EMAIL = "applicant@example.test";
    private static final String TOKEN = "a".repeat(43);
    private static final String DIGEST = AuthService.digest(TOKEN);
    private final JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final VerificationMail mail = mock(VerificationMail.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final EmailVerificationService verification = new EmailVerificationService(jdbc, events, mail, 30);

    @Test
    void confirmsOneDigestWithoutActivatingTheAccount() {
        mockTokenOwner();
        var consume = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        var updateEmail = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(consume).when(jdbc).sql(argThat(query -> query.contains("SET consumed_at")
                && query.contains("expires_at > UTC_TIMESTAMP(6)") && query.contains("invalidated_at IS NULL")
                && query.contains("consumed_at IS NULL") && query.contains("email_normalized = ?")));
        when(consume.params(DIGEST, USER, EMAIL).update()).thenReturn(1, 0);
        doReturn(updateEmail).when(jdbc).sql(argThat(query -> query.startsWith("UPDATE users SET email_verified_at")
                && !query.contains("SET status")));
        when(updateEmail.params(USER, EMAIL).update()).thenReturn(1);

        assertThat(verification.verify(TOKEN)).isTrue();
        assertThat(verification.verify(TOKEN)).isFalse();
        verify(updateEmail.params(USER, EMAIL), times(1)).update();
    }

    @Test
    void rejectsMalformedAndUnknownTokens() {
        assertThat(verification.verify("malformed")).isFalse();
        verifyNoInteractions(jdbc);
        when(jdbc.sql("SELECT user_id FROM email_verification_tokens WHERE digest = ?")
                .param(DIGEST).query(Long.class).optional()).thenReturn(Optional.empty());
        assertThat(verification.verify(TOKEN)).isFalse();
        verify(jdbc, never()).sql(startsWith("UPDATE"));
    }

    @Test
    void expiredInvalidatedOrEmailMismatchedTokenCannotUpdateAnyUser() {
        mockTokenOwner();
        var consume = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(consume).when(jdbc).sql(startsWith("UPDATE email_verification_tokens SET consumed_at"));
        when(consume.params(DIGEST, USER, EMAIL).update()).thenReturn(0);
        assertThat(verification.verify(TOKEN)).isFalse();
        verify(jdbc, never()).sql(startsWith("UPDATE users"));
    }

    @Test
    void resendInvalidatesOldTokensAndStoresOnlyTheDigest() {
        mockPendingResend(false);
        var oldTokens = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        var insert = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(oldTokens).when(jdbc).sql(startsWith("UPDATE email_verification_tokens SET invalidated_at"));
        doReturn(insert).when(jdbc).sql(startsWith("INSERT INTO email_verification_tokens"));

        verification.resend(" APPLICANT@EXAMPLE.TEST ");

        var link = org.mockito.ArgumentCaptor.forClass(VerificationMail.Link.class);
        verify(events).publishEvent(link.capture());
        assertThat(link.getValue().token()).matches("[A-Za-z0-9_-]{43}");
        var order = inOrder(oldTokens, insert);
        order.verify(oldTokens).param(USER);
        order.verify(insert).params(AuthService.digest(link.getValue().token()), USER, EMAIL, 30);
    }

    @Test
    void cooldownAndHourlyLimitPreventIssuance() {
        mockPendingResend(true);
        verification.resend(EMAIL);
        verifyNoInteractions(events);
        verify(jdbc, never()).sql(startsWith("UPDATE"));
    }

    private void mockTokenOwner() {
        when(jdbc.sql("SELECT user_id FROM email_verification_tokens WHERE digest = ?")
                .param(DIGEST).query(Long.class).optional()).thenReturn(Optional.of(USER));
        var account = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(account).when(jdbc).sql(startsWith("SELECT email_normalized FROM users"));
        when(account.param(USER).query(String.class).optional()).thenReturn(Optional.of(EMAIL));
    }

    private void mockPendingResend(boolean limited) {
        when(mail.enabled()).thenReturn(true);
        var account = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(account).when(jdbc).sql(startsWith("SELECT id FROM users"));
        when(account.param(EMAIL).query(Long.class).optional()).thenReturn(Optional.of(USER));
        var rateLimit = mock(JdbcClient.StatementSpec.class, RETURNS_DEEP_STUBS);
        doReturn(rateLimit).when(jdbc).sql(startsWith("SELECT COUNT(*) >= 5"));
        when(rateLimit.param(USER).query(Boolean.class).single()).thenReturn(limited);
    }
}
