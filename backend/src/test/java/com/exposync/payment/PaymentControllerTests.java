package com.exposync.payment;

import com.exposync.auth.AuthService;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.PricingType;
import com.exposync.payment.PaymentModels.*;
import com.exposync.security.AccessTokens;
import com.exposync.user.RoleCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(PaymentControllerTests.Fixtures.class)
class PaymentControllerTests {
    private static final String SESSION = "9e7c5a18-4d0e-47a2-bb7d-2f486d0c9541";
    private static final long ACTOR_ID = 10L;

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired PaymentOperations paymentOperations;

    @BeforeEach
    void resetMocks() {
        reset(auth, paymentOperations);
    }

    @Test
    void rejectsUnauthenticatedRequestsAcrossPortalPaymentEndpoints() throws Exception {
        mvc.perform(get("/api/v1/college/payments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/payments/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/bookings/41/payment")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/bookings/41/payments/initiate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/payments/1/verify")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/payments/1/fail")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/college/payments/1/retry")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/industry/payments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/payments/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/bookings/41/payment")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/student/payments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/student/bookings/41/payment")).andExpect(status().isUnauthorized());

        verifyNoInteractions(paymentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeRolesOnCollegePaymentEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/college/payments").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/college/bookings/41/payments/initiate").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(paymentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryRolesOnIndustryPaymentEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/industry/payments").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/bookings/41/payment").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(paymentOperations);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentRolesOnStudentPaymentEndpoints(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        String bearer = bearer();

        mvc.perform(get("/api/v1/student/payments").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/student/bookings/41/payment").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        verifyNoInteractions(paymentOperations);
    }

    @Test
    void collegeIndustryStudentAndWebhookEndpointsReturnExpectedPayloads() throws Exception {
        PaymentRecord initiated = samplePayment(PaymentStatus.INITIATED, BookingStatus.APPROVED);
        PaymentRecord verified = samplePayment(PaymentStatus.SUCCEEDED, BookingStatus.CONFIRMED);
        PaymentRecord failed = samplePayment(PaymentStatus.FAILED, BookingStatus.APPROVED);
        BookingPaymentSummary summary = new BookingPaymentSummary(
                41L, "EXP-1A2B3C4D5E", "Embedded Robotics Practical Workshop",
                PricingType.PAID, 2, new BigDecimal("500.00"), new BigDecimal("1000.00"),
                100000L, "INR", BookingStatus.APPROVED, PaymentStatus.PENDING,
                true, true, null);

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));
        when(paymentOperations.listCollegePayments(eq(ACTOR_ID), any()))
                .thenReturn(new PaymentPage(List.of(initiated), 1, 0, 10));
        when(paymentOperations.getCollegePayment(ACTOR_ID, 71L)).thenReturn(initiated);
        when(paymentOperations.getCollegeBookingPayment(ACTOR_ID, 41L)).thenReturn(summary);
        when(paymentOperations.initiateCollegePayment(ACTOR_ID, 41L, "Approved by finance"))
                .thenReturn(initiated);
        when(paymentOperations.verifyCollegePayment(eq(ACTOR_ID), eq(71L), any())).thenReturn(verified);
        when(paymentOperations.markCollegePaymentFailed(ACTOR_ID, 71L, "User cancelled popup")).thenReturn(failed);
        when(paymentOperations.retryCollegePayment(ACTOR_ID, 71L, "Retry attempt")).thenReturn(initiated);

        mvc.perform(get("/api/v1/college/payments").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items[0].providerOrderId").value("order_test_101"));

        mvc.perform(get("/api/v1/college/payments/71").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentReference").value("PAY-123456ABCDEF"));

        mvc.perform(get("/api/v1/college/bookings/41/payment").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentAllowed").value(true));

        mvc.perform(post("/api/v1/college/bookings/41/payments/initiate")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgementNote\":\"Approved by finance\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus").value("INITIATED"));

        mvc.perform(post("/api/v1/college/payments/71/verify")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "providerOrderId": "order_test_101",
                                  "providerPaymentId": "pay_test_202",
                                  "providerSignature": "sig_hex_value"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));

        mvc.perform(post("/api/v1/college/payments/71/fail")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"failureReason\":\"User cancelled popup\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("FAILED"));

        mvc.perform(post("/api/v1/college/payments/71/retry")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgementNote\":\"Retry attempt\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus").value("INITIATED"));

        // Invalid verification payload rejected cleanly
        mvc.perform(post("/api/v1/college/payments/71/verify")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerOrderId\":\"\",\"providerPaymentId\":\"pay_1\"}"))
                .andExpect(status().isBadRequest());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        when(paymentOperations.listIndustryPayments(eq(ACTOR_ID), any()))
                .thenReturn(new PaymentPage(List.of(verified), 1, 0, 10));
        when(paymentOperations.getIndustryPayment(ACTOR_ID, 71L)).thenReturn(verified);
        when(paymentOperations.getIndustryBookingPayment(ACTOR_ID, 41L)).thenReturn(summary);

        mvc.perform(get("/api/v1/industry/payments").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].bookingStatus").value("CONFIRMED"));
        mvc.perform(get("/api/v1/industry/payments/71").header("Authorization", bearer()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/industry/bookings/41/payment").header("Authorization", bearer()))
                .andExpect(status().isOk());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        when(paymentOperations.listStudentPayments(eq(ACTOR_ID), any()))
                .thenReturn(new PaymentPage(List.of(verified), 1, 0, 10));
        when(paymentOperations.getStudentBookingPayment(ACTOR_ID, 41L)).thenReturn(summary);

        mvc.perform(get("/api/v1/student/payments").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/student/bookings/41/payment").header("Authorization", bearer()))
                .andExpect(status().isOk());

        when(paymentOperations.processRazorpayWebhook(eq("evt_123"), eq("sig_abc"), any(byte[].class)))
                .thenReturn(new WebhookProcessResult("evt_123", "payment.captured", "PROCESSED",
                        71L, 41L, PaymentStatus.SUCCEEDED, BookingStatus.CONFIRMED, false));

        mvc.perform(post("/api/v1/payments/webhooks/razorpay")
                        .header("X-Razorpay-Event-Id", "evt_123")
                        .header("X-Razorpay-Signature", "sig_abc")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"payment.captured\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processingStatus").value("PROCESSED"))
                .andExpect(jsonPath("$.bookingStatus").value("CONFIRMED"));
    }

    private static PaymentRecord samplePayment(PaymentStatus status, BookingStatus bookingStatus) {
        return new PaymentRecord(
                71L, "PAY-123456ABCDEF", 41L, "EXP-1A2B3C4D5E",
                "Embedded Robotics Practical Workshop", 2L, "Edunet Private Limited",
                3L, "VNR Engineering College", 2, new BigDecimal("500.00"), new BigDecimal("1000.00"),
                100000L, "INR", bookingStatus, status, "RAZORPAY_TEST", "rzp_test_key",
                "order_test_101", status == PaymentStatus.SUCCEEDED ? "pay_test_202" : null,
                status == PaymentStatus.SUCCEEDED ? "pay_test_202" : "PAY-123456ABCDEF",
                1, "Approved by finance",
                status == PaymentStatus.FAILED ? "User cancelled popup" : null,
                false, null, true, "VNR College Admin",
                status == PaymentStatus.SUCCEEDED ? "2026-12-11T10:05:00Z" : null,
                status == PaymentStatus.SUCCEEDED ? "2026-12-11T10:05:00Z" : null,
                "2026-12-11T10:00:00Z", "2026-12-11T10:05:00Z", List.of());
    }

    private String bearer() {
        return "Bearer " + tokens.issue(ACTOR_ID, SESSION, Instant.now());
    }

    private AuthService.Account account(RoleCode role) {
        return new AuthService.Account(ACTOR_ID, 3L, List.of(role), false, true);
    }

    @TestConfiguration
    static class Fixtures {
        @Bean AccessTokens testTokens() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new AccessTokens(Base64.getEncoder().encodeToString(key));
        }

        @Bean AuthService authService() {
            return mock(AuthService.class);
        }

        @Bean PaymentOperations paymentOperations() {
            return mock(PaymentOperations.class);
        }

        @Bean CollegePaymentController collegePaymentController(PaymentOperations paymentOperations) {
            return new CollegePaymentController(paymentOperations);
        }

        @Bean IndustryPaymentController industryPaymentController(PaymentOperations paymentOperations) {
            return new IndustryPaymentController(paymentOperations);
        }

        @Bean StudentPaymentController studentPaymentController(PaymentOperations paymentOperations) {
            return new StudentPaymentController(paymentOperations);
        }

        @Bean PaymentWebhookController paymentWebhookController(PaymentOperations paymentOperations) {
            return new PaymentWebhookController(paymentOperations);
        }
    }
}
