package com.exposync.subscription;

import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.payment.PaymentModels.WebhookProcessResult;
import com.exposync.payment.PaymentProvider;
import com.exposync.payment.PaymentProvider.ProviderPayment;
import com.exposync.payment.SubscriptionWebhookRouter.WebhookEntityPayload;
import com.exposync.subscription.SubscriptionModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class SubscriptionServiceTests {

    @Test
    void calculatesCalendarMonthlyYearlyAndLeapYearExpirationBoundaries() {
        Instant jan31 = Instant.parse("2024-01-31T10:15:30Z"); // 2024 is leap year
        assertThat(SubscriptionService.calculateExpiry(jan31, BillingInterval.MONTHLY, 1, 0))
                .isEqualTo(Instant.parse("2024-02-29T10:15:30Z"));

        Instant jan31NonLeap = Instant.parse("2025-01-31T10:15:30Z");
        assertThat(SubscriptionService.calculateExpiry(jan31NonLeap, BillingInterval.MONTHLY, 1, 0))
                .isEqualTo(Instant.parse("2025-02-28T10:15:30Z"));

        Instant feb29Leap = Instant.parse("2024-02-29T00:00:00Z");
        assertThat(SubscriptionService.calculateExpiry(feb29Leap, BillingInterval.YEARLY, 12, 0))
                .isEqualTo(Instant.parse("2025-02-28T00:00:00Z"));

        assertThat(SubscriptionService.calculateExpiry(jan31, BillingInterval.FREE_TIER, null, 0)).isNull();
        assertThat(SubscriptionService.calculateExpiry(jan31, BillingInterval.FREE_TIER, null, 14))
                .isEqualTo(Instant.parse("2024-02-14T10:15:30Z"));
    }

    @Test
    void rejectsInvalidPlanPricingNegativeLimitsAndNonInrCurrency() {
        JdbcClient jdbc = mock(JdbcClient.class);
        PaymentProvider provider = mock(PaymentProvider.class);
        SubscriptionService service = new SubscriptionService(jdbc, provider);

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAdminPlan(1L,
                new CreatePlanInput("FREE_BAD", "Bad Free", null, PlanAudience.COLLEGE,
                        new BigDecimal("100.00"), "INR", BillingInterval.FREE_TIER, null,
                        true, 0, null, null, null, List.of("Feature"))));

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAdminPlan(1L,
                new CreatePlanInput("PAID_ZERO", "Bad Paid", null, PlanAudience.INDUSTRY,
                        BigDecimal.ZERO, "INR", BillingInterval.MONTHLY, 1,
                        false, 0, null, null, null, List.of("Feature"))));

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAdminPlan(1L,
                new CreatePlanInput("BAD_FX", "Bad Currency", null, PlanAudience.BOTH,
                        new BigDecimal("10.00"), "USD", BillingInterval.MONTHLY, 1,
                        false, 0, null, null, null, List.of("Feature"))));

        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createAdminPlan(1L,
                new CreatePlanInput("NEG_LIMIT", "Bad Limit", null, PlanAudience.INDUSTRY,
                        new BigDecimal("100.00"), "INR", BillingInterval.MONTHLY, 1,
                        false, 0, -1, null, null, List.of("Feature"))));

        verifyNoInteractions(jdbc, provider);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsDuplicatePlanCodeAndUnauthorizedStaffOrUnverifiedOrgActions() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);

        when(spec.update()).thenThrow(new DuplicateKeyException("uq_sub_plan_code"));

        ResultSet staffRs = mock(ResultSet.class);
        when(staffRs.getLong("org_id")).thenReturn(5L);
        when(staffRs.getString("org_name")).thenReturn("College Alpha");
        when(staffRs.getString("kind")).thenReturn("COLLEGE");
        when(staffRs.getString("code")).thenReturn("FACULTY_COORDINATOR");
        when(staffRs.getObject("fc_active", Boolean.class)).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenAnswer(ignored -> List.of(mapper.mapRow(staffRs, 0)));
            return q;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        SubscriptionService service = new SubscriptionService(jdbc, provider);

        assertStatus(HttpStatus.CONFLICT, () -> service.createAdminPlan(1L,
                new CreatePlanInput("COLLEGE_FREE_STARTER", "Dup Plan", null, PlanAudience.COLLEGE,
                        BigDecimal.ZERO, "INR", BillingInterval.FREE_TIER, null,
                        true, 0, null, null, null, List.of("Feature"))));

        assertStatus(HttpStatus.FORBIDDEN, () -> service.changeCollegeSubscription(
                20L, SubscriptionChangeAction.ACTIVATE, 1L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.cancelCollegeSubscription(20L, "Not permitted"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.initiateCollegePayment(20L, 1L));

        verifyNoInteractions(provider);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsSubscriptionPaymentTamperingAndInvalidSignatures() throws Exception {
        JdbcClient txJdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec txSpec = mock(JdbcClient.StatementSpec.class);
        when(txJdbc.sql(anyString())).thenReturn(txSpec);
        when(txSpec.param(any())).thenReturn(txSpec);
        when(txSpec.params(any(), any())).thenReturn(txSpec);
        when(txSpec.query(Long.class)).thenAnswer(inv -> {
            JdbcClient.MappedQuerySpec<Long> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(12L));
            when(q.optional()).thenReturn(Optional.of(3L));
            return q;
        });
        when(txSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenAnswer(ignored -> {
                ResultSet listRs = mock(ResultSet.class);
                when(listRs.getLong("org_id")).thenReturn(3L);
                when(listRs.getString("org_name")).thenReturn("College Alpha");
                when(listRs.getString("kind")).thenReturn("COLLEGE");
                when(listRs.getString("code")).thenReturn("COLLEGE_ADMIN");
                when(listRs.getObject("fc_active", Boolean.class)).thenReturn(null);
                when(listRs.getLong("id")).thenReturn(12L);
                when(listRs.getString("subscription_reference")).thenReturn("SUB-1");
                when(listRs.getLong("organization_id")).thenReturn(3L);
                when(listRs.getString("organization_name")).thenReturn("College Alpha");
                when(listRs.getString("organization_kind")).thenReturn("COLLEGE");
                when(listRs.getLong("plan_id")).thenReturn(2L);
                when(listRs.getString("plan_code_snapshot")).thenReturn("COLLEGE_PRO_MONTHLY");
                when(listRs.getString("plan_name_snapshot")).thenReturn("College Pro Monthly (Demo)");
                when(listRs.getBigDecimal("price_amount_snapshot")).thenReturn(new BigDecimal("1499.00"));
                when(listRs.getString("currency_snapshot")).thenReturn("INR");
                when(listRs.getString("billing_interval_snapshot")).thenReturn("MONTHLY");
                when(listRs.getObject("duration_months_snapshot", Integer.class)).thenReturn(1);
                when(listRs.getBoolean("free_tier_snapshot")).thenReturn(false);
                when(listRs.getString("status")).thenReturn("PENDING_PAYMENT");
                return List.of(mapper.mapRow(listRs, 0));
            });
            when(q.optional()).thenAnswer(ignored -> {
                ResultSet txRs = mock(ResultSet.class);
                when(txRs.getLong("id")).thenReturn(71L);
                when(txRs.getLong("subscription_id")).thenReturn(12L);
                when(txRs.getLong("organization_id")).thenReturn(3L);
                when(txRs.getLong("initiated_by_user_id")).thenReturn(10L);
                when(txRs.getString("provider_order_id")).thenReturn("order_sub_1");
                when(txRs.getString("provider_payment_id")).thenReturn(null);
                when(txRs.getLong("amount_minor")).thenReturn(149900L);
                when(txRs.getString("currency")).thenReturn("INR");
                when(txRs.getString("status")).thenReturn("INITIATED");
                when(txRs.getInt("attempt_number")).thenReturn(1);
                return Optional.of(mapper.mapRow(txRs, 0));
            });
            return q;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        when(provider.isConfigured()).thenReturn(true);
        when(provider.verifyCheckoutSignature("order_sub_1", "pay_1", "bad_sig")).thenReturn(false);
        when(provider.verifyCheckoutSignature("order_sub_1", "pay_1", "good_sig")).thenReturn(true);
        // Provider returns tampered minor amount (100 paise instead of 149900 paise)
        when(provider.fetchPayment("pay_1")).thenReturn(
                new ProviderPayment("pay_1", "order_sub_1", 100L, "INR", "captured", "upi", null));

        SubscriptionService service = new SubscriptionService(txJdbc, provider);

        // Wrong order ID -> 400
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.verifyCollegePayment(
                10L, 71L, new SubscriptionPaymentVerifyInput("wrong_order", "pay_1", "good_sig")));

        // Bad signature -> 400
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.verifyCollegePayment(
                10L, 71L, new SubscriptionPaymentVerifyInput("order_sub_1", "pay_1", "bad_sig")));

        // Tampered payment amount -> 409
        assertStatus(HttpStatus.CONFLICT, () -> service.verifyCollegePayment(
                10L, 71L, new SubscriptionPaymentVerifyInput("order_sub_1", "pay_1", "good_sig")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void duplicatePaymentWebhookOnAlreadySettledSubscriptionReturnsDuplicateIgnored() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        when(spec.query(Long.class)).thenAnswer(inv -> {
            JdbcClient.MappedQuerySpec<Long> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(12L));
            when(q.optional()).thenReturn(Optional.of(3L));
            return q;
        });
        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenAnswer(ignored -> {
                ResultSet txRs = mock(ResultSet.class);
                when(txRs.getLong("id")).thenReturn(71L);
                when(txRs.getString("payment_reference")).thenReturn("SUBPAY-1");
                when(txRs.getLong("subscription_id")).thenReturn(12L);
                when(txRs.getString("subscription_reference")).thenReturn("SUB-1");
                when(txRs.getLong("organization_id")).thenReturn(3L);
                when(txRs.getString("organization_name")).thenReturn("College Alpha");
                when(txRs.getString("organization_kind")).thenReturn("COLLEGE");
                when(txRs.getString("plan_name")).thenReturn("College Pro Monthly (Demo)");
                when(txRs.getBigDecimal("amount")).thenReturn(new BigDecimal("1499.00"));
                when(txRs.getLong("amount_minor")).thenReturn(149900L);
                when(txRs.getString("currency")).thenReturn("INR");
                when(txRs.getString("subscription_status")).thenReturn("ACTIVE");
                when(txRs.getString("payment_status")).thenReturn("SUCCEEDED");
                when(txRs.getString("status")).thenReturn("SUCCEEDED");
                when(txRs.getString("provider")).thenReturn("RAZORPAY_TEST");
                when(txRs.getString("provider_order_id")).thenReturn("order_sub_1");
                when(txRs.getString("provider_payment_id")).thenReturn("pay_sub_1");
                when(txRs.getInt("attempt_number")).thenReturn(1);
                when(txRs.getString("initiated_by_name")).thenReturn("College Admin");
                return Optional.of(mapper.mapRow(txRs, 0));
            });
            when(q.list()).thenAnswer(ignored -> {
                ResultSet subRs = mock(ResultSet.class);
                when(subRs.getLong("id")).thenReturn(12L);
                when(subRs.getString("subscription_reference")).thenReturn("SUB-1");
                when(subRs.getLong("organization_id")).thenReturn(3L);
                when(subRs.getString("organization_name")).thenReturn("College Alpha");
                when(subRs.getString("organization_kind")).thenReturn("COLLEGE");
                when(subRs.getLong("plan_id")).thenReturn(2L);
                when(subRs.getString("plan_code_snapshot")).thenReturn("COLLEGE_PRO_MONTHLY");
                when(subRs.getString("plan_name_snapshot")).thenReturn("College Pro Monthly (Demo)");
                when(subRs.getBigDecimal("price_amount_snapshot")).thenReturn(new BigDecimal("1499.00"));
                when(subRs.getString("currency_snapshot")).thenReturn("INR");
                when(subRs.getString("billing_interval_snapshot")).thenReturn("MONTHLY");
                when(subRs.getBoolean("free_tier_snapshot")).thenReturn(false);
                when(subRs.getString("status")).thenReturn("ACTIVE");
                return List.of(mapper.mapRow(subRs, 0));
            });
            return q;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        SubscriptionService service = new SubscriptionService(jdbc, provider);
        Optional<WebhookProcessResult> result = service.handleSubscriptionWebhook(
                "evt_sub_dup",
                "payment.captured",
                new WebhookEntityPayload("pay_sub_1", "order_sub_1", 149900L, "INR", "captured", null, "SUBSCRIPTION"));

        assertThat(result).isPresent();
        assertThat(result.get().processingStatus()).isEqualTo("DUPLICATE_IGNORED");
        assertThat(result.get().paymentStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsRepeatedTrialActivationAfterPriorTrialHistory() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0, String.class);
            JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
            when(spec.param(any())).thenReturn(spec);
            when(spec.params(any(Object[].class))).thenReturn(spec);

            JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
            when(longQuery.optional()).thenReturn(Optional.of(5L));
            when(longQuery.list()).thenReturn(List.of());
            when(longQuery.single()).thenReturn(1L); // prior TRIAL history exists
            when(spec.query(Long.class)).thenReturn(longQuery);

            when(spec.query(any(RowMapper.class))).thenAnswer(qInv -> {
                RowMapper<Object> mapper = qInv.getArgument(0);
                JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
                when(q.list()).thenAnswer(ignored -> {
                    if (sql.contains("expires_at <=") || sql.contains("FROM organization_subscriptions")) {
                        return List.of();
                    }
                    ResultSet roleRs = mock(ResultSet.class);
                    when(roleRs.getLong("org_id")).thenReturn(5L);
                    when(roleRs.getString("org_name")).thenReturn("College Alpha");
                    when(roleRs.getString("kind")).thenReturn("COLLEGE");
                    when(roleRs.getString("code")).thenReturn("COLLEGE_ADMIN");
                    when(roleRs.getObject("fc_active", Boolean.class)).thenReturn(null);
                    return List.of(mapper.mapRow(roleRs, 0));
                });
                when(q.optional()).thenAnswer(ignored -> {
                    ResultSet planRs = mock(ResultSet.class);
                    when(planRs.getLong("id")).thenReturn(9L);
                    when(planRs.getString("code")).thenReturn("TRIAL_PLAN");
                    when(planRs.getString("name")).thenReturn("14-Day Trial");
                    when(planRs.getString("audience")).thenReturn("COLLEGE");
                    when(planRs.getBigDecimal("price_amount")).thenReturn(BigDecimal.ZERO);
                    when(planRs.getString("currency")).thenReturn("INR");
                    when(planRs.getString("billing_interval")).thenReturn("FREE_TIER");
                    when(planRs.getBoolean("free_tier")).thenReturn(true);
                    when(planRs.getInt("trial_days")).thenReturn(14);
                    when(planRs.getBoolean("is_active")).thenReturn(true);
                    return Optional.of(mapper.mapRow(planRs, 0));
                });
                return q;
            });
            return spec;
        });

        PaymentProvider provider = mock(PaymentProvider.class);
        SubscriptionService service = new SubscriptionService(jdbc, provider);

        assertStatus(HttpStatus.CONFLICT, () -> service.changeCollegeSubscription(
                10L, SubscriptionChangeAction.ACTIVATE, 9L));
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode()).isEqualTo(status));
    }
}
