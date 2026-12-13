package com.exposync.subscription;

import com.exposync.subscription.SubscriptionModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/college/subscription")
@Profile("mysql & !provision-admin")
public class CollegeSubscriptionController {
    private final SubscriptionOperations subscriptions;

    public CollegeSubscriptionController(SubscriptionOperations subscriptions) {
        this.subscriptions = subscriptions;
    }

    @GetMapping("/plans")
    ResponseEntity<List<SubscriptionPlanRecord>> plans(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.listCollegePlans(actor(principal)));
    }

    @GetMapping
    ResponseEntity<OrganizationSubscriptionOverview> current(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.getCollegeSubscription(actor(principal)));
    }

    @GetMapping("/entitlements")
    ResponseEntity<SubscriptionEntitlementSummary> entitlements(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.getCollegeEntitlements(actor(principal)));
    }

    @PostMapping("/change")
    ResponseEntity<OrganizationSubscriptionRecord> change(
            @Valid @RequestBody ChangeRequest body,
            JwtAuthenticationToken principal) {
        OrganizationSubscriptionRecord record = subscriptions.changeCollegeSubscription(
                actor(principal), body.action(), body.planId());
        int statusCode = body.action() == SubscriptionChangeAction.ACTIVATE ? 201 : 200;
        return ResponseEntity.status(statusCode).cacheControl(CacheControl.noStore()).body(record);
    }

    @PostMapping("/cancel")
    ResponseEntity<OrganizationSubscriptionRecord> cancel(
            @Valid @RequestBody CancelRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.cancelCollegeSubscription(actor(principal), body.reason()));
    }

    @GetMapping("/payments")
    ResponseEntity<SubscriptionPage<SubscriptionTransactionRecord>> payments(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.listCollegePayments(actor(principal), page, size));
    }

    @PostMapping("/{subscriptionId}/payments/initiate")
    ResponseEntity<SubscriptionTransactionRecord> initiatePayment(
            @PathVariable @Positive long subscriptionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(subscriptions.initiateCollegePayment(actor(principal), subscriptionId));
    }

    @PostMapping("/payments/{paymentId}/verify")
    ResponseEntity<SubscriptionTransactionRecord> verifyPayment(
            @PathVariable @Positive long paymentId,
            @Valid @RequestBody PaymentVerifyRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.verifyCollegePayment(
                        actor(principal), paymentId,
                        new SubscriptionPaymentVerifyInput(
                                body.providerOrderId(), body.providerPaymentId(), body.providerSignature())));
    }

    @PostMapping("/payments/{paymentId}/fail")
    ResponseEntity<SubscriptionTransactionRecord> markFailed(
            @PathVariable @Positive long paymentId,
            @Valid @RequestBody(required = false) PaymentFailRequest body,
            JwtAuthenticationToken principal) {
        String reason = body == null ? null : body.failureReason();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.markCollegePaymentFailed(actor(principal), paymentId, reason));
    }

    @PostMapping("/payments/{paymentId}/retry")
    ResponseEntity<SubscriptionTransactionRecord> retryPayment(
            @PathVariable @Positive long paymentId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(subscriptions.retryCollegePayment(actor(principal), paymentId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ChangeRequest(@NotNull SubscriptionChangeAction action, @NotNull @Positive Long planId) {}
    public record CancelRequest(@NotBlank @Size(max = 500) String reason) {}
    public record PaymentVerifyRequest(
            @NotBlank @Size(max = 120) String providerOrderId,
            @NotBlank @Size(max = 120) String providerPaymentId,
            @NotBlank @Size(max = 256) String providerSignature) {}
    public record PaymentFailRequest(@Size(max = 500) String failureReason) {}
}
