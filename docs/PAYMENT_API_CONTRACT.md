# ExpoSync Payment Management API Contract (Phase 4)

## Overview

Phase 4 implements database-backed **Booking Payment Management** integrated with **Razorpay Test Mode (`rzp_test_*`)** and Flyway `V10__payment_management.sql` (`feature/backend`).

- **College Admins (`COLLEGE_ADMIN`)** initiate Razorpay Test Mode orders for `APPROVED` `PAID` bookings, verify completed checkout signatures + server-side provider capture, record checkout failures, and retry `FAILED` attempts.
- **Faculty Coordinators (`FACULTY_COORDINATOR`)** have department-scoped read-only visibility (`paymentAllowed = false`) and receive `403 Forbidden` on payment initiation/verification/failure/retry.
- **Industry Users (`INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR`)** have read-only payment summary and status visibility for their own bookings (`paymentAllowed = false`).
- **Students (`STUDENT`)** have read-only access to payment status for their own bookings (`booking_participants`), with internal provider order/payment IDs, admin acknowledgement notes, initiator names, and attempt logs redacted (`null` / `[]`).
- **Provider Webhooks (`POST /api/v1/payments/webhooks/razorpay`)** authenticate via `X-Razorpay-Signature` HMAC-SHA256 verification (not user JWT) and deduplicate events by `(provider, event_id)`.

All portal endpoints return `Cache-Control: no-store`. Free (`FREE`) bookings continue confirming without payment (`PaymentStatus.NOT_REQUIRED`).

---

## Payment & Booking Lifecycle Integration

Preserved enums:
- **`BookingStatus`**: `DRAFT`, `REQUESTED`, `APPROVED`, `CONFIRMED`, `COMPLETED`, `REJECTED`, `EXPIRED`, `CANCELLED`
- **`PaymentStatus`**: `NOT_REQUIRED`, `PENDING`, `INITIATED`, `SUCCEEDED`, `FAILED`, `REFUNDED`

State progression for a `PAID` booking:
1. College creates `PAID` booking -> `bookingStatus = REQUESTED`, `paymentStatus = PENDING` (seats reserved at `REQUESTED`).
2. Industry approves -> `bookingStatus = APPROVED`, `paymentStatus = PENDING`.
3. `COLLEGE_ADMIN` calls `POST /api/v1/college/bookings/{bookingId}/payments/initiate` -> backend creates a Razorpay Test Mode order (`amountMinor = totalAmount * 100`, integer paise, zero floating-point math), stores `payment_transactions` (`status = INITIATED`) and updates `bookings.payment_status = INITIATED`.
4. **Verification / Capture (`POST /api/v1/college/payments/{paymentId}/verify` or webhook `payment.captured`)**:
   - Backend validates `providerOrderId`, constant-time `HmacSHA256(orderId + "|" + paymentId, keySecret)`, and upstream `GET /v1/payments/{id}` (`status == "captured"`, `order_id`, `amount`, `currency`).
   - If booking is still `APPROVED`: updates `payment_transactions.status = SUCCEEDED`, `bookings.payment_status = SUCCEEDED`, `bookings.booking_status = CONFIRMED`, appends `booking_status_history` (`APPROVED -> CONFIRMED`), and **does not modify `exposure_sessions.booked_count`** (seats were already reserved when entering `REQUESTED`).
   - **Cancellation-vs-Payment Race**: If booking transitioned to `CANCELLED`, `REJECTED`, or `EXPIRED` before capture arrives, backend preserves `payment_transactions.status = SUCCEEDED`, sets `reconciliationRequired = true` + `reconciliationReason`, updates `bookings.payment_status = SUCCEEDED`, **does NOT mark booking `CONFIRMED`**, and **does NOT re-reserve seats**.
5. **Failure & Retry (`POST .../fail` or webhook `payment.failed` -> `POST .../retry`)**:
   - Marks transaction & `APPROVED` booking as `FAILED`.
   - `retry` creates a fresh Razorpay order (`attemptNumber + 1`, `INITIATED`) cleanly guarded by `uq_payment_active_booking`.

---

## Provider Configuration (Razorpay Test Mode Only)

No credentials are hardcoded. Configure these environment variables on the backend host:

| Environment Variable | Required For | Notes |
|---|---|---|
| `EXPOSYNC_RAZORPAY_KEY_ID` | Checkout order & verification | Must begin with `rzp_test_`; live keys (`rzp_live_*`) fail fast at startup. |
| `EXPOSYNC_RAZORPAY_KEY_SECRET` | Order API auth & checkout signature HMAC | Required whenever `EXPOSYNC_RAZORPAY_KEY_ID` is set. Never returned to clients. |
| `EXPOSYNC_RAZORPAY_WEBHOOK_SECRET` | Webhook `X-Razorpay-Signature` HMAC | Required by `POST /api/v1/payments/webhooks/razorpay`. |
| `EXPOSYNC_RAZORPAY_API_BASE_URL` | Optional override | Defaults to `https://api.razorpay.com/v1`. Only `https://api.razorpay.com` is permitted outside `dev` loopback (`127.0.0.1` / `localhost`). |

When `EXPOSYNC_RAZORPAY_KEY_ID`/`SECRET` are unset, order initiation and payment verification fail cleanly with `503 Service Unavailable`, while read endpoints (`GET`) remain operational. When `EXPOSYNC_RAZORPAY_WEBHOOK_SECRET` is unset, webhooks fail with `503 Service Unavailable`.

---

## Complete API Endpoints (13 Endpoints)

| Portal | Method | Endpoint | Roles Allowed | Success |
|---|---|---|---|---|
| College | `GET` | `/api/v1/college/payments` | `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` (dept-scoped) | `200 OK` |
| College | `GET` | `/api/v1/college/payments/{id}` | `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` (dept-scoped) | `200 OK` |
| College | `GET` | `/api/v1/college/bookings/{bookingId}/payment` | `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` (dept-scoped) | `200 OK` |
| College | `POST` | `/api/v1/college/bookings/{bookingId}/payments/initiate` | `COLLEGE_ADMIN` only | `201 Created` |
| College | `POST` | `/api/v1/college/payments/{id}/verify` | `COLLEGE_ADMIN` only | `200 OK` |
| College | `POST` | `/api/v1/college/payments/{id}/fail` | `COLLEGE_ADMIN` only | `200 OK` |
| College | `POST` | `/api/v1/college/payments/{id}/retry` | `COLLEGE_ADMIN` only | `201 Created` |
| Industry | `GET` | `/api/v1/industry/payments` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR` | `200 OK` |
| Industry | `GET` | `/api/v1/industry/payments/{id}` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR` | `200 OK` |
| Industry | `GET` | `/api/v1/industry/bookings/{bookingId}/payment` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR` | `200 OK` |
| Student | `GET` | `/api/v1/student/payments` | `STUDENT` (own bookings, redacted) | `200 OK` |
| Student | `GET` | `/api/v1/student/bookings/{bookingId}/payment` | `STUDENT` (own booking, redacted) | `200 OK` |
| Webhook | `POST` | `/api/v1/payments/webhooks/razorpay` | Unauthenticated HMAC-SHA256 signed webhook | `200 OK` |

---

## Request & Response Examples

### Initiate Payment (`POST /api/v1/college/bookings/{bookingId}/payments/initiate`)

Request (body optional):
```json
{
  "acknowledgementNote": "Approved by college finance office"
}
```

Response (`201 Created`):
```json
{
  "id": 71,
  "paymentReference": "PAY-123456ABCDEF",
  "bookingId": 41,
  "bookingReference": "EXP-1A2B3C4D5E",
  "opportunityTitle": "Paid Robotics Lab Training",
  "industryId": 3,
  "industryName": "Edunet Private Limited",
  "collegeId": 1,
  "collegeName": "VNR Engineering College",
  "participantCount": 2,
  "perParticipantFee": 500.00,
  "totalAmount": 1000.00,
  "amountMinor": 100000,
  "currency": "INR",
  "bookingStatus": "APPROVED",
  "paymentStatus": "INITIATED",
  "provider": "RAZORPAY_TEST",
  "providerKeyId": "rzp_test_xxxxxxxxxxxx",
  "providerOrderId": "order_test_0001",
  "providerPaymentId": null,
  "transactionReference": "PAY-123456ABCDEF",
  "attemptNumber": 1,
  "acknowledgementNote": "Approved by college finance office",
  "failureReason": null,
  "reconciliationRequired": false,
  "reconciliationReason": null,
  "testMode": true,
  "initiatedByName": "VNR College Admin",
  "verifiedAt": null,
  "settledAt": null,
  "createdAt": "2026-12-11T10:00:00Z",
  "updatedAt": "2026-12-11T10:00:00Z",
  "attempts": [
    {
      "id": 1,
      "attemptNumber": 1,
      "eventType": "INITIATED",
      "status": "INITIATED",
      "providerOrderId": "order_test_0001",
      "providerPaymentId": null,
      "details": "Approved by college finance office",
      "occurredAt": "2026-12-11T10:00:00Z"
    }
  ]
}
```

### Verify Checkout Completion (`POST /api/v1/college/payments/{id}/verify`)

Request:
```json
{
  "providerOrderId": "order_test_0001",
  "providerPaymentId": "pay_test_202",
  "providerSignature": "<hmac_sha256_hex>"
}
```

Response (`200 OK`): Returns `PaymentRecord` with `paymentStatus: "SUCCEEDED"`, `bookingStatus: "CONFIRMED"`, `providerPaymentId: "pay_test_202"`, `verifiedAt`, and `settledAt` populated (or `reconciliationRequired: true` if booking was cancelled prior to settlement).

### Retry / Failure Payloads

- `POST /api/v1/college/payments/{id}/fail`: optional `{"failureReason": "..."}` (max 500 chars)
- `POST /api/v1/college/payments/{id}/retry`: optional `{"acknowledgementNote": "..."}` (`201 Created`, new `attemptNumber` and `providerOrderId`)

### Webhook (`POST /api/v1/payments/webhooks/razorpay`)

Headers: `X-Razorpay-Signature: <hmac_sha256_hex>`, optional `X-Razorpay-Event-Id: <event_id>` (falls back to `sha256:<payload_digest>`).
Response (`200 OK`):
```json
{
  "eventId": "evt_123",
  "eventType": "payment.captured",
  "processingStatus": "PROCESSED",
  "paymentId": 71,
  "bookingId": 41,
  "paymentStatus": "SUCCEEDED",
  "bookingStatus": "CONFIRMED",
  "reconciliationRequired": false
}
```
(`processingStatus` values: `PROCESSED`, `DUPLICATE_IGNORED`, `RECONCILIATION_FLAGGED`, `UNMATCHED`.)

---

## Frontend Checkout Integration Notes

1. Poll or fetch `GET /api/v1/college/bookings/{bookingId}/payment` to inspect `paymentAllowed` (true only for `COLLEGE_ADMIN` when `PAID`, `APPROVED`, and `PENDING`/`FAILED`) and `providerConfigured`.
2. Call `POST /api/v1/college/bookings/{bookingId}/payments/initiate` (or `POST /api/v1/college/payments/{paymentId}/retry`) to receive `providerKeyId`, `providerOrderId`, `amountMinor`, `currency`.
3. Open Razorpay Checkout (`key = providerKeyId`, `order_id = providerOrderId`, `amount = amountMinor`, `currency`). **Never send or trust an amount or `"paid": true` flag from the frontend.**
4. On Checkout handler callback, submit `{ providerOrderId, providerPaymentId, providerSignature }` to `POST /api/v1/college/payments/{id}/verify`; on Checkout dismissal/error, call `POST /api/v1/college/payments/{id}/fail`.
5. Notice `origin/feature/frontend` @ `89d6920` currently stubs `paymentService.ts` with `SimulatedPaymentRecord` unavailable placeholders (`COLLEGE_SIMULATED_SETTLEMENT`). Developer 2 can adapt `paymentService.ts` to call these Phase 4 endpoints without modifying backend contracts.

---

## Error Codes & Security / Idempotency Rules

- `400 Bad Request`: Invalid request fields, missing signature/order/payment IDs, invalid checkout HMAC signature, order ID mismatch, or invalid enum filters.
- `401 Unauthorized`: Unauthenticated portal request or invalid `X-Razorpay-Signature` on webhook.
- `403 Forbidden`: Wrong portal role or `FACULTY_COORDINATOR` attempting payment initiation/verification/failure/retry.
- `404 Not Found`: Missing resource or cross-college / cross-industry / cross-student isolation boundary.
- `409 Conflict`: `FREE` booking payment attempt, unapproved (`REQUESTED`/`CANCELLED`) booking initiation, concurrent/duplicate active initiation (`uq_payment_active_booking`), amount/currency mismatch from provider, uncaptured provider status, retrying non-`FAILED` payment, or reusing `provider_payment_id` across transactions.
- `502 Bad Gateway`: Razorpay upstream communication/payload failure.
- `503 Service Unavailable`: Razorpay Test Mode credentials or webhook secret not configured.

---

## Verification Evidence & Known Limitations

- **Maven automated test suite (`.\mvnw.cmd ... test`)**: **168 tests passed**, `0` failures, `0` errors, `0` skipped (`RazorpayPaymentProviderTests`, `PaymentControllerTests`, `PaymentServiceTests`, `AuthSecurityTests`, and all existing suites).
- **Packaging (`.\mvnw.cmd ... package -DskipTests`)**: Built `backend/target/exposync-0.1.0.jar` cleanly.
- **Isolated MySQL V10 verification (`scripts/verify_v10_payments.py`)**: Passed disposable V9 backup/restoration, V10 record-content preservation, `FREE` & eligibility guards, concurrent initiation guard (`201` x 1, `409` x 1), authorized-order failure block (`409`), failure & retry attempt #2, tampered HMAC/amount rejections, concurrent verify (`200` x 2), `CONFIRMED` transition with unchanged `booked_count`, Industry read & Student redaction/isolation, invalid webhook rejection (`401`), late `payment.captured` cancellation & duplicate-attempt reconciliation flagging, and webhook deduplication (`DUPLICATE_IGNORED`).
- **Actual External Razorpay Sandbox Status**: Pending real `EXPOSYNC_RAZORPAY_KEY_ID` (`rzp_test_*`), `EXPOSYNC_RAZORPAY_KEY_SECRET`, and `EXPOSYNC_RAZORPAY_WEBHOOK_SECRET` environment credentials (external sandbox API calls were exercised in isolation against a local loopback Razorpay HTTP stub over real `RestClient` Basic Auth and genuine HMAC-SHA256 verification).
- **Remaining Limitations**: Live `V8`, `V9`, and `V10` migrations, backend restart, external Razorpay test sandbox verification with operator credentials, frontend checkout wiring, automated refunds, and live browser acceptance remain pending.
