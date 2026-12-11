package com.exposync.payment;

import com.exposync.payment.PaymentModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegePaymentController {
    private final PaymentOperations payments;

    public CollegePaymentController(PaymentOperations payments) {
        this.payments = payments;
    }

    @GetMapping("/payments")
    ResponseEntity<PaymentPage> listPayments(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.listCollegePayments(actor(principal),
                        new PaymentFilters(search, status, page, size)));
    }

    @GetMapping("/payments/{id}")
    ResponseEntity<PaymentRecord> getPayment(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.getCollegePayment(actor(principal), id));
    }

    @GetMapping("/bookings/{bookingId}/payment")
    ResponseEntity<BookingPaymentSummary> getBookingPayment(
            @PathVariable @Positive long bookingId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.getCollegeBookingPayment(actor(principal), bookingId));
    }

    @PostMapping("/bookings/{bookingId}/payments/initiate")
    ResponseEntity<PaymentRecord> initiatePayment(
            @PathVariable @Positive long bookingId,
            @Valid @RequestBody(required = false) PaymentInitiateRequest body,
            JwtAuthenticationToken principal) {
        String note = body == null ? null : body.acknowledgementNote();
        var created = payments.initiateCollegePayment(actor(principal), bookingId, note);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(created);
    }

    @PostMapping("/payments/{id}/verify")
    ResponseEntity<PaymentRecord> verifyPayment(
            @PathVariable @Positive long id,
            @Valid @RequestBody PaymentVerifyRequest body,
            JwtAuthenticationToken principal) {
        var verified = payments.verifyCollegePayment(
                actor(principal), id,
                new PaymentVerifyInput(body.providerOrderId(), body.providerPaymentId(), body.providerSignature()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(verified);
    }

    @PostMapping("/payments/{id}/fail")
    ResponseEntity<PaymentRecord> markFailed(
            @PathVariable @Positive long id,
            @Valid @RequestBody(required = false) PaymentFailureRequest body,
            JwtAuthenticationToken principal) {
        String reason = body == null ? null : body.failureReason();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.markCollegePaymentFailed(actor(principal), id, reason));
    }

    @PostMapping("/payments/{id}/retry")
    ResponseEntity<PaymentRecord> retryPayment(
            @PathVariable @Positive long id,
            @Valid @RequestBody(required = false) PaymentInitiateRequest body,
            JwtAuthenticationToken principal) {
        String note = body == null ? null : body.acknowledgementNote();
        var created = payments.retryCollegePayment(actor(principal), id, note);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(created);
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record PaymentInitiateRequest(@Size(max = 500) String acknowledgementNote) {}

    public record PaymentVerifyRequest(
            @NotBlank @Size(max = 120) String providerOrderId,
            @NotBlank @Size(max = 120) String providerPaymentId,
            @NotBlank @Size(max = 256) String providerSignature) {}

    public record PaymentFailureRequest(@Size(max = 500) String failureReason) {}
}
