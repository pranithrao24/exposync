package com.exposync.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class VerificationMailConfigurationTests {
    @Test
    void devCanUseExactLocalVerificationUrlWhileKeepingGmailStartTls() {
        var env = gmail("http://localhost:5173/verify-email", "dev", "mysql");
        var mail = new VerificationMail(env);
        try {
            var smtp = (JavaMailSenderImpl) ReflectionTestUtils.getField(mail, "sender");
            assertThat(smtp).isNotNull();
            assertThat(smtp.getHost()).isEqualTo("smtp.gmail.com");
            assertThat(smtp.getPort()).isEqualTo(587);
            assertThat(smtp.getJavaMailProperties())
                    .containsEntry("mail.smtp.auth", "true")
                    .containsEntry("mail.smtp.starttls.enable", "true")
                    .containsEntry("mail.smtp.starttls.required", "true")
                    .containsEntry("mail.smtp.ssl.checkserveridentity", "true")
                    .containsEntry("mail.debug", "false")
                    .doesNotContainKey("mail.smtp.ssl.trust");
        } finally {
            mail.close();
        }
    }

    @Test
    void localhostHttpRequiresTheDevProfile() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new VerificationMail(gmail("http://localhost:5173/verify-email", "mysql")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost:5174/verify-email",
            "http://localhost.example.test:5173/verify-email",
            "http://127.0.0.1:5173/verify-email",
            "http://localhost:5173/login",
            "http://localhost:5173/verify-email?next=home",
            "http://localhost:5173/verify-email#fragment"
    })
    void devSmtpRejectsOtherHttpUrls(String address) {
        assertThatIllegalArgumentException().isThrownBy(() -> new VerificationMail(gmail(address, "dev", "mysql")));
    }

    @Test
    void productionStillAcceptsAnHttpsVerificationPage() {
        var mail = new VerificationMail(gmail("https://app.example.test/verify-email", "mysql"));
        try {
            assertThat(mail.enabled()).isTrue();
        } finally {
            mail.close();
        }
    }

    @Test
    void disabledModeRemainsDisabledByDefault() {
        var env = new MockEnvironment();
        env.setActiveProfiles("mysql");
        var mail = new VerificationMail(env);
        try {
            assertThat(mail.enabled()).isFalse();
        } finally {
            mail.close();
        }
    }

    @Test
    void developmentModeRequiresDevProfileAndEnablesMail() {
        var nonDev = new MockEnvironment().withProperty("EXPOSYNC_EMAIL_MODE", "development");
        nonDev.setActiveProfiles("mysql");
        assertThatIllegalArgumentException().isThrownBy(() -> new VerificationMail(nonDev));

        var dev = new MockEnvironment().withProperty("EXPOSYNC_EMAIL_MODE", "development");
        dev.setActiveProfiles("dev", "mysql");
        var mail = new VerificationMail(dev);
        try {
            assertThat(mail.enabled()).isTrue();
        } finally {
            mail.close();
        }
    }

    @Test
    void brevoModeAcceptsValidConfiguration() {
        var env = brevo("https://exposync.vercel.app/verify-email", "mysql");
        var mail = new VerificationMail(env);
        try {
            assertThat(mail.enabled()).isTrue();
            assertThat(ReflectionTestUtils.getField(mail, "fromName")).isEqualTo("ExpoSync");
            assertThat(ReflectionTestUtils.getField(mail, "from")).isEqualTo("sender@example.test");
        } finally {
            mail.close();
        }
    }

    @Test
    void brevoModeRejectsMissingApiKey() {
        var env = brevo("https://exposync.vercel.app/verify-email", "mysql")
                .withProperty("EXPOSYNC_BREVO_API_KEY", "   ");
        assertThatIllegalArgumentException().isThrownBy(() -> new VerificationMail(env));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-an-email", "ExpoSync <sender@example.test>"})
    void brevoModeRejectsInvalidSenderAddress(String sender) {
        var env = brevo("https://exposync.vercel.app/verify-email", "mysql")
                .withProperty("EXPOSYNC_EMAIL_FROM", sender);
        assertThatIllegalArgumentException().isThrownBy(() -> new VerificationMail(env));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://app.example.test/verify-email",
            "https://app.example.test/login",
            "https://app.example.test/verify-email?next=home",
            "https://app.example.test/verify-email#token=abc"
    })
    void brevoModeRejectsUnsafeVerificationUrl(String url) {
        var env = brevo(url, "mysql");
        assertThatIllegalArgumentException().isThrownBy(() -> new VerificationMail(env));
    }

    private MockEnvironment brevo(String address, String... profiles) {
        var env = new MockEnvironment()
                .withProperty("EXPOSYNC_EMAIL_MODE", "brevo")
                .withProperty("EXPOSYNC_BREVO_API_KEY", "fake-brevo-key-for-config-tests")
                .withProperty("EXPOSYNC_EMAIL_FROM", "sender@example.test")
                .withProperty("EXPOSYNC_EMAIL_FROM_NAME", "ExpoSync")
                .withProperty("EXPOSYNC_EMAIL_VERIFY_URL", address);
        env.setActiveProfiles(profiles);
        return env;
    }

    private MockEnvironment gmail(String address, String... profiles) {
        var env = new MockEnvironment()
                .withProperty("EXPOSYNC_EMAIL_MODE", "smtp")
                .withProperty("EXPOSYNC_SMTP_HOST", "smtp.gmail.com")
                .withProperty("EXPOSYNC_SMTP_PORT", "587")
                .withProperty("EXPOSYNC_SMTP_FROM", "sender@example.test")
                .withProperty("EXPOSYNC_SMTP_USERNAME", "sender@example.test")
                .withProperty("EXPOSYNC_SMTP_PASSWORD", "fixture-only")
                .withProperty("EXPOSYNC_EMAIL_VERIFY_URL", address);
        env.setActiveProfiles(profiles);
        return env;
    }
}
