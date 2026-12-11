package com.exposync.payment;

import com.exposync.payment.PaymentModels.WebhookProcessResult;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments/webhooks")
@Profile("mysql & !provision-admin")
public class PaymentWebhookController {
    private final PaymentOperations payments;

    public PaymentWebhookController(PaymentOperations payments) {
        this.payments = payments;
    }

    @PostMapping("/razorpay")
    ResponseEntity<WebhookProcessResult> razorpayWebhook(
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestBody(required = false) byte[] rawBody) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.processRazorpayWebhook(eventId, signature, rawBody));
    }
}
