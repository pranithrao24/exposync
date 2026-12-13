# ExpoSync — Phase 9 Subscription Management API Contract

> **Scope & Status**: Implemented and verified on `feature/backend` (`V15__subscription_management.sql`). **Live V8–V15 migrations, live backend restart, `feature/frontend` wiring, and external Razorpay Test Mode sandbox verification remain pending.**

---

## Architecture, Eligibility & Business Rules

1. **Eligible Organizations (`AGENTS.md` Rule 15 & `DATABASE_ARCHITECTURE.md`)**:
   - Covers `COLLEGE` and `INDUSTRY` organizations only (`OrganizationKind`).
   - **Students are completely excluded** from subscription billing (`403 Forbidden` across all subscription endpoints).
   - Paid/active subscription changes (`ACTIVATE`, `RENEW`, `UPGRADE`, payment initiation) require a **verified, non-suspended, non-rejected organization** and an active verified `COLLEGE_ADMIN` or `INDUSTRY_ADMIN` principal.
   - `FACULTY_COORDINATOR`, `INDUSTRY_SUPERVISOR`, and `INDUSTRY_MENTOR` receive **read-only access** (`GET /plans`, `GET`, `GET /entitlements`, `GET /payments`); all mutation requests return `403 Forbidden`.
   - `PLATFORM_ADMIN` manages catalog plans, views organization subscription summaries/details, and performs audited lifecycle oversight (`ACTIVATE`, `SUSPEND`, `EXPIRE`). Platform Admin cannot manually mark an unpaid paid-tier subscription active (`409 Conflict`).

2. **Demonstration Subscription Plans (Seeded by `V15`, Demonstration-Only)**:
   Commercial pricing is not prescribed by `PROTOTYPE_SCOPE.md`, so `V15` seeds 4 clearly marked demonstration plans without creating any fabricated organization subscriptions or payments:
   - `COLLEGE_FREE_STARTER`: `College Free Initial Tier`, `COLLEGE`, `INR 0.00`, `FREE_TIER` (`freeTier = true`, ongoing)
   - `COLLEGE_PRO_MONTHLY`: `College Pro Monthly (Demo)`, `COLLEGE`, `INR 1499.00`, `MONTHLY` (`durationMonths = 1`, `maxBookingsPerMonth = 100`, `maxStaffSeats = 25`)
   - `INDUSTRY_FREE_STARTER`: `Industry Free Initial Tier`, `INDUSTRY`, `INR 0.00`, `FREE_TIER` (`freeTier = true`, ongoing)
   - `INDUSTRY_PRO_MONTHLY`: `Industry Pro Monthly (Demo)`, `INDUSTRY`, `INR 2499.00`, `MONTHLY` (`durationMonths = 1`, `maxOpportunities = 50`, `maxStaffSeats = 25`)
   - Plan edits or deactivations preserve immutable pricing and quota snapshots (`*_snapshot`) on existing `organization_subscriptions` rows.
   - **Plan Code & Snapshot Reconciliation (`DATABASE_ARCHITECTURE.md`)**: `V15` enforces unique normalized plan codes (`uq_sub_plan_code`) in `subscription_plans` and preserves historical commercial terms via immutable snapshot columns (`plan_code_snapshot`, `plan_name_snapshot`, `price_amount_snapshot`, `currency_snapshot`, `billing_interval_snapshot`, `duration_months_snapshot`, `free_tier_snapshot`, `max_*_snapshot`) on every `organization_subscriptions` row rather than maintaining a separate `plan_version` composite key.
   - **Inactive Plans & Trials**: Previously purchased subscriptions remain valid if their plan is later deactivated, whereas **new activations, upgrades, and renewals on deactivated (`is_active = FALSE`) plans return `409 Conflict`**. Repeated trial activation (`trialDays > 0`) by an organization with prior `TRIAL` history is rejected (`409 Conflict`).

3. **Feature Entitlements & Backward Compatibility Policy**:
   - **No undocumented hard blockers**: In accordance with `AGENTS.md` Rule 15 and `PROTOTYPE_SCOPE.md`, existing workflows (opportunities, bookings, attendance, assessments, exposure passports, certificates, reviews) remain **accessible** for verified organizations both before activating a plan (`freeInitialAccess = true`, `effectiveAccess = true`) and after a paid/trial plan expires.
   - Entitlement endpoints expose live database usage counters (`usedOpportunities`, `usedBookingsThisMonth`, `usedStaffSeats`) alongside plan limits (`maxOpportunities`, `maxBookingsPerMonth`, `maxStaffSeats`).

4. **Subscription Lifecycle, Uniqueness & Validity**:
   - Statuses (`SUBSCRIPTION_STATUSES` matching `frontend/src/types/subscription.ts`): `ACTIVE`, `TRIAL`, `PENDING_PAYMENT`, `EXPIRED`, `CANCELLED`.
   - Database generated-column locks:
     - `uq_org_sub_active` (`active_org_lock`): guarantees **at most one `ACTIVE` or `TRIAL` subscription** per organization.
     - `uq_org_sub_pending` (`pending_org_lock`): permits **at most one `PENDING_PAYMENT` upgrade/renewal checkout** alongside an existing `ACTIVE`/`TRIAL` tier without interrupting active service.
   - Calendar validity uses UTC `ZonedDateTime.plusMonths(...)` / `plusYears(...)` / `ChronoUnit.DAYS` (handling leap years and variable month lengths) via injectable `Clock`.
   - Exact expiration boundary (`now >= expiresAt`): synchronized lazily and idempotently (`EXPIRED`) on reads and lifecycle mutations, recording `subscription_status_history` and emitting a deduplicated `SUBSCRIPTION_UPDATE` alert.
   - **Upgrade (`UPGRADE`) vs Renewal (`RENEW`) Validity**:
     - `RENEW` on the same paid plan before expiration anchors at `prevActive.expiresAt` (`startsAt = now`, `expiresAt = calculateExpiry(prevActive.expiresAt)`), superseding the prior row (`CANCELLED`) on settlement so remaining validity is preserved.
     - `RENEW` after expiration starts fresh from `now`.
     - `UPGRADE` replaces the prior active tier upon settlement starting from `now` (`expiresAt = calculateExpiry(now)`).
   - **Admin `SUSPEND`**: Transitions to `CANCELLED` (matching frontend `SUBSCRIPTION_STATUSES` verbatim) and logs `ADMIN_SUSPENDED` in `subscription_status_history` and `admin_audit_events`.

5. **Subscription Payments (Razorpay Test Mode, Separate from Bookings)**:
   - Stored exclusively in `subscription_transactions` & `subscription_payment_attempts` (never in booking `payment_transactions`), with receipt prefix `SUB-...` and Razorpay order notes `{"referenceType": "SUBSCRIPTION", "subscriptionReference": "SUB-..."}`.
   - Reuses `PaymentProvider` (`rzp_test_*` enforced via env vars; unconfigured returns HTTP `503 Service Unavailable`).
   - **Timeout & Ambiguous Order Handling**: Phase 1 reserves an active checkout lock (`PENDING-SUBPAY-...`) in a short DB transaction; Phase 2 performs external Razorpay `/orders` HTTP I/O strictly **outside** database row locks (with 5s connect / 10s read timeouts). Failed or timed-out calls move the attempt to `FAILED`; subsequent `/fail` or `/retry` calls reconcile `/orders/{id}/payments` & `/orders/{id}` upstream before creating a new payable order.
   - **Authoritative Webhook Routing**: Webhooks arrive at the single HMAC-verified `POST /api/v1/payments/webhooks/razorpay` endpoint, validate raw-byte signatures first, and route primarily by authoritative stored `provider_order_id` (`payment_transactions` vs `subscription_transactions`), rejecting conflicting `notes.referenceType` values (`UNMATCHED`), deduplicating via `payment_webhook_events`, and flagging late captures on cancelled/expired subscriptions for reconciliation (`reconciliationRequired = true`).

---

## Endpoints (`28` Endpoints + Shared Webhook Dispatch)

### Platform Admin (`ROLE_PLATFORM_ADMIN` — `/api/v1/admin`)

| Method | Path | Request Body / Query | Response | Notes |
|---|---|---|---|---|
| `GET` | `/api/v1/admin/subscription-plans` | `?audience=&activeOnly=` | `200` `SubscriptionPlanRecord[]` | Lists all plans including inactive |
| `POST` | `/api/v1/admin/subscription-plans` | `CreatePlanRequest` | `201` `SubscriptionPlanRecord` | Unique `code` (`409` on duplicate), validated `INR` price |
| `PUT` | `/api/v1/admin/subscription-plans/{planId}` | `UpdatePlanRequest` | `200` `SubscriptionPlanRecord` | Updates future pricing/features; preserves snapshots |
| `PATCH` | `/api/v1/admin/subscription-plans/{planId}/status` | `{ active, reason }` | `200` `SubscriptionPlanRecord` | Deactivating preserves active org subscriptions |
| `GET` | `/api/v1/admin/subscriptions` | `?search=&organizationKind=&status=&planCode=&page=&size=` | `200` `SubscriptionPage<OrganizationSubscriptionRecord>` | Syncs due expirations before listing |
| `GET` | `/api/v1/admin/subscriptions/summary` | — | `200` `SubscriptionAdminSummary` | Status, kind, and free/paid tier aggregates |
| `GET` | `/api/v1/admin/subscriptions/{subscriptionId}` | — | `200` `SubscriptionAdminDetail` | Includes `subscription`, `history`, `transactions` |
| `POST` | `/api/v1/admin/subscriptions/{subscriptionId}/action` | `{ action: ACTIVATE\|SUSPEND\|EXPIRE, reason }` | `200` `OrganizationSubscriptionRecord` | Audit-logged; rejects manual `ACTIVATE` on unpaid paid plans (`409`) |

### College & Industry Portals (`/api/v1/college/subscription` & `/api/v1/industry/subscription`)

Identical endpoint structure for both portals (`ADMIN` for mutations, Staff/Coordinator read-only for `GET`):

| Method | Relative Path | Request | Response | Notes |
|---|---|---|---|---|
| `GET` | `/plans` | — | `200` `SubscriptionPlanRecord[]` | Active audience-eligible plans |
| `GET` | `""` (root) | — | `200` `OrganizationSubscriptionOverview` | `{ current, pendingCheckout, history, entitlements }` |
| `GET` | `/entitlements` | — | `200` `SubscriptionEntitlementSummary` | Features, usage counters, free initial policy |
| `POST` | `/change` | `{ action: ACTIVATE\|RENEW\|UPGRADE, planId }` | `201` (`ACTIVATE`) / `200` (`RENEW`/`UPGRADE`) | Free activates immediately; Paid creates `PENDING_PAYMENT` |
| `POST` | `/cancel` | `{ reason }` | `200` `OrganizationSubscriptionRecord` | Preserves historical records & issued credentials |
| `GET` | `/payments` | `?page=0&size=20` | `200` `SubscriptionPage<SubscriptionTransactionRecord>` | Organization billing/transaction history |
| `POST` | `/{subscriptionId}/payments/initiate` | — | `201` `SubscriptionTransactionRecord` | Razorpay Test Mode order (`503` if unconfigured) |
| `POST` | `/payments/{paymentId}/verify` | `{ providerOrderId, providerPaymentId, providerSignature }` | `200` `SubscriptionTransactionRecord` | HMAC + Razorpay `fetchPayment` capture + amount check |
| `POST` | `/payments/{paymentId}/fail` | `{ failureReason? }` | `200` `SubscriptionTransactionRecord` | Reconciles provider order before failing |
| `POST` | `/payments/{paymentId}/retry` | — | `201` `SubscriptionTransactionRecord` | Starts `attemptNumber + 1` after order reconciliation |

All responses return `Cache-Control: no-store`.

---

## Notification Integration

- Emits `NotificationType.SUBSCRIPTION_UPDATE` strictly to active, email-verified `COLLEGE_ADMIN` or `INDUSTRY_ADMIN` recipients (never Students, suspended accounts, or unrelated tenants).
- Events emitted transactionally with business transitions: activation, upgrade, renewal, expiration (`sub-expired:{id}`), cancellation, admin override (`sub-admin:{id}:{historyId}`), payment verified (`sub-pay-verified:{txId}`), and payment failed (`sub-pay-failed:{txId}:{attempt}`).
- Event deduplication uses `(recipient_user_id, event_key)` while distinct renewals/retries/overrides produce distinct alerts.

---

## Example Payloads

### Request: `POST /api/v1/college/subscription/change`

```json
{
  "action": "UPGRADE",
  "planId": 2
}
```

### Response: `200 OK`

```json
{
  "id": 14,
  "subscriptionReference": "SUB-9A2B1C3D4E5F",
  "organizationId": 1,
  "organizationName": "VNR Engineering College",
  "organizationKind": "COLLEGE",
  "planId": 2,
  "planCode": "COLLEGE_PRO_MONTHLY",
  "planName": "College Pro Monthly (Demo)",
  "status": "PENDING_PAYMENT",
  "startsAt": "2026-12-11T15:50:00Z",
  "expiresAt": "2027-01-11T15:50:00Z",
  "cancelledAt": null,
  "freeTier": false,
  "priceAmount": 1499.00,
  "currency": "INR",
  "billingInterval": "MONTHLY",
  "usedOpportunities": null,
  "maxOpportunities": null,
  "usedBookingsThisMonth": 2,
  "maxBookingsPerMonth": 100,
  "usedStaffSeats": 1,
  "maxStaffSeats": 25,
  "latestPaymentReference": null,
  "latestPaymentStatus": null,
  "createdAt": "2026-12-11T15:50:00Z"
}
```

---

## Verification Evidence & Known Limitations

- **Clean Maven Build**: `130` main Java source files, `44` test classes, **296 tests passing**, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS` -> `backend/target/exposync-0.1.0.jar`). Includes `SubscriptionControllerTests` (19), `SubscriptionServiceTests` (6), `PaymentServiceTests` (6), `AssessmentServiceTests` (6), and `AuthSecurityTests` (17).
- **Isolated MySQL V15 Verification**: Executed [verify_v15_subscriptions.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v15_subscriptions.py) against a disposable MySQL 8.0 + Spring Boot JAR instance (including loopback Razorpay Test Mode stub): **exited with code 0** (verified V14 backup/restore content match, V15 preservation + zero fabricated subscriptions, free initial access, plan validation/deactivation, concurrent activation duplicate prevention, paid upgrade checkout/retry/signature check/webhook dedupe + booking payment regression, pre/post-expiry renewal, boundary expiration sync, credential preservation, Admin oversight, and admin-only notifications).
- **Known Limitations**: Real-money billing, recurring auto-debit mandates, PDF tax invoices, external live Razorpay sandbox testing (credentials unset locally), live `V8–V15` migrations, and `feature/frontend` wiring (`subscriptionService.ts`) remain pending.
