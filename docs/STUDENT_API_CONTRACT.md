# ExpoSync — Student Dashboard, Emergency Contact & Safety Consent API Contract (V18)

- **Backend Module:** `com.exposync.student` (`StudentController`, `StudentOperations`, `StudentService`, `StudentModels`)
- **Flyway Migrations:** `V1`–`V4` (users, registrations, college profiles/departments/verification reviews) + `V16__industry_projects.sql` (`activeProjects` counter) + `V18__student_emergency_contact_and_safety_consent.sql` (`student_emergency_contacts`, `student_safety_consents`, `student_safety_consent_events`)
- **Backend Source Checkpoint:** Verified on `feature/backend` at commit `25a48ec` (unchanged through `31f7d45`).
- **Availability Status:**
  - `GET /api/v1/student/overview` & `GET /api/v1/student/profile`: live since early phases (deployed to Railway `V15`, **enhanced in local V16/V18** with `activeProjects`, `emergencyContact`, and `safetyConsent`).
  - `PUT /api/v1/student/emergency-contact` & `POST|PUT /api/v1/student/safety-consent`: implemented and verified locally on `feature/backend` (`V18`); **not yet deployed to Railway** (production runs `V15`).
- **Total Endpoints:** **4** routes (**5** HTTP method/path pairs counting `POST` and `PUT` on `/safety-consent`).

---

## 1. Base Path, Authentication, Authorization & Headers

- **Base Path:** `/api/v1/student`
- **Authentication:** All endpoints require `Authorization: Bearer <accessToken>` (short-lived HS256 JWT; `401 Unauthorized` when missing, malformed, expired, or revoked session in `auth_sessions`).
- **Role & Scope Enforcement (`SecurityConfiguration` + `StudentService.loadStudent`):**
  - Requires `ROLE_STUDENT`, user `status = 'ACTIVE'`, `email_verified_at IS NOT NULL`, college registration `account_registrations.verified_at IS NOT NULL`, and verified non-suspended `COLLEGE` organization (`organizations.kind = 'COLLEGE' AND verified_at IS NOT NULL AND suspended_at IS NULL`).
  - Non-`STUDENT`, unverified, or suspended accounts receive **`403 Forbidden`**.
- **Self-Isolation:** Student user ID is derived exclusively from `JwtAuthenticationToken.getName()` (`sub` claim). Client-supplied `studentId` or `collegeId` values are neither accepted nor trusted.
- **Headers & Error Envelope:** All responses return `Content-Type: application/json` and `Cache-Control: no-store`. Standard Spring error responses (`application.yml`: `include-message: never`) return status codes `400`, `401`, `403` without internal binding details.

---

## 2. Read-Only vs Student-Editable Field Matrix

Students **cannot** edit college, department, roll number, or verification fields via these APIs:

| Fields | Source | Student Mutability |
| :--- | :--- | :--- |
| `studentId`, `fullName`, `email`, `collegeId`, `collegeName`, `departmentId`, `departmentName`, `rollNumber`, `accountStatus`, `verificationStatus`, `emailVerified`, `registeredAt` | Registration + College verification/directory | **Read-only** (managed by registration and authorized College directory/verification APIs) |
| `emergencyContact` (`contactName`, `relationship`, `phone`) | `student_emergency_contacts` (`V18`) | **Student-editable** via `PUT /api/v1/student/emergency-contact` |
| `safetyConsent` (`policyVersion`, `accepted`) | `student_safety_consents` (`V18`) | **Student-editable** via `POST` or `PUT /api/v1/student/safety-consent` (`acceptedAt` is strictly server-generated in UTC) |

---

## 3. Endpoints

### 3.1 `GET /api/v1/student/overview`
- **Auth / Role:** Verified active `STUDENT` (own data only).
- **Query / Path Params:** None.
- **Implementation Notes (`StudentService.overview`):**
  - `activeProjects`: real count from `project_participants` (`assignment_status = 'ACTIVE'`) joined with `industry_projects` in `ACTIVE`, `IN_REVIEW`, or `REVISION_REQUESTED`.
  - `recentActivity`: up to `8` newest entries from `college_student_verification_reviews` (`action = 'STUDENT_VERIFICATION_' + decision`, `module = 'VERIFICATION'`, `details = reason`), or `[]` if none.
  - `totalBookings`, `completedExposures`, `certificatesEarned`: intentionally `null` on `/overview` (authoritative domain ledgers live under `/api/v1/student/bookings`, `/api/v1/student/passport`, `/api/v1/student/certificates`).
  - `upcomingSessions`: intentionally `[]` on `/overview`.
- **Response `200 OK` (`StudentOverview`):**
```json
{
  "studentId": 4,
  "fullName": "Asha Student",
  "email": "student@exposync.example",
  "collegeId": 1,
  "collegeName": "ExpoSync Demo Institute of Technology",
  "departmentId": 1,
  "departmentName": "Computer Science and Engineering",
  "rollNumber": "23CS101",
  "accountStatus": "ACTIVE",
  "verificationStatus": "APPROVED",
  "totalBookings": null,
  "completedExposures": null,
  "certificatesEarned": null,
  "activeProjects": 1,
  "upcomingSessions": [],
  "recentActivity": [
    {
      "id": 5,
      "action": "STUDENT_VERIFICATION_APPROVED",
      "module": "VERIFICATION",
      "details": "College verification completed.",
      "occurredAt": "2026-12-12 16:40:00"
    }
  ]
}
```
- **Field Schema (`StudentOverview`):**
  - `studentId` (`number`, non-null), `fullName` (`string`, non-null), `email` (`string`, non-null), `collegeId` (`number`, non-null), `collegeName` (`string`, non-null), `departmentId` (`number | null`, nullable), `departmentName` (`string | null`, nullable), `rollNumber` (`string | null`, nullable), `accountStatus` (`string`, non-null e.g. `"ACTIVE"`), `verificationStatus` (`string`, non-null: `"APPROVED" | "REJECTED" | "EMAIL_UNVERIFIED" | "PENDING"`), `totalBookings` (`number | null`, `null`), `completedExposures` (`number | null`, `null`), `certificatesEarned` (`number | null`, `null`), `activeProjects` (`number`, non-null >= `0`), `upcomingSessions` (`UpcomingSession[]`, non-null `[]`), `recentActivity` (`StudentActivity[]`: `{ id: number, action: string, module: string, details: string | null, occurredAt: string }`).
- **Errors:** `401 Unauthorized`, `403 Forbidden`.

---

### 3.2 `GET /api/v1/student/profile`
- **Auth / Role:** Verified active `STUDENT` (own profile only).
- **Query / Path Params:** None.
- **Implementation Notes (`StudentService.profile`):**
  - Returns persisted `emergencyContact` (`null` if never saved) and most recently updated `safetyConsent` (`ORDER BY updated_at DESC, id DESC LIMIT 1`, or `null` if never submitted).
  - Neither field is fabricated or defaulted when absent, and updating either never alters or retroactively blocks existing bookings or attendance records.
- **Response `200 OK` (`StudentProfile`):**
```json
{
  "studentId": 4,
  "fullName": "Asha Student",
  "email": "student@exposync.example",
  "collegeId": 1,
  "collegeName": "ExpoSync Demo Institute of Technology",
  "departmentId": 1,
  "departmentName": "Computer Science and Engineering",
  "rollNumber": "23CS101",
  "accountStatus": "ACTIVE",
  "verificationStatus": "APPROVED",
  "emailVerified": true,
  "registeredAt": "2026-12-12 16:30:00",
  "emergencyContact": {
    "id": 1,
    "contactName": "Kiran Rao",
    "relationship": "Parent",
    "phone": "+91 98765 43210"
  },
  "safetyConsent": {
    "policyVersion": "2026-v1",
    "accepted": true,
    "acceptedAt": "2026-12-13 09:00:00.000000"
  }
}
```
- **Field Schema (`StudentProfile`):**
  - Core identity fields: `studentId` (`number`), `fullName` (`string`), `email` (`string`), `collegeId` (`number`), `collegeName` (`string`), `departmentId` (`number | null`), `departmentName` (`string | null`), `rollNumber` (`string | null`), `accountStatus` (`string`), `verificationStatus` (`string`), `emailVerified` (`boolean`), `registeredAt` (`string`).
  - `emergencyContact` (`EmergencyContact | null`): `{ id: number, contactName: string, relationship: string, phone: string }`.
  - `safetyConsent` (`SafetyConsent | null`): `{ policyVersion: string, accepted: boolean, acceptedAt: string | null }` (`acceptedAt` is `null` when `accepted == false`).
- **Errors:** `401 Unauthorized`, `403 Forbidden`.

---

### 3.3 `PUT /api/v1/student/emergency-contact`
- **Auth / Role:** Verified active `STUDENT`.
- **Content-Type:** `application/json`.
- **Idempotency / Upsert Behavior:** Uses `INSERT ... ON DUPLICATE KEY UPDATE` keyed on `uq_student_emergency_contact_student (student_user_id)`; repeated `PUT` calls update the single persisted row idempotently without creating duplicates.
- **Privacy & Auditing:** Writes `STUDENT_EMERGENCY_CONTACT_UPDATED` to `college_audit_events` **without storing phone/name PII** in audit `details` or server logs. Emergency contacts are never exposed on passports, certificates, or public routes.
- **Request Fields (`UpdateEmergencyContactRequest`):**
  - `contactName` (`string`, required, `@NotBlank @Size(min = 2, max = 120)`): whitespace normalized (`\s+` -> single space), control chars (`\p{Cntrl}`) rejected -> `400`.
  - `relationship` (`string`, required, `@NotBlank @Size(min = 2, max = 80)`): whitespace normalized, control chars rejected -> `400`.
  - `phone` (`string`, required, `@NotBlank @Size(min = 7, max = 40)`): normalized spaces; must match `^[+]?[0-9(][0-9\s().-]*[0-9)]$` and contain **`7..15` digits** -> `400` otherwise.
- **Request Example:**
```json
{
  "contactName": "Kiran Rao",
  "relationship": "Parent",
  "phone": "+91 98765 43210"
}
```
- **Response `200 OK` (`EmergencyContact`):**
```json
{
  "id": 1,
  "contactName": "Kiran Rao",
  "relationship": "Parent",
  "phone": "+91 98765 43210"
}
```
- **Errors:** `400 Bad Request`, `401 Unauthorized`, `403 Forbidden`.

---

### 3.4 `POST /api/v1/student/safety-consent` and `PUT /api/v1/student/safety-consent`
- **Auth / Role:** Verified active `STUDENT`. Both `POST` and `PUT` map to the identical handler (`StudentController.submitSafetyConsent`).
- **Content-Type:** `application/json`.
- **Idempotency / State History Behavior:** Upserts current consent state per `(student_user_id, policy_version)` in `student_safety_consents` AND appends an immutable event row to `student_safety_consent_events` (`recorded_at = UTC_TIMESTAMP(6)`), plus audits `STUDENT_SAFETY_CONSENT_ACCEPTED` or `STUDENT_SAFETY_CONSENT_WITHDRAWN` to `college_audit_events`.
- **Request Fields (`SubmitSafetyConsentRequest`):**
  - `policyVersion` (`string`, required, `@NotBlank @Size(min = 1, max = 32)`, regex `^[A-Za-z0-9._-]+$`).
  - `accepted` (`boolean`, required, `@NotNull`): `true` sets `accepted_at = UTC_TIMESTAMP(6)` and `withdrawn_at = NULL`; `false` clears `accepted_at = NULL` and sets `withdrawn_at = UTC_TIMESTAMP(6)`.
- **Timestamp Rule:** `acceptedAt` is **always server-generated in UTC**. Any client-supplied `acceptedAt` is ignored.
- **Request Example:**
```json
{
  "policyVersion": "2026-v1",
  "accepted": true
}
```
- **Response `200 OK` (`SafetyConsent`):**
```json
{
  "policyVersion": "2026-v1",
  "accepted": true,
  "acceptedAt": "2026-12-13 09:00:00.000000"
}
```
*(When `accepted: false`, `acceptedAt` returns `null`.)*
- **Errors:** `400 Bad Request`, `401 Unauthorized`, `403 Forbidden`.

---

## 4. Frontend Integration Notes (`origin/feature/frontend` Audit)

1. **`frontend/src/types/student.ts` compatibility:**
   - Types `StudentOverview`, `StudentProfile`, `EmergencyContact`, and `SafetyConsent` align cleanly with backend DTOs.
   - Note that `StudentProfile` and `StudentOverview` fields `studentId`, `fullName`, `collegeId`, `collegeName`, `departmentId`, `departmentName`, `rollNumber`, `verificationStatus`, and `emailVerified` are strictly read-only on backend `/student/*`.
2. **`frontend/src/services/studentService.ts` placeholder stubs:**
   - `getStudentOverview()` and `getStudentProfile()` are already wired (`GET /student/overview`, `GET /student/profile`).
   - **`updateEmergencyContact(contact)` and `submitSafetyConsent(consent)` are currently disabled `{ status: 'unavailable' }` stubs** on `origin/feature/frontend` and must be wired to:
     - `PUT /student/emergency-contact` with `{ contactName, relationship, phone }` (omit client-only `id` if present).
     - `POST /student/safety-consent` (or `PUT /student/safety-consent`) with `{ policyVersion, accepted }` (omit `acceptedAt`; use returned `acceptedAt` from response).
3. **Production availability:** `V18` emergency contact and safety consent endpoints exist on local `feature/backend` and are **not yet deployed to Railway** (production runs `V15`).
4. **Passport Privacy:** Emergency contact and safety consent records are strictly excluded from all Exposure Passport responses, PDF exports, and public shared passport views (see [PASSPORT_API_CONTRACT.md](PASSPORT_API_CONTRACT.md)).
