# Student Dashboard API Contract

This document defines the Student Dashboard backend APIs on `feature/backend` for integration with `frontend/src/services/studentService.ts` and `frontend/src/types/student.ts`.

## Base Path & Authorization

- **Base path:** `/api/v1/student`
- **Authentication:** `Authorization: Bearer <accessToken>` (short-lived HS256 JWT issued by `/api/v1/auth/login`, `/api/v1/auth/refresh`, or Google OAuth sign-in).
- **Authorization:** Requires role `STUDENT`, active user status (`ACTIVE`), verified email (`email_verified_at IS NOT NULL`), college-verified registration (`account_registrations.verified_at IS NOT NULL`), and a verified, non-suspended college organization (`organizations.kind = 'COLLEGE' AND verified_at IS NOT NULL AND suspended_at IS NULL`).
- **Tenant & Self Isolation:** The backend derives the student user ID exclusively from the authenticated JWT `sub` claim (`JwtAuthenticationToken`). Client-supplied student or college identifiers are ignored. Students can read only their own overview and profile.
- **Caching:** All responses return `Cache-Control: no-store`.

---

## 1. Student Overview

`GET /api/v1/student/overview`

Returns student identity, college/department summary, verification and account status, and an exposure summary derived strictly from real database records.

### Implementation Status Notes for Frontend Integration
- `activeProjects` counts active assigned project participations (`project_participants`) from real records.
- `totalBookings`, `completedExposures`, and `certificatesEarned` on `/student/overview` remain `null` here (domain metrics live under `/api/v1/student/bookings`, `/api/v1/student/attendance`, and `/api/v1/student/certificates`), while `upcomingSessions` remains `[]`.
- `recentActivity` returns real stored review events from `college_student_verification_reviews` for the authenticated student (`STUDENT_VERIFICATION_APPROVED`, `STUDENT_VERIFICATION_REJECTED`, etc.), ordered newest-first (up to 8 entries), or `[]` if none exist.

### Response `200 OK`

```json
{
  "studentId": 10,
  "fullName": "Asha Rao",
  "email": "asha@college.edu",
  "collegeId": 4,
  "collegeName": "Telangana Institute of Technology",
  "departmentId": 12,
  "departmentName": "Computer Science",
  "rollNumber": "23CS101",
  "accountStatus": "ACTIVE",
  "verificationStatus": "APPROVED",
  "totalBookings": null,
  "completedExposures": null,
  "certificatesEarned": null,
  "activeProjects": null,
  "upcomingSessions": [],
  "recentActivity": [
    {
      "id": 5,
      "action": "STUDENT_VERIFICATION_APPROVED",
      "module": "VERIFICATION",
      "details": "College verification completed.",
      "occurredAt": "2026-12-10 10:15:00"
    }
  ]
}
```

### Field Reference

| Field | Type | Nullable | Description |
| --- | --- | --- | --- |
| `studentId` | `number` | No | Authenticated student's user ID |
| `fullName` | `string` | No | Student display name (`account_registrations.display_name`) |
| `email` | `string` | No | Normalized email (`users.email_normalized`) |
| `collegeId` | `number` | No | Enrolled college organization ID |
| `collegeName` | `string` | No | Enrolled college name |
| `departmentId` | `number` | Yes | Assigned department ID (`college_student_profiles.department_id`) |
| `departmentName` | `string` | Yes | Assigned department name (`college_departments.name`) |
| `rollNumber` | `string` | Yes | College-assigned or stored roll number |
| `accountStatus` | `string` | No | Account status (`ACTIVE`, etc.) |
| `verificationStatus` | `string` | No | College verification status (`APPROVED`, `PENDING`, `REJECTED`, `EMAIL_UNVERIFIED`) |
| `totalBookings` | `number` | Yes | Currently `null` (pending Booking stage) |
| `completedExposures` | `number` | Yes | Currently `null` (pending Attendance/Exposure stage) |
| `certificatesEarned` | `number` | Yes | Currently `null` (pending Certificates stage) |
| `activeProjects` | `number` | No | Count of active assigned live industry projects |
| `upcomingSessions` | `UpcomingSession[]` | No | Currently `[]` (pending Booking/Opportunity stage) |
| `recentActivity` | `StudentActivity[]` | No | Real stored student verification review activity |

---

## 2. Student Profile

`GET /api/v1/student/profile`

Returns the authenticated student's personal, academic, college, department, roll number, verification status, and account status information.

### Implementation Status Notes for Frontend Integration
- `emergencyContact` and `safetyConsent` return persisted values from `student_emergency_contacts` and `student_safety_consents` (most recently updated version), or `null` when not yet recorded (`V18__student_emergency_contact_and_safety_consent.sql`).
- Neither field is synthesized when absent, and emergency contact details are never exposed to public certificate verification, exposure passports, or unrelated organization endpoints.
- Updating emergency contact details or safety consent does not break or retroactively block existing bookings or attendance endpoints.

### Response `200 OK`

```json
{
  "studentId": 10,
  "fullName": "Asha Rao",
  "email": "asha@college.edu",
  "collegeId": 4,
  "collegeName": "Telangana Institute of Technology",
  "departmentId": 12,
  "departmentName": "Computer Science",
  "rollNumber": "23CS101",
  "accountStatus": "ACTIVE",
  "verificationStatus": "APPROVED",
  "emailVerified": true,
  "registeredAt": "2026-12-09 08:30:00",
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

### Field Reference

| Field | Type | Nullable | Description |
| --- | --- | --- | --- |
| `studentId` | `number` | No | Authenticated student's user ID |
| `fullName` | `string` | No | Student display name |
| `email` | `string` | No | Normalized email address |
| `collegeId` | `number` | No | Enrolled college organization ID |
| `collegeName` | `string` | No | Enrolled college name |
| `departmentId` | `number` | Yes | Assigned department ID |
| `departmentName` | `string` | Yes | Assigned department name |
| `rollNumber` | `string` | Yes | Student roll number |
| `accountStatus` | `string` | No | Account status (`ACTIVE`, etc.) |
| `verificationStatus` | `string` | No | College verification status (`APPROVED`, `PENDING`, `REJECTED`, `EMAIL_UNVERIFIED`) |
| `emailVerified` | `boolean` | No | Whether email verification is completed |
| `registeredAt` | `string` | No | Account creation timestamp (UTC string) |
| `emergencyContact` | `EmergencyContact` | Yes | Persisted student emergency contact, or `null` if unrecorded |
| `safetyConsent` | `SafetyConsent` | Yes | Most recently updated consent state (`acceptedAt` is `null` if withdrawn), or `null` if unrecorded |

---

## 3. Emergency Contact Management

`PUT /api/v1/student/emergency-contact`

Creates or updates the authenticated student's emergency contact record (`student_emergency_contacts`). Returns `Cache-Control: no-store`.

### Request Body (`application/json`)

```json
{
  "contactName": "Kiran Rao",
  "relationship": "Parent",
  "phone": "+91 98765 43210"
}
```

### Validation Rules
- `contactName`: required non-blank, `2..120` chars after whitespace normalization, no control characters.
- `relationship`: required non-blank, `2..80` chars after whitespace normalization, no control characters.
- `phone`: required non-blank, `7..40` chars after whitespace normalization, matches `^[+]?[0-9(][0-9\\s().-]*[0-9)]$` with `7..15` digits.
- Any personal contact fields are excluded from `college_audit_events.details` and server logs.

### Response `200 OK`

```json
{
  "id": 1,
  "contactName": "Kiran Rao",
  "relationship": "Parent",
  "phone": "+91 98765 43210"
}
```

---

## 4. Safety Consent Submission

`POST /api/v1/student/safety-consent` or `PUT /api/v1/student/safety-consent`

Records explicit student acceptance (`accepted: true`) or withdrawal (`accepted: false`) for a safety policy version (`student_safety_consents` + append-only `student_safety_consent_events` audit trail). Returns `Cache-Control: no-store`.

### Request Body (`application/json`)

```json
{
  "policyVersion": "2026-v1",
  "accepted": true
}
```

### Validation & Timestamp Rules
- `policyVersion`: required non-blank, `1..32` chars, matches `^[A-Za-z0-9._-]+$`.
- `accepted`: required boolean (`true` to accept, `false` to withdraw/decline). Never auto-granted or fabricated.
- `acceptedAt`: **always server-generated in UTC** (`UTC_TIMESTAMP(6)`). Client-supplied `acceptedAt` fields are ignored. When `accepted` is `false`, `acceptedAt` is `null`.

### Response `200 OK`

```json
{
  "policyVersion": "2026-v1",
  "accepted": true,
  "acceptedAt": "2026-12-13 09:00:00.000000"
}
```

---

## 5. Error Responses

| HTTP Status | Condition |
| --- | --- |
| `400 Bad Request` | Malformed request body or validation failure (invalid name/relationship/phone/policyVersion or missing decision) |
| `401 Unauthorized` | Missing, expired, invalid, or revoked Bearer JWT / inactive `auth_sessions` row |
| `403 Forbidden` | Authenticated user does not hold an active `STUDENT` role or verified college membership |

---

## 6. Suggested `studentService.ts` Wiring (Frontend Reference)

```ts
export async function getStudentOverview(): Promise<ServiceResult<StudentOverview>> {
  const data = await authorized<StudentOverview>('get', '/student/overview')
  return { status: 'available', data }
}

export async function getStudentProfile(): Promise<ServiceResult<StudentProfile>> {
  const data = await authorized<StudentProfile>('get', '/student/profile')
  return { status: 'available', data }
}

export async function updateEmergencyContact(
  contact: EmergencyContact,
): Promise<ServiceResult<EmergencyContact>> {
  const data = await authorized<EmergencyContact>('put', '/student/emergency-contact', {
    contactName: contact.contactName,
    relationship: contact.relationship,
    phone: contact.phone,
  })
  return { status: 'available', data }
}

export async function submitSafetyConsent(
  consent: Pick<SafetyConsent, 'policyVersion' | 'accepted'>,
): Promise<ServiceResult<SafetyConsent>> {
  const data = await authorized<SafetyConsent>('post', '/student/safety-consent', consent)
  return { status: 'available', data }
}
```

---

## 7. Related Exposure Passport & Sharing Endpoints

Student verified Exposure Passport retrieval, paginated PDF export (`/api/v1/student/passport/export/pdf`), and revocable public sharing links (`/api/v1/student/passport/shares`, `/api/v1/public/passport`) are specified in [PASSPORT_API_CONTRACT.md](PASSPORT_API_CONTRACT.md). Emergency contacts and safety consent records from this contract are strictly excluded from passport exports and public shared passport views.
