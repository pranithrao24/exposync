# ExpoSync Booking and Approval API Contract (Phase 3)

## Overview

Phase 3 implements **Participation Request, Approval, Group Booking, and Transactional Capacity Management** across the Student, College, and Industry portals (`feature/backend`, Flyway `V9__booking_and_approval_management.sql`).

Per `AGENTS.md` Rule 3 (**"Only colleges can create industrial bookings"**), student participation requests and college-created industrial bookings are strictly separated:

- **Students** submit and withdraw **Participation Requests**, view personal booking history and details, and cancel eligible pending/approved individual bookings. Students cannot directly create `bookings` rows.
- **Colleges** (`COLLEGE_ADMIN` and department-scoped `FACULTY_COORDINATOR`) review participation requests, nominate/approve/reject them, create single or group bookings bound to published exposure sessions, submit drafts, manage participant rosters, and cancel college bookings.
- **Industries** (`INDUSTRY_ADMIN` for mutations; `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, and `INDUSTRY_MENTOR` for reads) review participation requests and booking requests for their own opportunities/sessions, confirm eligible `FREE` bookings, approve `PAID` bookings pending future payment settlement, reject requests/bookings, and cancel bookings.

All endpoints return `Cache-Control: no-store` and require a valid `Bearer` access token backed by an active, email-verified, organization-approved account.

---

## Enums & Lifecycle States

### `ParticipationStatus`

`SUBMITTED` | `UNDER_REVIEW` | `NOMINATED` | `APPROVED` | `REJECTED` | `WITHDRAWN`

Allowed transitions:
- Student create (`POST /api/v1/student/participation-requests`) -> `SUBMITTED`
- Student withdraw (`POST /api/v1/student/participation-requests/{id}/withdraw`): `SUBMITTED` or `UNDER_REVIEW` -> `WITHDRAWN`
- College review (`POST /api/v1/college/participation-requests/{id}/decision`):
  - `UNDER_REVIEW`: `SUBMITTED` -> `UNDER_REVIEW`
  - `NOMINATE`: `SUBMITTED` or `UNDER_REVIEW` -> `NOMINATED`
  - `APPROVE`: `SUBMITTED`, `UNDER_REVIEW`, or `NOMINATED` -> `APPROVED`
  - `REJECT`: `SUBMITTED`, `UNDER_REVIEW`, or `NOMINATED` -> `REJECTED` (non-blank remarks required)
- Industry review (`POST /api/v1/industry/participation-requests/{id}/decision`):
  - `APPROVE`: `NOMINATED` -> `APPROVED`
  - `REJECT`: `NOMINATED` -> `REJECTED` (non-blank remarks required)
  - Industry cannot review or list requests still in `SUBMITTED` or `UNDER_REVIEW` before college nomination (`409 Conflict`).

Deduplication & Capacity:
- Active participation statuses (`SUBMITTED`, `UNDER_REVIEW`, `NOMINATED`, `APPROVED`) enforce uniqueness per `(student_user_id, opportunity_id, COALESCE(session_id, 0))` via `uq_participation_active_request`. Once `REJECTED` or `WITHDRAWN`, the student may re-submit.
- Participation requests **never** reserve seats or modify `exposure_sessions.booked_count`.

### `BookingStatus`

`DRAFT` | `REQUESTED` | `APPROVED` | `CONFIRMED` | `COMPLETED` | `REJECTED` | `EXPIRED` | `CANCELLED`

Allowed transitions:
- `POST /api/v1/college/bookings`:
  - `submitImmediately = true` (or omitted): `null -> REQUESTED` (reserves seats)
  - `submitImmediately = false`: `null -> DRAFT` (no seats reserved)
- `POST /api/v1/college/bookings/{id}/submit`: `DRAFT -> REQUESTED` (reserves seats)
- `POST /api/v1/industry/bookings/{id}/decision`:
  - `APPROVE`: `REQUESTED -> APPROVED` (keeps seats reserved)
  - `REJECT`: `REQUESTED` or `APPROVED` -> `REJECTED` (non-blank remarks required; releases reserved seats)
  - `CONFIRM`:
    - `FREE` session (or `paymentStatus == SUCCEEDED`): `REQUESTED` or `APPROVED` -> `CONFIRMED` (keeps seats reserved)
    - `PAID` session when `paymentStatus != SUCCEEDED`: `REQUESTED -> APPROVED` (payment stays `PENDING`); if already `APPROVED`, returns `409 Conflict` until real payment settlement is implemented in the future payment phase
- `POST /api/v1/industry/bookings/{id}/confirm`: alias for `CONFIRM` (`{"remarks": "..."}` optional)
- `POST /api/v1/college/bookings/{id}/cancel`: `DRAFT`, `REQUESTED`, `APPROVED`, or `CONFIRMED` -> `CANCELLED` (releases seats if reserved)
- `POST /api/v1/industry/bookings/{id}/cancel`: `REQUESTED`, `APPROVED`, or `CONFIRMED` -> `CANCELLED` (releases reserved seats)
- `POST /api/v1/student/bookings/{id}/cancel`: single-participant (`participantCount == 1`) `REQUESTED` or `APPROVED` -> `CANCELLED` (releases reserved seats; multi-participant group bookings return `409 Conflict`)

### `PaymentStatus`

`NOT_REQUIRED` | `PENDING` | `INITIATED` | `SUCCEEDED` | `FAILED` | `REFUNDED`

- Sessions with `pricingType = FREE` initialize `paymentStatus = NOT_REQUIRED` and `perParticipantFee = 0.00`, `totalAmount = 0.00`.
- Sessions with `pricingType = PAID` snapshot `perParticipantFee = exposure_sessions.price`, compute `totalAmount = perParticipantFee * participantCount`, and initialize `paymentStatus = PENDING`. Payment gateways, simulated charges, and refunds are explicitly out of scope for Phase 3.

---

## Seat Reservation & Concurrency Rules

1. **Reservation point**: Entering `REQUESTED` (on `createCollegeBooking` when `submitImmediately` is `true`/omitted, or on `submitCollegeBookingDraft` from `DRAFT -> REQUESTED`). `DRAFT` bookings leave `seats_reserved = FALSE` and `booking_participants.is_active = FALSE`.
2. **Release point**: Transitioning out of a seat-holding state (`REQUESTED`, `APPROVED`, `CONFIRMED`) to `REJECTED` or `CANCELLED` when `bookings.seats_reserved = TRUE`.
3. **Locking & double-release prevention**:
   - All reservation and release methods run under `@Transactional(isolation = Isolation.READ_COMMITTED)`.
   - Reservations lock the target `exposure_sessions` row (`SELECT ... FOR UPDATE`), verify `end_at > UTC_TIMESTAMP(6)`, `state IN ('SCHEDULED', 'OPEN')`, and `booked_count + participant_count <= capacity`, then atomically update `state` (`'FULL'` when `booked_count + participant_count >= capacity`) before incrementing `booked_count`.
   - Releases lock the booking row (`FOR UPDATE`), verify `seats_reserved = TRUE`, lock the `exposure_sessions` row (`FOR UPDATE`), restore `'FULL' -> 'OPEN'` if `GREATEST(0, booked_count - count) < capacity` and upcoming, decrement `booked_count`, mark `booking_participants.is_active = FALSE`, and set `bookings.seats_reserved = FALSE`. Repeating `cancel` or `reject` on an already finalized booking returns `409 Conflict` and never decrements seats twice.
4. **Participant uniqueness**: Active rows in `booking_participants` (`is_active = TRUE`) enforce unique `(session_id, student_user_id)` via generated `active_allocation_key`, returning `409 Conflict` if a college tries to enroll the same student twice in an active session.

---

## Complete API Endpoints (23 Endpoints)

### Student Endpoints (`/api/v1/student`, role: `STUDENT`)

| Method | Path | Purpose | Success Status |
|---|---|---|---|
| `POST` | `/api/v1/student/participation-requests` | Submit participation request | `201 Created` |
| `GET` | `/api/v1/student/participation-requests` | List/filter student participation requests | `200 OK` |
| `GET` | `/api/v1/student/participation-requests/approved` | List student approved participation requests | `200 OK` |
| `POST` | `/api/v1/student/participation-requests/{id}/withdraw` | Withdraw `SUBMITTED`/`UNDER_REVIEW` request | `200 OK` |
| `GET` | `/api/v1/student/bookings` | List student bookings (own participant record only) | `200 OK` |
| `GET` | `/api/v1/student/bookings/{id}` | Get booking detail for student (own participant record only) | `200 OK` |
| `POST` | `/api/v1/student/bookings/{id}/cancel` | Cancel eligible single-student booking | `200 OK` |

### College Endpoints (`/api/v1/college`, roles: `COLLEGE_ADMIN`, `FACULTY_COORDINATOR`)

| Method | Path | Purpose | Success Status |
|---|---|---|---|
| `GET` | `/api/v1/college/participation-requests` | List college (or department-scoped) requests | `200 OK` |
| `POST` | `/api/v1/college/participation-requests/{id}/decision` | `UNDER_REVIEW`, `NOMINATE`, `APPROVE`, or `REJECT` | `200 OK` |
| `POST` | `/api/v1/college/bookings` | Create single or group booking (`REQUESTED` or `DRAFT`) | `201 Created` |
| `GET` | `/api/v1/college/bookings` | List college (or department-scoped) bookings | `200 OK` |
| `GET` | `/api/v1/college/bookings/{id}` | Get booking detail | `200 OK` |
| `POST` | `/api/v1/college/bookings/{id}/submit` | Submit `DRAFT` booking and reserve seats | `200 OK` |
| `PUT` | `/api/v1/college/bookings/{id}/participants` | Replace participant roster on `DRAFT`/`REQUESTED`/`APPROVED` | `200 OK` |
| `POST` | `/api/v1/college/bookings/{id}/cancel` | Cancel college booking and release reserved seats | `200 OK` |

**Coordinator restriction**: `FACULTY_COORDINATOR` accounts without `COLLEGE_ADMIN` are restricted to participation requests of students in their active assigned department and can only create/view/mutate bookings targeting their own active `departmentId` and students assigned to that department (cross-department attempts return `403 Forbidden` or `404 Not Found`).

### Industry Endpoints (`/api/v1/industry`, roles: `INDUSTRY_ADMIN` for mutations; `ADMIN`/`SUPERVISOR`/`MENTOR` for reads)

| Method | Path | Purpose | Success Status |
|---|---|---|---|
| `GET` | `/api/v1/industry/participation-requests` | List `NOMINATED`/`APPROVED`/`REJECTED` requests for industry | `200 OK` |
| `POST` | `/api/v1/industry/participation-requests/{id}/decision` | `APPROVE` or `REJECT` (`INDUSTRY_ADMIN` only) | `200 OK` |
| `GET` | `/api/v1/industry/bookings` | List bookings for industry opportunities | `200 OK` |
| `GET` | `/api/v1/industry/bookings/{id}` | Get booking detail (`INDUSTRY_*`) | `200 OK` |
| `GET` | `/api/v1/industry/sessions/{sessionId}/bookings` | List bookings for specific session (`INDUSTRY_*`) | `200 OK` |
| `POST` | `/api/v1/industry/bookings/{id}/confirm` | Confirm `FREE` booking or advance `PAID` to `APPROVED` (`INDUSTRY_ADMIN`) | `200 OK` |
| `POST` | `/api/v1/industry/bookings/{id}/decision` | `APPROVE`, `CONFIRM`, or `REJECT` (`INDUSTRY_ADMIN`) | `200 OK` |
| `POST` | `/api/v1/industry/bookings/{id}/cancel` | Cancel booking and release seats (`INDUSTRY_ADMIN`) | `200 OK` |

---

## Request & Response Examples

### Submit Participation Request (`POST /api/v1/student/participation-requests`)

Request:
```json
{
  "opportunityId": 5,
  "sessionId": 9,
  "reason": "Seeking practical CNC machining exposure in manufacturing operations.",
  "learningObjectives": "Observe CNC calibration, metrology QA and shopfloor safety protocols.",
  "additionalNotes": "Bringing college safety footwear.",
  "eligibilityConfirmed": true,
  "safetyAcknowledged": true
}
```

Response (`201 Created`):
```json
{
  "id": 31,
  "opportunityId": 5,
  "opportunityTitle": "CNC Manufacturing Plant Visit",
  "exposureType": "INDUSTRIAL_VISIT",
  "industryId": 3,
  "industryName": "Edunet Private Limited",
  "sessionId": 9,
  "sessionTitle": "Morning Batch A",
  "sessionStartAt": "2026-12-20T09:00:00Z",
  "sessionEndAt": "2026-12-20T12:00:00Z",
  "studentUserId": 10,
  "studentName": "Aarav Mechanical",
  "studentEmail": "student1@example.test",
  "collegeId": 1,
  "collegeName": "VNR Engineering College",
  "departmentName": "Mechanical Engineering",
  "rollNumber": "22ME001",
  "reason": "Seeking practical CNC machining exposure in manufacturing operations.",
  "learningObjectives": "Observe CNC calibration, metrology QA and shopfloor safety protocols.",
  "additionalNotes": "Bringing college safety footwear.",
  "eligibilityConfirmed": true,
  "safetyAcknowledged": true,
  "status": "SUBMITTED",
  "reviewerRemarks": null,
  "reviewedByName": null,
  "reviewedAt": null,
  "createdAt": "2026-12-11T09:15:30Z",
  "updatedAt": "2026-12-11T09:15:30Z"
}
```

### Create College Group Booking (`POST /api/v1/college/bookings`)

Request:
```json
{
  "opportunityId": 5,
  "sessionId": 9,
  "departmentId": 10,
  "participantCount": 2,
  "selectedStudentIds": [10, 11],
  "additionalRequirements": "College faculty escort attending",
  "approvedParticipationRequestId": null,
  "submitImmediately": true
}
```

Response (`201 Created`):
```json
{
  "id": 41,
  "bookingReference": "EXP-1A2B3C4D5E",
  "opportunityId": 5,
  "opportunityTitle": "CNC Manufacturing Plant Visit",
  "exposureType": "INDUSTRIAL_VISIT",
  "industryId": 3,
  "industryName": "Edunet Private Limited",
  "collegeId": 1,
  "collegeName": "VNR Engineering College",
  "sessionId": 9,
  "sessionTitle": "Morning Batch A",
  "sessionStartAt": "2026-12-20T09:00:00Z",
  "sessionEndAt": "2026-12-20T12:00:00Z",
  "sessionCapacity": 30,
  "sessionBookedCount": 2,
  "location": "Hyderabad Plant 2",
  "departmentId": 10,
  "departmentName": "Mechanical Engineering",
  "participantCount": 2,
  "participants": [
    {
      "userId": 10,
      "name": "Aarav Mechanical",
      "email": "student1@example.test",
      "rollNumber": "22ME001",
      "departmentName": "Mechanical Engineering",
      "nominationId": null
    },
    {
      "userId": 11,
      "name": "Diya Mechanical",
      "email": "student2@example.test",
      "rollNumber": "22ME002",
      "departmentName": "Mechanical Engineering",
      "nominationId": null
    }
  ],
  "pricingType": "FREE",
  "perParticipantFee": 0.00,
  "totalAmount": 0.00,
  "currency": "INR",
  "bookingStatus": "REQUESTED",
  "paymentStatus": "NOT_REQUIRED",
  "eligibilityCriteria": "Engineering students",
  "safetyNotes": "Safety shoes mandatory",
  "additionalRequirements": "College faculty escort attending",
  "approvedParticipationRequestId": null,
  "decisionReason": null,
  "decisionAt": null,
  "statusHistory": [
    {
      "id": 1,
      "actorId": 100,
      "actorName": "VNR College Admin",
      "fromStatus": null,
      "toStatus": "REQUESTED",
      "reason": "College submitted booking request.",
      "occurredAt": "2026-12-11T09:16:00Z"
    }
  ],
  "createdAt": "2026-12-11T09:16:00Z",
  "updatedAt": "2026-12-11T09:16:00Z"
}
```

### Industry Decision / Cancellation Payloads

- `POST /api/v1/industry/participation-requests/{id}/decision` -> `{"action": "APPROVE" | "REJECT", "remarks": "..."}`
- `POST /api/v1/college/participation-requests/{id}/decision` -> `{"action": "UNDER_REVIEW" | "NOMINATE" | "APPROVE" | "REJECT", "remarks": "..."}`
- `POST /api/v1/industry/bookings/{id}/confirm` -> `{"remarks": "..."}` (body optional)
- `POST /api/v1/industry/bookings/{id}/decision` -> `{"action": "APPROVE" | "CONFIRM" | "REJECT", "remarks": "..."}`
- `POST /api/v1/{student|college|industry}/bookings/{id}/cancel` -> `{"reason": "..."}` (2–500 chars)
- `PUT /api/v1/college/bookings/{id}/participants` -> `{"selectedStudentIds": [10, 11]}`

---

## Query Filters & Error Codes

List endpoints support query params:
- Participation requests: `search` (max 160), `exposureType`, `status`, `page` (default `0`), `size` (default `10`, clamped to `100`).
- Bookings: `search` (max 160), `exposureType`, `bookingStatus`, `paymentStatus`, `page` (default `0`), `size` (default `10`, clamped to `100`).

HTTP status codes:
- `200 OK` / `201 Created`: Success
- `400 Bad Request`: Validation error (`@Valid`, invalid lengths/counts/filters, missing rejection/cancellation reason)
- `401 Unauthorized`: Unauthenticated request
- `403 Forbidden`: Wrong portal role, supervisor/mentor attempting write mutation, or faculty coordinator crossing department boundaries
- `404 Not Found`: Missing resource or cross-organization / cross-student isolation boundary
- `409 Conflict`: Duplicate active participation request or session participant allocation, capacity exhaustion, unavailable/ended/cancelled session, invalid status transition, student attempting to cancel multi-participant booking, repeated cancellation/rejection, or attempting to `CONFIRM` an already `APPROVED` `PAID` booking awaiting payment settlement

---

## Frontend Compatibility Notes (`origin/feature/frontend` @ `fc6a5a7`)

1. **DTO & Enum Alignment**: `ParticipationStatus`, `BookingStatus`, `PaymentStatus`, `Booking`, `BookingParticipant`, and `ParticipationRequest` field names and enum values align with `booking.ts` and `request.ts`.
2. **Supported Routes**: Existing `bookingService.ts` calls (`POST /industry/bookings/{id}/confirm`, `POST /{portal}/bookings/{id}/cancel`, `GET/POST /college/bookings`, `GET /student/bookings`, `GET /industry/bookings`) and `requestService.ts` participation request endpoints are supported, plus additional backend routes (`/submit`, `/participants`, `/decision`, `/sessions/{sessionId}/bookings`).
3. **Intentional Contract Differences**:
   - `POST /api/v1/college/bookings` expects `BookingCreateRequest` (`opportunityId`, `sessionId` required, `departmentId`/`departmentName`, `participantCount`, `selectedStudentIds`, `additionalRequirements`, `approvedParticipationRequestId`, `submitImmediately`) rather than UI-only form flags (`reviewConfirmed`).
   - `custom_requests` (`CustomExposureRequest` / `listVerifiedIndustriesForCustomRequest` in `requestService.ts`) is outside Phase 3 core booking scope and deferred to custom requests integration.
   - `GET /api/v1/student/overview` (`StudentService`) continues returning `totalBookings: null` until `V9` is applied to the live database so the live V7/V8 instance does not break.

---

## Verified Test Results & Remaining Limitations

- **Maven automated test suite (`.\mvnw.cmd ... test`)**: **144 tests passed**, `0` failures, `0` errors, `0` skipped (`AuthSecurityTests`, `BookingControllerTests`, `BookingServiceTests`, and all existing modules).
- **Packaging (`.\mvnw.cmd ... package -DskipTests`)**: Built `backend/target/exposync-0.1.0.jar` cleanly.
- **Isolated MySQL V9 verification (`scripts/verify_v9_bookings.py`)**: Passed full disposable V8->V9 backup/restore, record-content preservation, participation nomination gating, `approvedParticipationRequestId` binding guards, student group-participant privacy, FREE vs PAID approval/confirmation rules, single-release cancellation/rejection, cross-tenant isolation, and 5-thread concurrent booking capacity enforcement (`201 x 2`, `409 x 3`, `booked_count = 2/2`).
- **Remaining Limitations**: V8 and V9 migrations remain pending operator-approved rollout on the live MySQL database; Stage 2.4 Student live browser acceptance and Phase 2/Phase 3 live browser acceptance remain pending; `GET /api/v1/student/overview` returns `totalBookings: null` until `V9` is deployed live; payment settlement (`SUCCEEDED` for `PAID` bookings) requires Phase 4 payment integration.
