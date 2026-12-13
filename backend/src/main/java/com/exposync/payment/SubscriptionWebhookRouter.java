package com.exposync.payment;

import com.exposync.payment.PaymentModels.WebhookProcessResult;

import java.util.Optional;

public interface SubscriptionWebhookRouter {
    SubscriptionWebhookRouter NOOP = (eventId, eventType, payload) -> Optional.empty();

    record WebhookEntityPayload(
            String paymentId,
            String orderId,
            Long amountMinor,
            String currency,
            String status,
            String errorDescription,
            String referenceType) {}

    Optional<WebhookProcessResult> handleSubscriptionWebhook(
            String eventId,
            String eventType,
            WebhookEntityPayload payload);
}
