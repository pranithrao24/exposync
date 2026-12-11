# ExpoSync Attendance and QR Verification API Contract (Phase 5)

## Overview

Phase 5 implements database-backed **Attendance and QR Verification Management** (`feature/backend`, Flyway `V11__attendance_and_qr_verification.sql`), supporting both **Session QR (`SESSION_QR`)** and **Participant QR (`PARTICIPANT_QR`)** methods as well as audited **Manual Attendance (`MANUAL`)** corrections.

- Preserves established `DATABASE_ARCHITECTURE.md` and `frontend/src/types/attendance.ts` lifecycle enums.
- Derives student identity strictly from the authenticated JWT principal (`principal.getName()`).
- Stores only `SHA-256` digests of generated opaque QR tokens in `attendance_qr_tokens` (raw tokens are returned once on issuance and never logged or stored in plaintext).
- Requires `CONFIRMED` booking status (and `PaymentStatus.SUCCEEDED` for `PAID` bookings) and an active, non-cancelled session.

---

## Enums & Lifecycle States

### `AttendanceStatus`

`EXPECTED` | `CHECKED_IN` | `CHECKED_OUT` | `VERIFIED` | `ABSENT`

Lifecycle progression:
1. Active confirmed participants appear in rosters with initial derived status `EXPECTED`.
2. QR or manual check-in -> `CHECKED_IN` (`check_in_at` recorded; repeated check-in rejected `409`; check-out before check-in rejected `409`).
3. QR or manual check-out -> `CHECKED_OUT` (`check_out_at` recorded).
4. Manual verification or session finalization (promoting `CHECKED_OUT`) -> `VERIFIED` (`verified_at`, `verified_by`).
5. Manual absent mark or finalization of remaining `EXPECTED` participants -> `ABSENT`.
6. **Incomplete `CHECKED_IN` on finalization**: Participants still in `CHECKED_IN` without a check-out remain `CHECKED_IN` (never auto-promoted to `VERIFIED`) and receive an immutable `FINALIZATION_INCOMPLETE_CHECKIN` audit entry. Future assessment, passport, and certificate modules must require `AttendanceStatus.VERIFIED` rather than `BookingStatus.COMPLETED`.

### `AttendanceMethod`

`SESSION_QR` | `PARTICIPANT_QR` | `MANUAL`

### `AttendanceWindowStatus`

`NOT_OPENED` | `OPEN` | `CLOSED` | `FINALIZED`

- `OPEN`: Accepts `SESSION_QR` student check-in/out, `PARTICIPANT_QR` industry check-in/out, QR issuance/regeneration, and manual marks (strictly within the session timing window `[start_at - EXPOSYNC_ATTENDANCE_EARLY_OPEN_MINUTES, end_at + EXPOSYNC_ATTENDANCE_LATE_CLOSE_MINUTES]`).
- `CLOSED`: Revokes active QR tokens and rejects QR submissions (`409 Conflict`), while allowing manual adjustments prior to finalization.
- `FINALIZED`: Blocked with `409 Conflict` if `now < session.end_at` or if any `REQUESTED`/`APPROVED` bookings remain unresolved on the session. When valid, revokes QR tokens, marks remaining `EXPECTED` participants `ABSENT`, logs `FINALIZATION_INCOMPLETE_CHECKIN` for `CHECKED_IN` participants, promotes `CHECKED_OUT` to `VERIFIED`, transitions eligible `CONFIRMED` bookings on that session to `COMPLETED` (with `booking_status_history`, preserving `payment_status` and `exposure_sessions.booked_count`), marks the session `COMPLETED`, and locks attendance records against further edits (`409 Conflict`).

### `AttendanceCorrectionStatus`

`REQUESTED` | `APPROVED` | `REJECTED`

---

## QR Token Design & Rules

- Generated using 32 bytes from `SecureRandom` encoded as 43-char URL-safe Base64 without padding.
- Contains **no personal data, booking references, credentials, or JWTs**.
- Persisted strictly as a 64-char `SHA-256` hex digest (`uq_attendance_qr_digest`).
- Configured TTL via `EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS` (default `300` seconds = 5 minutes; valid range `60..3600` seconds), capped so tokens never outlive `session.end_at + EXPOSYNC_ATTENDANCE_LATE_CLOSE_MINUTES`.
- Attendance window and QR timing grace periods default to `EXPOSYNC_ATTENDANCE_EARLY_OPEN_MINUTES=30` and `EXPOSYNC_ATTENDANCE_LATE_CLOSE_MINUTES=60` (both configurable `0..1440` minutes).
- Issuing or regenerating a `SESSION_QR` automatically revokes any previous unrevoked `SESSION_QR` for that session; `POST` issuing or refreshing a `PARTICIPANT_QR` revokes any prior `PARTICIPANT_QR` for `(session_id, student_user_id)`.
- One `SESSION_QR` can be scanned by multiple eligible participants during its TTL while `uq_attendance_session_student` prevents duplicate attendance records per student and session. `SESSION_QR` tokens cannot be verified on `verify-qr`, and `PARTICIPANT_QR` tokens cannot be submitted on `qr-submit`.
- All QR endpoints emit `Cache-Control: no-store`. In student audit responses, staff `actor_name` values are redacted to generic role labels (`Student`, `Industry Representative`, `Attendance Finalization`) without exposing emails or staff names.
- **Security limitation**: QR tokens prove possession of a valid current token within an open attendance window; they do **not** establish physical GPS presence, biometric identity, or prevent a student from forwarding an active QR screenshot during its TTL. Industry supervision (`PARTICIPANT_QR` + roster oversight) mitigates sharing risk.

---

## Role Permissions & Eligibility Rules

| Capability | Roles Permitted | Notes |
|---|---|---|
| Student attendance list, detail, `PARTICIPANT_QR` pass, `SESSION_QR` submit | `STUDENT` | Identity from JWT; cross-student access returns `404` or `403`. |
| College attendance list & booking summary | `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` | Read-only. Coordinators strictly restricted to assigned active department. |
| Industry attendance & roster reads | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR` | Tenant-isolated to industry's own sessions (`404` across industries). |
| Window open/close, QR generate/regenerate/revoke, `PARTICIPANT_QR` verify, manual mark | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR` | `INDUSTRY_MENTOR` receives `403 Forbidden`. |
| Finalize session attendance & correction decisions | `INDUSTRY_ADMIN` only | `INDUSTRY_SUPERVISOR` & `INDUSTRY_MENTOR` receive `403 Forbidden`. |

**Eligibility rules**:
- Allowed: `CONFIRMED` (`FREE` with `NOT_REQUIRED` or `PAID` with `SUCCEEDED`) and active `booking_participants` (`is_active = TRUE`), session not `CANCELLED`.
- Rejected (`409` / ineligible): `DRAFT`, `REQUESTED`, unconfirmed `APPROVED`, `CANCELLED`, `REJECTED`, `EXPIRED`, `PAID` with `PENDING`/`INITIATED`/`FAILED`, cancelled sessions, and unrelated students.

---

## Complete API Endpoints (19 Endpoints)

### Student (`/api/v1/student`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/student/attendance` | List personal attendance records (`search`, `exposureType`, `attendanceStatus`, `page`, `size`) | `200 OK` |
| `GET` | `/api/v1/student/attendance/{participantId}` | View personal attendance detail & privacy-redacted audit trail | `200 OK` |
| `GET` | `/api/v1/student/bookings/{bookingId}/attendance/qr?sessionId=...` | Read-only check for active `PARTICIPANT_QR` metadata (`token: null`) | `200 OK` |
| `POST` | `/api/v1/student/bookings/{bookingId}/attendance/qr?sessionId=...` | Issue rotated opaque `PARTICIPANT_QR` pass (`Cache-Control: no-store`) | `200 OK` |
| `POST` | `/api/v1/student/bookings/{bookingId}/attendance/qr/refresh?sessionId=...` | Rotate/refresh `PARTICIPANT_QR` pass (`Cache-Control: no-store`) | `200 OK` |
| `POST` | `/api/v1/student/attendance/qr-submit` | Submit `SESSION_QR` token (`token`, optional `action`: `CHECK_IN` / `CHECK_OUT`) | `200 OK` |

*(Frontend contract note: `GET /api/v1/student/bookings/{bookingId}/attendance/qr` is strictly read-only and never returns or mutates raw tokens; Developer 2's frontend should invoke `POST /api/v1/student/bookings/{bookingId}/attendance/qr` to issue an initial secret pass.)*

### College (`/api/v1/college`, Read-Only)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/college/attendance` | List college/department attendance + `summary` (`departmentId`, `opportunityId`, `sessionId`, etc.) | `200 OK` |
| `GET` | `/api/v1/college/bookings/{bookingId}/attendance` | View attendance records + `summary` for a college booking | `200 OK` |

### Industry (`/api/v1/industry`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/window/open` | Open or reopen session attendance window | `200 OK` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/window/close` | Close attendance window and revoke active QR tokens | `200 OK` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/finalize` | Finalize attendance & complete eligible bookings/session (`INDUSTRY_ADMIN`) | `200 OK` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/qr` | Generate rotated `SESSION_QR` token (`201`) | `201 Created` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/qr/regenerate` | Regenerate `SESSION_QR` and revoke old token (`201`) | `201 Created` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/qr/revoke` | Revoke active `SESSION_QR` tokens | `200 OK` |
| `GET` | `/api/v1/industry/attendance/roster` | List industry roster & summary (optional `sessionId` filter) | `200 OK` |
| `GET` | `/api/v1/industry/sessions/{sessionId}/attendance` | List roster & summary for specific session | `200 OK` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/attendance/verify-qr` | Verify student's `PARTICIPANT_QR` (`token`, `action`) | `200 OK` |
| `POST` | `/api/v1/industry/attendance/{participantId}/manual` | Manual mark/correction (`targetStatus`, `reason` 5–500 chars) | `200 OK` |
| `POST` | `/api/v1/industry/attendance/{participantId}/correction-decision` | Approve/reject correction (`INDUSTRY_ADMIN` only) | `200 OK` |

---

## Request & Response Examples

### Generate Session QR (`POST /api/v1/industry/sessions/{sessionId}/attendance/qr`)

Response (`201 Created`):
```json
{
  "token": "kJ9f...",
  "qrImageDataUrl": null,
  "method": "SESSION_QR",
  "bookingId": null,
  "sessionId": 9,
  "issuedAt": "2026-12-11T10:00:00Z",
  "expiresAt": "2026-12-11T10:05:00Z",
  "revoked": false,
  "windowStatus": "OPEN"
}
```
*(Frontend renders `token` client-side as QR SVG/canvas and displays countdown to `expiresAt`.)*

### Submit Student Session QR (`POST /api/v1/student/attendance/qr-submit`)

Request:
```json
{
  "token": "kJ9f...",
  "action": "CHECK_IN"
}
```

Response (`200 OK`):
```json
{
  "verified": true,
  "code": null,
  "participantName": "Aarav Mechanical",
  "bookingReference": "EXP-1A2B3C4D5E",
  "attendanceStatus": "CHECKED_IN",
  "occurredAt": "2026-12-11T10:01:12Z",
  "message": "Check-in verified successfully."
}
```

### Manual Mark / Correction (`POST /api/v1/industry/attendance/{participantId}/manual`)

Request:
```json
{
  "targetStatus": "ABSENT",
  "reason": "Student departed early without floor supervisor sign-off."
}
```

---

## Verification Evidence & Known Limitations

- **Maven automated test suite (`.\mvnw.cmd ... test`)**: **191 tests passed**, `0` failures, `0` errors, `0` skipped (`AttendanceControllerTests`: 17, `AttendanceServiceTests`: 5, `AttendanceQrTokenServiceTests`: 1, `AuthSecurityTests`: 17, and all prior modules).
- **Packaging (`.\mvnw.cmd ... package -DskipTests`)**: Built `backend/target/exposync-0.1.0.jar` cleanly.
- **Isolated MySQL V11 verification ([verify_v11_attendance.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v11_attendance.py))**: Completed with **exit code 0**, verifying V10 backup/restoration, V11 record-content preservation, eligibility guards (settled paid vs unsettled paid), Mentor/Supervisor/Admin permissions, Faculty Coordinator department filtering, session timing bounds (rejecting early open/premature finalize `409`), read-only participant `GET .../qr` vs mutating `POST .../qr`, cross-token-type rejection (`400`), check-out before check-in rejection (`409`), SHA-256 QR digest storage, regeneration revocation, 2-thread concurrent check-in deduplication (`200` x 1, `409` x 1), expiry rejection, `PARTICIPANT_QR` verification, student privacy (`404`) & redacted audit actor labels, unresolved `APPROVED` booking block on finalization (`409`), `CHECKED_IN` incomplete preservation + audit event, `correction-decision` `409` without a pending request, manual audit history, window closure, and finalization completion (`booked_count` & payment records unchanged).
- **Remaining Limitations**: Live `V8`–`V11` database rollout, backend restart, frontend `attendanceService.ts` API wiring (`POST .../attendance/qr` alignment) on `feature/frontend`, assessments/certificates/passports (Phase 6+), and live browser acceptance remain pending.
