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
- **Issued Certificates**: Only currently valid certificates (`status IN ('ISSUED', 'REISSUED')` and `(expires_at IS NULL OR expires_at > UTC_TIMESTAMP(6))`) appear in active passport certificate references and valid certificate counts; revoked or expired certificates are never presented as valid.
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

## API Endpoints

### Student Passport & Revocable Sharing (`/api/v1/student/passport`, requires role `STUDENT`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/student/passport` | Retrieve verified Student identity, Passport summary totals, filtered exposure ledger (`search`, `exposureType`, `industryName`, `dateFrom`, `dateTo`, `page`, `size`), and verified skill records | `200 OK` |
| `GET` | `/api/v1/student/passport/exposures` | Retrieve paginated verified Passport exposure entries (`PassportPage<PassportExposureEntry>`) | `200 OK` |
| `PUT` | `/api/v1/student/passport/preferences` | Update Student public verification name-disclosure preference (`{ "publicRecipientNameConsent": boolean }`) | `200 OK` |
| `GET` | `/api/v1/student/passport/export/pdf` | Download authenticated student's own paginated PDF Exposure Passport (`application/pdf`, `Cache-Control: no-store`) | `200 OK` |
| `POST` | `/api/v1/student/passport/shares` | Create a revocable public sharing link with optional `visibilityScope`, `label`, and future `expiresAt` (`Cache-Control: no-store`, `Referrer-Policy: no-referrer`) | `201 Created` |
| `GET` | `/api/v1/student/passport/shares` | List the student's existing share links with status (`ACTIVE`/`EXPIRED`/`REVOKED`), masked prefix, and access metrics (plaintext token never re-exposed) | `200 OK` |
| `POST` | `/api/v1/student/passport/shares/{shareId}/revoke` | Immediately revoke one of the student's own share links with optional `{ "reason": "..." }` | `200 OK` |

### Public Read-Only Shared Passport (`/api/v1/public/passport`, unauthenticated, rate-limited)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/public/passport?token=...` | Retrieve read-only public passport view (`MINIMAL_VERIFIED` or `FULL_PORTFOLIO`) with `Cache-Control: no-store` and `Referrer-Policy: no-referrer` | `200 OK` |
| `GET` | `/api/v1/public/passport/pdf?token=...` | Download shared public passport PDF (`application/pdf`, `Cache-Control: no-store`, `Referrer-Policy: no-referrer`) | `200 OK` |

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

Response (`200 OK`): Returns updated `PassportStudentIdentity` reflecting `"publicRecipientNameConsent": true`. By default (`false`), both `/api/v1/public/certificates/verify` and public `/api/v1/public/passport` links mask recipient names (`"A*** M***"`).

### `POST /api/v1/student/passport/shares` (`201 Created`)

Request (all fields optional; defaults to `MINIMAL_VERIFIED` and no automatic expiration):
```json
{
  "visibilityScope": "MINIMAL_VERIFIED",
  "label": "Campus Placement Share",
  "expiresAt": "2027-01-31T23:59:59Z"
}
```

Response (`201 Created`, `Cache-Control: no-store`, `Referrer-Policy: no-referrer`):
```json
{
  "id": 5,
  "shareToken": "exp_ps_<32-byte-base64url-token>",
  "verificationUrl": "http://localhost:5173/shared-passport?token=exp_ps_<32-byte-base64url-token>",
  "maskedToken": "exp_ps_AbCd123...",
  "visibilityScope": "MINIMAL_VERIFIED",
  "label": "Campus Placement Share",
  "status": "ACTIVE",
  "active": true,
  "expiresAt": "2027-01-31T23:59:59Z",
  "createdAt": "2026-12-13T10:00:00Z",
  "revokedAt": null
}
```

### `GET /api/v1/student/passport/shares` (`200 OK`)

**Important token-retrieval behavior:** Only SHA-256 token digests (`token_digest`) and a non-secret display prefix (`token_prefix`) are persisted in `passport_share_links`. Consequently, **`shareToken` and the full clickable `verificationUrl` are returned ONCE upon creation and CANNOT be retrieved again from subsequent `GET /api/v1/student/passport/shares` calls.** If lost, the student must revoke the old link and create a new one.

```json
[
  {
    "id": 5,
    "maskedToken": "exp_ps_AbCd123...",
    "visibilityScope": "MINIMAL_VERIFIED",
    "label": "Campus Placement Share",
    "status": "ACTIVE",
    "active": true,
    "expiresAt": "2027-01-31T23:59:59Z",
    "createdAt": "2026-12-13T10:00:00Z",
    "revokedAt": null,
    "revocationReason": null,
    "lastAccessedAt": "2026-12-13T10:05:00Z",
    "accessCount": 1
  }
]
```

### `POST /api/v1/student/passport/shares/{shareId}/revoke` (`200 OK`)

Immediately invalidates the share link (`revoked_at = UTC_TIMESTAMP(6)`). Returns updated `PassportShareSummary` (`status: "REVOKED"`, `active: false`). Revoking an already-revoked link returns `409 Conflict`; targeting another student's `shareId` returns `404 Not Found`.

### `GET /api/v1/public/passport?token=...` (`200 OK`) & `GET /api/v1/public/passport/pdf?token=...`

- **Invalid, expired, revoked, or suspended-account tokens**: Always return uniform **`404 Not Found`** (`{ "message": "This shared exposure passport link is invalid or no longer available." }`) with `Cache-Control: no-store` and `Referrer-Policy: no-referrer` to prevent token-state or student account enumeration. Blank/missing `token` returns `400 Bad Request`; exceeding 60 requests/minute per client IP returns `429 Too Many Requests`.
- **Visibility scopes**:
  - `MINIMAL_VERIFIED`: exposes masked-or-consented student name, college/department, summary totals, verified exposure titles/industries/dates/durations, valid non-revoked certificate serials + reference verification links, and skill names/categories. Omits assessment grades/scores and skill ratings.
  - `FULL_PORTFOLIO`: additionally includes published assessment grades/scores/percentages and skill ratings.
- **Explicit privacy exclusions (both PDF exports and public views)**: Emergency contact details, phone numbers, private email addresses, safety consent history, roll numbers, payment details, internal assessment mentor remarks, authentication/database identifiers, and revoked/expired certificates are strictly omitted. Neither authenticated nor public PDFs claim government issuance or cryptographic digital signatures.

---

## Frontend Integration Notes & URL Configuration

- **Frontend share route requirement**: Public share URLs default to `${EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL}?token=<rawToken>` (default `http://localhost:5173/shared-passport`, validated clean `http(s)` URL without query/fragment). Set `EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL` in production environment configuration once the final public frontend host is provisioned (do not assume any unverified domain URL).
- **`frontend/src/services/passportService.ts` wiring**: Wire `downloadOfficialPassportPdf` -> `GET /api/v1/student/passport/export/pdf` (`responseType: 'blob'`), `createPassportShareLink` -> `POST /api/v1/student/passport/shares`, share listing -> `GET /api/v1/student/passport/shares`, `revokePassportShareLink` -> `POST /api/v1/student/passport/shares/${linkId}/revoke`, and public route `/shared-passport` -> `GET /api/v1/public/passport?token=...` + `GET /api/v1/public/passport/pdf?token=...`.
- **Verification**: Covered by `PassportPdfServiceTests`, `PassportSharingServiceTests`, `PassportControllerTests`, `CredentialServiceTests`, `CredentialControllerTests` (**363 total Maven tests passing**), and isolated **MySQL `9.7.4`** `scripts/verify_v19_passport_export_and_sharing.py` (`exit code 0`).
