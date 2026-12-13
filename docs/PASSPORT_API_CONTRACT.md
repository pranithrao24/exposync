# ExpoSync — Exposure Passport, PDF Export & Revocable Sharing API Contract (V13 + V19)

- **Backend Modules:**
  - `com.exposync.passport` (`StudentPassportController`, `PublicPassportController`, `PassportService`, `PassportPdfService`, `PassportModels`)
  - `com.exposync.certificate` (`CollegeCredentialController` — passport/credential exposure monitoring endpoints)
- **Flyway Migrations:** `V13__exposure_passports_and_certificates.sql` (`exposure_passports`) + `V19__passport_sharing.sql` (`passport_share_links`)
- **Backend Source Checkpoint:** Verified on `feature/backend` at commit `25a48ec` (unchanged through `31f7d45`).
- **Availability Status:**
  - `V13` core routes (`GET /student/passport`, `/exposures`, `PUT /preferences`, `GET /college/credentials/exposures`, `/summary`): deployed on Railway (`V15`).
  - `V19` PDF export & revocable sharing (`GET /student/passport/export/pdf`, `POST|GET /student/passport/shares`, `POST /student/passport/shares/{shareId}/revoke`, `GET /api/v1/public/passport`, `GET /api/v1/public/passport/pdf`): verified locally on `feature/backend`; **not yet deployed to Railway** (`V15`).
- **Total Endpoints Documented Here:** **11** (`7` Student Passport/Sharing, `2` Public Shared Passport, `2` College Credential Exposure Monitoring). *(College certificate endpoints `/api/v1/college/certificates*` on `CollegeCredentialController` belong to `CERTIFICATE_API_CONTRACT.md`.)*

---

## 1. Evidence Rules, Privacy & Aggregation Semantics

1. **Qualifying Verified Exposure Predicate (`PassportService.QUALIFYING_EXP_FROM`):**
   - `booking_participants.is_active = TRUE` on a `CONFIRMED` or `COMPLETED` booking with `exposure_sessions.state <> 'CANCELLED'`.
   - Valid payment state: `FREE` + `NOT_REQUIRED`, OR `PAID` + `SUCCEEDED`.
   - `attendance_windows.status = 'FINALIZED'` AND `attendance_records.status = 'VERIFIED'`.
   - Current assessment (`is_current_version = TRUE`, `status = 'PUBLISHED'`, `results_published = TRUE`) with a recorded `assessment_reviews.decision = 'APPROVED'`.
   - **No double-counting:** Returned assessments (`v1 -> v2`) or reissued certificates never duplicate exposures, minutes, or skills.
2. **Duration Rules:**
   - `scheduledDurationMinutes`: `GREATEST(1, TIMESTAMPDIFF(MINUTE, es.start_at, es.end_at))`.
   - `verifiedDurationMinutes`: computed strictly when both `check_in_at` and `check_out_at` are recorded (`check_out_at >= check_in_at`), clamped to `[0, scheduledDurationMinutes]`; otherwise **`null`** (never fabricated).
   - `totalVerifiedHours` / `totalScheduledHours`: `ROUND(minutes / 60, 2)` (`BigDecimal`, scale `2`).
3. **Certificates & Skills:**
   - Only valid non-expired certificates (`status IN ('ISSUED', 'REISSUED')` and `(expires_at IS NULL OR expires_at > UTC_TIMESTAMP(6))`) populate `certificateId`/`certificateSerialNumber`/`certificateStatus` and `issuedValidCertificatesCount`.
   - Public views & PDF exports strictly exclude: emergency contacts, phone numbers, personal emails, safety consents, student roll numbers, booking/payment details, internal mentor feedback (`mentorFeedback`), database user/booking IDs, and revoked/expired certificates.
4. **Pagination (`PassportPage<T>`, `CredentialEligibilityService`):**
   - Envelope: `{ "items": T[], "totalElements": number, "page": number, "size": number, "totalPages": number }`.
   - Bounds: `page >= 0` (`< 0` -> `400 Bad Request`). `size <= 0` defaults to `10`; `size > 100` is clamped to **`100`**.
5. **Security & Cache Headers:**
   - All endpoints return `Cache-Control: no-store`.
   - Public endpoints and `POST /shares` creation also return `Referrer-Policy: no-referrer`.
   - Standard authenticated error responses obey `application.yml` (`include-message: never`). By contrast, `PublicPassportController` maps its own `@ExceptionHandler` returning `{ "message": "..." }` JSON with `Cache-Control: no-store` and `Referrer-Policy: no-referrer`.

---

## 2. Enums & Data Contracts

### Enums
- `ExposureType`: `"INDUSTRIAL_VISIT" | "PRACTICAL_TRAINING" | "PROFESSIONAL_SHADOWING" | "LIVE_INDUSTRY_PROJECT" | "SUPERVISED_EQUIPMENT_USAGE"`
- `PassportShareScope`: `"MINIMAL_VERIFIED" | "FULL_PORTFOLIO"`
- `PassportShareStatus`: `"ACTIVE" | "EXPIRED" | "REVOKED"`
- `BookingStatus`: `"CONFIRMED" | "COMPLETED"` (others filtered out)
- `PaymentStatus`: `"NOT_REQUIRED" | "SUCCEEDED"` (others filtered out)
- `AttendanceStatus`: `"VERIFIED"` (filtered to verified)
- `AttendanceWindowStatus`: `"FINALIZED"` (filtered to finalized)
- `CertificateStatus`: `"ISSUED" | "REISSUED"` (revoked/expired omitted)

### DTO Schemas
- **`PassportStudentIdentity`:** `{ studentUserId: number, studentName: string, studentEmail: string, collegeId: number, collegeName: string, departmentId: number | null, departmentName: string | null, rollNumber: string | null, publicRecipientNameConsent: boolean }`
- **`PassportSummaryMetrics`:** `{ totalVerifiedExposures: number, industriesEngaged: number, totalVerifiedMinutes: number, totalVerifiedHours: number, totalScheduledMinutes: number, totalScheduledHours: number, verifiedSkillsCount: number, issuedValidCertificatesCount: number, exposureTypeBreakdown: Record<ExposureType, number> }` *(all 5 `ExposureType` keys initialized to `0` when unused)*
- **`PassportSkillItem`:** `{ skillId: number, skillCode: string, skillName: string, category: string | null, rating: number, comment: string | null, opportunityId: number, opportunityTitle: string, exposureType: ExposureType, industryName: string, verifiedAt: string }`
- **`PassportExposureEntry`:** `{ bookingParticipantId: number, bookingId: number, bookingReference: string, opportunityId: number, opportunityTitle: string, exposureType: ExposureType, sessionId: number, sessionTitle: string, sessionStartAt: string, sessionEndAt: string, industryId: number, industryName: string, collegeId: number, collegeName: string, departmentId: number | null, departmentName: string | null, studentName: string, rollNumber: string | null, bookingStatus: string, paymentStatus: string, attendanceStatus: string, attendanceWindowStatus: string, scheduledDurationMinutes: number, verifiedDurationMinutes: number | null, assessmentId: number, assessmentVersion: number, overallScore: number | null, overallPercentage: number | null, grade: string | null, mentorFeedback: string | null, skills: PassportSkillItem[], certificateId: number | null, certificateSerialNumber: string | null, certificateStatus: string | null, credentialEligible: boolean, verifiedAt: string }` *(Note: `mentorFeedback` is populated on Student endpoints and intentionally `null` on `/college/credentials/exposures`.)*
- **`StudentPassportResponse`:** `{ student: PassportStudentIdentity, summary: PassportSummaryMetrics, exposures: PassportPage<PassportExposureEntry>, skills: PassportSkillItem[], lastUpdatedAt: string | null }`
- **`CollegeCredentialSummary`:** `{ verifiedExposuresCount: number, uniqueStudentsCount: number, issuedValidCertificatesCount: number, revokedCertificatesCount: number }`
- **`CollegeCredentialOverviewResponse`:** `{ summary: CollegeCredentialSummary, exposures: PassportPage<PassportExposureEntry> }`
- **`PassportShareCreatedResponse`:** `{ id: number, shareToken: string, verificationUrl: string, maskedToken: string, visibilityScope: PassportShareScope, label: string | null, status: PassportShareStatus, active: boolean, expiresAt: string | null, createdAt: string, revokedAt: string | null }`
- **`PassportShareSummary`:** `{ id: number, maskedToken: string, visibilityScope: PassportShareScope, label: string | null, status: PassportShareStatus, active: boolean, expiresAt: string | null, createdAt: string, revokedAt: string | null, revocationReason: string | null, lastAccessedAt: string | null, accessCount: number }`
- **`PublicPassportIdentity`:** `{ studentDisplayName: string, publicNameDisclosed: boolean, collegeName: string, departmentName: string | null }` *(when `publicNameDisclosed == false`, `studentDisplayName` is masked, e.g. `"A*** S***"`)*
- **`PublicPassportSkillItem`:** `{ skillName: string, category: string | null, exposureType: ExposureType, industryName: string, rating: number | null, verifiedAt: string }` *(`rating` is `null` in `MINIMAL_VERIFIED`)*
- **`PublicPassportExposureItem`:** `{ opportunityTitle: string, exposureType: ExposureType, industryName: string, sessionTitle: string, sessionStartAt: string, sessionEndAt: string, scheduledDurationMinutes: number, verifiedDurationMinutes: number | null, grade: string | null, overallScore: number | null, overallPercentage: number | null, certificateSerialNumber: string | null, certificateStatus: string | null, certificateVerificationUrl: string | null, verifiedAt: string, skills: PublicPassportSkillItem[] }` *(`grade`/`overallScore`/`overallPercentage`/`rating` are `null` in `MINIMAL_VERIFIED`; `certificateVerificationUrl` is `<verifyBaseUrl>?reference=<serialNumber>` when active certificate exists)*
- **`PublicPassportResponse`:** `{ visibilityScope: PassportShareScope, expiresAt: string | null, generatedAt: string, student: PublicPassportIdentity, summary: PassportSummaryMetrics, exposures: PublicPassportExposureItem[], skills: PublicPassportSkillItem[], lastUpdatedAt: string | null }`

---

## 3. Student Passport & Sharing Endpoints (`/api/v1/student/passport`)

All 7 routes require `Authorization: Bearer <accessToken>` with verified active `STUDENT` (`401` if unauthenticated, `403` if non-student or unverified/suspended).

### 3.1 `GET /api/v1/student/passport`
- **Query Params:** `search` (`""`, max `160`), `exposureType` (`""`, max `32`), `industryName` (`""`, max `160`), `dateFrom` (`""`, `YYYY-MM-DD`, max `16`), `dateTo` (`""`, `YYYY-MM-DD`, max `16`; `dateFrom > dateTo` -> `400`), `page` (`0`), `size` (`10`, max `100`).
- **Response `200 OK`:** `StudentPassportResponse` (`summary` and `skills` cover student's overall verified totals; `exposures` reflects filters & pagination).
- **JSON Example (`200 OK`):**
```json
{
  "student": {
    "studentUserId": 4,
    "studentName": "Asha Student",
    "studentEmail": "student@exposync.example",
    "collegeId": 1,
    "collegeName": "ExpoSync Demo Institute of Technology",
    "departmentId": 1,
    "departmentName": "Computer Science and Engineering",
    "rollNumber": "23CS101",
    "publicRecipientNameConsent": false
  },
  "summary": {
    "totalVerifiedExposures": 1,
    "industriesEngaged": 1,
    "totalVerifiedMinutes": 35,
    "totalVerifiedHours": 0.58,
    "totalScheduledMinutes": 180,
    "totalScheduledHours": 3.00,
    "verifiedSkillsCount": 1,
    "issuedValidCertificatesCount": 1,
    "exposureTypeBreakdown": {
      "INDUSTRIAL_VISIT": 0,
      "PRACTICAL_TRAINING": 1,
      "PROFESSIONAL_SHADOWING": 0,
      "LIVE_INDUSTRY_PROJECT": 0,
      "SUPERVISED_EQUIPMENT_USAGE": 0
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
        "sessionId": 12,
        "sessionTitle": "Morning Batch",
        "sessionStartAt": "2026-12-10T04:00:00Z",
        "sessionEndAt": "2026-12-10T07:00:00Z",
        "industryId": 2,
        "industryName": "ExpoSync Demo Manufacturing Technologies",
        "collegeId": 1,
        "collegeName": "ExpoSync Demo Institute of Technology",
        "departmentId": 1,
        "departmentName": "Computer Science and Engineering",
        "studentName": "Asha Student",
        "rollNumber": "23CS101",
        "bookingStatus": "COMPLETED",
        "paymentStatus": "NOT_REQUIRED",
        "attendanceStatus": "VERIFIED",
        "attendanceWindowStatus": "FINALIZED",
        "scheduledDurationMinutes": 180,
        "verifiedDurationMinutes": 35,
        "assessmentId": 22,
        "assessmentVersion": 2,
        "overallScore": 4.50,
        "overallPercentage": 90.00,
        "grade": "EXCELLENT",
        "mentorFeedback": "Demonstrated strong machine safety discipline.",
        "skills": [
          {
            "skillId": 3,
            "skillCode": "CNC_SETUP",
            "skillName": "CNC Tool Offset Calibration",
            "category": "TECHNICAL",
            "rating": 5,
            "comment": "Accurate zeroing",
            "opportunityId": 8,
            "opportunityTitle": "Free CNC Practical",
            "exposureType": "PRACTICAL_TRAINING",
            "industryName": "ExpoSync Demo Manufacturing Technologies",
            "verifiedAt": "2026-12-10T11:00:00Z"
          }
        ],
        "certificateId": 9,
        "certificateSerialNumber": "EXP-CERT-2026-3D9A1B7C2E10",
        "certificateStatus": "ISSUED",
        "credentialEligible": true,
        "verifiedAt": "2026-12-10T11:00:00Z"
      }
    ],
    "totalElements": 1,
    "page": 0,
    "size": 10,
    "totalPages": 1
  },
  "skills": [
    {
      "skillId": 3,
      "skillCode": "CNC_SETUP",
      "skillName": "CNC Tool Offset Calibration",
      "category": "TECHNICAL",
      "rating": 5,
      "comment": "Accurate zeroing",
      "opportunityId": 8,
      "opportunityTitle": "Free CNC Practical",
      "exposureType": "PRACTICAL_TRAINING",
      "industryName": "ExpoSync Demo Manufacturing Technologies",
      "verifiedAt": "2026-12-10T11:00:00Z"
    }
  ],
  "lastUpdatedAt": "2026-12-10T11:05:00Z"
}
```
- **Errors:** `400`, `401`, `403`.

### 3.2 `GET /api/v1/student/passport/exposures`
- **Query Params:** Same `search`, `exposureType`, `industryName`, `dateFrom`, `dateTo`, `page` (`0`), `size` (`10`, max `100`).
- **Response `200 OK`:** `PassportPage<PassportExposureEntry>` (includes `mentorFeedback` for owning student).

### 3.3 `PUT /api/v1/student/passport/preferences`
- **Content-Type:** `application/json`.
- **Request Body:** `{ "publicRecipientNameConsent": true }` (`@NotNull Boolean`).
- **Behavior:** Upserts `exposure_passports.public_recipient_name_consent` and logs `PASSPORT_CONSENT_UPDATED` in `credential_audit_events`. Affects both `/api/v1/public/certificates/verify` and `/api/v1/public/passport*` links immediately.
- **Response `200 OK`:** Updated `PassportStudentIdentity`.

### 3.4 `GET /api/v1/student/passport/export/pdf`
- **Query / Body Params:** None.
- **Behavior:** Aggregates all qualifying verified exposures across pages (batches of `50`), renders an A4 paginated PDF via PDFBox (`PassportPdfService`), and records `PASSPORT_PDF_EXPORTED` audit event.
- **Response `200 OK`:**
  - `Content-Type: application/pdf`
  - `Cache-Control: no-store`
  - `Content-Disposition: attachment; filename="exposync-exposure-passport.pdf"`
  - Body: raw PDF binary stream.

### 3.5 `POST /api/v1/student/passport/shares`
- **Content-Type:** `application/json` (body is **optional**; `{}` or empty body defaults `visibilityScope = "MINIMAL_VERIFIED"`, `label = null`, `expiresAt = null`).
- **Request Fields (`CreatePassportShareRequest`):**
  - `visibilityScope` (`PassportShareScope | null`, optional): `"MINIMAL_VERIFIED"` (default) or `"FULL_PORTFOLIO"`.
  - `label` (`string | null`, optional, max `120`, no control chars).
  - `expiresAt` (`string | null`, optional, max `40`): valid UTC ISO-8601 `Instant.parse(...)` timestamp strictly **in the future** (`400` otherwise).
- **Request Example:**
```json
{
  "visibilityScope": "FULL_PORTFOLIO",
  "label": "Campus Placement Share",
  "expiresAt": "2027-01-31T23:59:59Z"
}
```
- **Security & One-Time Token Rule:** Persists only `SHA-256` digest (`token_digest`) and prefix (`rawToken.substring(0, 14) + "..."`). **`shareToken` (`exp_ps_<base64url>`) and full `verificationUrl` (`${EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL}?token=...`) are returned ONCE on creation and cannot be retrieved again.**
- **Response `201 Created` (`Cache-Control: no-store`, `Referrer-Policy: no-referrer`):** `PassportShareCreatedResponse`.

### 3.6 `GET /api/v1/student/passport/shares`
- **Query / Body Params:** None.
- **Response `200 OK`:** `PassportShareSummary[]` ordered `created_at DESC, id DESC` (returns `maskedToken`, never plaintext `shareToken` or `verificationUrl`).
```json
[
  {
    "id": 5,
    "maskedToken": "exp_ps_AbCd123...",
    "visibilityScope": "FULL_PORTFOLIO",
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

### 3.7 `POST /api/v1/student/passport/shares/{shareId}/revoke`
- **Path Param:** `shareId` (`@Positive`, `>= 1`).
- **Request Body (optional):** `{ "reason": "Placement cycle closed." }` (`reason` optional, max `255`, no control chars). Empty body allowed.
- **Behavior:** Immediately sets `revoked_at = UTC_TIMESTAMP(6)` and audits `PASSPORT_SHARE_REVOKED`. Returns `404` if `shareId` does not exist or belongs to another student; returns **`409 Conflict`** if already `REVOKED`.
- **Response `200 OK`:** Updated `PassportShareSummary` (`status: "REVOKED"`, `active: false`).

---

## 4. Public Shared Passport Endpoints (`/api/v1/public/passport`)

- **Authentication:** Public (`permitAll()` in `SecurityConfiguration`).
- **Rate Limiting:** **`60` requests per `60` seconds per client IP** (`request.getRemoteAddr()`); bounded in-memory bucket map (`MAX_PUBLIC_RATE_BUCKETS = 10_000`). Exceeding limit returns **`429 Too Many Requests`**.
- **Headers:** `Cache-Control: no-store`, `Referrer-Policy: no-referrer` on both success and error responses.
- **Anti-Enumeration Rule:** Unknown, >256-char, expired, revoked, or suspended-student/college tokens **all** return identical **`404 Not Found`** JSON `{ "message": "This shared exposure passport link is invalid or no longer available." }`. Blank/missing `token` returns **`400 Bad Request`** JSON `{ "message": "A valid share token is required." }`.

### 4.1 `GET /api/v1/public/passport`
- **Query Param:** `token` (`@NotBlank @Size(min = 1, max = 256)`).
- **Side Effect:** Increments `access_count` and sets `last_accessed_at = UTC_TIMESTAMP(6)`.
- **Response `200 OK`:** `PublicPassportResponse` (fields filtered by `visibilityScope`: `MINIMAL_VERIFIED` sets `grade`, `overallScore`, `overallPercentage`, and skill `rating` to `null`; `FULL_PORTFOLIO` populates them).
```json
{
  "visibilityScope": "MINIMAL_VERIFIED",
  "expiresAt": "2027-01-31T23:59:59Z",
  "generatedAt": "2026-12-13T10:15:00Z",
  "student": {
    "studentDisplayName": "A*** S***",
    "publicNameDisclosed": false,
    "collegeName": "ExpoSync Demo Institute of Technology",
    "departmentName": "Computer Science and Engineering"
  },
  "summary": {
    "totalVerifiedExposures": 1,
    "industriesEngaged": 1,
    "totalVerifiedMinutes": 35,
    "totalVerifiedHours": 0.58,
    "totalScheduledMinutes": 180,
    "totalScheduledHours": 3.00,
    "verifiedSkillsCount": 1,
    "issuedValidCertificatesCount": 1,
    "exposureTypeBreakdown": {
      "INDUSTRIAL_VISIT": 0,
      "PRACTICAL_TRAINING": 1,
      "PROFESSIONAL_SHADOWING": 0,
      "LIVE_INDUSTRY_PROJECT": 0,
      "SUPERVISED_EQUIPMENT_USAGE": 0
    }
  },
  "exposures": [
    {
      "opportunityTitle": "Free CNC Practical",
      "exposureType": "PRACTICAL_TRAINING",
      "industryName": "ExpoSync Demo Manufacturing Technologies",
      "sessionTitle": "Morning Batch",
      "sessionStartAt": "2026-12-10T04:00:00Z",
      "sessionEndAt": "2026-12-10T07:00:00Z",
      "scheduledDurationMinutes": 180,
      "verifiedDurationMinutes": 35,
      "grade": null,
      "overallScore": null,
      "overallPercentage": null,
      "certificateSerialNumber": "EXP-CERT-2026-3D9A1B7C2E10",
      "certificateStatus": "ISSUED",
      "certificateVerificationUrl": "http://localhost:5173/verify-certificate?reference=EXP-CERT-2026-3D9A1B7C2E10",
      "verifiedAt": "2026-12-10T11:00:00Z",
      "skills": [
        {
          "skillName": "CNC Tool Offset Calibration",
          "category": "TECHNICAL",
          "exposureType": "PRACTICAL_TRAINING",
          "industryName": "ExpoSync Demo Manufacturing Technologies",
          "rating": null,
          "verifiedAt": "2026-12-10T11:00:00Z"
        }
      ]
    }
  ],
  "skills": [
    {
      "skillName": "CNC Tool Offset Calibration",
      "category": "TECHNICAL",
      "exposureType": "PRACTICAL_TRAINING",
      "industryName": "ExpoSync Demo Manufacturing Technologies",
      "rating": null,
      "verifiedAt": "2026-12-10T11:00:00Z"
    }
  ],
  "lastUpdatedAt": "2026-12-10T11:05:00Z"
}
```
- **Errors:** `400`, `404`, `429`.

### 4.2 `GET /api/v1/public/passport/pdf`
- **Query Param:** `token` (`@NotBlank @Size(min = 1, max = 256)`).
- **Response `200 OK`:**
  - `Content-Type: application/pdf`
  - `Cache-Control: no-store`
  - `Referrer-Policy: no-referrer`
  - `Content-Disposition: attachment; filename="exposync-shared-exposure-passport.pdf"`
- **Errors:** `400`, `404`, `429`.

---

## 5. College Credential Exposure Monitoring Endpoints (`/api/v1/college/credentials`)

Hosted on `CollegeCredentialController`. Require `Authorization: Bearer <accessToken>` with `COLLEGE_ADMIN` (college-wide) or active `FACULTY_COORDINATOR` (strictly forced to coordinator's active `departmentId`).

### 5.1 `GET /api/v1/college/credentials/exposures`
- **Query Params:** `search` (`""`, max `160`), `exposureType` (`""`, max `32`), `departmentId` (`optional @Positive`, ignored/overridden for `FACULTY_COORDINATOR`), `opportunityId` (`optional @Positive`), `sessionId` (`optional @Positive`), `page` (`0`), `size` (`10`, max `100`).
- **Response `200 OK`:** `CollegeCredentialOverviewResponse`:
```json
{
  "summary": {
    "verifiedExposuresCount": 1,
    "uniqueStudentsCount": 1,
    "issuedValidCertificatesCount": 1,
    "revokedCertificatesCount": 0
  },
  "exposures": {
    "items": [],
    "totalElements": 1,
    "page": 0,
    "size": 10,
    "totalPages": 1
  }
}
```
*(Items follow `PassportExposureEntry` schema with `mentorFeedback: null`.)*

### 5.2 `GET /api/v1/college/credentials/summary`
- **Query Params:** None.
- **Response `200 OK`:** `CollegeCredentialSummary` (`{ verifiedExposuresCount, uniqueStudentsCount, issuedValidCertificatesCount, revokedCertificatesCount }`).

---

## 6. Frontend Integration Notes (`origin/feature/frontend` Audit)

1. **`frontend/src/types/passport.ts` & `passportService.ts` mismatches:**
   - `getStudentExposurePassport`, `listStudentPassportExposures`, `updateStudentPassportPreferences`, `listCollegeCredentialExposures`, and `getCollegeCredentialSummary` are already wired cleanly to `V13` endpoints.
   - **Three disabled stubs in `passportService.ts` must be wired for `V19`:**
     - `downloadOfficialPassportPdf` -> `GET /student/passport/export/pdf` with `responseType: 'blob'`.
     - `createPassportShareLink` -> `POST /student/passport/shares` (`{ visibilityScope, label, expiresAt }`). Note the response type is **`PassportShareCreatedResponse`** (contains one-time `shareToken` + `verificationUrl` + `maskedToken` + `status`), whereas `GET /student/passport/shares` returns **`PassportShareSummary[]`** (`maskedToken` only, plus `label`, `status`, `revocationReason`, `lastAccessedAt`, `accessCount`, **without** `verificationUrl`). Update `PassportShareLink` type in `frontend/src/types/passport.ts` so UI code does not expect `verificationUrl` after initial creation!
     - `revokePassportShareLink` -> `POST /student/passport/shares/${linkId}/revoke` (`{ reason }` optional), returning `PassportShareSummary`.
   - `getStudentExposurePassport` currently hardcodes `exportAvailable: false` and `shareApiAvailable: false`; update these dynamically when wiring PDF export and share-link listing.
2. **Missing Public Shared Passport Route (`App.tsx` & types):**
   - Backend `PassportPdfService` constructs share links targeting `EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL` (default `http://localhost:5173/shared-passport?token=...`). Currently `origin/feature/frontend` (`App.tsx`) registers `/verify-certificate` but **does not yet register `/shared-passport`**, nor does `passport.ts` define `PublicPassportResponse` / `PublicPassportExposureItem` / `PublicPassportSkillItem`.
   - Wire `/shared-passport` (unauthenticated public route) to call `GET /api/v1/public/passport?token=...` and `GET /api/v1/public/passport/pdf?token=...` (`responseType: 'blob'`). Display backend `{ message }` JSON on `400`/`404`/`429`.
3. **Production availability:** `V19` sharing/PDF endpoints exist on local `feature/backend` and are **not yet deployed to Railway** (production runs `V15`).
