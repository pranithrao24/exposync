# ExpoSync Exposure Passport API Contract (Phase 7)

## Overview

Phase 7 implements database-backed **Exposure Passports and College Credential Exposure Monitoring** (`feature/backend`, Flyway `V13__exposure_passports_and_certificates.sql`) in `com.exposync.passport`.

- **Student identity & tenant isolation**: Every route derives identity from the authenticated JWT principal (`principal.getName()`) and validates active verified account membership (`STUDENT`, `COLLEGE_ADMIN`, or department-scoped `FACULTY_COORDINATOR`).
- **Privacy & caching**: All Passport endpoints return `Cache-Control: no-store`. `rollNumber` is visible only to the owning Student and authorized College reviewers (and never exposed on public endpoints).
- **Verified evidence predicates**: An exposure appears as a verified Passport entry only when all live backing evidence matches:
  - Active booking participant (`bp.is_active = TRUE`) on a `CONFIRMED` or `COMPLETED` booking with session not `CANCELLED`.
  - Valid payment state (`PricingType.FREE` + `PaymentStatus.NOT_REQUIRED`, or `PricingType.PAID` + `PaymentStatus.SUCCEEDED`).
  - Individual `AttendanceStatus.VERIFIED` inside a `FINALIZED` attendance window (`AttendanceWindowStatus.FINALIZED`).
  - Current assessment version (`is_current_version = TRUE`) in `AssessmentStatus.PUBLISHED` with `results_published = TRUE` and a recorded College `AssessmentReviewDecision.APPROVED` decision.
- **No double-counting**: Returning assessments (`v1 RETURNED -> v2 PUBLISHED`) or reissued certificates never duplicate exposure counts, hours, or verified skills.

---

## Duration & Aggregation Rules

- **Scheduled Exposure Duration (`scheduledDurationMinutes`)**: Computed authoritatively from `exposure_sessions.start_at` to `exposure_sessions.end_at` in whole minutes (`MAX(1, TIMESTAMPDIFF(MINUTE, start_at, end_at))`).
- **Verified Attended Duration (`verifiedDurationMinutes`)**: Computed strictly when both `attendance_records.check_in_at` and `attendance_records.check_out_at` timestamps are recorded (`check_out_at >= check_in_at`), clamped to `[0, scheduledDurationMinutes]`. If attendance was verified manually without complete check-in/check-out timestamps, `verifiedDurationMinutes` is `null` and **never fabricated**.
- **`totalVerifiedMinutes` / `totalVerifiedHours`**: Sum of non-null `verifiedDurationMinutes` across verified exposures (`ROUND(minutes / 60, 2)`). Distinct from `totalScheduledMinutes` / `totalScheduledHours`.
- **`industriesEngaged`**: Count of distinct `industry_id` organizations across verified exposures.
- **`exposureTypeBreakdown`**: Counts grouped across the 5 `ExposureType` values (`INDUSTRIAL_VISIT`, `PRACTICAL_TRAINING`, `PROFESSIONAL_SHADOWING`, `LIVE_INDUSTRY_PROJECT`, `SUPERVISED_EQUIPMENT_USAGE`).
- **`issuedValidCertificatesCount`**: Count of current non-revoked/non-expired `ISSUED` / `REISSUED` certificates linked to verified exposures.

---

## API Endpoints (5 Endpoints)

### Student Passport (`/api/v1/student/passport`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/student/passport` | Retrieve verified Student identity, Passport summary totals, filtered exposure ledger (`search`, `exposureType`, `industryName`, `dateFrom`, `dateTo`, `page`, `size`), and verified skill records | `200 OK` |
| `GET` | `/api/v1/student/passport/exposures` | Retrieve paginated verified Passport exposure entries (`PassportPage<PassportExposureEntry>`) | `200 OK` |
| `PUT` | `/api/v1/student/passport/preferences` | Update Student public verification name-disclosure preference (`{ "publicRecipientNameConsent": boolean }`) | `200 OK` |

### College Credential Exposure Monitoring (`/api/v1/college/credentials`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/college/credentials/exposures` | List verified exposures for College institution (`COLLEGE_ADMIN`) or scoped department (`FACULTY_COORDINATOR`) with optional `search`, `exposureType`, `departmentId`, `opportunityId`, `sessionId`, `page`, `size` | `200 OK` |
| `GET` | `/api/v1/college/credentials/summary` | Retrieve institution- or department-scoped verified exposure, student, and valid/revoked certificate counts | `200 OK` |

---

## Request & Response Examples

### `GET /api/v1/student/passport` (`200 OK` excerpt)

```json
{
  "student": {
    "studentUserId": 1001,
    "studentName": "Aarav Mechanical",
    "studentEmail": "student1@example.test",
    "collegeId": 1,
    "collegeName": "VNR Engineering College",
    "departmentId": 10,
    "departmentName": "Mechanical Engineering",
    "rollNumber": "22ME001",
    "publicRecipientNameConsent": false
  },
  "summary": {
    "totalVerifiedExposures": 1,
    "industriesEngaged": 1,
    "totalVerifiedMinutes": 35,
    "totalVerifiedHours": 0.58,
    "totalScheduledMinutes": 180,
    "totalScheduledHours": 3.00,
    "verifiedSkillsCount": 2,
    "issuedValidCertificatesCount": 1,
    "exposureTypeBreakdown": {
      "PRACTICAL_TRAINING": 1
    }
  },
  "exposures": {
    "items": [
      {
        "bookingParticipantId": 55,
        "bookingId": 14,
        "bookingReference": "EXP-BK-2026-00014",
        "opportunityId": 8,
        "opportunityTitle": "Free CNC Practical",
        "exposureType": "PRACTICAL_TRAINING",
        "scheduledDurationMinutes": 180,
        "verifiedDurationMinutes": 35,
        "assessmentVersion": 2,
        "overallScore": 4.50,
        "grade": "EXCELLENT",
        "certificateSerialNumber": "EXP-CERT-2026-3D9A1B7C2E10",
        "certificateStatus": "ISSUED",
        "credentialEligible": true
      }
    ],
    "totalElements": 1,
    "page": 0,
    "size": 10,
    "totalPages": 1
  }
}
```

### `PUT /api/v1/student/passport/preferences`

Request:
```json
{
  "publicRecipientNameConsent": true
}
```

Response (`200 OK`): Returns updated `PassportStudentIdentity` reflecting `"publicRecipientNameConsent": true`. By default (`false`), `/api/v1/public/certificates/verify` masks recipient names (`"A*** M***"`).

---

## Frontend Integration Notes & Limitations

- **`origin/feature/frontend` (`91488a9`) compatibility**: `frontend/src/services/passportService.ts` currently composes `getStudentOverview` + `getStudentProfile` and leaves `historyApiAvailable: false` / `createPassportShareLink` unavailable. Developer 2 can wire `StudentPassportPanel` directly to `GET /api/v1/student/passport`, `GET /api/v1/student/passport/exposures`, and `PUT /api/v1/student/passport/preferences`.
- **Prototype scope limitation**: Standalone unauthenticated public passport share links (`createPassportShareLink`) remain deferred beyond the minimal prototype scope; public verification uses explicit certificate serial/QR verification paired with the Student consent toggle. Verification ran on `localhost`/`127.0.0.1` only; public internet hosting is unverified.
- **Verification**: Covered by `CredentialServiceTests`, `CredentialControllerTests`, `AuthSecurityTests` (236 total Maven tests passing), and isolated `scripts/verify_v13_credentials.py` (`exit code 0`).
