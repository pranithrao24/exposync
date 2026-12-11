package com.exposync.subscription;

import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.payment.PaymentModels.WebhookProcessResult;
import com.exposync.payment.PaymentProvider;
import com.exposync.payment.PaymentProvider.ProviderOrder;
import com.exposync.payment.PaymentProvider.ProviderPayment;
import com.exposync.payment.SubscriptionWebhookRouter;
import com.exposync.subscription.SubscriptionModels.*;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class SubscriptionService implements SubscriptionOperations, SubscriptionWebhookRouter {
    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    private static final String FREE_INITIAL_POLICY =
            "ExpoSync grants documented free initial workflow access for verified colleges and industries. "
                    + "Subscription plans record demonstration tiers and quota visibility without blocking existing workflows.";

    private static final String SUB_SELECT = """
            SELECT os.id, os.subscription_reference, os.organization_id, o.name AS organization_name,
                   os.organization_kind, os.plan_id, os.plan_code_snapshot, os.plan_name_snapshot,
                   os.price_amount_snapshot, os.currency_snapshot, os.billing_interval_snapshot,
                   os.duration_months_snapshot, os.free_tier_snapshot,
                   os.max_opportunities_snapshot, os.max_bookings_per_month_snapshot, os.max_staff_seats_snapshot,
                   os.status,
                   DATE_FORMAT(os.starts_at, '%Y-%m-%dT%H:%i:%sZ') AS starts_at,
                   DATE_FORMAT(os.expires_at, '%Y-%m-%dT%H:%i:%sZ') AS expires_at,
                   DATE_FORMAT(os.cancelled_at, '%Y-%m-%dT%H:%i:%sZ') AS cancelled_at,
                   os.renewal_of_subscription_id,
                   DATE_FORMAT(os.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   (SELECT st.payment_reference FROM subscription_transactions st
                    WHERE st.subscription_id = os.id ORDER BY st.attempt_number DESC, st.id DESC LIMIT 1) AS latest_payment_reference,
                   (SELECT st.status FROM subscription_transactions st
                    WHERE st.subscription_id = os.id ORDER BY st.attempt_number DESC, st.id DESC LIMIT 1) AS latest_payment_status
            FROM organization_subscriptions os
            JOIN organizations o ON o.id = os.organization_id
            """;

    private static final String SUB_TX_SELECT = """
            SELECT st.id, st.payment_reference, st.subscription_id, os.subscription_reference,
                   st.organization_id, o.name AS organization_name, os.organization_kind,
                   os.plan_name_snapshot AS plan_name, st.amount, st.amount_minor, st.currency,
                   os.status AS subscription_status, st.status AS payment_status,
                   st.provider, st.provider_order_id, st.provider_payment_id, st.attempt_number,
                   st.failure_reason, st.reconciliation_required, st.reconciliation_reason,
                   COALESCE(reg.display_name, u.email_normalized) AS initiated_by_name,
                   DATE_FORMAT(st.verified_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at,
                   DATE_FORMAT(st.settled_at, '%Y-%m-%dT%H:%i:%sZ') AS settled_at,
                   DATE_FORMAT(st.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(st.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM subscription_transactions st
            JOIN organization_subscriptions os ON os.id = st.subscription_id
            JOIN organizations o ON o.id = st.organization_id
            JOIN users u ON u.id = st.initiated_by_user_id
            LEFT JOIN account_registrations reg ON reg.user_id = st.initiated_by_user_id
            """;

    private final JdbcClient jdbc;
    private final PaymentProvider paymentProvider;
    private final TransactionOperations txOps;
    private final NotificationEventSink notifications;
    private final Clock clock;

    @Autowired
    public SubscriptionService(
            JdbcClient jdbc,
            PaymentProvider paymentProvider,
            PlatformTransactionManager transactionManager,
            NotificationEventSink notifications) {
        this(jdbc, paymentProvider, transactionManager, notifications, Clock.systemUTC());
    }

    SubscriptionService(
            JdbcClient jdbc,
            PaymentProvider paymentProvider,
            PlatformTransactionManager transactionManager,
            NotificationEventSink notifications,
            Clock clock) {
        this.jdbc = jdbc;
        this.paymentProvider = paymentProvider;
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.txOps = template;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    SubscriptionService(JdbcClient jdbc, PaymentProvider paymentProvider) {
        this(jdbc, paymentProvider, Clock.systemUTC());
    }

    SubscriptionService(JdbcClient jdbc, PaymentProvider paymentProvider, Clock clock) {
        this.jdbc = jdbc;
        this.paymentProvider = paymentProvider;
        this.txOps = TransactionOperations.withoutTransaction();
        this.notifications = NotificationEventSink.NOOP;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    // -------------------------------------------------------------------------
    // Platform Admin Plan Management
    // -------------------------------------------------------------------------

    @Override
    public List<SubscriptionPlanRecord> listAdminPlans(String audience, Boolean activeOnly) {
        PlanAudience parsedAudience = null;
        if (audience != null && !audience.isBlank()) {
            try {
                parsedAudience = PlanAudience.valueOf(audience.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(BAD_REQUEST, "Unsupported subscription plan audience filter.");
            }
        }
        StringBuilder sql = new StringBuilder("""
                SELECT id, code, name, description, audience, price_amount, currency, billing_interval,
                       duration_months, free_tier, trial_days, max_opportunities, max_bookings_per_month,
                       max_staff_seats, is_active,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
                FROM subscription_plans WHERE 1=1
                """);
        List<Object> params = new ArrayList<>();
        if (parsedAudience != null) {
            sql.append(" AND audience = ?");
            params.add(parsedAudience.name());
        }
        if (activeOnly != null) {
            sql.append(" AND is_active = ?");
            params.add(activeOnly);
        }
        sql.append(" ORDER BY free_tier DESC, price_amount ASC, id ASC");
        var spec = jdbc.sql(sql.toString());
        for (Object p : params) spec = spec.param(p);
        List<PlanRow> rows = spec.query(SubscriptionService::planRow).list();
        return hydratePlans(rows);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionPlanRecord createAdminPlan(long actorId, CreatePlanInput input) {
        if (input == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Subscription plan details are required.");
        }
        String code = normalizePlanCode(input.code());
        PlanValidated validated = validatePlanFields(
                input.name(), input.description(), input.audience(), input.priceAmount(), input.currency(),
                input.billingInterval(), input.durationMonths(), input.freeTier(), input.trialDays(),
                input.maxOpportunities(), input.maxBookingsPerMonth(), input.maxStaffSeats(), input.features());
        Timestamp now = Timestamp.from(clock.instant());
        try {
            jdbc.sql("""
                    INSERT INTO subscription_plans
                        (code, name, description, audience, price_amount, currency, billing_interval,
                         duration_months, free_tier, trial_days, max_opportunities, max_bookings_per_month,
                         max_staff_seats, is_active, created_by, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?)
                    """).params(
                    code, validated.name(), validated.description(), validated.audience().name(),
                    validated.priceAmount(), validated.currency(), validated.billingInterval().name(),
                    validated.durationMonths(), validated.freeTier(), validated.trialDays(),
                    validated.maxOpportunities(), validated.maxBookingsPerMonth(), validated.maxStaffSeats(),
                    actorId, now, now).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "Subscription plan code already exists.");
        }
        long planId = lastInsertedId();
        replacePlanFeatures(planId, validated.features());
        recordAdminAudit(actorId, "SUBSCRIPTION_PLAN_CREATED", "SUBSCRIPTION_PLAN", planId, "SUCCESS", code);
        return loadPlanRecord(planId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionPlanRecord updateAdminPlan(long actorId, long planId, UpdatePlanInput input) {
        if (input == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Subscription plan update payload is required.");
        }
        PlanRow existing = lockPlan(planId);
        PlanValidated validated = validatePlanFields(
                input.name(), input.description(), input.audience(), input.priceAmount(), input.currency(),
                input.billingInterval(), input.durationMonths(), input.freeTier(), input.trialDays(),
                input.maxOpportunities(), input.maxBookingsPerMonth(), input.maxStaffSeats(), input.features());
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                UPDATE subscription_plans
                SET name = ?, description = ?, audience = ?, price_amount = ?, currency = ?,
                    billing_interval = ?, duration_months = ?, free_tier = ?, trial_days = ?,
                    max_opportunities = ?, max_bookings_per_month = ?, max_staff_seats = ?, updated_at = ?
                WHERE id = ?
                """).params(
                validated.name(), validated.description(), validated.audience().name(),
                validated.priceAmount(), validated.currency(), validated.billingInterval().name(),
                validated.durationMonths(), validated.freeTier(), validated.trialDays(),
                validated.maxOpportunities(), validated.maxBookingsPerMonth(), validated.maxStaffSeats(),
                now, existing.id()).update();
        replacePlanFeatures(existing.id(), validated.features());
        recordAdminAudit(actorId, "SUBSCRIPTION_PLAN_UPDATED", "SUBSCRIPTION_PLAN", existing.id(),
                "SUCCESS", existing.code());
        return loadPlanRecord(existing.id());
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionPlanRecord setAdminPlanActive(long actorId, long planId, boolean active, String reason) {
        PlanRow existing = lockPlan(planId);
        String cleanReason = optionalMaxText(reason, 500, "Reason must be 500 characters or fewer.");
        if (existing.active() == active) {
            return loadPlanRecord(existing.id());
        }
        jdbc.sql("UPDATE subscription_plans SET is_active = ?, updated_at = ? WHERE id = ?")
                .params(active, Timestamp.from(clock.instant()), existing.id()).update();
        recordAdminAudit(actorId, active ? "SUBSCRIPTION_PLAN_ACTIVATED" : "SUBSCRIPTION_PLAN_DEACTIVATED",
                "SUBSCRIPTION_PLAN", existing.id(), "SUCCESS",
                cleanReason != null ? cleanReason : existing.code());
        return loadPlanRecord(existing.id());
    }

    // -------------------------------------------------------------------------
    // Platform Admin Subscription Oversight
    // -------------------------------------------------------------------------

    @Override
    public SubscriptionPage<OrganizationSubscriptionRecord> listAdminSubscriptions(AdminSubscriptionFilters filters) {
        synchronizeAllExpiredSubscriptions();
        String search = normalizedSearch(filters == null ? null : filters.search());
        String orgKind = parseEnumFilter(filters == null ? null : filters.organizationKind(),
                OrganizationKind.class, "organization kind");
        String status = parseEnumFilter(filters == null ? null : filters.status(),
                SubscriptionStatus.class, "subscription status");
        String planCode = clean(filters == null ? null : filters.planCode());
        int page = clampPage(filters == null ? 0 : filters.page());
        int size = clampSize(filters == null ? 10 : filters.size(), 10);

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (!orgKind.isEmpty()) {
            where.append(" AND os.organization_kind = ?");
            params.add(orgKind);
        }
        if (!status.isEmpty()) {
            where.append(" AND os.status = ?");
            params.add(status);
        }
        if (planCode != null) {
            where.append(" AND os.plan_code_snapshot = ?");
            params.add(planCode.toUpperCase(Locale.ROOT));
        }
        if (!search.isEmpty()) {
            where.append(" AND (LOCATE(?, LOWER(o.name)) > 0 OR LOCATE(?, LOWER(os.plan_name_snapshot)) > 0 OR LOCATE(?, LOWER(os.subscription_reference)) > 0)");
            params.add(search);
            params.add(search);
            params.add(search);
        }

        String countSql = "SELECT COUNT(*) FROM organization_subscriptions os JOIN organizations o ON o.id = os.organization_id" + where;
        var countSpec = jdbc.sql(countSql);
        for (Object p : params) countSpec = countSpec.param(p);
        long total = countSpec.query(Long.class).single();

        String rowsSql = SUB_SELECT + where + " ORDER BY os.created_at DESC, os.id DESC LIMIT ? OFFSET ?";
        var rowsSpec = jdbc.sql(rowsSql);
        for (Object p : params) rowsSpec = rowsSpec.param(p);
        List<SubRow> rows = rowsSpec.param(size).param((long) page * size)
                .query(SubscriptionService::subRow).list();
        List<OrganizationSubscriptionRecord> items = rows.stream()
                .map(row -> toSubRecord(row, loadOrgUsage(row.organizationId(), row.organizationKind())))
                .toList();
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        return new SubscriptionPage<>(items, page, size, total, totalPages);
    }

    @Override
    public SubscriptionAdminSummary getAdminSummary() {
        synchronizeAllExpiredSubscriptions();
        return jdbc.sql("""
                SELECT COUNT(*) AS total_subscriptions,
                       COALESCE(SUM(CASE WHEN status = 'ACTIVE' THEN 1 ELSE 0 END), 0) AS total_active,
                       COALESCE(SUM(CASE WHEN status = 'TRIAL' THEN 1 ELSE 0 END), 0) AS total_trial,
                       COALESCE(SUM(CASE WHEN status = 'PENDING_PAYMENT' THEN 1 ELSE 0 END), 0) AS total_pending_payment,
                       COALESCE(SUM(CASE WHEN status = 'EXPIRED' THEN 1 ELSE 0 END), 0) AS total_expired,
                       COALESCE(SUM(CASE WHEN status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS total_cancelled,
                       COALESCE(SUM(CASE WHEN organization_kind = 'COLLEGE' THEN 1 ELSE 0 END), 0) AS college_subscriptions,
                       COALESCE(SUM(CASE WHEN organization_kind = 'INDUSTRY' THEN 1 ELSE 0 END), 0) AS industry_subscriptions,
                       COALESCE(SUM(CASE WHEN status IN ('ACTIVE', 'TRIAL') AND free_tier_snapshot = TRUE THEN 1 ELSE 0 END), 0) AS free_tier_active_count,
                       COALESCE(SUM(CASE WHEN status IN ('ACTIVE', 'TRIAL') AND free_tier_snapshot = FALSE THEN 1 ELSE 0 END), 0) AS paid_tier_active_count
                FROM organization_subscriptions
                """).query((r, n) -> new SubscriptionAdminSummary(
                r.getLong("total_subscriptions"),
                r.getLong("total_active"),
                r.getLong("total_trial"),
                r.getLong("total_pending_payment"),
                r.getLong("total_expired"),
                r.getLong("total_cancelled"),
                r.getLong("college_subscriptions"),
                r.getLong("industry_subscriptions"),
                r.getLong("free_tier_active_count"),
                r.getLong("paid_tier_active_count"))).single();
    }

    @Override
    public SubscriptionAdminDetail getAdminSubscriptionDetail(long subscriptionId) {
        SubRow sub = loadSubRow(subscriptionId);
        synchronizeExpiredSubscriptionsForOrganization(sub.organizationId());
        SubRow refreshed = loadSubRow(subscriptionId);
        UsageCounts usage = loadOrgUsage(refreshed.organizationId(), refreshed.organizationKind());
        List<SubscriptionStatusHistoryEntry> history = loadStatusHistory(subscriptionId);
        List<SubscriptionTransactionRecord> txs = loadTransactionsForSubscription(subscriptionId);
        return new SubscriptionAdminDetail(toSubRecord(refreshed, usage), history, txs);
    }

    @Override
    public OrganizationSubscriptionRecord administerSubscription(
            long actorId, long subscriptionId, AdminSubscriptionAction action, String reason) {
        if (action == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Administrative subscription action is required.");
        }
        String cleanReason = requiredText(reason, 500, "An administrative audit reason is required.");
        SubRow target = loadSubRow(subscriptionId);
        synchronizeExpiredSubscriptionsForOrganization(target.organizationId());

        return txOps.execute(status -> {
            lockOrganization(target.organizationId());
            List<SubRow> orgSubs = lockOrganizationSubscriptions(target.organizationId());
            SubRow locked = orgSubs.stream().filter(s -> s.id() == subscriptionId).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription record not found."));
            Instant nowInstant = clock.instant();
            Timestamp now = Timestamp.from(nowInstant);

            if (action == AdminSubscriptionAction.ACTIVATE) {
                if (!locked.freeTierSnapshot()) {
                    throw new ResponseStatusException(CONFLICT,
                            "Paid subscriptions require verified payment settlement and cannot be manually marked active.");
                }
                if (locked.status() == SubscriptionStatus.ACTIVE) {
                    throw new ResponseStatusException(CONFLICT, "Subscription is already active.");
                }
                if (locked.status() != SubscriptionStatus.CANCELLED
                        && locked.status() != SubscriptionStatus.EXPIRED
                        && locked.status() != SubscriptionStatus.PENDING_PAYMENT
                        && locked.status() != SubscriptionStatus.TRIAL) {
                    throw new ResponseStatusException(CONFLICT, "Subscription cannot be activated from status " + locked.status());
                }
                boolean anotherActiveExists = orgSubs.stream().anyMatch(s -> s.id() != locked.id()
                        && (s.status() == SubscriptionStatus.ACTIVE || s.status() == SubscriptionStatus.TRIAL));
                if (anotherActiveExists) {
                    throw new ResponseStatusException(CONFLICT,
                            "Organization already has another active subscription. Suspend or expire it before activating this record.");
                }
                Instant newExpiry = calculateExpiry(nowInstant, locked.billingIntervalSnapshot(),
                        locked.durationMonthsSnapshot(), 0);
                jdbc.sql("""
                        UPDATE organization_subscriptions
                        SET status = 'ACTIVE', starts_at = ?, expires_at = ?, cancelled_at = NULL,
                            cancellation_reason = NULL, activated_by_user_id = ?, updated_at = ?
                        WHERE id = ?
                        """).params(now, toTimestamp(newExpiry), actorId, now, locked.id()).update();
                long histId = recordStatusHistory(locked.id(), locked.organizationId(), actorId, "ADMIN_ACTIVATED",
                        locked.status().name(), SubscriptionStatus.ACTIVE, cleanReason, now);
                recordAdminAudit(actorId, "SUBSCRIPTION_ADMIN_ACTIVATE", "SUBSCRIPTION", locked.id(), "SUCCESS", cleanReason);
                notifyOrgAdmins(locked.organizationId(), locked.organizationKind(),
                        "sub-admin:" + locked.id() + ":" + histId,
                        "Subscription activated",
                        "Platform administration activated " + locked.planNameSnapshot() + ".",
                        "ADMIN_ACTIVATED");
                SubRow updated = loadSubRow(locked.id());
                return toSubRecord(updated, loadOrgUsage(updated.organizationId(), updated.organizationKind()));
            }

            if (action == AdminSubscriptionAction.SUSPEND) {
                if (locked.status() == SubscriptionStatus.CANCELLED || locked.status() == SubscriptionStatus.EXPIRED) {
                    throw new ResponseStatusException(CONFLICT, "Only active, trial, or pending subscriptions can be suspended.");
                }
                jdbc.sql("""
                        UPDATE organization_subscriptions
                        SET status = 'CANCELLED', cancelled_at = ?, cancellation_reason = ?, updated_at = ?
                        WHERE id = ?
                        """).params(now, cleanReason, now, locked.id()).update();
                long histId = recordStatusHistory(locked.id(), locked.organizationId(), actorId, "ADMIN_SUSPENDED",
                        locked.status().name(), SubscriptionStatus.CANCELLED, cleanReason, now);
                recordAdminAudit(actorId, "SUBSCRIPTION_ADMIN_SUSPEND", "SUBSCRIPTION", locked.id(), "SUCCESS", cleanReason);
                notifyOrgAdmins(locked.organizationId(), locked.organizationKind(),
                        "sub-admin:" + locked.id() + ":" + histId,
                        "Subscription suspended",
                        "Platform administration suspended " + locked.planNameSnapshot() + ". Existing historical records remain accessible.",
                        "ADMIN_SUSPENDED");
                SubRow updated = loadSubRow(locked.id());
                return toSubRecord(updated, loadOrgUsage(updated.organizationId(), updated.organizationKind()));
            }

            if (action == AdminSubscriptionAction.EXPIRE) {
                if (locked.status() != SubscriptionStatus.ACTIVE && locked.status() != SubscriptionStatus.TRIAL) {
                    throw new ResponseStatusException(CONFLICT, "Only active or trial subscriptions can be expired.");
                }
                jdbc.sql("""
                        UPDATE organization_subscriptions
                        SET status = 'EXPIRED', expires_at = ?, updated_at = ?
                        WHERE id = ?
                        """).params(now, now, locked.id()).update();
                long histId = recordStatusHistory(locked.id(), locked.organizationId(), actorId, "ADMIN_EXPIRED",
                        locked.status().name(), SubscriptionStatus.EXPIRED, cleanReason, now);
                recordAdminAudit(actorId, "SUBSCRIPTION_ADMIN_EXPIRE", "SUBSCRIPTION", locked.id(), "SUCCESS", cleanReason);
                notifyOrgAdmins(locked.organizationId(), locked.organizationKind(),
                        "sub-admin:" + locked.id() + ":" + histId,
                        "Subscription marked expired",
                        "Subscription " + locked.planNameSnapshot() + " was marked expired by platform administration.",
                        "ADMIN_EXPIRED");
                SubRow updated = loadSubRow(locked.id());
                return toSubRecord(updated, loadOrgUsage(updated.organizationId(), updated.organizationKind()));
            }

            throw new ResponseStatusException(BAD_REQUEST, "Unsupported administrative action.");
        });
    }

    // -------------------------------------------------------------------------
    // College & Industry Operations
    // -------------------------------------------------------------------------

    @Override
    public List<SubscriptionPlanRecord> listCollegePlans(long actorId) {
        requireCollegeScope(actorId, false);
        return listPlansForAudience(OrganizationKind.COLLEGE);
    }

    @Override
    public OrganizationSubscriptionOverview getCollegeSubscription(long actorId) {
        OrgScope scope = requireCollegeScope(actorId, false);
        return loadOrganizationOverview(scope);
    }

    @Override
    public SubscriptionEntitlementSummary getCollegeEntitlements(long actorId) {
        OrgScope scope = requireCollegeScope(actorId, false);
        return loadOrganizationOverview(scope).entitlements();
    }

    @Override
    public OrganizationSubscriptionRecord changeCollegeSubscription(long actorId, SubscriptionChangeAction action, long planId) {
        OrgScope scope = requireCollegeScope(actorId, true);
        return changeOrganizationSubscription(actorId, scope, action, planId);
    }

    @Override
    public OrganizationSubscriptionRecord cancelCollegeSubscription(long actorId, String reason) {
        OrgScope scope = requireCollegeScope(actorId, true);
        return cancelOrganizationSubscription(actorId, scope, reason);
    }

    @Override
    public SubscriptionPage<SubscriptionTransactionRecord> listCollegePayments(long actorId, int page, int size) {
        OrgScope scope = requireCollegeScope(actorId, false);
        return listOrganizationTransactions(scope.organizationId(), page, size);
    }

    @Override
    public SubscriptionTransactionRecord initiateCollegePayment(long actorId, long subscriptionId) {
        OrgScope scope = requireCollegeScope(actorId, true);
        return initiateOrganizationPayment(actorId, scope, subscriptionId);
    }

    @Override
    public SubscriptionTransactionRecord verifyCollegePayment(long actorId, long paymentId, SubscriptionPaymentVerifyInput input) {
        OrgScope scope = requireCollegeScope(actorId, true);
        return verifyOrganizationPayment(actorId, scope, paymentId, input);
    }

    @Override
    public SubscriptionTransactionRecord markCollegePaymentFailed(long actorId, long paymentId, String failureReason) {
        OrgScope scope = requireCollegeScope(actorId, true);
        return markOrganizationPaymentFailed(actorId, scope, paymentId, failureReason);
    }

    @Override
    public SubscriptionTransactionRecord retryCollegePayment(long actorId, long paymentId) {
        OrgScope scope = requireCollegeScope(actorId, true);
        return retryOrganizationPayment(actorId, scope, paymentId);
    }

    @Override
    public List<SubscriptionPlanRecord> listIndustryPlans(long actorId) {
        requireIndustryScope(actorId, false);
        return listPlansForAudience(OrganizationKind.INDUSTRY);
    }

    @Override
    public OrganizationSubscriptionOverview getIndustrySubscription(long actorId) {
        OrgScope scope = requireIndustryScope(actorId, false);
        return loadOrganizationOverview(scope);
    }

    @Override
    public SubscriptionEntitlementSummary getIndustryEntitlements(long actorId) {
        OrgScope scope = requireIndustryScope(actorId, false);
        return loadOrganizationOverview(scope).entitlements();
    }

    @Override
    public OrganizationSubscriptionRecord changeIndustrySubscription(long actorId, SubscriptionChangeAction action, long planId) {
        OrgScope scope = requireIndustryScope(actorId, true);
        return changeOrganizationSubscription(actorId, scope, action, planId);
    }

    @Override
    public OrganizationSubscriptionRecord cancelIndustrySubscription(long actorId, String reason) {
        OrgScope scope = requireIndustryScope(actorId, true);
        return cancelOrganizationSubscription(actorId, scope, reason);
    }

    @Override
    public SubscriptionPage<SubscriptionTransactionRecord> listIndustryPayments(long actorId, int page, int size) {
        OrgScope scope = requireIndustryScope(actorId, false);
        return listOrganizationTransactions(scope.organizationId(), page, size);
    }

    @Override
    public SubscriptionTransactionRecord initiateIndustryPayment(long actorId, long subscriptionId) {
        OrgScope scope = requireIndustryScope(actorId, true);
        return initiateOrganizationPayment(actorId, scope, subscriptionId);
    }

    @Override
    public SubscriptionTransactionRecord verifyIndustryPayment(long actorId, long paymentId, SubscriptionPaymentVerifyInput input) {
        OrgScope scope = requireIndustryScope(actorId, true);
        return verifyOrganizationPayment(actorId, scope, paymentId, input);
    }

    @Override
    public SubscriptionTransactionRecord markIndustryPaymentFailed(long actorId, long paymentId, String failureReason) {
        OrgScope scope = requireIndustryScope(actorId, true);
        return markOrganizationPaymentFailed(actorId, scope, paymentId, failureReason);
    }

    @Override
    public SubscriptionTransactionRecord retryIndustryPayment(long actorId, long paymentId) {
        OrgScope scope = requireIndustryScope(actorId, true);
        return retryOrganizationPayment(actorId, scope, paymentId);
    }

    // -------------------------------------------------------------------------
    // Core Organization Lifecycle
    // -------------------------------------------------------------------------

    private List<SubscriptionPlanRecord> listPlansForAudience(OrganizationKind kind) {
        List<PlanRow> rows = jdbc.sql("""
                SELECT id, code, name, description, audience, price_amount, currency, billing_interval,
                       duration_months, free_tier, trial_days, max_opportunities, max_bookings_per_month,
                       max_staff_seats, is_active,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
                FROM subscription_plans
                WHERE is_active = TRUE AND audience IN (?, 'BOTH')
                ORDER BY free_tier DESC, price_amount ASC, id ASC
                """).param(kind.name()).query(SubscriptionService::planRow).list();
        return hydratePlans(rows);
    }

    private OrganizationSubscriptionOverview loadOrganizationOverview(OrgScope scope) {
        synchronizeExpiredSubscriptionsForOrganization(scope.organizationId());
        UsageCounts usage = loadOrgUsage(scope.organizationId(), scope.kind());
        List<SubRow> rows = jdbc.sql(SUB_SELECT + """
                WHERE os.organization_id = ?
                ORDER BY os.created_at DESC, os.id DESC
                """).param(scope.organizationId()).query(SubscriptionService::subRow).list();

        SubRow activeRow = rows.stream()
                .filter(r -> r.status() == SubscriptionStatus.ACTIVE || r.status() == SubscriptionStatus.TRIAL)
                .findFirst().orElse(null);
        SubRow pendingRow = rows.stream()
                .filter(r -> r.status() == SubscriptionStatus.PENDING_PAYMENT)
                .findFirst().orElse(null);
        SubRow currentOrLatest = activeRow != null ? activeRow : (pendingRow != null ? pendingRow : rows.stream().findFirst().orElse(null));

        OrganizationSubscriptionRecord currentRecord = currentOrLatest == null ? null : toSubRecord(currentOrLatest, usage);
        OrganizationSubscriptionRecord pendingRecord = (pendingRow != null && currentOrLatest != pendingRow)
                ? toSubRecord(pendingRow, usage) : null;

        List<SubscriptionHistoryItemRecord> history = rows.stream()
                .map(r -> new SubscriptionHistoryItemRecord(
                        r.id(),
                        r.subscriptionReference(),
                        r.planNameSnapshot(),
                        r.status(),
                        r.startsAt(),
                        r.cancelledAt() != null ? r.cancelledAt() : r.expiresAt(),
                        r.freeTierSnapshot() ? BigDecimal.ZERO.setScale(2)
                                : ("SUCCEEDED".equals(r.latestPaymentStatus()) ? r.priceAmountSnapshot() : null),
                        r.currencySnapshot(),
                        r.latestPaymentReference(),
                        r.createdAt()))
                .toList();

        SubscriptionEntitlementSummary entitlements = buildEntitlementSummary(scope, activeRow, usage);
        return new OrganizationSubscriptionOverview(currentRecord, pendingRecord, history, entitlements);
    }

    private OrganizationSubscriptionRecord changeOrganizationSubscription(
            long actorId, OrgScope scope, SubscriptionChangeAction action, long planId) {
        if (action == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Subscription action is required.");
        }
        synchronizeExpiredSubscriptionsForOrganization(scope.organizationId());

        return txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            List<SubRow> orgSubs = lockOrganizationSubscriptions(scope.organizationId());
            PlanRow plan = loadPlanRow(planId);
            if (!plan.active()) {
                throw new ResponseStatusException(CONFLICT, "The selected subscription plan is no longer active.");
            }
            if (plan.audience() != PlanAudience.BOTH && !plan.audience().name().equals(scope.kind().name())) {
                throw new ResponseStatusException(CONFLICT,
                        "Selected plan is not available for " + scope.kind().name() + " organizations.");
            }

            SubRow active = orgSubs.stream()
                    .filter(s -> s.status() == SubscriptionStatus.ACTIVE || s.status() == SubscriptionStatus.TRIAL)
                    .findFirst().orElse(null);
            SubRow pending = orgSubs.stream()
                    .filter(s -> s.status() == SubscriptionStatus.PENDING_PAYMENT)
                    .findFirst().orElse(null);
            SubRow latestExpired = orgSubs.stream()
                    .filter(s -> s.status() == SubscriptionStatus.EXPIRED)
                    .findFirst().orElse(null);

            if (pending != null) {
                throw new ResponseStatusException(CONFLICT,
                        "A pending paid subscription checkout already exists for this organization. Complete payment or cancel it first.");
            }

            Instant nowInstant = clock.instant();
            Timestamp now = Timestamp.from(nowInstant);

            if (plan.trialDays() > 0) {
                boolean priorTrialUsed = orgSubs.stream().anyMatch(s -> s.status() == SubscriptionStatus.TRIAL)
                        || jdbc.sql("""
                                SELECT COUNT(*) FROM subscription_status_history
                                WHERE organization_id = ? AND new_status = 'TRIAL'
                                """).param(scope.organizationId()).query(Long.class).single() > 0;
                if (priorTrialUsed) {
                    throw new ResponseStatusException(CONFLICT,
                            "Trial eligibility has already been used by this organization.");
                }
            }

            if (action == SubscriptionChangeAction.ACTIVATE) {
                if (active != null) {
                    throw new ResponseStatusException(CONFLICT,
                            "Organization already holds an active subscription. Use UPGRADE or RENEW instead.");
                }
                return createNewSubscription(actorId, scope, plan, null, null, nowInstant, now, "ACTIVATED");
            }

            if (action == SubscriptionChangeAction.UPGRADE) {
                if (active == null) {
                    throw new ResponseStatusException(CONFLICT,
                            "No active subscription exists to upgrade. Activate a plan first.");
                }
                if (active.planId() == plan.id() && active.status() == SubscriptionStatus.ACTIVE) {
                    throw new ResponseStatusException(CONFLICT,
                            "Organization is already on this active plan. Use RENEW instead.");
                }
                if (plan.freeTier() && plan.trialDays() == 0) {
                    jdbc.sql("""
                            UPDATE organization_subscriptions
                            SET status = 'CANCELLED', cancelled_at = ?, cancellation_reason = ?, updated_at = ?
                            WHERE id = ?
                            """).params(now, "Superseded by plan change to " + plan.code() + ".", now, active.id()).update();
                    recordStatusHistory(active.id(), scope.organizationId(), actorId, "SUPERSEDED",
                            active.status().name(), SubscriptionStatus.CANCELLED,
                            "Changed plan to " + plan.code(), now);
                    return createNewSubscription(actorId, scope, plan, active.id(), null, nowInstant, now, "UPGRADED");
                }
                // Paid upgrade keeps existing ACTIVE/TRIAL running until Razorpay payment settles.
                return createNewSubscription(actorId, scope, plan, active.id(), null, nowInstant, now, "UPGRADE_REQUESTED");
            }

            // RENEW
            SubRow renewalTarget = active != null ? active : latestExpired;
            if (renewalTarget == null) {
                throw new ResponseStatusException(CONFLICT,
                        "No active or expired subscription exists to renew. Activate a plan first.");
            }
            if (renewalTarget.planId() != plan.id()) {
                throw new ResponseStatusException(CONFLICT,
                        "Renewal plan must match the subscription being renewed; use UPGRADE to change plans.");
            }
            if (plan.freeTier() && plan.billingInterval() == BillingInterval.FREE_TIER && plan.durationMonths() == null && plan.trialDays() == 0) {
                throw new ResponseStatusException(CONFLICT,
                        "Ongoing free initial tier subscriptions do not expire and do not require renewal.");
            }
            Instant anchor = (active != null && active.expiresAtInstant() != null && active.expiresAtInstant().isAfter(nowInstant))
                    ? active.expiresAtInstant()
                    : nowInstant;
            Instant renewedExpiry = calculateExpiry(anchor, plan.billingInterval(), plan.durationMonths(), plan.trialDays());

            if (plan.freeTier() && plan.trialDays() == 0) {
                if (active != null) {
                    jdbc.sql("""
                            UPDATE organization_subscriptions
                            SET status = 'CANCELLED', cancelled_at = ?, cancellation_reason = ?, updated_at = ?
                            WHERE id = ?
                            """).params(now, "Renewed on plan " + plan.code() + ".", now, active.id()).update();
                    recordStatusHistory(active.id(), scope.organizationId(), actorId, "SUPERSEDED",
                            active.status().name(), SubscriptionStatus.CANCELLED,
                            "Renewed on plan " + plan.code(), now);
                }
                return createNewSubscription(actorId, scope, plan, renewalTarget.id(), renewedExpiry, nowInstant, now, "RENEWED");
            }
            if (!plan.freeTier()) {
                return createNewSubscription(actorId, scope, plan, renewalTarget.id(), renewedExpiry, nowInstant, now, "RENEWAL_REQUESTED");
            }
            throw new ResponseStatusException(CONFLICT, "Trial plans cannot be renewed repeatedly; select an active plan.");
        });
    }

    private OrganizationSubscriptionRecord createNewSubscription(
            long actorId,
            OrgScope scope,
            PlanRow plan,
            Long renewalOfId,
            Instant explicitExpiry,
            Instant nowInstant,
            Timestamp now,
            String eventType) {
        SubscriptionStatus initialStatus;
        Instant expiresAt = explicitExpiry;
        if (plan.freeTier()) {
            if (plan.trialDays() > 0) {
                initialStatus = SubscriptionStatus.TRIAL;
                if (expiresAt == null) {
                    expiresAt = nowInstant.plus(plan.trialDays(), ChronoUnit.DAYS);
                }
            } else {
                initialStatus = SubscriptionStatus.ACTIVE;
                if (expiresAt == null) {
                    expiresAt = calculateExpiry(nowInstant, plan.billingInterval(), plan.durationMonths(), 0);
                }
            }
        } else {
            initialStatus = SubscriptionStatus.PENDING_PAYMENT;
            if (expiresAt == null) {
                expiresAt = calculateExpiry(nowInstant, plan.billingInterval(), plan.durationMonths(), 0);
            }
        }

        String ref = generateSubscriptionReference();
        Long activator = initialStatus == SubscriptionStatus.PENDING_PAYMENT ? null : actorId;
        try {
            jdbc.sql("""
                    INSERT INTO organization_subscriptions
                        (subscription_reference, organization_id, organization_kind, plan_id,
                         plan_code_snapshot, plan_name_snapshot, price_amount_snapshot, currency_snapshot,
                         billing_interval_snapshot, duration_months_snapshot, free_tier_snapshot,
                         max_opportunities_snapshot, max_bookings_per_month_snapshot, max_staff_seats_snapshot,
                         status, starts_at, expires_at, renewal_of_subscription_id,
                         initiated_by_user_id, activated_by_user_id, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(
                    ref, scope.organizationId(), scope.kind().name(), plan.id(),
                    plan.code(), plan.name(), plan.priceAmount(), plan.currency(),
                    plan.billingInterval().name(), plan.durationMonths(), plan.freeTier(),
                    plan.maxOpportunities(), plan.maxBookingsPerMonth(), plan.maxStaffSeats(),
                    initialStatus.name(), now, toTimestamp(expiresAt), renewalOfId,
                    actorId, activator, now, now).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "Conflicting active or pending subscription already exists.");
        }
        long newId = lastInsertedId();
        recordStatusHistory(newId, scope.organizationId(), actorId, eventType, null, initialStatus,
                "Plan " + plan.code() + " (" + plan.currency() + " " + plan.priceAmount() + ")", now);
        if (initialStatus == SubscriptionStatus.ACTIVE || initialStatus == SubscriptionStatus.TRIAL) {
            notifyOrgAdmins(scope.organizationId(), scope.kind(),
                    "sub-active:" + newId,
                    initialStatus == SubscriptionStatus.TRIAL ? "Subscription trial started" : "Subscription activated",
                    scope.organizationName() + " is now on " + plan.name() + ".",
                    eventType);
        }
        SubRow created = loadSubRow(newId);
        return toSubRecord(created, loadOrgUsage(scope.organizationId(), scope.kind()));
    }

    private OrganizationSubscriptionRecord cancelOrganizationSubscription(long actorId, OrgScope scope, String reason) {
        String cleanReason = requiredText(reason, 500, "A cancellation reason is required.");
        synchronizeExpiredSubscriptionsForOrganization(scope.organizationId());
        return txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            List<SubRow> orgSubs = lockOrganizationSubscriptions(scope.organizationId());
            SubRow target = orgSubs.stream()
                    .filter(s -> s.status() == SubscriptionStatus.PENDING_PAYMENT
                            || s.status() == SubscriptionStatus.ACTIVE
                            || s.status() == SubscriptionStatus.TRIAL)
                    .findFirst()
                    .orElseThrow(() -> new ResponseStatusException(CONFLICT,
                            "No active or pending subscription exists to cancel."));
            Instant nowInstant = clock.instant();
            Timestamp now = Timestamp.from(nowInstant);
            jdbc.sql("""
                    UPDATE organization_subscriptions
                    SET status = 'CANCELLED', cancelled_at = ?, cancellation_reason = ?, updated_at = ?
                    WHERE id = ? AND organization_id = ?
                    """).params(now, cleanReason, now, target.id(), scope.organizationId()).update();
            recordStatusHistory(target.id(), scope.organizationId(), actorId, "CANCELLED",
                    target.status().name(), SubscriptionStatus.CANCELLED, cleanReason, now);
            notifyOrgAdmins(scope.organizationId(), scope.kind(),
                    "sub-cancelled:" + target.id(),
                    "Subscription cancelled",
                    "Subscription " + target.planNameSnapshot() + " was cancelled (" + cleanReason + ").",
                    "CANCELLED");
            SubRow updated = loadSubRow(target.id());
            return toSubRecord(updated, loadOrgUsage(scope.organizationId(), scope.kind()));
        });
    }

    // -------------------------------------------------------------------------
    // Subscription Razorpay Test Mode Payments (Strictly Separate From Bookings)
    // -------------------------------------------------------------------------

    private SubscriptionPage<SubscriptionTransactionRecord> listOrganizationTransactions(long organizationId, int page, int size) {
        int safePage = clampPage(page);
        int safeSize = clampSize(size, 20);
        long total = jdbc.sql("SELECT COUNT(*) FROM subscription_transactions WHERE organization_id = ?")
                .param(organizationId).query(Long.class).single();
        List<SubTxRow> rows = jdbc.sql(SUB_TX_SELECT + """
                WHERE st.organization_id = ?
                ORDER BY st.created_at DESC, st.id DESC
                LIMIT ? OFFSET ?
                """).params(organizationId, safeSize, (long) safePage * safeSize)
                .query(SubscriptionService::subTxRow).list();
        List<SubscriptionTransactionRecord> items = rows.stream().map(this::hydrateTransaction).toList();
        int totalPages = total == 0 ? 0 : (int) ((total + safeSize - 1) / safeSize);
        return new SubscriptionPage<>(items, safePage, safeSize, total, totalPages);
    }

    private SubscriptionTransactionRecord initiateOrganizationPayment(long actorId, OrgScope scope, long subscriptionId) {
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
        synchronizeExpiredSubscriptionsForOrganization(scope.organizationId());

        // Pre-check outside write lock for earlier failed order captured reconciliation
        SubTxLock latestFailed = jdbc.sql("""
                SELECT st.id, st.subscription_id, st.organization_id, st.initiated_by_user_id,
                       st.provider_order_id, st.provider_payment_id, st.amount_minor, st.currency,
                       st.status, st.attempt_number
                FROM subscription_transactions st
                WHERE st.subscription_id = ? AND st.organization_id = ? AND st.status = 'FAILED'
                ORDER BY st.attempt_number DESC, st.id DESC
                LIMIT 1
                """).params(subscriptionId, scope.organizationId()).query(SubscriptionService::subTxLockRow).optional().orElse(null);
        if (latestFailed != null && !latestFailed.providerOrderId().startsWith("PENDING-")) {
            SubscriptionTransactionRecord settledInstead = reconcileOrderBeforeFailureOrRetry(scope.organizationId(), latestFailed, actorId);
            if (settledInstead != null) {
                throw new ResponseStatusException(CONFLICT,
                        "An earlier subscription payment order already captured funds and was settled; retry blocked.");
            }
        }

        // Phase 1 (short DB lock, no HTTP I/O): reserve active_sub_tx_lock via PENDING row
        PendingSubTx reserved = txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            SubRow sub = lockSubscriptionForOrg(scope.organizationId(), subscriptionId);
            if (sub.freeTierSnapshot() || sub.priceAmountSnapshot().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ResponseStatusException(CONFLICT, "Free subscription tiers do not require payment.");
            }
            if (sub.status() != SubscriptionStatus.PENDING_PAYMENT) {
                throw new ResponseStatusException(CONFLICT,
                        "Payments can only be initiated for subscriptions in PENDING_PAYMENT state.");
            }
            long amountMinor = toMinorUnits(sub.priceAmountSnapshot());
            int nextAttempt = jdbc.sql("SELECT COALESCE(MAX(attempt_number), 0) + 1 FROM subscription_transactions WHERE subscription_id = ?")
                    .param(subscriptionId).query(Integer.class).single();
            String paymentRef = generateSubPaymentRef();
            String receipt = "SUB-" + String.format("%06d", subscriptionId) + "-" + nextAttempt;
            String placeholderOrderId = "PENDING-" + paymentRef;
            Timestamp now = Timestamp.from(clock.instant());
            try {
                jdbc.sql("""
                        INSERT INTO subscription_transactions
                            (payment_reference, subscription_id, organization_id, initiated_by_user_id,
                             provider, provider_order_id, receipt, amount, amount_minor, currency,
                             status, attempt_number, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?)
                        """).params(
                        paymentRef, sub.id(), scope.organizationId(), actorId,
                        paymentProvider.providerCode(), placeholderOrderId, receipt,
                        sub.priceAmountSnapshot().setScale(2, RoundingMode.UNNECESSARY),
                        amountMinor, sub.currencySnapshot(), nextAttempt, now, now).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT,
                        "An active or completed payment transaction already exists for this subscription.");
            }
            long txId = lastInsertedId();
            return new PendingSubTx(txId, sub.id(), sub.subscriptionReference(), amountMinor,
                    sub.currencySnapshot(), receipt, nextAttempt);
        });

        // Phase 2 (no DB lock held): call Razorpay API
        ProviderOrder order;
        try {
            order = paymentProvider.createOrderWithNotes(
                    reserved.amountMinor(),
                    reserved.currency(),
                    reserved.receipt(),
                    Map.of(
                            "referenceType", "SUBSCRIPTION",
                            "subscriptionReference", reserved.subscriptionReference()));
            if (order.amountMinor() != reserved.amountMinor()
                    || !reserved.currency().equalsIgnoreCase(order.currency())) {
                throw new ResponseStatusException(BAD_GATEWAY,
                        "Payment provider order amount or currency mismatch.");
            }
        } catch (RuntimeException providerFailure) {
            txOps.executeWithoutResult(status -> {
                lockOrganization(scope.organizationId());
                Timestamp now = Timestamp.from(clock.instant());
                jdbc.sql("""
                        UPDATE subscription_transactions
                        SET status = 'FAILED', failure_reason = 'Provider order creation failed or timed out.', updated_at = ?
                        WHERE id = ? AND organization_id = ?
                        """).params(now, reserved.txId(), scope.organizationId()).update();
                recordPaymentAttempt(reserved.txId(), reserved.subscriptionId(), reserved.attemptNumber(),
                        "MARKED_FAILED", PaymentStatus.FAILED, null, null, actorId,
                        "Provider order creation failed or timed out.", now);
            });
            throw providerFailure;
        }

        // Phase 3 (short DB lock): bind authoritative Razorpay order ID
        return txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            Timestamp now = Timestamp.from(clock.instant());
            try {
                jdbc.sql("""
                        UPDATE subscription_transactions
                        SET provider_order_id = ?, status = 'INITIATED', updated_at = ?
                        WHERE id = ? AND organization_id = ? AND status = 'PENDING'
                        """).params(order.orderId(), now, reserved.txId(), scope.organizationId()).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT, "Duplicate provider order reference returned.");
            }
            recordPaymentAttempt(reserved.txId(), reserved.subscriptionId(), reserved.attemptNumber(),
                    reserved.attemptNumber() > 1 ? "RETRY_INITIATED" : "INITIATED",
                    PaymentStatus.INITIATED, order.orderId(), null, actorId,
                    "Subscription payment order created in Razorpay test mode.", now);
            return hydrateTransaction(loadTxRow(reserved.txId()));
        });
    }

    private SubscriptionTransactionRecord verifyOrganizationPayment(
            long actorId, OrgScope scope, long paymentId, SubscriptionPaymentVerifyInput input) {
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

        return txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            List<SubRow> orgSubs = lockOrganizationSubscriptions(scope.organizationId());
            SubTxLock tx = lockTransaction(scope.organizationId(), paymentId);
            SubRow sub = orgSubs.stream().filter(s -> s.id() == tx.subscriptionId()).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription record not found."));

            if (!tx.providerOrderId().equals(orderId)) {
                throw new ResponseStatusException(BAD_REQUEST, "Provider order ID does not match this payment record.");
            }
            if (!paymentProvider.verifyCheckoutSignature(orderId, providerPaymentId, signature)) {
                throw new ResponseStatusException(BAD_REQUEST, "Invalid payment provider signature.");
            }
            if (tx.status() == PaymentStatus.SUCCEEDED) {
                if (providerPaymentId.equals(tx.providerPaymentId())) {
                    return hydrateTransaction(loadTxRow(paymentId));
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
                throw new ResponseStatusException(CONFLICT,
                        "Provider payment amount or currency does not match subscription plan snapshot.");
            }
            if (!"captured".equalsIgnoreCase(fetched.status())) {
                throw new ResponseStatusException(CONFLICT,
                        "Payment has not been captured by the provider (status: " + fetched.status() + ").");
            }
            return settleVerifiedSubscriptionPayment(orgSubs, sub, tx, fetched.paymentId(), signature, actorId,
                    "PROVIDER_VERIFIED", "Signature and Razorpay payment capture verified.");
        });
    }

    private SubscriptionTransactionRecord markOrganizationPaymentFailed(
            long actorId, OrgScope scope, long paymentId, String failureReason) {
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
        String parsedReason = optionalMaxText(failureReason, 500, "Failure reason must be 500 characters or fewer.");
        String reason = parsedReason != null ? parsedReason : "Subscription payment cancelled or failed during checkout.";

        return txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            List<SubRow> orgSubs = lockOrganizationSubscriptions(scope.organizationId());
            SubTxLock tx = lockTransaction(scope.organizationId(), paymentId);
            SubRow sub = orgSubs.stream().filter(s -> s.id() == tx.subscriptionId()).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription record not found."));

            if (tx.status() == PaymentStatus.SUCCEEDED) {
                throw new ResponseStatusException(CONFLICT, "A settled payment cannot be marked failed.");
            }
            if (tx.status() == PaymentStatus.FAILED) {
                return hydrateTransaction(loadTxRow(paymentId));
            }
            if (tx.status() != PaymentStatus.INITIATED) {
                throw new ResponseStatusException(CONFLICT, "Only initiated payments can be marked failed.");
            }
            SubscriptionTransactionRecord settledInstead = reconcileOrderBeforeFailureOrRetry(scope.organizationId(), tx, actorId);
            if (settledInstead != null) {
                return settledInstead;
            }
            applySubPaymentFailure(sub, tx, null, reason, actorId, "MARKED_FAILED");
            return hydrateTransaction(loadTxRow(paymentId));
        });
    }

    private SubscriptionTransactionRecord retryOrganizationPayment(long actorId, OrgScope scope, long paymentId) {
        if (!paymentProvider.isConfigured()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
        long subscriptionId = txOps.execute(status -> {
            lockOrganization(scope.organizationId());
            lockOrganizationSubscriptions(scope.organizationId());
            SubTxLock previous = lockTransaction(scope.organizationId(), paymentId);
            if (previous.status() != PaymentStatus.FAILED) {
                throw new ResponseStatusException(CONFLICT, "Only FAILED payment attempts can be retried.");
            }
            SubscriptionTransactionRecord settledInstead = reconcileOrderBeforeFailureOrRetry(scope.organizationId(), previous, actorId);
            if (settledInstead != null) {
                throw new ResponseStatusException(CONFLICT,
                        "Original payment order was already captured by the provider; retry blocked.");
            }
            return previous.subscriptionId();
        });
        return initiateOrganizationPayment(actorId, scope, subscriptionId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<WebhookProcessResult> handleSubscriptionWebhook(
            String eventId, String eventType, WebhookEntityPayload entity) {
        if (entity == null || entity.orderId() == null) {
            return Optional.empty();
        }
        SubTxRow lookup = jdbc.sql(SUB_TX_SELECT + " WHERE st.provider_order_id = ?")
                .param(entity.orderId()).query(SubscriptionService::subTxRow).optional().orElse(null);
        if (lookup == null) {
            return Optional.empty();
        }
        lockOrganization(lookup.organizationId());
        List<SubRow> orgSubs = lockOrganizationSubscriptions(lookup.organizationId());
        SubTxLock tx = lockTransaction(lookup.organizationId(), lookup.id());
        SubRow sub = orgSubs.stream().filter(s -> s.id() == tx.subscriptionId()).findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription record not found."));

        if ("payment.captured".equals(eventType)) {
            if (entity.paymentId() == null || entity.amountMinor() == null || entity.currency() == null
                    || !tx.currency().equalsIgnoreCase(entity.currency())
                    || tx.amountMinor() != entity.amountMinor()
                    || !"captured".equalsIgnoreCase(entity.status())) {
                return Optional.of(new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                        tx.id(), tx.subscriptionId(), tx.status(), null, false));
            }
            if (tx.status() == PaymentStatus.SUCCEEDED && entity.paymentId().equals(tx.providerPaymentId())) {
                return Optional.of(new WebhookProcessResult(eventId, eventType, "DUPLICATE_IGNORED",
                        tx.id(), tx.subscriptionId(), tx.status(), null, false));
            }
            SubscriptionTransactionRecord settled = settleVerifiedSubscriptionPayment(
                    orgSubs, sub, tx, entity.paymentId(), null, null,
                    "WEBHOOK_CAPTURED", "Settled via verified Razorpay webhook event " + eventId + ".");
            String statusLabel = settled.reconciliationRequired() ? "RECONCILIATION_FLAGGED" : "PROCESSED";
            return Optional.of(new WebhookProcessResult(eventId, eventType, statusLabel,
                    settled.id(), settled.subscriptionId(), settled.paymentStatus(), null,
                    settled.reconciliationRequired()));
        }

        if ("payment.failed".equals(eventType)) {
            if (tx.status() == PaymentStatus.SUCCEEDED) {
                return Optional.of(new WebhookProcessResult(eventId, eventType, "DUPLICATE_IGNORED",
                        tx.id(), tx.subscriptionId(), tx.status(), null, false));
            }
            if (tx.status() == PaymentStatus.INITIATED) {
                String failure = entity.errorDescription() != null
                        ? entity.errorDescription() : "Subscription payment failed as reported by webhook.";
                applySubPaymentFailure(sub, tx, entity.paymentId(), failure, null, "WEBHOOK_FAILED");
            }
            SubTxRow updated = loadTxRow(tx.id());
            return Optional.of(new WebhookProcessResult(eventId, eventType, "PROCESSED",
                    updated.id(), updated.subscriptionId(), updated.paymentStatus(), null,
                    updated.reconciliationRequired()));
        }

        return Optional.of(new WebhookProcessResult(eventId, eventType, "UNMATCHED",
                tx.id(), tx.subscriptionId(), tx.status(), null, false));
    }

    private SubscriptionTransactionRecord reconcileOrderBeforeFailureOrRetry(
            long organizationId, SubTxLock tx, long actorId) {
        return txOps.execute(status -> {
            lockOrganization(organizationId);
            List<SubRow> orgSubs = lockOrganizationSubscriptions(organizationId);
            SubTxLock lockedTx = lockTransaction(organizationId, tx.id());
            if (lockedTx.status() == PaymentStatus.SUCCEEDED) {
                return hydrateTransaction(loadTxRow(lockedTx.id()));
            }
            if (lockedTx.providerOrderId() == null || lockedTx.providerOrderId().startsWith("PENDING-")) {
                return null;
            }
            List<ProviderPayment> providerPayments = paymentProvider.fetchOrderPayments(lockedTx.providerOrderId());
            ProviderPayment captured = providerPayments.stream()
                    .filter(p -> "captured".equalsIgnoreCase(p.status())
                            && lockedTx.providerOrderId().equals(p.orderId())
                            && lockedTx.currency().equalsIgnoreCase(p.currency())
                            && lockedTx.amountMinor() == p.amountMinor())
                    .findFirst().orElse(null);
            if (captured == null) {
                ProviderOrder order = paymentProvider.fetchOrder(lockedTx.providerOrderId());
                if ("paid".equalsIgnoreCase(order.status()) && providerPayments.isEmpty()) {
                    throw new ResponseStatusException(CONFLICT,
                            "Provider reports this subscription order as paid; verification required before retry.");
                }
                return null;
            }
            SubRow sub = orgSubs.stream().filter(s -> s.id() == lockedTx.subscriptionId()).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription record not found."));
            return settleVerifiedSubscriptionPayment(orgSubs, sub, lockedTx, captured.paymentId(), null, actorId,
                    "PROVIDER_RECONCILED", "Reconciled previously captured Razorpay subscription payment before failure/retry.");
        });
    }

    private SubscriptionTransactionRecord settleVerifiedSubscriptionPayment(
            List<SubRow> orgSubs,
            SubRow targetSub,
            SubTxLock tx,
            String providerPaymentId,
            String signature,
            Long actorId,
            String attemptEvent,
            String details) {
        Instant nowInstant = clock.instant();
        Timestamp now = Timestamp.from(nowInstant);

        if (tx.status() == PaymentStatus.SUCCEEDED) {
            if (providerPaymentId.equals(tx.providerPaymentId())) {
                return hydrateTransaction(loadTxRow(tx.id()));
            }
            throw new ResponseStatusException(CONFLICT, "Subscription payment is already settled.");
        }

        boolean subCancelled = targetSub.status() == SubscriptionStatus.CANCELLED
                || targetSub.status() == SubscriptionStatus.EXPIRED;
        boolean anotherSucceededExists = jdbc.sql("""
                SELECT COUNT(*) FROM subscription_transactions
                WHERE subscription_id = ? AND status = 'SUCCEEDED' AND id <> ?
                """).params(targetSub.id(), tx.id()).query(Long.class).single() > 0;

        if (subCancelled || anotherSucceededExists) {
            String reconciliationReason = subCancelled
                    ? "Late subscription payment captured for a cancelled or expired subscription; manual refund/reconciliation required."
                    : "Duplicate captured payment received on another attempt; manual reconciliation required.";
            try {
                jdbc.sql("""
                        UPDATE subscription_transactions
                        SET status = 'SUCCEEDED', provider_payment_id = ?, provider_signature = ?,
                            reconciliation_required = TRUE, reconciliation_reason = ?,
                            verified_at = ?, settled_at = ?, updated_at = ?
                        WHERE id = ? AND organization_id = ?
                        """).params(providerPaymentId, signature, reconciliationReason, now, now, now,
                        tx.id(), targetSub.organizationId()).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT, "Provider payment ID is already recorded.");
            }
            recordPaymentAttempt(tx.id(), tx.subscriptionId(), tx.attemptNumber(), attemptEvent,
                    PaymentStatus.SUCCEEDED, tx.providerOrderId(), providerPaymentId, actorId, reconciliationReason, now);
            return hydrateTransaction(loadTxRow(tx.id()));
        }

        try {
            jdbc.sql("""
                    UPDATE subscription_transactions
                    SET status = 'SUCCEEDED', provider_payment_id = ?, provider_signature = ?,
                        failure_reason = NULL, verified_at = ?, settled_at = ?, updated_at = ?
                    WHERE id = ? AND organization_id = ?
                    """).params(providerPaymentId, signature, now, now, now, tx.id(), targetSub.organizationId()).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "Provider payment ID has already been used.");
        }

        recordPaymentAttempt(tx.id(), tx.subscriptionId(), tx.attemptNumber(), attemptEvent,
                PaymentStatus.SUCCEEDED, tx.providerOrderId(), providerPaymentId, actorId, details, now);

        // Supersede any existing ACTIVE/TRIAL subscription on the same org atomically
        SubRow prevActive = orgSubs.stream()
                .filter(s -> s.id() != targetSub.id()
                        && (s.status() == SubscriptionStatus.ACTIVE || s.status() == SubscriptionStatus.TRIAL))
                .findFirst().orElse(null);

        Instant anchor = nowInstant;
        if (prevActive != null) {
            if (targetSub.renewalOfSubscriptionId() != null
                    && targetSub.renewalOfSubscriptionId().longValue() == prevActive.id()
                    && prevActive.expiresAtInstant() != null
                    && prevActive.expiresAtInstant().isAfter(nowInstant)) {
                anchor = prevActive.expiresAtInstant();
            }
            jdbc.sql("""
                    UPDATE organization_subscriptions
                    SET status = 'CANCELLED', cancelled_at = ?, cancellation_reason = ?, updated_at = ?
                    WHERE id = ?
                    """).params(now, "Superseded by paid subscription " + targetSub.subscriptionReference() + ".", now, prevActive.id()).update();
            recordStatusHistory(prevActive.id(), targetSub.organizationId(), actorId, "SUPERSEDED",
                    prevActive.status().name(), SubscriptionStatus.CANCELLED,
                    "Superseded by paid subscription " + targetSub.subscriptionReference(), now);
        }

        Instant finalExpiry = calculateExpiry(anchor, targetSub.billingIntervalSnapshot(),
                targetSub.durationMonthsSnapshot(), 0);
        jdbc.sql("""
                UPDATE organization_subscriptions
                SET status = 'ACTIVE', starts_at = ?, expires_at = ?, activated_by_user_id = ?, updated_at = ?
                WHERE id = ? AND organization_id = ?
                """).params(now, toTimestamp(finalExpiry), actorId, now, targetSub.id(), targetSub.organizationId()).update();

        recordStatusHistory(targetSub.id(), targetSub.organizationId(), actorId, "PAYMENT_VERIFIED",
                targetSub.status().name(), SubscriptionStatus.ACTIVE,
                "Verified payment " + tx.paymentReference(), now);
        notifyOrgAdmins(targetSub.organizationId(), targetSub.organizationKind(),
                "sub-pay-verified:" + tx.id(),
                "Subscription payment verified",
                "Payment " + tx.currency() + " " + tx.amountDecimal() + " settled and " + targetSub.planNameSnapshot() + " is now active.",
                "PAYMENT_VERIFIED");

        return hydrateTransaction(loadTxRow(tx.id()));
    }

    private void applySubPaymentFailure(
            SubRow sub,
            SubTxLock tx,
            String providerPaymentId,
            String reason,
            Long actorId,
            String eventType) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                UPDATE subscription_transactions
                SET status = 'FAILED', provider_payment_id = COALESCE(provider_payment_id, ?),
                    failure_reason = ?, updated_at = ?
                WHERE id = ? AND organization_id = ?
                """).params(providerPaymentId, reason, now, tx.id(), tx.organizationId()).update();
        recordPaymentAttempt(tx.id(), tx.subscriptionId(), tx.attemptNumber(), eventType,
                PaymentStatus.FAILED, tx.providerOrderId(), providerPaymentId, actorId, reason, now);
        notifyOrgAdmins(sub.organizationId(), sub.organizationKind(),
                "sub-pay-failed:" + tx.id() + ":" + tx.attemptNumber(),
                "Subscription payment failed",
                "Payment attempt #" + tx.attemptNumber() + " for " + sub.planNameSnapshot() + " failed: " + reason,
                "PAYMENT_FAILED");
    }

    // -------------------------------------------------------------------------
    // Validity, Clock Sync & Usage Aggregation Helpers
    // -------------------------------------------------------------------------

    static Instant calculateExpiry(Instant start, BillingInterval interval, Integer durationMonths, int trialDays) {
        if (trialDays > 0) {
            return start.plus(trialDays, ChronoUnit.DAYS);
        }
        if (interval == null || interval == BillingInterval.FREE_TIER || interval == BillingInterval.ONGOING) {
            if (durationMonths == null || durationMonths <= 0) {
                return null;
            }
            return ZonedDateTime.ofInstant(start, ZoneOffset.UTC).plusMonths(durationMonths).toInstant();
        }
        int months = durationMonths != null && durationMonths > 0
                ? durationMonths
                : (interval == BillingInterval.YEARLY ? 12 : 1);
        return ZonedDateTime.ofInstant(start, ZoneOffset.UTC).plusMonths(months).toInstant();
    }

    private void synchronizeExpiredSubscriptionsForOrganization(long organizationId) {
        Instant nowInstant = clock.instant();
        List<ExpiredCandidate> due = jdbc.sql("""
                SELECT id, organization_id, organization_kind, plan_name_snapshot, status
                FROM organization_subscriptions
                WHERE organization_id = ? AND status IN ('ACTIVE', 'TRIAL')
                  AND expires_at IS NOT NULL AND expires_at <= ?
                """).params(organizationId, Timestamp.from(nowInstant))
                .query((r, n) -> new ExpiredCandidate(
                        r.getLong("id"),
                        r.getLong("organization_id"),
                        OrganizationKind.valueOf(r.getString("organization_kind")),
                        r.getString("plan_name_snapshot"),
                        SubscriptionStatus.valueOf(r.getString("status"))))
                .list();
        if (due.isEmpty()) {
            return;
        }
        txOps.executeWithoutResult(status -> {
            lockOrganization(organizationId);
            lockOrganizationSubscriptions(organizationId);
            Timestamp now = Timestamp.from(nowInstant);
            for (ExpiredCandidate candidate : due) {
                int changed = jdbc.sql("""
                        UPDATE organization_subscriptions
                        SET status = 'EXPIRED', updated_at = ?
                        WHERE id = ? AND status IN ('ACTIVE', 'TRIAL')
                          AND expires_at IS NOT NULL AND expires_at <= ?
                        """).params(now, candidate.id(), now).update();
                if (changed > 0) {
                    recordStatusHistory(candidate.id(), candidate.organizationId(), null, "EXPIRED",
                            candidate.status().name(), SubscriptionStatus.EXPIRED,
                            "Validity window reached expiration timestamp.", now);
                    notifyOrgAdmins(candidate.organizationId(), candidate.kind(),
                            "sub-expired:" + candidate.id(),
                            "Subscription expired",
                            candidate.planName() + " reached its expiration timestamp. Free initial prototype access and historical records remain accessible.",
                            "EXPIRED");
                }
            }
        });
    }

    private void synchronizeAllExpiredSubscriptions() {
        Instant nowInstant = clock.instant();
        List<Long> orgIds = jdbc.sql("""
                SELECT DISTINCT organization_id FROM organization_subscriptions
                WHERE status IN ('ACTIVE', 'TRIAL') AND expires_at IS NOT NULL AND expires_at <= ?
                """).param(Timestamp.from(nowInstant)).query(Long.class).list();
        for (Long orgId : orgIds) {
            synchronizeExpiredSubscriptionsForOrganization(orgId);
        }
    }

    private UsageCounts loadOrgUsage(long organizationId, OrganizationKind kind) {
        if (kind == OrganizationKind.INDUSTRY) {
            int usedOpportunities = jdbc.sql("""
                    SELECT COUNT(*) FROM industry_opportunities
                    WHERE industry_id = ? AND status <> 'ARCHIVED'
                    """).param(organizationId).query(Integer.class).single();
            int usedStaff = jdbc.sql("""
                    SELECT COUNT(*) FROM industry_staff
                    WHERE industry_id = ? AND is_active = TRUE
                    """).param(organizationId).query(Integer.class).single();
            return new UsageCounts(usedOpportunities, null, usedStaff);
        }
        ZonedDateTime monthStart = ZonedDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
                .withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS);
        ZonedDateTime nextMonth = monthStart.plusMonths(1);
        int usedBookingsMonth = jdbc.sql("""
                SELECT COUNT(*) FROM bookings
                WHERE college_id = ? AND booking_status <> 'DRAFT'
                  AND created_at >= ? AND created_at < ?
                """).params(organizationId, Timestamp.from(monthStart.toInstant()), Timestamp.from(nextMonth.toInstant()))
                .query(Integer.class).single();
        int usedCoordinators = jdbc.sql("""
                SELECT COUNT(*) FROM college_faculty_coordinators
                WHERE college_id = ? AND is_active = TRUE
                """).param(organizationId).query(Integer.class).single();
        return new UsageCounts(null, usedBookingsMonth, usedCoordinators);
    }

    private SubscriptionEntitlementSummary buildEntitlementSummary(OrgScope scope, SubRow activeRow, UsageCounts usage) {
        if (activeRow == null) {
            return new SubscriptionEntitlementSummary(
                    scope.organizationId(),
                    scope.organizationName(),
                    scope.kind(),
                    null,
                    scope.kind() == OrganizationKind.COLLEGE ? "COLLEGE_FREE_INITIAL" : "INDUSTRY_FREE_INITIAL",
                    "Free Initial Access (Default Prototype Policy)",
                    true,
                    true,
                    List.of(
                            "Full verified organization workflow access (AGENTS.md Rule 15)",
                            "Existing opportunities, bookings, attendance, assessments, and certificates remain accessible"),
                    usage.usedOpportunities(),
                    null,
                    usage.usedBookingsThisMonth(),
                    null,
                    usage.usedStaffSeats(),
                    null,
                    null,
                    null,
                    FREE_INITIAL_POLICY);
        }
        List<String> features = loadPlanFeatures(activeRow.planId());
        return new SubscriptionEntitlementSummary(
                scope.organizationId(),
                scope.organizationName(),
                scope.kind(),
                activeRow.status(),
                activeRow.planCodeSnapshot(),
                activeRow.planNameSnapshot(),
                activeRow.freeTierSnapshot(),
                true,
                features,
                usage.usedOpportunities(),
                activeRow.maxOpportunitiesSnapshot(),
                usage.usedBookingsThisMonth(),
                activeRow.maxBookingsPerMonthSnapshot(),
                usage.usedStaffSeats(),
                activeRow.maxStaffSeatsSnapshot(),
                activeRow.startsAt(),
                activeRow.expiresAt(),
                FREE_INITIAL_POLICY);
    }

    // -------------------------------------------------------------------------
    // Authorization Scope Helpers
    // -------------------------------------------------------------------------

    private OrgScope requireCollegeScope(long actorId, boolean adminOnly) {
        List<OrgRoleRow> rows = jdbc.sql("""
                SELECT o.id AS org_id, o.name AS org_name, o.kind, r.code, fc.is_active AS fc_active
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL AND o.rejected_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators fc ON fc.college_id = o.id AND fc.user_id = u.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND r.code IN ('COLLEGE_ADMIN', 'FACULTY_COORDINATOR')
                """).param(actorId).query((r, n) -> new OrgRoleRow(
                r.getLong("org_id"), r.getString("org_name"),
                OrganizationKind.valueOf(r.getString("kind")), r.getString("code"),
                r.getObject("fc_active", Boolean.class))).list();
        if (rows.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "Verified college authorization is required.");
        }
        boolean isAdmin = rows.stream().anyMatch(r -> "COLLEGE_ADMIN".equals(r.code()));
        if (isAdmin) {
            OrgRoleRow first = rows.getFirst();
            return new OrgScope(first.orgId(), first.orgName(), first.kind());
        }
        if (adminOnly) {
            throw new ResponseStatusException(FORBIDDEN, "Only college administrators can manage subscriptions.");
        }
        OrgRoleRow activeCoordinator = rows.stream()
                .filter(r -> "FACULTY_COORDINATOR".equals(r.code()) && Boolean.TRUE.equals(r.staffActive()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "Active faculty coordinator access is required."));
        return new OrgScope(activeCoordinator.orgId(), activeCoordinator.orgName(), activeCoordinator.kind());
    }

    private OrgScope requireIndustryScope(long actorId, boolean adminOnly) {
        List<OrgRoleRow> rows = jdbc.sql("""
                SELECT o.id AS org_id, o.name AS org_name, o.kind, r.code, s.is_active AS staff_active
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL AND o.rejected_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff s ON s.industry_id = o.id AND s.user_id = u.id AND s.role_code = r.code
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND r.code IN ('INDUSTRY_ADMIN', 'INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR')
                """).param(actorId).query((r, n) -> new OrgRoleRow(
                r.getLong("org_id"), r.getString("org_name"),
                OrganizationKind.valueOf(r.getString("kind")), r.getString("code"),
                r.getObject("staff_active", Boolean.class))).list();
        if (rows.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "Verified industry authorization is required.");
        }
        boolean isAdmin = rows.stream().anyMatch(r -> "INDUSTRY_ADMIN".equals(r.code()));
        if (isAdmin) {
            OrgRoleRow first = rows.getFirst();
            return new OrgScope(first.orgId(), first.orgName(), first.kind());
        }
        if (adminOnly) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators can manage subscriptions.");
        }
        OrgRoleRow activeStaff = rows.stream()
                .filter(r -> ("INDUSTRY_SUPERVISOR".equals(r.code()) || "INDUSTRY_MENTOR".equals(r.code()))
                        && Boolean.TRUE.equals(r.staffActive()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "Active industry staff access is required."));
        return new OrgScope(activeStaff.orgId(), activeStaff.orgName(), activeStaff.kind());
    }

    // -------------------------------------------------------------------------
    // DB Queries, Locks & Notifications
    // -------------------------------------------------------------------------

    private void lockOrganization(long organizationId) {
        jdbc.sql("SELECT id FROM organizations WHERE id = ? FOR UPDATE")
                .param(organizationId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Organization not found."));
    }

    private List<SubRow> lockOrganizationSubscriptions(long organizationId) {
        List<Long> ids = jdbc.sql("""
                SELECT id FROM organization_subscriptions
                WHERE organization_id = ?
                ORDER BY id ASC
                FOR UPDATE
                """).param(organizationId).query(Long.class).list();
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SUB_SELECT + " WHERE os.organization_id = ? ORDER BY os.created_at DESC, os.id DESC")
                .param(organizationId).query(SubscriptionService::subRow).list();
    }

    private SubRow lockSubscriptionForOrg(long organizationId, long subscriptionId) {
        return lockOrganizationSubscriptions(organizationId).stream()
                .filter(s -> s.id() == subscriptionId)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,
                        "Subscription not found for this organization."));
    }

    private SubTxLock lockTransaction(long organizationId, long paymentId) {
        return jdbc.sql("""
                SELECT id, subscription_id, organization_id, initiated_by_user_id,
                       provider_order_id, provider_payment_id, amount_minor, currency,
                       status, attempt_number
                FROM subscription_transactions
                WHERE id = ? AND organization_id = ?
                FOR UPDATE
                """).params(paymentId, organizationId)
                .query(SubscriptionService::subTxLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND,
                        "Subscription payment transaction not found for this organization."));
    }

    private PlanRow lockPlan(long planId) {
        jdbc.sql("SELECT id FROM subscription_plans WHERE id = ? FOR UPDATE")
                .param(planId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription plan not found."));
        return loadPlanRow(planId);
    }

    private PlanRow loadPlanRow(long planId) {
        return jdbc.sql("""
                SELECT id, code, name, description, audience, price_amount, currency, billing_interval,
                       duration_months, free_tier, trial_days, max_opportunities, max_bookings_per_month,
                       max_staff_seats, is_active,
                       DATE_FORMAT(created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                       DATE_FORMAT(updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
                FROM subscription_plans WHERE id = ?
                """).param(planId).query(SubscriptionService::planRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription plan not found."));
    }

    private SubscriptionPlanRecord loadPlanRecord(long planId) {
        return hydratePlans(List.of(loadPlanRow(planId))).getFirst();
    }

    private List<SubscriptionPlanRecord> hydratePlans(List<PlanRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<String>> featureMap = new HashMap<>();
        String placeholders = String.join(",", Collections.nCopies(rows.size(), "?"));
        var spec = jdbc.sql("SELECT plan_id, feature_text FROM subscription_plan_features WHERE plan_id IN ("
                + placeholders + ") ORDER BY plan_id ASC, sort_order ASC");
        for (PlanRow row : rows) spec = spec.param(row.id());
        spec.query((r, n) -> {
            featureMap.computeIfAbsent(r.getLong("plan_id"), k -> new ArrayList<>()).add(r.getString("feature_text"));
            return null;
        }).list();

        return rows.stream()
                .map(row -> new SubscriptionPlanRecord(
                        row.id(),
                        row.code(),
                        row.name(),
                        row.description(),
                        row.audience(),
                        row.priceAmount(),
                        row.currency(),
                        row.billingInterval(),
                        row.durationMonths(),
                        row.freeTier(),
                        row.trialDays(),
                        row.active(),
                        featureMap.getOrDefault(row.id(), List.of()),
                        row.maxOpportunities(),
                        row.maxBookingsPerMonth(),
                        row.maxStaffSeats(),
                        row.createdAt(),
                        row.updatedAt()))
                .toList();
    }

    private List<String> loadPlanFeatures(long planId) {
        return jdbc.sql("SELECT feature_text FROM subscription_plan_features WHERE plan_id = ? ORDER BY sort_order ASC")
                .param(planId).query(String.class).list();
    }

    private void replacePlanFeatures(long planId, List<String> features) {
        jdbc.sql("DELETE FROM subscription_plan_features WHERE plan_id = ?").param(planId).update();
        for (int i = 0; i < features.size(); i++) {
            jdbc.sql("INSERT INTO subscription_plan_features (plan_id, sort_order, feature_text) VALUES (?, ?, ?)")
                    .params(planId, i + 1, features.get(i)).update();
        }
    }

    private SubRow loadSubRow(long subscriptionId) {
        return jdbc.sql(SUB_SELECT + " WHERE os.id = ?")
                .param(subscriptionId).query(SubscriptionService::subRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription record not found."));
    }

    private SubTxRow loadTxRow(long paymentId) {
        return jdbc.sql(SUB_TX_SELECT + " WHERE st.id = ?")
                .param(paymentId).query(SubscriptionService::subTxRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Subscription payment transaction not found."));
    }

    private List<SubscriptionTransactionRecord> loadTransactionsForSubscription(long subscriptionId) {
        return jdbc.sql(SUB_TX_SELECT + " WHERE st.subscription_id = ? ORDER BY st.attempt_number DESC, st.id DESC")
                .param(subscriptionId).query(SubscriptionService::subTxRow).list()
                .stream().map(this::hydrateTransaction).toList();
    }

    private SubscriptionTransactionRecord hydrateTransaction(SubTxRow row) {
        List<SubscriptionPaymentAttemptEntry> attempts = jdbc.sql("""
                SELECT id, attempt_number, event_type, status, provider_order_id, provider_payment_id,
                       details, DATE_FORMAT(occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM subscription_payment_attempts
                WHERE subscription_transaction_id = ?
                ORDER BY id ASC
                """).param(row.id()).query(SubscriptionService::attemptRow).list();
        return new SubscriptionTransactionRecord(
                row.id(),
                row.paymentReference(),
                row.subscriptionId(),
                row.subscriptionReference(),
                row.organizationId(),
                row.organizationName(),
                row.organizationKind(),
                row.planName(),
                row.amount(),
                row.amountMinor(),
                row.currency(),
                row.subscriptionStatus(),
                row.paymentStatus(),
                row.provider(),
                paymentProvider.isConfigured() ? paymentProvider.publicKeyId() : null,
                row.providerOrderId(),
                row.providerPaymentId(),
                row.attemptNumber(),
                row.failureReason(),
                row.reconciliationRequired(),
                row.reconciliationReason(),
                true,
                row.initiatedByName(),
                row.verifiedAt(),
                row.settledAt(),
                row.createdAt(),
                row.updatedAt(),
                attempts);
    }

    private List<SubscriptionStatusHistoryEntry> loadStatusHistory(long subscriptionId) {
        return jdbc.sql("""
                SELECT h.id, h.subscription_id, h.event_type, h.previous_status, h.new_status,
                       h.actor_user_id, COALESCE(reg.display_name, u.email_normalized, 'System Clock') AS actor_name,
                       h.reason, DATE_FORMAT(h.occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM subscription_status_history h
                LEFT JOIN users u ON u.id = h.actor_user_id
                LEFT JOIN account_registrations reg ON reg.user_id = h.actor_user_id
                WHERE h.subscription_id = ?
                ORDER BY h.occurred_at DESC, h.id DESC
                """).param(subscriptionId).query((r, n) -> new SubscriptionStatusHistoryEntry(
                r.getLong("id"),
                r.getLong("subscription_id"),
                r.getString("event_type"),
                r.getString("previous_status"),
                SubscriptionStatus.valueOf(r.getString("new_status")),
                r.getObject("actor_user_id", Long.class),
                r.getString("actor_name"),
                r.getString("reason"),
                r.getString("occurred_at"))).list();
    }

    private long recordStatusHistory(long subscriptionId, long organizationId, Long actorUserId, String eventType,
                                     String previousStatus, SubscriptionStatus newStatus, String reason, Timestamp occurredAt) {
        jdbc.sql("""
                INSERT INTO subscription_status_history
                    (subscription_id, organization_id, actor_user_id, event_type, previous_status, new_status, reason, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """).params(subscriptionId, organizationId, actorUserId, eventType,
                previousStatus, newStatus.name(), reason, occurredAt).update();
        return lastInsertedId();
    }

    private void recordPaymentAttempt(long txId, long subscriptionId, int attemptNumber, String eventType,
                                      PaymentStatus status, String providerOrderId, String providerPaymentId,
                                      Long actorId, String details, Timestamp occurredAt) {
        jdbc.sql("""
                INSERT INTO subscription_payment_attempts
                    (subscription_transaction_id, subscription_id, attempt_number, event_type,
                     status, provider_order_id, provider_payment_id, actor_id, details, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(txId, subscriptionId, attemptNumber, eventType, status.name(),
                providerOrderId, providerPaymentId, actorId, details, occurredAt).update();
    }

    private void recordAdminAudit(long actorId, String action, String targetType, long targetId, String outcome, String reason) {
        jdbc.sql("""
                INSERT INTO admin_audit_events (actor_id, action, target_type, target_id, outcome, reason, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """).params(actorId, action, targetType, targetId, outcome, reason, Timestamp.from(clock.instant())).update();
    }

    private void notifyOrgAdmins(long organizationId, OrganizationKind kind, String eventKey,
                                 String title, String description, String actionLabel) {
        String adminRole = kind == OrganizationKind.COLLEGE ? "COLLEGE_ADMIN" : "INDUSTRY_ADMIN";
        List<Long> recipients = jdbc.sql("""
                SELECT DISTINCT a.user_id
                FROM account_registrations a
                JOIN organizations o ON o.id = a.organization_id
                JOIN users u ON u.id = a.user_id
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = ?
                WHERE a.organization_id = ?
                  AND a.verified_at IS NOT NULL
                  AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL AND o.rejected_at IS NULL
                  AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).params(adminRole, organizationId).query(Long.class).list();
        if (recipients.isEmpty()) {
            return;
        }
        String targetPath = kind == OrganizationKind.COLLEGE ? "/college?tab=subscription" : "/industry?tab=subscription";
        notifications.emitToUsers(recipients, eventKey, NotificationType.SUBSCRIPTION_UPDATE,
                title, description + " [" + actionLabel + "]", targetPath, "View subscription");
    }

    // -------------------------------------------------------------------------
    // Validation & Formatting Helpers
    // -------------------------------------------------------------------------

    private static PlanValidated validatePlanFields(
            String nameRaw,
            String descriptionRaw,
            PlanAudience audience,
            BigDecimal priceRaw,
            String currencyRaw,
            BillingInterval interval,
            Integer durationMonths,
            boolean freeTier,
            Integer trialDaysRaw,
            Integer maxOpportunities,
            Integer maxBookingsPerMonth,
            Integer maxStaffSeats,
            List<String> featuresRaw) {
        String name = requiredText(nameRaw, 120, "Plan name must be between 2 and 120 characters.");
        if (name.length() < 2) {
            throw new ResponseStatusException(BAD_REQUEST, "Plan name must be at least 2 characters.");
        }
        String description = optionalMaxText(descriptionRaw, 500, "Description must be 500 characters or fewer.");
        if (audience == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Plan audience is required.");
        }
        String currency = currencyRaw == null || currencyRaw.isBlank()
                ? "INR" : currencyRaw.strip().toUpperCase(Locale.ROOT);
        if (!"INR".equals(currency)) {
            throw new ResponseStatusException(BAD_REQUEST, "Only INR currency is supported in the prototype.");
        }
        if (interval == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Billing interval is required.");
        }
        BigDecimal price = priceRaw == null ? BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY) : normalizeDecimal(priceRaw);
        if (price.compareTo(BigDecimal.ZERO) < 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Plan price must not be negative.");
        }
        if (freeTier && price.compareTo(BigDecimal.ZERO) != 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Free tier plans must have price 0.00.");
        }
        if (!freeTier && price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Paid plans must have a positive price.");
        }
        Integer effectiveMonths = durationMonths;
        if (interval == BillingInterval.MONTHLY) {
            effectiveMonths = durationMonths == null ? 1 : durationMonths;
            if (effectiveMonths < 1 || effectiveMonths > 36) {
                throw new ResponseStatusException(BAD_REQUEST, "Monthly duration must be between 1 and 36 months.");
            }
        } else if (interval == BillingInterval.YEARLY) {
            effectiveMonths = durationMonths == null ? 12 : durationMonths;
            if (effectiveMonths < 12 || effectiveMonths > 60) {
                throw new ResponseStatusException(BAD_REQUEST, "Yearly duration must be between 12 and 60 months.");
            }
        } else if (durationMonths != null && (durationMonths < 1 || durationMonths > 60)) {
            throw new ResponseStatusException(BAD_REQUEST, "Duration months must be between 1 and 60.");
        }

        int trialDays = trialDaysRaw == null ? 0 : trialDaysRaw;
        if (trialDays < 0 || trialDays > 90) {
            throw new ResponseStatusException(BAD_REQUEST, "Trial days must be between 0 and 90.");
        }
        if (trialDays > 0 && !freeTier) {
            throw new ResponseStatusException(BAD_REQUEST, "Trial plans must be marked as freeTier=true.");
        }
        if (isNegative(maxOpportunities) || isNegative(maxBookingsPerMonth) || isNegative(maxStaffSeats)) {
            throw new ResponseStatusException(BAD_REQUEST, "Feature limits must not be negative.");
        }

        List<String> features = new ArrayList<>();
        if (featuresRaw != null) {
            for (String f : featuresRaw) {
                String cleaned = clean(f);
                if (cleaned != null) {
                    if (cleaned.length() > 200) {
                        throw new ResponseStatusException(BAD_REQUEST, "Each feature label must be 200 characters or fewer.");
                    }
                    features.add(cleaned);
                }
            }
        }
        return new PlanValidated(name, description, audience, price, currency, interval, effectiveMonths,
                freeTier, trialDays, maxOpportunities, maxBookingsPerMonth, maxStaffSeats, features);
    }

    private static boolean isNegative(Integer v) {
        return v != null && v < 0;
    }

    private static BigDecimal normalizeDecimal(BigDecimal raw) {
        try {
            return raw.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException tooManyDecimals) {
            throw new ResponseStatusException(BAD_REQUEST, "Monetary amounts support at most 2 decimal places.");
        }
    }

    private static String normalizePlanCode(String raw) {
        String clean = requiredText(raw, 48, "Plan code must be between 3 and 48 characters.").toUpperCase(Locale.ROOT);
        if (!clean.matches("[A-Z0-9][A-Z0-9_-]{2,47}")) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Plan code may only contain A-Z, 0-9, underscore, or hyphen (3-48 chars).");
        }
        return clean;
    }

    private OrganizationSubscriptionRecord toSubRecord(SubRow row, UsageCounts usage) {
        return new OrganizationSubscriptionRecord(
                row.id(),
                row.subscriptionReference(),
                row.organizationId(),
                row.organizationName(),
                row.organizationKind(),
                row.planId(),
                row.planCodeSnapshot(),
                row.planNameSnapshot(),
                row.status(),
                row.startsAt(),
                row.expiresAt(),
                row.cancelledAt(),
                row.freeTierSnapshot(),
                row.priceAmountSnapshot(),
                row.currencySnapshot(),
                row.billingIntervalSnapshot(),
                usage.usedOpportunities(),
                row.maxOpportunitiesSnapshot(),
                usage.usedBookingsThisMonth(),
                row.maxBookingsPerMonthSnapshot(),
                usage.usedStaffSeats(),
                row.maxStaffSeatsSnapshot(),
                row.latestPaymentReference(),
                row.latestPaymentStatus(),
                row.createdAt());
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant parseUtcIso(String text) {
        return text == null ? null : Instant.from(ISO_UTC.parse(text));
    }

    private static long toMinorUnits(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact();
    }

    private static String generateSubscriptionReference() {
        return "SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private static String generateSubPaymentRef() {
        return "SUBPAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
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

    private static String requiredText(String raw, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned == null || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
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

    // -------------------------------------------------------------------------
    // Row Mappers & Internal Records
    // -------------------------------------------------------------------------

    private static PlanRow planRow(ResultSet r, int ignored) throws SQLException {
        return new PlanRow(
                r.getLong("id"),
                r.getString("code"),
                r.getString("name"),
                r.getString("description"),
                PlanAudience.valueOf(r.getString("audience")),
                r.getBigDecimal("price_amount"),
                r.getString("currency"),
                BillingInterval.valueOf(r.getString("billing_interval")),
                r.getObject("duration_months", Integer.class),
                r.getBoolean("free_tier"),
                r.getInt("trial_days"),
                r.getObject("max_opportunities", Integer.class),
                r.getObject("max_bookings_per_month", Integer.class),
                r.getObject("max_staff_seats", Integer.class),
                r.getBoolean("is_active"),
                r.getString("created_at"),
                r.getString("updated_at"));
    }

    private static SubRow subRow(ResultSet r, int ignored) throws SQLException {
        String startsAt = r.getString("starts_at");
        String expiresAt = r.getString("expires_at");
        return new SubRow(
                r.getLong("id"),
                r.getString("subscription_reference"),
                r.getLong("organization_id"),
                r.getString("organization_name"),
                OrganizationKind.valueOf(r.getString("organization_kind")),
                r.getLong("plan_id"),
                r.getString("plan_code_snapshot"),
                r.getString("plan_name_snapshot"),
                r.getBigDecimal("price_amount_snapshot"),
                r.getString("currency_snapshot"),
                BillingInterval.valueOf(r.getString("billing_interval_snapshot")),
                r.getObject("duration_months_snapshot", Integer.class),
                r.getBoolean("free_tier_snapshot"),
                r.getObject("max_opportunities_snapshot", Integer.class),
                r.getObject("max_bookings_per_month_snapshot", Integer.class),
                r.getObject("max_staff_seats_snapshot", Integer.class),
                SubscriptionStatus.valueOf(r.getString("status")),
                startsAt,
                expiresAt,
                parseUtcIso(expiresAt),
                r.getString("cancelled_at"),
                r.getObject("renewal_of_subscription_id", Long.class),
                r.getString("latest_payment_reference"),
                r.getString("latest_payment_status"),
                r.getString("created_at"));
    }

    private static SubTxRow subTxRow(ResultSet r, int ignored) throws SQLException {
        return new SubTxRow(
                r.getLong("id"),
                r.getString("payment_reference"),
                r.getLong("subscription_id"),
                r.getString("subscription_reference"),
                r.getLong("organization_id"),
                r.getString("organization_name"),
                OrganizationKind.valueOf(r.getString("organization_kind")),
                r.getString("plan_name"),
                r.getBigDecimal("amount"),
                r.getLong("amount_minor"),
                r.getString("currency"),
                SubscriptionStatus.valueOf(r.getString("subscription_status")),
                PaymentStatus.valueOf(r.getString("payment_status")),
                r.getString("provider"),
                r.getString("provider_order_id"),
                r.getString("provider_payment_id"),
                r.getInt("attempt_number"),
                r.getString("failure_reason"),
                r.getBoolean("reconciliation_required"),
                r.getString("reconciliation_reason"),
                r.getString("initiated_by_name"),
                r.getString("verified_at"),
                r.getString("settled_at"),
                r.getString("created_at"),
                r.getString("updated_at"));
    }

    private static SubTxLock subTxLockRow(ResultSet r, int ignored) throws SQLException {
        long amountMinor = r.getLong("amount_minor");
        return new SubTxLock(
                r.getLong("id"),
                r.getLong("subscription_id"),
                r.getLong("organization_id"),
                r.getLong("initiated_by_user_id"),
                r.getString("provider_order_id"),
                r.getString("provider_payment_id"),
                amountMinor,
                BigDecimal.valueOf(amountMinor, 2),
                r.getString("currency"),
                PaymentStatus.valueOf(r.getString("status")),
                r.getInt("attempt_number"),
                "SUBPAY-" + r.getLong("id"));
    }

    private static SubscriptionPaymentAttemptEntry attemptRow(ResultSet r, int ignored) throws SQLException {
        return new SubscriptionPaymentAttemptEntry(
                r.getLong("id"),
                r.getInt("attempt_number"),
                r.getString("event_type"),
                PaymentStatus.valueOf(r.getString("status")),
                r.getString("provider_order_id"),
                r.getString("provider_payment_id"),
                r.getString("details"),
                r.getString("occurred_at"));
    }

    private record OrgScope(long organizationId, String organizationName, OrganizationKind kind) {}
    private record OrgRoleRow(long orgId, String orgName, OrganizationKind kind, String code, Boolean staffActive) {}
    private record UsageCounts(Integer usedOpportunities, Integer usedBookingsThisMonth, Integer usedStaffSeats) {}
    private record ExpiredCandidate(long id, long organizationId, OrganizationKind kind, String planName, SubscriptionStatus status) {}
    private record PendingSubTx(long txId, long subscriptionId, String subscriptionReference, long amountMinor,
                                String currency, String receipt, int attemptNumber) {}
    private record PlanValidated(String name, String description, PlanAudience audience, BigDecimal priceAmount,
                                 String currency, BillingInterval billingInterval, Integer durationMonths,
                                 boolean freeTier, int trialDays, Integer maxOpportunities,
                                 Integer maxBookingsPerMonth, Integer maxStaffSeats, List<String> features) {}
    private record PlanRow(long id, String code, String name, String description, PlanAudience audience,
                           BigDecimal priceAmount, String currency, BillingInterval billingInterval,
                           Integer durationMonths, boolean freeTier, int trialDays, Integer maxOpportunities,
                           Integer maxBookingsPerMonth, Integer maxStaffSeats, boolean active,
                           String createdAt, String updatedAt) {}
    private record SubRow(long id, String subscriptionReference, long organizationId, String organizationName,
                          OrganizationKind organizationKind, long planId, String planCodeSnapshot,
                          String planNameSnapshot, BigDecimal priceAmountSnapshot, String currencySnapshot,
                          BillingInterval billingIntervalSnapshot, Integer durationMonthsSnapshot,
                          boolean freeTierSnapshot, Integer maxOpportunitiesSnapshot,
                          Integer maxBookingsPerMonthSnapshot, Integer maxStaffSeatsSnapshot,
                          SubscriptionStatus status, String startsAt, String expiresAt, Instant expiresAtInstant,
                          String cancelledAt, Long renewalOfSubscriptionId, String latestPaymentReference, String latestPaymentStatus,
                          String createdAt) {}
    private record SubTxRow(long id, String paymentReference, long subscriptionId, String subscriptionReference,
                            long organizationId, String organizationName, OrganizationKind organizationKind,
                            String planName, BigDecimal amount, long amountMinor, String currency,
                            SubscriptionStatus subscriptionStatus, PaymentStatus paymentStatus,
                            String provider, String providerOrderId, String providerPaymentId,
                            int attemptNumber, String failureReason, boolean reconciliationRequired,
                            String reconciliationReason, String initiatedByName,
                            String verifiedAt, String settledAt, String createdAt, String updatedAt) {}
    private record SubTxLock(long id, long subscriptionId, long organizationId, long initiatedByUserId,
                             String providerOrderId, String providerPaymentId, long amountMinor,
                             BigDecimal amountDecimal, String currency, PaymentStatus status,
                             int attemptNumber, String paymentReference) {}
}
