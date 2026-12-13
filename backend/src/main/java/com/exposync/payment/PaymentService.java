package com.exposync.payment;

import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import com.exposync.payment.PaymentModels.*;
import com.exposync.payment.PaymentProvider.ProviderOrder;
import com.exposync.payment.PaymentProvider.ProviderPayment;
import com.exposync.payment.SubscriptionWebhookRouter.WebhookEntityPayload;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class PaymentService implements PaymentOperations {
    private static final String PAYMENT_SELECT = """
            SELECT pt.id, pt.payment_reference, pt.booking_id, b.booking_reference,
                   opp.title AS opportunity_title, pt.industry_id, ind.name AS industry_name,
                   pt.college_id, col.name AS college_name, b.participant_count,
                   b.per_participant_fee, pt.amount AS total_amount, pt.amount_minor, pt.currency,
                   b.booking_status, pt.status AS payment_status, pt.provider, pt.provider_order_id,
                   pt.provider_payment_id, pt.attempt_number, pt.acknowledgement_note, pt.failure_reason,
                   pt.reconciliation_required, pt.reconciliation_reason,
                   init_reg.display_name AS initiated_by_name,
                   DATE_FORMAT(pt.verified_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at,
                   DATE_FORMAT(pt.settled_at, '%Y-%m-%dT%H:%i:%sZ') AS settled_at,
                   DATE_FORMAT(pt.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(pt.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM payment_transactions pt
            JOIN bookings b ON b.id = pt.booking_id
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN organizations ind ON ind.id = pt.industry_id
            JOIN organizations col ON col.id = pt.college_id
            JOIN account_registrations init_reg
                ON init_reg.organization_id = pt.college_id AND init_reg.user_id = pt.initiated_by_user_id
            """;

    private static final String BOOKING_PAYMENT_SELECT = """
            SELECT b.id AS booking_id, b.booking_reference, opp.title AS opportunity_title,
                   b.pricing_type, b.participant_count, b.per_participant_fee, b.total_amount,
                   b.currency, b.booking_status, b.payment_status, b.college_id, b.industry_id, b.department_id
            FROM bookings b
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            """;

    private final JdbcClient jdbc;
    private final PaymentProvider paymentProvider;
    private final TransactionOperations txOps;
    private final NotificationEventSink notifications;
    private final SubscriptionWebhookRouter subscriptionWebhookRouter;

    public PaymentService(
            JdbcClient jdbc,
            PaymentProvider paymentProvider,
            PlatformTransactionManager transactionManager) {
        this(jdbc, paymentProvider, transactionManager, NotificationEventSink.NOOP, SubscriptionWebhookRouter.NOOP);
    }

    public PaymentService(
            JdbcClient jdbc,
            PaymentProvider paymentProvider,
            PlatformTransactionManager transactionManager,
            NotificationEventSink notifications) {
        this(jdbc, paymentProvider, transactionManager, notifications, SubscriptionWebhookRouter.NOOP);
    }

    @Autowired
    public PaymentService(
            JdbcClient jdbc,
            PaymentProvider paymentProvider,
            PlatformTransactionManager transactionManager,
            NotificationEventSink notifications,
            ObjectProvider<SubscriptionWebhookRouter> subscriptionWebhookRouter) {
        this(jdbc, paymentProvider, transactionManager, notifications,
                subscriptionWebhookRouter == null
                        ? SubscriptionWebhookRouter.NOOP
                        : subscriptionWebhookRouter.getIfAvailable(() -> SubscriptionWebhookRouter.NOOP));
    }

    PaymentService(
            JdbcClient jdbc,
            PaymentProvider paymentProvider,
            PlatformTransactionManager transactionManager,
            NotificationEventSink notifications,
            SubscriptionWebhookRouter subscriptionWebhookRouter) {
        this.jdbc = jdbc;
        this.paymentProvider = paymentProvider;
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.txOps = template;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
        this.subscriptionWebhookRouter = subscriptionWebhookRouter == null
                ? SubscriptionWebhookRouter.NOOP : subscriptionWebhookRouter;
    }

    PaymentService(JdbcClient jdbc, PaymentProvider paymentProvider) {
        this(jdbc, paymentProvider, NotificationEventSink.NOOP);
    }

    PaymentService(JdbcClient jdbc, PaymentProvider paymentProvider, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.paymentProvider = paymentProvider;
        this.txOps = TransactionOperations.withoutTransaction();
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
        this.subscriptionWebhookRouter = SubscriptionWebhookRouter.NOOP;
    }

    // -------------------------------------------------------------------------
    // College Operations
    // -------------------------------------------------------------------------

    @Override
    public PaymentPage listCollegePayments(long actorId, PaymentFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId, false);
        if (scope.departmentId() == null) {
            return queryPayments("pt.college_id = ?", List.of(scope.collegeId()), filters, false);
        }
        return queryPayments("pt.college_id = ? AND b.department_id = ?",
                List.of(scope.collegeId(), scope.departmentId()), filters, false);
    }

    @Override
    public PaymentRecord getCollegePayment(long actorId, long paymentId) {
        CollegeScope scope = requireCollegeScope(actorId, false);
        String deptPredicate = scope.departmentId() == null ? "" : " AND b.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(paymentId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        PaymentRow row = jdbc.sql(PAYMENT_SELECT + " WHERE pt.id = ? AND pt.college_id = ?" + deptPredicate)
                .params(params.toArray()).query(PaymentService::paymentRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Payment record not found in this college."));
        return hydratePayment(row, false);
    }

    @Override
    public BookingPaymentSummary getCollegeBookingPayment(long actorId, long bookingId) {
        CollegeScope scope = requireCollegeScope(actorId, false);
        String deptPredicate = scope.departmentId() == null ? "" : " AND b.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(bookingId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        BookingSummaryRow booking = jdbc.sql(BOOKING_PAYMENT_SELECT + " WHERE b.id = ? AND b.college_id = ?" + deptPredicate)
                .params(params.toArray()).query(PaymentService::bookingSummaryRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this college."));
        return buildBookingSummary(booking, false, scope.departmentId() == null);
    }

    @Override
    public PaymentRecord initiateCollegePayment(long actorId, long bookingId, String acknowledgementNote) {
        CollegeScope scope = requireCollegeScope(actorId, true);
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
        String note = optionalMaxText(acknowledgementNote, 500, "Acknowledgement note must be 500 characters or fewer.");

        // Ensure no failed earlier order for this booking was actually captured/authorized upstream
        PaymentLock latestFailed = jdbc.sql("""
                SELECT id, booking_id, college_id, industry_id, initiated_by_user_id, provider_order_id,
                       provider_payment_id, amount_minor, currency, status, attempt_number
                FROM payment_transactions
                WHERE booking_id = ? AND college_id = ? AND status = 'FAILED'
                ORDER BY attempt_number DESC, id DESC LIMIT 1
                """).params(bookingId, scope.collegeId()).query(PaymentService::paymentLockRow).optional().orElse(null);
        if (latestFailed != null && !latestFailed.providerOrderId().startsWith("PENDING-")) {
            PaymentRecord settledInstead = reconcileOrderBeforeFailureOrRetry(scope.collegeId(), latestFailed, actorId);
            if (settledInstead != null) {
                throw new ResponseStatusException(CONFLICT,
                        "An earlier payment order already captured funds and was settled; retry blocked.");
            }
        }

        // Phase 1 (short DB transaction, no HTTP I/O): reserve active_booking_lock via PENDING row
        PendingInitiation reserved = txOps.execute(status -> {
            BookingLock booking = lockCollegeBooking(scope.collegeId(), bookingId);
            if (booking.pricingType() != PricingType.PAID || booking.totalAmount().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(CONFLICT, "Free bookings do not require payment.");
            }
            if (booking.bookingStatus() != BookingStatus.APPROVED) {
                throw new ResponseStatusException(CONFLICT,
                        "Payments can only be initiated for industry-approved paid bookings.");
            }
            if (booking.paymentStatus() != PaymentStatus.PENDING && booking.paymentStatus() != PaymentStatus.FAILED) {
                throw new ResponseStatusException(CONFLICT,
                        "This booking already has an initiated or settled payment.");
            }

            long amountMinor = toMinorUnits(booking.totalAmount());
            int nextAttempt = jdbc.sql("SELECT COALESCE(MAX(attempt_number), 0) + 1 FROM payment_transactions WHERE booking_id = ?")
                    .param(bookingId).query(Integer.class).single();
            String paymentReference = generatePaymentReference();
            String placeholderOrderId = "PENDING-" + paymentReference;

            try {
                jdbc.sql("""
                        INSERT INTO payment_transactions
                            (payment_reference, booking_id, college_id, industry_id, initiated_by_user_id,
                             provider, provider_order_id, receipt, amount, amount_minor, currency,
                             status, attempt_number, acknowledgement_note)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)
                        """).params(
                        paymentReference, booking.id(), scope.collegeId(), booking.industryId(), actorId,
                        paymentProvider.providerCode(), placeholderOrderId, paymentReference,
                        booking.totalAmount().setScale(2, RoundingMode.UNNECESSARY), amountMinor, booking.currency(),
                        nextAttempt, note).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT,
                        "An active or completed payment already exists for this booking.");
            }

            long paymentId = lastInsertedId();
            jdbc.sql("UPDATE bookings SET payment_status = 'INITIATED' WHERE id = ? AND college_id = ?")
                    .params(booking.id(), scope.collegeId()).update();
            return new PendingInitiation(
                    paymentId, booking.id(), booking.bookingReference(), booking.paymentStatus(),
                    amountMinor, booking.currency(), paymentReference, nextAttempt, note);
        });

        // Phase 2 (no DB lock held): create provider order with bounded timeouts
        ProviderOrder order;
        try {
            order = paymentProvider.createOrder(
                    reserved.amountMinor(), reserved.currency(), reserved.receipt(), reserved.bookingReference());
            if (order.amountMinor() != reserved.amountMinor()
                    || !reserved.currency().equalsIgnoreCase(order.currency())) {
                throw new ResponseStatusException(BAD_GATEWAY,
                        "Payment provider order amount or currency mismatch.");
            }
        } catch (RuntimeException providerFailure) {
            txOps.executeWithoutResult(status -> {
                BookingLock booking = lockCollegeBooking(scope.collegeId(), reserved.bookingId());
                jdbc.sql("""
                        UPDATE payment_transactions
                        SET status = 'FAILED', failure_reason = 'Provider order creation failed or timed out.'
                        WHERE id = ? AND college_id = ?
                        """).params(reserved.paymentId(), scope.collegeId()).update();
                if (booking.bookingStatus() == BookingStatus.APPROVED
                        && booking.paymentStatus() == PaymentStatus.INITIATED) {
                    jdbc.sql("UPDATE bookings SET payment_status = ? WHERE id = ? AND college_id = ?")
                            .params(reserved.priorBookingPaymentStatus().name(), reserved.bookingId(), scope.collegeId()).update();
                }
                recordAttempt(reserved.paymentId(), reserved.bookingId(), reserved.attemptNumber(),
                        "MARKED_FAILED", PaymentStatus.FAILED, null, null, actorId,
                        "Provider order creation failed or timed out.");
            });
            throw providerFailure;
        }

        // Phase 3 (short DB transaction): finalize INITIATED state with authoritative provider order ID
        return txOps.execute(status -> {
            lockCollegeBooking(scope.collegeId(), reserved.bookingId());
            try {
                jdbc.sql("""
                        UPDATE payment_transactions
                        SET provider_order_id = ?, status = 'INITIATED'
                        WHERE id = ? AND college_id = ? AND status = 'PENDING'
                        """).params(order.orderId(), reserved.paymentId(), scope.collegeId()).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT, "Duplicate provider order reference returned.");
            }
            recordAttempt(reserved.paymentId(), reserved.bookingId(), reserved.attemptNumber(),
                    reserved.attemptNumber() > 1 ? "RETRY_INITIATED" : "INITIATED",
                    PaymentStatus.INITIATED, order.orderId(), null, actorId,
                    reserved.note() != null ? reserved.note() : "Payment order created in test mode.");
            auditCollege(scope.collegeId(), actorId, "COLLEGE_PAYMENT_INITIATED", "PAYMENT",
                    reserved.paymentId(), order.orderId());
            return hydratePayment(loadPaymentRowById(reserved.paymentId()), false);
        });
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentRecord verifyCollegePayment(long actorId, long paymentId, PaymentVerifyInput input) {
        CollegeScope scope = requireCollegeScope(actorId, true);
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
        if (input == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Payment verification payload is required.");
        }
        String orderId = requiredText(input.providerOrderId(), 120, "Provider order ID is required.");
        String providerPaymentId = requiredText(input.providerPaymentId(), 120, "Provider payment ID is required.");
        String signature = requiredText(input.providerSignature(), 256, "Provider signature is required.");

        long bookingId = findBookingIdForCollegePayment(scope.collegeId(), paymentId);
        // Canonical lock hierarchy: bookings -> payment_transactions
        BookingLock booking = lockCollegeBooking(scope.collegeId(), bookingId);
        PaymentLock tx = lockCollegePayment(scope.collegeId(), paymentId);

        if (!tx.providerOrderId().equals(orderId)) {
            throw new ResponseStatusException(BAD_REQUEST, "Provider order ID does not match this payment record.");
        }
        if (!paymentProvider.verifyCheckoutSignature(orderId, providerPaymentId, signature)) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid payment provider signature.");
        }
        if (tx.status() == PaymentStatus.SUCCEEDED) {
            if (providerPaymentId.equals(tx.providerPaymentId())) {
                return hydratePayment(loadPaymentRowById(paymentId), false);
            }
            throw new ResponseStatusException(CONFLICT, "Payment has already been verified under a different transaction.");
        }
        if (tx.status() != PaymentStatus.INITIATED) {
            throw new ResponseStatusException(CONFLICT, "Only initiated payments can be verified. Retry to start a new order.");
        }

        ProviderPayment fetched = paymentProvider.fetchPayment(providerPaymentId);
        if (!providerPaymentId.equals(fetched.paymentId()) || !tx.providerOrderId().equals(fetched.orderId())) {
            throw new ResponseStatusException(BAD_REQUEST, "Provider payment does not belong to this order.");
        }
        if (!tx.currency().equalsIgnoreCase(fetched.currency()) || tx.amountMinor() != fetched.amountMinor()) {
            throw new ResponseStatusException(CONFLICT, "Provider payment amount or currency does not match booking snapshot.");
        }
        if (!"captured".equalsIgnoreCase(fetched.status())) {
            throw new ResponseStatusException(CONFLICT,
                    "Payment has not been captured by the provider (status: " + fetched.status() + ").");
        }

        return settleVerifiedPayment(
                booking, tx, fetched.paymentId(), signature, actorId,
                "PROVIDER_VERIFIED", "Signature and Razorpay payment capture verified.");
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentRecord markCollegePaymentFailed(long actorId, long paymentId, String failureReason) {
        CollegeScope scope = requireCollegeScope(actorId, true);
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
        String reason = optionalMaxText(failureReason, 500, "Failure reason must be 500 characters or fewer.");
        if (reason == null) reason = "Payment cancelled or failed during checkout.";

        long bookingId = findBookingIdForCollegePayment(scope.collegeId(), paymentId);
        // Canonical lock hierarchy: bookings -> payment_transactions
        BookingLock booking = lockCollegeBooking(scope.collegeId(), bookingId);
        PaymentLock tx = lockCollegePayment(scope.collegeId(), paymentId);

        if (tx.status() == PaymentStatus.SUCCEEDED) {
            throw new ResponseStatusException(CONFLICT, "A settled payment cannot be marked failed.");
        }
        if (tx.status() == PaymentStatus.FAILED) {
            return hydratePayment(loadPaymentRowById(paymentId), false);
        }
        if (tx.status() != PaymentStatus.INITIATED) {
            throw new ResponseStatusException(CONFLICT, "Only initiated payments can be marked failed.");
        }

        // Verify with Razorpay before allowing failure so an existing/captured order cannot be bypassed
        PaymentRecord settledInstead = reconcileOrderBeforeFailureOrRetry(scope.collegeId(), booking, tx, actorId);
        if (settledInstead != null) {
            return settledInstead;
        }

        applyPaymentFailure(tx, null, reason, actorId, "MARKED_FAILED");
        return hydratePayment(loadPaymentRowById(paymentId), false);
    }

    @Override
    public PaymentRecord retryCollegePayment(long actorId, long paymentId, String acknowledgementNote) {
        CollegeScope scope = requireCollegeScope(actorId, true);
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }

        long bookingId = txOps.execute(status -> {
            long bid = findBookingIdForCollegePayment(scope.collegeId(), paymentId);
            BookingLock booking = lockCollegeBooking(scope.collegeId(), bid);
            PaymentLock previous = lockCollegePayment(scope.collegeId(), paymentId);
            if (previous.status() != PaymentStatus.FAILED) {
                throw new ResponseStatusException(CONFLICT, "Only FAILED payment attempts can be retried.");
            }
            PaymentRecord settledInstead = reconcileOrderBeforeFailureOrRetry(scope.collegeId(), booking, previous, actorId);
            if (settledInstead != null) {
                throw new ResponseStatusException(CONFLICT,
                        "Original payment order was already captured by the provider; retry blocked.");
            }
            return previous.bookingId();
        });
        return initiateCollegePayment(actorId, bookingId, acknowledgementNote);
    }

    // -------------------------------------------------------------------------
    // Industry Read-Only Operations
    // -------------------------------------------------------------------------

    @Override
    public PaymentPage listIndustryPayments(long actorId, PaymentFilters filters) {
        long industryId = requireIndustryScope(actorId);
        return queryPayments("pt.industry_id = ?", List.of(industryId), filters, false);
    }

    @Override
    public PaymentRecord getIndustryPayment(long actorId, long paymentId) {
        long industryId = requireIndustryScope(actorId);
        PaymentRow row = jdbc.sql(PAYMENT_SELECT + " WHERE pt.id = ? AND pt.industry_id = ?")
                .params(paymentId, industryId).query(PaymentService::paymentRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Payment record not found in this industry."));
        return hydratePayment(row, false);
    }

    @Override
    public BookingPaymentSummary getIndustryBookingPayment(long actorId, long bookingId) {
        long industryId = requireIndustryScope(actorId);
        BookingSummaryRow booking = jdbc.sql(BOOKING_PAYMENT_SELECT + " WHERE b.id = ? AND b.industry_id = ?")
                .params(bookingId, industryId).query(PaymentService::bookingSummaryRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this industry."));
        return buildBookingSummary(booking, false, false);
    }

    // -------------------------------------------------------------------------
    // Student Read-Only Operations
    // -------------------------------------------------------------------------

    @Override
    public PaymentPage listStudentPayments(long actorId, PaymentFilters filters) {
        requireStudentScope(actorId);
        return queryPayments(
                "EXISTS (SELECT 1 FROM booking_participants bp WHERE bp.booking_id = b.id AND bp.student_user_id = ?)",
                List.of(actorId), filters, true);
    }

    @Override
    public BookingPaymentSummary getStudentBookingPayment(long actorId, long bookingId) {
        requireStudentScope(actorId);
        BookingSummaryRow booking = jdbc.sql(BOOKING_PAYMENT_SELECT + """
                 WHERE b.id = ?
                   AND EXISTS (SELECT 1 FROM booking_participants bp
                               WHERE bp.booking_id = b.id AND bp.student_user_id = ?)
                """).params(bookingId, actorId).query(PaymentService::bookingSummaryRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found."));
        return buildBookingSummary(booking, true, false);
    }

    // -------------------------------------------------------------------------
    // Provider Webhook Processing
    // -------------------------------------------------------------------------

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WebhookProcessResult processRazorpayWebhook(String eventIdHeader, String signatureHeader, byte[] rawBody) {
        if (rawBody == null || rawBody.length == 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Webhook request body is required.");
        }
        if (!paymentProvider.verifyWebhookSignature(rawBody, signatureHeader)) {
            throw new ResponseStatusException(UNAUTHORIZED, "Invalid payment webhook signature.");
        }

        String rawText = new String(rawBody, StandardCharsets.UTF_8);
        String payloadSha256 = sha256Hex(rawBody);
        Map<String, Object> root = parseJsonMap(rawText);
        String eventType = optionalText(root.get("event"), 80);
        if (eventType == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Webhook event type is required.");
        }

        String eventId = clean(eventIdHeader);
        if (eventId == null) {
            eventId = "sha256:" + payloadSha256;
        }
        if (eventId.length() > 160) {
            throw new ResponseStatusException(BAD_REQUEST, "Webhook event identifier is invalid.");
        }

        WebhookPaymentPayload entity = extractWebhookEntity(root);
        String providerCode = paymentProvider.providerCode();

        try {
            jdbc.sql("""
                    INSERT INTO payment_webhook_events
                        (provider, event_id, event_type, payload_sha256, provider_order_id, provider_payment_id, processing_status)
                    VALUES (?, ?, ?, ?, ?, ?, 'PROCESSED')
                    """).params(
                    providerCode, eventId, eventType, payloadSha256,
                    entity.orderId(), entity.paymentId()).update();
        } catch (DuplicateKeyException duplicate) {
            return new WebhookProcessResult(eventId, eventType, "DUPLICATE_IGNORED",
                    null, null, null, null, false);
        }
        long webhookRowId = lastInsertedId();

        if (entity.orderId() == null) {
            markWebhookStatus(webhookRowId, "UNMATCHED");
            return new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                    null, null, null, null, false);
        }

        OrderLookup lookup = jdbc.sql("""
                SELECT id, booking_id, college_id
                FROM payment_transactions
                WHERE provider_order_id = ?
                """).param(entity.orderId())
                .query((r, n) -> new OrderLookup(r.getLong("id"), r.getLong("booking_id"), r.getLong("college_id")))
                .optional().orElse(null);
        if (lookup == null) {
            if (!"BOOKING".equalsIgnoreCase(entity.referenceType())) {
                Optional<WebhookProcessResult> subResult = subscriptionWebhookRouter.handleSubscriptionWebhook(
                        eventId, eventType,
                        new WebhookEntityPayload(entity.paymentId(), entity.orderId(), entity.amountMinor(),
                                entity.currency(), entity.status(), entity.errorDescription(), entity.referenceType()));
                if (subResult.isPresent()) {
                    markWebhookStatus(webhookRowId, subResult.get().processingStatus());
                    return subResult.get();
                }
            }
            markWebhookStatus(webhookRowId, "UNMATCHED");
            return new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                    null, null, null, null, false);
        }

        if ("SUBSCRIPTION".equalsIgnoreCase(entity.referenceType())) {
            markWebhookStatus(webhookRowId, "UNMATCHED");
            return new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                    lookup.paymentId(), lookup.bookingId(), null, null, false);
        }

        // Canonical lock hierarchy: bookings -> payment_transactions
        BookingLock booking = lockCollegeBooking(lookup.collegeId(), lookup.bookingId());
        PaymentLock tx = lockCollegePayment(lookup.collegeId(), lookup.paymentId());

        if ("payment.captured".equals(eventType)) {
            if (entity.paymentId() == null || entity.amountMinor() == null || entity.currency() == null
                    || !tx.currency().equalsIgnoreCase(entity.currency())
                    || tx.amountMinor() != entity.amountMinor()
                    || !"captured".equalsIgnoreCase(entity.status())) {
                markWebhookStatus(webhookRowId, "UNMATCHED");
                return new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                        tx.id(), tx.bookingId(), tx.status(), booking.bookingStatus(), false);
            }
            if (tx.status() == PaymentStatus.SUCCEEDED && entity.paymentId().equals(tx.providerPaymentId())) {
                markWebhookStatus(webhookRowId, "DUPLICATE_IGNORED");
                return new WebhookProcessResult(eventId, eventType, "DUPLICATE_IGNORED",
                        tx.id(), tx.bookingId(), tx.status(), booking.bookingStatus(), false);
            }
            PaymentRecord settled = settleVerifiedPayment(
                    booking, tx, entity.paymentId(), null, null,
                    "WEBHOOK_CAPTURED", "Settled via verified Razorpay webhook event " + eventId + ".");
            String statusLabel = settled.reconciliationRequired() ? "RECONCILIATION_FLAGGED" : "PROCESSED";
            markWebhookStatus(webhookRowId, statusLabel);
            return new WebhookProcessResult(eventId, eventType, statusLabel,
                    settled.id(), settled.bookingId(), settled.paymentStatus(),
                    settled.bookingStatus(), settled.reconciliationRequired());
        }

        if ("payment.failed".equals(eventType)) {
            if (tx.status() == PaymentStatus.SUCCEEDED) {
                markWebhookStatus(webhookRowId, "DUPLICATE_IGNORED");
                return new WebhookProcessResult(eventId, eventType, "DUPLICATE_IGNORED",
                        tx.id(), tx.bookingId(), tx.status(), booking.bookingStatus(), false);
            }
            if (tx.status() == PaymentStatus.INITIATED) {
                String failure = entity.errorDescription() != null
                        ? entity.errorDescription() : "Payment failed as reported by webhook.";
                applyPaymentFailure(tx, entity.paymentId(), failure, null, "WEBHOOK_FAILED");
            }
            markWebhookStatus(webhookRowId, "PROCESSED");
            PaymentRow updated = loadPaymentRowById(tx.id());
            return new WebhookProcessResult(eventId, eventType, "PROCESSED",
                    updated.id(), updated.bookingId(), updated.paymentStatus(),
                    updated.bookingStatus(), updated.reconciliationRequired());
        }

        markWebhookStatus(webhookRowId, "UNMATCHED");
        return new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                tx.id(), tx.bookingId(), tx.status(), booking.bookingStatus(), false);
    }

    // -------------------------------------------------------------------------
    // Transactional Helpers & Reconciliation
    // -------------------------------------------------------------------------

    private PaymentRecord reconcileOrderBeforeFailureOrRetry(long collegeId, PaymentLock tx, long actorId) {
        return txOps.execute(status -> {
            BookingLock booking = lockCollegeBooking(collegeId, tx.bookingId());
            PaymentLock lockedTx = lockCollegePayment(collegeId, tx.id());
            return reconcileOrderBeforeFailureOrRetry(collegeId, booking, lockedTx, actorId);
        });
    }

    private PaymentRecord reconcileOrderBeforeFailureOrRetry(
            long collegeId, BookingLock booking, PaymentLock tx, long actorId) {
        ProviderOrder order = paymentProvider.fetchOrder(tx.providerOrderId());
        List<ProviderPayment> payments = paymentProvider.fetchOrderPayments(tx.providerOrderId());

        ProviderPayment captured = payments.stream()
                .filter(p -> "captured".equalsIgnoreCase(p.status())
                        && tx.providerOrderId().equals(p.orderId())
                        && tx.currency().equalsIgnoreCase(p.currency())
                        && tx.amountMinor() == p.amountMinor())
                .findFirst().orElse(null);
        if (captured != null) {
            return settleVerifiedPayment(
                    booking, tx, captured.paymentId(), null, actorId,
                    "PROVIDER_VERIFIED",
                    "Recovered verified captured payment from provider order check.");
        }

        boolean hasActiveAttempt = "paid".equalsIgnoreCase(order.status())
                || payments.stream().anyMatch(p ->
                        "authorized".equalsIgnoreCase(p.status())
                        || "created".equalsIgnoreCase(p.status()));
        if (hasActiveAttempt) {
            throw new ResponseStatusException(CONFLICT,
                    "Original provider order already has a paid, authorized, or in-progress payment and cannot be retried.");
        }
        return null;
    }

    private PaymentRecord settleVerifiedPayment(
            BookingLock booking, PaymentLock tx, String providerPaymentId, String providerSignature,
            Long actorId, String eventType, String attemptDetails) {
        long existingOtherSettled = jdbc.sql("""
                SELECT COUNT(*) FROM payment_transactions
                WHERE booking_id = ? AND id <> ? AND status = 'SUCCEEDED'
                """).params(booking.id(), tx.id()).query(Long.class).single();

        if (booking.bookingStatus() == BookingStatus.APPROVED && existingOtherSettled == 0) {
            try {
                jdbc.sql("""
                        UPDATE payment_transactions
                        SET status = 'SUCCEEDED', provider_payment_id = ?, provider_signature = ?,
                            verified_at = UTC_TIMESTAMP(6), settled_at = UTC_TIMESTAMP(6)
                        WHERE id = ?
                        """).params(providerPaymentId, providerSignature, tx.id()).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT, "This provider payment reference is already recorded.");
            }
            Long historyActorId = actorId != null ? actorId : tx.initiatedByUserId();
            jdbc.sql("""
                    UPDATE bookings
                    SET payment_status = 'SUCCEEDED', booking_status = 'CONFIRMED',
                        decision_by_user_id = ?, decision_reason = ?, decision_at = UTC_TIMESTAMP(6)
                    WHERE id = ?
                    """).params(historyActorId, "Confirmed after verified payment settlement.", booking.id()).update();
            recordAttempt(tx.id(), booking.id(), tx.attemptNumber(), eventType, PaymentStatus.SUCCEEDED,
                    tx.providerOrderId(), providerPaymentId, actorId, attemptDetails);
            jdbc.sql("""
                    INSERT INTO booking_status_history (booking_id, actor_id, from_status, to_status, reason)
                    VALUES (?, ?, 'APPROVED', 'CONFIRMED', ?)
                    """).params(booking.id(), historyActorId, "Confirmed after verified payment settlement.").update();
            auditCollege(tx.collegeId(), actorId, "COLLEGE_PAYMENT_SETTLED", "PAYMENT", tx.id(), providerPaymentId);
            notifications.emit(tx.initiatedByUserId(), "pay-ok-" + tx.id(), NotificationType.PAYMENT_UPDATE,
                    "Payment verified: " + booking.bookingReference(),
                    "Payment settlement succeeded for booking " + booking.bookingReference() + ".",
                    "/college/payments", "View Payments");
            List<Long> students = jdbc.sql("SELECT DISTINCT student_user_id FROM booking_participants WHERE booking_id = ? AND is_active = TRUE")
                    .param(booking.id()).query(Long.class).list();
            notifications.emitToUsers(students, "bk-paid-conf-" + booking.id(), NotificationType.BOOKING_CONFIRMATION,
                    "Booking confirmed after payment",
                    "Booking " + booking.bookingReference() + " is now confirmed.",
                    "/student/bookings", "View Bookings");
            List<Long> indAdmins = jdbc.sql("""
                    SELECT a.user_id FROM account_registrations a
                    JOIN users u ON u.id = a.user_id AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    JOIN user_roles ur ON ur.user_id = a.user_id
                    JOIN roles r ON r.id = ur.role_id AND r.code = 'INDUSTRY_ADMIN'
                    WHERE a.organization_id = ? AND a.verified_at IS NOT NULL
                    """).param(booking.industryId()).query(Long.class).list();
            notifications.emitToUsers(indAdmins, "ind-pay-ok-" + tx.id(), NotificationType.PAYMENT_UPDATE,
                    "Booking payment settled: " + booking.bookingReference(),
                    "Paid booking " + booking.bookingReference() + " is now confirmed.",
                    "/industry/bookings", "View Bookings");
            return hydratePayment(loadPaymentRowById(tx.id()), false);
        }

        // Either duplicate late capture after another payment settled OR payment arrived after CANCELLED/REJECTED/EXPIRED:
        // preserve verified payment evidence & flag reconciliation without altering booking status or adding seats.
        String reason = existingOtherSettled > 0
                ? "Duplicate payment captured for an earlier attempt after another transaction settled."
                : "Verified payment captured after booking reached " + booking.bookingStatus().name() + " state.";
        try {
            jdbc.sql("""
                    UPDATE payment_transactions
                    SET status = 'SUCCEEDED', provider_payment_id = ?, provider_signature = ?,
                        reconciliation_required = TRUE, reconciliation_reason = ?,
                        verified_at = UTC_TIMESTAMP(6), settled_at = UTC_TIMESTAMP(6)
                    WHERE id = ?
                    """).params(providerPaymentId, providerSignature, reason, tx.id()).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "This provider payment reference is already recorded.");
        }
        if (booking.paymentStatus() != PaymentStatus.SUCCEEDED) {
            jdbc.sql("UPDATE bookings SET payment_status = 'SUCCEEDED' WHERE id = ?").param(booking.id()).update();
        }
        recordAttempt(tx.id(), booking.id(), tx.attemptNumber(), "RECONCILIATION_FLAGGED", PaymentStatus.SUCCEEDED,
                tx.providerOrderId(), providerPaymentId, actorId, reason);
        auditCollege(tx.collegeId(), actorId, "COLLEGE_PAYMENT_RECONCILIATION", "PAYMENT", tx.id(), reason);
        return hydratePayment(loadPaymentRowById(tx.id()), false);
    }

    private void applyPaymentFailure(
            PaymentLock tx, String providerPaymentId, String failureReason, Long actorId, String eventType) {
        jdbc.sql("""
                UPDATE payment_transactions
                SET status = 'FAILED', provider_payment_id = COALESCE(provider_payment_id, ?), failure_reason = ?
                WHERE id = ?
                """).params(providerPaymentId, failureReason, tx.id()).update();
        jdbc.sql("""
                UPDATE bookings
                SET payment_status = 'FAILED'
                WHERE id = ? AND booking_status = 'APPROVED' AND payment_status = 'INITIATED'
                """).param(tx.bookingId()).update();
        recordAttempt(tx.id(), tx.bookingId(), tx.attemptNumber(), eventType, PaymentStatus.FAILED,
                tx.providerOrderId(), providerPaymentId, actorId, failureReason);
        if (actorId != null) {
            auditCollege(tx.collegeId(), actorId, "COLLEGE_PAYMENT_FAILED", "PAYMENT", tx.id(), failureReason);
        }
        notifications.emit(tx.initiatedByUserId(), "pay-fail-" + tx.id(), NotificationType.PAYMENT_UPDATE,
                "Payment attempt failed",
                "Payment for booking #" + tx.bookingId() + " did not complete: " + failureReason,
                "/college/payments", "Retry Payment");
    }

    private long findBookingIdForCollegePayment(long collegeId, long paymentId) {
        return jdbc.sql("SELECT booking_id FROM payment_transactions WHERE id = ? AND college_id = ?")
                .params(paymentId, collegeId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Payment record not found in this college."));
    }

    private BookingLock lockCollegeBooking(long collegeId, long bookingId) {
        return jdbc.sql("""
                SELECT id, booking_reference, industry_id, college_id, pricing_type,
                       total_amount, currency, booking_status, payment_status
                FROM bookings
                WHERE id = ? AND college_id = ? FOR UPDATE
                """).params(bookingId, collegeId).query(PaymentService::bookingLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this college."));
    }

    private PaymentLock lockCollegePayment(long collegeId, long paymentId) {
        return jdbc.sql("""
                SELECT id, booking_id, college_id, industry_id, initiated_by_user_id, provider_order_id,
                       provider_payment_id, amount_minor, currency, status, attempt_number
                FROM payment_transactions
                WHERE id = ? AND college_id = ? FOR UPDATE
                """).params(paymentId, collegeId).query(PaymentService::paymentLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Payment record not found in this college."));
    }

    private PaymentPage queryPayments(
            String basePredicate, List<Object> baseParams, PaymentFilters filters, boolean studentRedacted) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String status = parseEnumFilter(filters.status(), PaymentStatus.class, "payment status");

        StringBuilder where = new StringBuilder(" WHERE ").append(basePredicate);
        List<Object> params = new ArrayList<>(baseParams);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(pt.payment_reference) LIKE LOWER(?) OR LOWER(b.booking_reference) LIKE LOWER(?) OR LOWER(opp.title) LIKE LOWER(?) OR LOWER(pt.provider_order_id) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!status.isEmpty()) {
            where.append(" AND pt.status = ?");
            params.add(status);
        }

        String countSql = """
                SELECT COUNT(*)
                FROM payment_transactions pt
                JOIN bookings b ON b.id = pt.booking_id
                JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                """ + where;
        long total = jdbc.sql(countSql).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<PaymentRecord> items = jdbc.sql(PAYMENT_SELECT + where + " ORDER BY pt.created_at DESC, pt.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(PaymentService::paymentRow).list()
                .stream().map(row -> hydratePayment(row, studentRedacted)).toList();
        return new PaymentPage(items, total, page, size);
    }

    private BookingPaymentSummary buildBookingSummary(
            BookingSummaryRow booking, boolean studentRedacted, boolean callerCanInitiatePayment) {
        PaymentRow latestRow = jdbc.sql(PAYMENT_SELECT + " WHERE pt.booking_id = ? ORDER BY pt.attempt_number DESC, pt.id DESC LIMIT 1")
                .param(booking.bookingId()).query(PaymentService::paymentRow).optional().orElse(null);
        PaymentRecord latest = latestRow == null ? null : hydratePayment(latestRow, studentRedacted);
        boolean allowed = callerCanInitiatePayment
                && booking.pricingType() == PricingType.PAID
                && booking.totalAmount().compareTo(BigDecimal.ZERO) > 0
                && booking.bookingStatus() == BookingStatus.APPROVED
                && (booking.paymentStatus() == PaymentStatus.PENDING || booking.paymentStatus() == PaymentStatus.FAILED);
        return new BookingPaymentSummary(
                booking.bookingId(),
                booking.bookingReference(),
                booking.opportunityTitle(),
                booking.pricingType(),
                booking.participantCount(),
                booking.perParticipantFee(),
                booking.totalAmount(),
                booking.totalAmount().compareTo(BigDecimal.ZERO) > 0 ? toMinorUnits(booking.totalAmount()) : 0L,
                booking.currency(),
                booking.bookingStatus(),
                booking.paymentStatus(),
                allowed,
                paymentProvider.isConfigured(),
                latest);
    }

    private PaymentRow loadPaymentRowById(long paymentId) {
        return jdbc.sql(PAYMENT_SELECT + " WHERE pt.id = ?").param(paymentId)
                .query(PaymentService::paymentRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Payment record not found."));
    }

    private PaymentRecord hydratePayment(PaymentRow row, boolean studentRedacted) {
        List<PaymentAttemptEntry> attempts = studentRedacted ? List.of() : jdbc.sql("""
                SELECT id, attempt_number, event_type, status, provider_order_id, provider_payment_id,
                       details, DATE_FORMAT(occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM payment_attempts
                WHERE payment_transaction_id = ?
                ORDER BY id ASC
                """).param(row.id()).query(PaymentService::attemptRow).list();

        String transactionRef = row.providerPaymentId() != null ? row.providerPaymentId() : row.paymentReference();
        return new PaymentRecord(
                row.id(),
                row.paymentReference(),
                row.bookingId(),
                row.bookingReference(),
                row.opportunityTitle(),
                row.industryId(),
                row.industryName(),
                row.collegeId(),
                row.collegeName(),
                row.participantCount(),
                row.perParticipantFee(),
                row.totalAmount(),
                row.amountMinor(),
                row.currency(),
                row.bookingStatus(),
                row.paymentStatus(),
                row.provider(),
                studentRedacted ? null : (paymentProvider.isConfigured() ? paymentProvider.publicKeyId() : null),
                studentRedacted ? null : row.providerOrderId(),
                studentRedacted ? null : row.providerPaymentId(),
                studentRedacted ? row.paymentReference() : transactionRef,
                row.attemptNumber(),
                studentRedacted ? null : row.acknowledgementNote(),
                row.failureReason(),
                row.reconciliationRequired(),
                row.reconciliationReason(),
                true,
                studentRedacted ? null : row.initiatedByName(),
                row.verifiedAt(),
                row.settledAt(),
                row.createdAt(),
                row.updatedAt(),
                attempts);
    }

    private void recordAttempt(
            long paymentId, long bookingId, int attemptNumber, String eventType, PaymentStatus status,
            String orderId, String paymentRefId, Long actorId, String details) {
        jdbc.sql("""
                INSERT INTO payment_attempts
                    (payment_transaction_id, booking_id, attempt_number, event_type, status,
                     provider_order_id, provider_payment_id, actor_id, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(paymentId, bookingId, attemptNumber, eventType, status.name(),
                orderId, paymentRefId, actorId, clean(details)).update();
    }

    private void auditCollege(long collegeId, Long actorId, String action, String targetType, long targetId, String details) {
        if (actorId == null) return;
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(collegeId, actorId, action, targetType, targetId, clean(details)).update();
    }

    private void markWebhookStatus(long webhookId, String status) {
        jdbc.sql("UPDATE payment_webhook_events SET processing_status = ? WHERE id = ?")
                .params(status, webhookId).update();
    }

    private long requireStudentScope(long actorId) {
        return jdbc.sql("""
                SELECT a.organization_id
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(actorId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private CollegeScope requireCollegeScope(long actorId, boolean adminOnly) {
        List<CollegeRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS college_id, r.code,
                       CASE WHEN d.is_active = TRUE THEN f.department_id ELSE NULL END AS department_id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators f
                    ON f.user_id = u.id AND f.college_id = o.id AND f.is_active = TRUE
                LEFT JOIN college_departments d
                    ON d.id = f.department_id AND d.college_id = o.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND d.is_active = TRUE))
                """).param(actorId).query((row, n) -> new CollegeRoleRow(
                row.getLong("college_id"), row.getString("code"), row.getObject("department_id", Long.class))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        var admin = rows.stream().filter(r -> "COLLEGE_ADMIN".equals(r.code())).findFirst().orElse(null);
        if (admin != null) return new CollegeScope(admin.collegeId(), null);
        if (adminOnly) throw new ResponseStatusException(FORBIDDEN, "Only college administrators may manage payments.");
        var coordinator = rows.stream().filter(r -> "FACULTY_COORDINATOR".equals(r.code())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (coordinator.departmentId() == null) throw new ResponseStatusException(FORBIDDEN);
        return new CollegeScope(coordinator.collegeId(), coordinator.departmentId());
    }

    private long requireIndustryScope(long actorId) {
        return jdbc.sql("""
                SELECT a.organization_id AS industry_id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff s ON s.industry_id = o.id AND s.user_id = u.id
                    AND s.role_code = r.code AND s.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'INDUSTRY_ADMIN'
                         OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND s.user_id IS NOT NULL))
                GROUP BY a.organization_id
                """).param(actorId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static long toMinorUnits(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
    }

    private static String generatePaymentReference() {
        return "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private static Map<String, Object> parseJsonMap(String rawBody) {
        try {
            return JsonParserFactory.getJsonParser().parseMap(rawBody);
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid webhook JSON payload.");
        }
    }

    @SuppressWarnings("unchecked")
    private static WebhookPaymentPayload extractWebhookEntity(Map<String, Object> root) {
        Object payloadObj = root.get("payload");
        if (!(payloadObj instanceof Map<?, ?> payloadMap)) {
            return new WebhookPaymentPayload(null, null, null, null, null, null, null);
        }
        Object paymentObj = payloadMap.get("payment");
        if (!(paymentObj instanceof Map<?, ?> paymentMap)) {
            return new WebhookPaymentPayload(null, null, null, null, null, null, null);
        }
        Object entityObj = paymentMap.get("entity");
        if (!(entityObj instanceof Map<?, ?> entityMap)) {
            return new WebhookPaymentPayload(null, null, null, null, null, null, null);
        }
        Map<String, Object> entity = (Map<String, Object>) entityMap;
        String referenceType = null;
        if (entity.get("notes") instanceof Map<?, ?> notesMap) {
            referenceType = optionalText(notesMap.get("referenceType"), 32);
        }
        return new WebhookPaymentPayload(
                optionalText(entity.get("id"), 120),
                optionalText(entity.get("order_id"), 120),
                longField(entity.get("amount")),
                optionalText(entity.get("currency"), 8),
                optionalText(entity.get("status"), 32),
                optionalText(entity.get("error_description"), 500),
                referenceType);
    }

    private static Long longField(Object value) {
        if (value instanceof Number num) return num.longValue();
        if (value instanceof String str && !str.isBlank()) {
            try {
                return Long.parseLong(str.strip());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String sha256Hex(byte[] value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable.", error);
        }
    }

    private static String requiredText(String raw, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned == null || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
    }

    private static String optionalText(Object raw, int max) {
        if (raw == null) return null;
        String cleaned = clean(String.valueOf(raw));
        if (cleaned == null) return null;
        return cleaned.length() > max ? cleaned.substring(0, max) : cleaned;
    }

    private static String optionalMaxText(String raw, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned != null && cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
    }

    private static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return "";
        try {
            return Enum.valueOf(enumType, cleaned.toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String normalizedSearch(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private static PaymentRow paymentRow(ResultSet row, int ignored) throws SQLException {
        return new PaymentRow(
                row.getLong("id"),
                row.getString("payment_reference"),
                row.getLong("booking_id"),
                row.getString("booking_reference"),
                row.getString("opportunity_title"),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getLong("college_id"),
                row.getString("college_name"),
                row.getInt("participant_count"),
                row.getBigDecimal("per_participant_fee"),
                row.getBigDecimal("total_amount"),
                row.getLong("amount_minor"),
                row.getString("currency"),
                BookingStatus.valueOf(row.getString("booking_status")),
                PaymentStatus.valueOf(row.getString("payment_status")),
                row.getString("provider"),
                row.getString("provider_order_id"),
                row.getString("provider_payment_id"),
                row.getInt("attempt_number"),
                row.getString("acknowledgement_note"),
                row.getString("failure_reason"),
                row.getBoolean("reconciliation_required"),
                row.getString("reconciliation_reason"),
                row.getString("initiated_by_name"),
                row.getString("verified_at"),
                row.getString("settled_at"),
                row.getString("created_at"),
                row.getString("updated_at"));
    }

    private static PaymentAttemptEntry attemptRow(ResultSet row, int ignored) throws SQLException {
        return new PaymentAttemptEntry(
                row.getLong("id"),
                row.getInt("attempt_number"),
                row.getString("event_type"),
                PaymentStatus.valueOf(row.getString("status")),
                row.getString("provider_order_id"),
                row.getString("provider_payment_id"),
                row.getString("details"),
                row.getString("occurred_at"));
    }

    private static BookingSummaryRow bookingSummaryRow(ResultSet row, int ignored) throws SQLException {
        return new BookingSummaryRow(
                row.getLong("booking_id"),
                row.getString("booking_reference"),
                row.getString("opportunity_title"),
                PricingType.valueOf(row.getString("pricing_type")),
                row.getInt("participant_count"),
                row.getBigDecimal("per_participant_fee"),
                row.getBigDecimal("total_amount"),
                row.getString("currency"),
                BookingStatus.valueOf(row.getString("booking_status")),
                PaymentStatus.valueOf(row.getString("payment_status")));
    }

    private static BookingLock bookingLockRow(ResultSet row, int ignored) throws SQLException {
        return new BookingLock(
                row.getLong("id"),
                row.getString("booking_reference"),
                row.getLong("industry_id"),
                row.getLong("college_id"),
                PricingType.valueOf(row.getString("pricing_type")),
                row.getBigDecimal("total_amount"),
                row.getString("currency"),
                BookingStatus.valueOf(row.getString("booking_status")),
                PaymentStatus.valueOf(row.getString("payment_status")));
    }

    private static PaymentLock paymentLockRow(ResultSet row, int ignored) throws SQLException {
        return new PaymentLock(
                row.getLong("id"),
                row.getLong("booking_id"),
                row.getLong("college_id"),
                row.getLong("industry_id"),
                row.getLong("initiated_by_user_id"),
                row.getString("provider_order_id"),
                row.getString("provider_payment_id"),
                row.getLong("amount_minor"),
                row.getString("currency"),
                PaymentStatus.valueOf(row.getString("status")),
                row.getInt("attempt_number"));
    }

    private record CollegeScope(long collegeId, Long departmentId) {}
    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}
    private record OrderLookup(long paymentId, long bookingId, long collegeId) {}
    private record PendingInitiation(
            long paymentId, long bookingId, String bookingReference, PaymentStatus priorBookingPaymentStatus,
            long amountMinor, String currency, String receipt, int attemptNumber, String note) {}
    private record BookingLock(
            long id, String bookingReference, long industryId, long collegeId, PricingType pricingType,
            BigDecimal totalAmount, String currency, BookingStatus bookingStatus, PaymentStatus paymentStatus) {}
    private record BookingSummaryRow(
            long bookingId, String bookingReference, String opportunityTitle, PricingType pricingType,
            int participantCount, BigDecimal perParticipantFee, BigDecimal totalAmount, String currency,
            BookingStatus bookingStatus, PaymentStatus paymentStatus) {}
    private record PaymentLock(
            long id, long bookingId, long collegeId, long industryId, long initiatedByUserId,
            String providerOrderId, String providerPaymentId,
            long amountMinor, String currency, PaymentStatus status, int attemptNumber) {}
    private record PaymentRow(
            long id, String paymentReference, long bookingId, String bookingReference, String opportunityTitle,
            long industryId, String industryName, long collegeId, String collegeName, int participantCount,
            BigDecimal perParticipantFee, BigDecimal totalAmount, long amountMinor, String currency,
            BookingStatus bookingStatus, PaymentStatus paymentStatus, String provider,
            String providerOrderId, String providerPaymentId, int attemptNumber, String acknowledgementNote,
            String failureReason, boolean reconciliationRequired, String reconciliationReason,
            String initiatedByName, String verifiedAt, String settledAt, String createdAt, String updatedAt) {}
    private record WebhookPaymentPayload(
            String paymentId, String orderId, Long amountMinor, String currency, String status,
            String errorDescription, String referenceType) {}
}
