package com.exposync.payment;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public interface PaymentProvider {
    boolean isConfigured();

    boolean isWebhookConfigured();

    String providerCode();

    String publicKeyId();

    ProviderOrder createOrder(long amountMinor, String currency, String receipt, String bookingReference);

    default ProviderOrder createOrderWithNotes(long amountMinor, String currency, String receipt, Map<String, String> notes) {
        String fallbackRef = notes != null ? notes.values().stream().findFirst().orElse(receipt) : receipt;
        return createOrder(amountMinor, currency, receipt, fallbackRef);
    }

    ProviderOrder fetchOrder(String orderId);

    List<ProviderPayment> fetchOrderPayments(String orderId);

    boolean verifyCheckoutSignature(String orderId, String paymentId, String signature);

    ProviderPayment fetchPayment(String paymentId);

    boolean verifyWebhookSignature(byte[] rawBody, String signatureHeader);

    default boolean verifyWebhookSignature(String rawBody, String signatureHeader) {
        return rawBody != null && verifyWebhookSignature(rawBody.getBytes(StandardCharsets.UTF_8), signatureHeader);
    }

    record ProviderOrder(
            String orderId,
            long amountMinor,
            String currency,
            String receipt,
            String status) {}

    record ProviderPayment(
            String paymentId,
            String orderId,
            long amountMinor,
            String currency,
            String status,
            String method,
            String errorDescription) {}
}
