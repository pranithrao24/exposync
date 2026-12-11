# ExpoSync In-App Notifications API Contract (Phase 8)

## Overview

Phase 8 Module B implements **Event-Driven Transactional In-App Notifications** (`feature/backend`, Flyway `V14__messaging_notifications_and_reviews.sql`) in `com.exposync.notification`.

- **Transactional consistency & zero fabricated history**: Notifications are written inside the same JDBC transaction (`NotificationEventSink` implemented by `NotificationService`) as the triggering business transition. Rolled-back operations never create notifications, and **zero historical notifications** are backfilled for pre-V14 database records.
- **Deduplication**: `uq_notif_recipient_event (recipient_user_id, event_key)` paired with `INSERT INTO notifications ... ON DUPLICATE KEY UPDATE id = id` deduplicates payment webhook retries, idempotent message sends, and repeated status requests while letting unexpected integrity errors (FK/CHECK/NOT NULL) fail loudly.
- **Pre-V14 compatibility guard**: `NotificationService` checks `information_schema.tables` for `notifications` in the active schema so running the JAR prior to `V14` skips notification writes safely without breaking `V1–V13` workflows; once `V14` is installed, writes execute normally inside the caller transaction.
- **Recipient privacy**: Every endpoint checks active verified account state and strictly scopes queries with `WHERE recipient_user_id = ?` (`Cache-Control: no-store`). No private third-party student details, payment secrets, QR tokens, or JWT secrets are stored in notification text.
- **Delivery scope**: In-app only (existing SMTP email verification flows remain untouched; SMS/WhatsApp/push providers excluded).

---

## `NotificationType` Values & Trigger Matrix

Supports all 15 frontend types from `notification.ts` plus `REVIEW_MODERATION`:

| `NotificationType` | Triggering Event(s) | Authoritative Recipients | Deterministic `event_key` |
|---|---|---|---|
| `STUDENT_APPROVAL` | `CollegeService.verifyStudent`, `rejectStudent` | Target `STUDENT` | `stu-verify-approved-{collegeId}-{studentId}`, `stu-verify-rejected-{collegeId}-{studentId}` |
| `ORGANIZATION_APPROVAL` | `AdminService.organizationAction` (`APPROVE`, `REJECT`) | Org's `COLLEGE_ADMIN` / `INDUSTRY_ADMIN` users | `org-{action}-{orgId}-r{rev}` |
| `PARTICIPATION_REQUEST` | `BookingService` submit, college decide (`UNDER_REVIEW`, `NOMINATED`, `APPROVED`, `REJECTED`), industry decide | College Admin + dept-matching Faculty Coordinator; Student; Industry Admin/Supervisor on `NOMINATED` | `pr-submitted-{id}`, `pr-col-{id}-{status}`, `pr-nom-{id}`, `pr-ind-{id}-{status}` |
| `BOOKING_CONFIRMATION` | `BookingService` submit, cancel, industry `APPROVE`/`CONFIRM`/`REJECT`; `PaymentService.settleVerifiedPayment` | Industry Admin/Supervisor (on submit/college cancel); College creator + booking `STUDENT` participants (on industry decide/cancel & paid confirmation) | `bk-req-{id}`, `bk-app-{id}`, `bk-conf-{id}`, `bk-rej-{id}`, `bk-canc-{id}`, `bk-paid-conf-{id}` |
| `PAYMENT_UPDATE` | `PaymentService.settleVerifiedPayment`, `applyPaymentFailure` | Payment initiator (`College`); Industry Admins on settlement | `pay-ok-{txId}`, `ind-pay-ok-{txId}`, `pay-fail-{txId}` |
| `ATTENDANCE` | `AttendanceService.openAttendanceWindow`, `decideAttendanceCorrection`, `finalizeSessionAttendance` | Confirmed session `STUDENT` participants (open/finalize); target Student (correction decision) | `att-open-sess-{sessId}`, `att-corr-{recId}-{decision}`, `att-fin-{sessId}-{partId}` |
| `ASSESSMENT_RESULT` | `AssessmentService.submitAssessment`, `reviewAssessment`, `publishAssessment` | College Admin + matching dept Coordinator (submit); assessor + Industry Admin (review); Student (publish) | `ass-sub-{id}`, `ass-rev-{id}-{decision}`, `ass-pub-{id}` |
| `CERTIFICATE_ISSUANCE` | `CertificateService.issueCertificate`, `revokeCertificate`, `reissueCertificate` | Certificate `STUDENT` | `cert-issued-{id}`, `cert-revoked-{id}`, `cert-reissued-{id}` |
| `INCOMING_MESSAGE` | `MessagingService.createConversation`, `sendMessage` | Recipient `conversation_members` (never the sender) | `msg-{messageId}` |
| `REVIEW_MODERATION` | `ReviewService.moderateReview` (`PUBLISH`, `HIDE`, `REMOVE`) | Reviewing `STUDENT` | `rev-mod-{modEventId}` |

*(Reserved types `ACCOUNT_VERIFICATION`, `CUSTOM_REQUEST`, `UPCOMING_SESSION`, `PROJECT_ASSIGNMENT`, `SUBMISSION_FEEDBACK`, `SUBSCRIPTION_UPDATE` remain compatible in DB check constraints and enum for frontend parity and future modules.)*

---

## API Endpoints (`4` Notification Endpoints)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/notifications/summary` | Unread count + top `8` recent notifications (`NotificationSummary`) | `200 OK` |
| `GET` | `/api/v1/notifications` | Paginated notifications filtered by `type`, `unreadOnly`, `page`, `size` | `200 OK` |
| `POST` | `/api/v1/notifications/{notificationId}/read` | Mark single personal notification read (idempotent; `404` on foreign ID) | `200 OK` |
| `POST` | `/api/v1/notifications/read-all` | Mark all unread personal notifications read (`{ markedCount }`) | `200 OK` |

---

## Frontend Integration Notes & Limitations

- **`origin/feature/frontend` (`948600a`)**: `frontend/src/services/notificationService.ts`, `NotificationBell.tsx`, and `NotificationsPanel.tsx` match `NotificationSummary`, `NotificationRecord`, `NotificationFilterParams`, and `NotificationPage` fields verbatim.
- **Verification**: Clean Maven build (`123` main files, `42` test classes, **269 tests passing**, `0` failures/errors/skipped, `BUILD SUCCESS`, including `NotificationControllerTests` (1) and `NotificationServiceTests` (2)) and isolated MySQL verification ([verify_v14_communication.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v14_communication.py), exit code `0`).
- **Limitations**: Notification preferences UI/persistence is omitted (not required by current frontend contracts); alerts populate strictly for events triggered after `V14` migration is applied; live `V8–V14` migrations and frontend wiring remain pending.
