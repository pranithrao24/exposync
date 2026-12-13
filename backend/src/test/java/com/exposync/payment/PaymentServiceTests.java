package com.exposync.payment;

import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.PricingType;
import com.exposync.payment.PaymentModels.*;
import com.exposync.payment.PaymentProvider.ProviderOrder;
import com.exposync.payment.PaymentProvider.ProviderPayment;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PaymentServiceTests {

    @Test
    @SuppressWarnings("unchecked")
    void facultyCoordinatorCannotInitiateOrMutatePayments() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);

        ResultSet colRs = mock(ResultSet.class);
        when(colRs.getLong("college_id")).thenReturn(3L);
        when(colRs.getString("code")).thenReturn("FACULTY_COORDINATOR");
        when(colRs.getObject("department_id", Long.class)).thenReturn(10L);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(colRs, 0)));
            return query;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        var service = new PaymentService(jdbc, provider);

        assertStatus(HttpStatus.FORBIDDEN, () -> service.initiateCollegePayment(30L, 41L, "Note"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.verifyCollegePayment(
                30L, 71L, new PaymentVerifyInput("order_1", "pay_1", "sig_1")));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.markCollegePaymentFailed(30L, 71L, "Cancelled"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.retryCollegePayment(30L, 71L, "Retry"));
        verifyNoInteractions(provider);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsFreeUnapprovedAndAlreadySettledBookingsOnInitiation() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("college_id")).thenReturn(3L);
        when(rs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(rs.getObject("department_id", Long.class)).thenReturn(null);
        when(rs.getLong("id")).thenReturn(41L);
        when(rs.getString("booking_reference")).thenReturn("EXP-PAID001");
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getString("currency")).thenReturn("INR");
        when(rs.getString("provider_order_id")).thenReturn("PENDING-NONE");
        when(rs.getString("status")).thenReturn("FAILED");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            return query;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.isConfigured()).thenReturn(true);
        var service = new PaymentService(jdbc, provider);

        // FREE booking rejected
        when(rs.getString("pricing_type")).thenReturn("FREE");
        when(rs.getBigDecimal("total_amount")).thenReturn(BigDecimal.ZERO);
        when(rs.getString("booking_status")).thenReturn("CONFIRMED");
        when(rs.getString("payment_status")).thenReturn("NOT_REQUIRED");
        assertStatus(HttpStatus.CONFLICT, () -> service.initiateCollegePayment(30L, 41L, null));

        // Unapproved PAID booking (still REQUESTED) rejected
        when(rs.getString("pricing_type")).thenReturn("PAID");
        when(rs.getBigDecimal("total_amount")).thenReturn(new BigDecimal("1000.00"));
        when(rs.getString("booking_status")).thenReturn("REQUESTED");
        when(rs.getString("payment_status")).thenReturn("PENDING");
        assertStatus(HttpStatus.CONFLICT, () -> service.initiateCollegePayment(30L, 41L, null));

        // Already SUCCEEDED booking rejected
        when(rs.getString("booking_status")).thenReturn("CONFIRMED");
        when(rs.getString("payment_status")).thenReturn("SUCCEEDED");
        assertStatus(HttpStatus.CONFLICT, () -> service.initiateCollegePayment(30L, 41L, null));

        // Provider disabled -> 503 SERVICE_UNAVAILABLE
        when(provider.isConfigured()).thenReturn(false);
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> service.initiateCollegePayment(30L, 41L, null));
        verify(provider, never()).createOrder(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void validatesSignatureAmountOrderIdAndConfirmsEligibleBookingOnlyOnce() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any(), any())).thenReturn(spec);

        ResultSet rs = fullMockResultSet();
        when(rs.getString("status")).thenReturn("INITIATED");
        when(rs.getString("payment_status")).thenReturn("INITIATED");
        when(rs.getString("booking_status")).thenReturn("APPROVED");

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.optional()).thenReturn(Optional.of(41L));
        when(longQuery.single()).thenReturn(0L);
        when(spec.query(Long.class)).thenReturn(longQuery);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            when(query.single()).thenAnswer(ignored -> mapper.mapRow(rs, 0));
            return query;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.isConfigured()).thenReturn(true);
        when(provider.publicKeyId()).thenReturn("rzp_test_123");

        var service = new PaymentService(jdbc, provider);

        // Wrong order ID -> 400 BAD_REQUEST
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.verifyCollegePayment(
                30L, 71L, new PaymentVerifyInput("order_wrong", "pay_1", "sig_1")));

        // Invalid HMAC signature -> 400 BAD_REQUEST
        when(provider.verifyCheckoutSignature("order_test_101", "pay_1", "bad_sig")).thenReturn(false);
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.verifyCollegePayment(
                30L, 71L, new PaymentVerifyInput("order_test_101", "pay_1", "bad_sig")));

        // Amount mismatch returned by provider -> 409 CONFLICT
        when(provider.verifyCheckoutSignature("order_test_101", "pay_1", "good_sig")).thenReturn(true);
        when(provider.fetchPayment("pay_1")).thenReturn(new ProviderPayment(
                "pay_1", "order_test_101", 50000L, "INR", "captured", "upi", null));
        assertStatus(HttpStatus.CONFLICT, () -> service.verifyCollegePayment(
                30L, 71L, new PaymentVerifyInput("order_test_101", "pay_1", "good_sig")));

        // Uncaptured payment -> 409 CONFLICT
        when(provider.fetchPayment("pay_1")).thenReturn(new ProviderPayment(
                "pay_1", "order_test_101", 100000L, "INR", "authorized", "upi", null));
        assertStatus(HttpStatus.CONFLICT, () -> service.verifyCollegePayment(
                30L, 71L, new PaymentVerifyInput("order_test_101", "pay_1", "good_sig")));

        // Valid captured payment -> settles and confirms booking
        when(provider.fetchPayment("pay_1")).thenReturn(new ProviderPayment(
                "pay_1", "order_test_101", 100000L, "INR", "captured", "upi", null));
        when(rs.getString("provider_payment_id")).thenReturn("pay_1");
        PaymentRecord settled = service.verifyCollegePayment(
                30L, 71L, new PaymentVerifyInput("order_test_101", "pay_1", "good_sig"));
        assertThat(settled.paymentReference()).isEqualTo("PAY-TEST001");

        // Idempotent replay after already SUCCEEDED does NOT call fetchPayment again
        when(rs.getString("status")).thenReturn("SUCCEEDED");
        when(rs.getString("payment_status")).thenReturn("SUCCEEDED");
        when(rs.getString("booking_status")).thenReturn("CONFIRMED");
        service.verifyCollegePayment(30L, 71L, new PaymentVerifyInput("order_test_101", "pay_1", "good_sig"));
        verify(provider, times(3)).fetchPayment("pay_1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void flagsReconciliationWhenExternalPaymentCapturesCancelledBookingAndDeduplicatesWebhooks() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> idQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(idQuery.single()).thenReturn(99L);
        when(spec.query(Long.class)).thenReturn(idQuery);

        ResultSet rs = fullMockResultSet();
        when(rs.getString("status")).thenReturn("INITIATED");
        when(rs.getString("payment_status")).thenReturn("INITIATED");
        when(rs.getString("booking_status")).thenReturn("CANCELLED");
        when(rs.getBoolean("reconciliation_required")).thenReturn(true);
        when(rs.getString("reconciliation_reason")).thenReturn("Verified payment captured after CANCELLED");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            when(query.single()).thenAnswer(ignored -> mapper.mapRow(rs, 0));
            return query;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.providerCode()).thenReturn("RAZORPAY_TEST");
        when(provider.verifyWebhookSignature(any(byte[].class), eq("bad"))).thenReturn(false);
        when(provider.verifyWebhookSignature(any(byte[].class), eq("valid"))).thenReturn(true);

        var service = new PaymentService(jdbc, provider);
        String payload = """
                {"event":"payment.captured","payload":{"payment":{"entity":{
                "id":"pay_race_1","order_id":"order_test_101","amount":100000,"currency":"INR","status":"captured"}}}}
                """;

        // Invalid signature -> 401 UNAUTHORIZED
        assertStatus(HttpStatus.UNAUTHORIZED, () -> service.processRazorpayWebhook("evt_1", "bad", payload));

        // Captured after booking cancelled -> flags reconciliationRequired without changing CANCELLED status
        WebhookProcessResult raceResult = service.processRazorpayWebhook("evt_1", "valid", payload);
        assertThat(raceResult.processingStatus()).isEqualTo("RECONCILIATION_FLAGGED");
        assertThat(raceResult.reconciliationRequired()).isTrue();
        assertThat(raceResult.bookingStatus()).isEqualTo(BookingStatus.CANCELLED);

        // Duplicate webhook event key -> DUPLICATE_IGNORED
        when(spec.update()).thenThrow(new DuplicateKeyException("uq_webhook_provider_event"));
        WebhookProcessResult dupResult = service.processRazorpayWebhook("evt_1", "valid", payload);
        assertThat(dupResult.processingStatus()).isEqualTo("DUPLICATE_IGNORED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void blocksFailureAndRetryWhenOrderIsAuthorizedOrPaidUpstream() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.optional()).thenReturn(Optional.of(41L));
        when(spec.query(Long.class)).thenReturn(longQuery);

        ResultSet rs = fullMockResultSet();
        when(rs.getString("status")).thenReturn("INITIATED");
        when(rs.getString("payment_status")).thenReturn("INITIATED");
        when(rs.getString("booking_status")).thenReturn("APPROVED");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            return query;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.isConfigured()).thenReturn(true);
        when(provider.fetchOrder("order_test_101"))
                .thenReturn(new ProviderOrder("order_test_101", 100000L, "INR", "PAY-TEST001", "attempted"));
        when(provider.fetchOrderPayments("order_test_101"))
                .thenReturn(List.of(new ProviderPayment(
                        "pay_auth_1", "order_test_101", 100000L, "INR", "authorized", "upi", null)));

        var service = new PaymentService(jdbc, provider);
        assertStatus(HttpStatus.CONFLICT,
                () -> service.markCollegePaymentFailed(30L, 71L, "Trying to force failure for retry"));

        when(rs.getString("status")).thenReturn("FAILED");
        assertStatus(HttpStatus.CONFLICT,
                () -> service.retryCollegePayment(30L, 71L, "Retry over authorized order"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsSpoofedSubscriptionNoteTargetingAuthoritativeBookingOrder() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.update()).thenReturn(1);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.single()).thenReturn(99L);
        when(spec.query(Long.class)).thenReturn(longQuery);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            ResultSet lookupRs = mock(ResultSet.class);
            when(lookupRs.getLong("id")).thenReturn(71L);
            when(lookupRs.getLong("booking_id")).thenReturn(41L);
            when(lookupRs.getLong("college_id")).thenReturn(3L);
            RowMapper<Object> mapper = inv.getArgument(0);
            when(q.optional()).thenAnswer(ignored -> Optional.of(mapper.mapRow(lookupRs, 0)));
            return q;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.providerCode()).thenReturn("RAZORPAY_TEST");
        when(provider.verifyWebhookSignature(any(byte[].class), eq("valid"))).thenReturn(true);

        SubscriptionWebhookRouter subRouter = mock(SubscriptionWebhookRouter.class);
        var service = new PaymentService(
                jdbc,
                provider,
                mock(org.springframework.transaction.PlatformTransactionManager.class),
                com.exposync.notification.NotificationEventSink.NOOP,
                subRouter);
        String spoofPayload = """
                {"event":"payment.captured","payload":{"payment":{"entity":{
                "id":"pay_spoof","order_id":"order_booking_41","amount":100000,"currency":"INR",
                "status":"captured","notes":{"referenceType":"SUBSCRIPTION"}}}}}
                """;
        WebhookProcessResult result = service.processRazorpayWebhook("evt_spoof", "valid", spoofPayload);
        assertThat(result.processingStatus()).isEqualTo("UNMATCHED");
        assertThat(result.bookingStatus()).isNull();
        verifyNoInteractions(subRouter);
    }

    @Test
    @SuppressWarnings("unchecked")
    void marksWebhookEventProcessedOnPaymentFailedWebhook() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.update()).thenReturn(1);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.single()).thenReturn(99L);
        when(spec.query(Long.class)).thenReturn(longQuery);

        ResultSet rs = fullMockResultSet();
        when(rs.getString("status")).thenReturn("INITIATED");
        when(rs.getString("payment_status")).thenReturn("INITIATED");
        when(rs.getString("booking_status")).thenReturn("APPROVED");
        when(rs.getLong("college_id")).thenReturn(3L);
        when(rs.getLong("booking_id")).thenReturn(41L);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(rs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.providerCode()).thenReturn("RAZORPAY_TEST");
        when(provider.verifyWebhookSignature(any(byte[].class), eq("valid"))).thenReturn(true);

        var service = new PaymentService(
                jdbc,
                provider,
                mock(org.springframework.transaction.PlatformTransactionManager.class),
                com.exposync.notification.NotificationEventSink.NOOP,
                SubscriptionWebhookRouter.NOOP);
        String failedPayload = """
                {"event":"payment.failed","payload":{"payment":{"entity":{
                "id":"pay_fail_1","order_id":"order_test_101","amount":100000,"currency":"INR",
                "status":"failed","error_description":"Bank declined"}}}}
                """;
        WebhookProcessResult result = service.processRazorpayWebhook("evt_fail_1", "valid", failedPayload);
        assertThat(result.processingStatus()).isEqualTo("PROCESSED");
        verify(spec).params("PROCESSED", 99L);
    }

    private static ResultSet fullMockResultSet() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("college_id")).thenReturn(3L);
        when(rs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(rs.getObject("department_id", Long.class)).thenReturn(null);
        when(rs.getLong("id")).thenReturn(71L);
        when(rs.getString("payment_reference")).thenReturn("PAY-TEST001");
        when(rs.getLong("booking_id")).thenReturn(41L);
        when(rs.getString("booking_reference")).thenReturn("EXP-PAID001");
        when(rs.getString("opportunity_title")).thenReturn("Robotics Workshop");
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getString("industry_name")).thenReturn("Edunet");
        when(rs.getString("college_name")).thenReturn("VNR College");
        when(rs.getLong("initiated_by_user_id")).thenReturn(30L);
        when(rs.getString("pricing_type")).thenReturn("PAID");
        when(rs.getInt("participant_count")).thenReturn(2);
        when(rs.getBigDecimal("per_participant_fee")).thenReturn(new BigDecimal("500.00"));
        when(rs.getBigDecimal("total_amount")).thenReturn(new BigDecimal("1000.00"));
        when(rs.getLong("amount_minor")).thenReturn(100000L);
        when(rs.getString("currency")).thenReturn("INR");
        when(rs.getString("provider")).thenReturn("RAZORPAY_TEST");
        when(rs.getString("provider_order_id")).thenReturn("order_test_101");
        when(rs.getInt("attempt_number")).thenReturn(1);
        when(rs.getString("event_type")).thenReturn("INITIATED");
        when(rs.getString("details")).thenReturn("Order created");
        when(rs.getString("occurred_at")).thenReturn("2026-12-11T10:00:00Z");
        when(rs.getString("created_at")).thenReturn("2026-12-11T10:00:00Z");
        when(rs.getString("updated_at")).thenReturn("2026-12-11T10:05:00Z");
        return rs;
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }
}
