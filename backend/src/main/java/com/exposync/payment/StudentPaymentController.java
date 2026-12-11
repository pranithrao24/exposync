package com.exposync.payment;

import com.exposync.payment.PaymentModels.*;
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
@RequestMapping("/api/v1/student")
@Profile("mysql & !provision-admin")
public class StudentPaymentController {
    private final PaymentOperations payments;

    public StudentPaymentController(PaymentOperations payments) {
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
                .body(payments.listStudentPayments(actor(principal),
                        new PaymentFilters(search, status, page, size)));
    }

    @GetMapping("/bookings/{bookingId}/payment")
    ResponseEntity<BookingPaymentSummary> getBookingPayment(
            @PathVariable @Positive long bookingId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.getStudentBookingPayment(actor(principal), bookingId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
