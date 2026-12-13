package com.exposync.payment;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RazorpayPaymentProviderTests {

    @Test
    void enforcesTestModeOnlyAndRequiresBothKeyIdAndSecret() {
        var unconfigured = new RazorpayProperties(new MockEnvironment());
        assertThat(unconfigured.enabled()).isFalse();
        assertThat(unconfigured.webhookEnabled()).isFalse();

        var provider = new RazorpayPaymentProvider(unconfigured);
        assertThat(provider.isConfigured()).isFalse();
        assertThatThrownBy(() -> provider.createOrder(10000L, "INR", "PAY-1", "EXP-1"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        var partial = new MockEnvironment().withProperty("EXPOSYNC_RAZORPAY_KEY_ID", "rzp_test_123");
        assertThatThrownBy(() -> new RazorpayProperties(partial))
                .isInstanceOf(IllegalStateException.class);

        var liveKey = new MockEnvironment()
                .withProperty("EXPOSYNC_RAZORPAY_KEY_ID", "rzp_live_forbidden")
                .withProperty("EXPOSYNC_RAZORPAY_KEY_SECRET", "secret123");
        assertThatThrownBy(() -> new RazorpayProperties(liveKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Test Mode");

        var bareTestPrefix = new MockEnvironment()
                .withProperty("EXPOSYNC_RAZORPAY_KEY_ID", "rzp_test_")
                .withProperty("EXPOSYNC_RAZORPAY_KEY_SECRET", "secret123");
        assertThatThrownBy(() -> new RazorpayProperties(bareTestPrefix))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Test Mode");

        var nonHttpsOutsideDev = new MockEnvironment()
                .withProperty("EXPOSYNC_RAZORPAY_API_BASE_URL", "http://127.0.0.1:9000/v1");
        assertThatThrownBy(() -> new RazorpayProperties(nonHttpsOutsideDev))
                .isInstanceOf(IllegalStateException.class);

        var untrustedRemoteHost = new MockEnvironment()
                .withProperty("spring.profiles.active", "dev")
                .withProperty("EXPOSYNC_RAZORPAY_API_BASE_URL", "https://evil-payment.example.com/v1");
        assertThatThrownBy(() -> new RazorpayProperties(untrustedRemoteHost))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("api.razorpay.com");
    }

    @Test
    void verifiesCheckoutAndWebhookHmacSignaturesInConstantTime() {
        var env = new MockEnvironment()
                .withProperty("EXPOSYNC_RAZORPAY_KEY_ID", "rzp_test_abc123")
                .withProperty("EXPOSYNC_RAZORPAY_KEY_SECRET", "test_secret_value")
                .withProperty("EXPOSYNC_RAZORPAY_WEBHOOK_SECRET", "webhook_secret_value");
        var provider = new RazorpayPaymentProvider(new RazorpayProperties(env));

        assertThat(provider.isConfigured()).isTrue();
        assertThat(provider.isWebhookConfigured()).isTrue();
        assertThat(provider.publicKeyId()).isEqualTo("rzp_test_abc123");

        String validCheckoutSig = RazorpayPaymentProvider.hmacSha256Hex("order_111|pay_222", "test_secret_value");
        assertThat(provider.verifyCheckoutSignature("order_111", "pay_222", validCheckoutSig)).isTrue();
        assertThat(provider.verifyCheckoutSignature("order_111", "pay_222", "tampered_sig")).isFalse();
        assertThat(provider.verifyCheckoutSignature("order_111", "pay_999", validCheckoutSig)).isFalse();

        String body = "{\"event\":\"payment.captured\"}";
        String validWebhookSig = RazorpayPaymentProvider.hmacSha256Hex(body, "webhook_secret_value");
        assertThat(provider.verifyWebhookSignature(body, validWebhookSig)).isTrue();
        assertThat(provider.verifyWebhookSignature(body, "bad_sig")).isFalse();
    }
}
