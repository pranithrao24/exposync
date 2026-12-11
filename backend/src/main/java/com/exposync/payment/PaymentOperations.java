package com.exposync.payment;

import com.exposync.payment.PaymentModels.*;

public interface PaymentOperations {
    // College payment operations
    PaymentPage listCollegePayments(long actorId, PaymentFilters filters);

    PaymentRecord getCollegePayment(long actorId, long paymentId);

    BookingPaymentSummary getCollegeBookingPayment(long actorId, long bookingId);

    PaymentRecord initiateCollegePayment(long actorId, long bookingId, String acknowledgementNote);

    PaymentRecord verifyCollegePayment(long actorId, long paymentId, PaymentVerifyInput input);

    PaymentRecord markCollegePaymentFailed(long actorId, long paymentId, String failureReason);

    PaymentRecord retryCollegePayment(long actorId, long paymentId, String acknowledgementNote);

    // Industry read-only payment summaries
    PaymentPage listIndustryPayments(long actorId, PaymentFilters filters);

    PaymentRecord getIndustryPayment(long actorId, long paymentId);

    BookingPaymentSummary getIndustryBookingPayment(long actorId, long bookingId);

    // Student read-only personal booking payment status
    PaymentPage listStudentPayments(long actorId, PaymentFilters filters);

    BookingPaymentSummary getStudentBookingPayment(long actorId, long bookingId);

    // Provider webhook handling
    WebhookProcessResult processRazorpayWebhook(String eventIdHeader, String signatureHeader, byte[] rawBody);

    default WebhookProcessResult processRazorpayWebhook(String eventIdHeader, String signatureHeader, String rawBody) {
        return processRazorpayWebhook(eventIdHeader, signatureHeader,
                rawBody == null ? null : rawBody.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
