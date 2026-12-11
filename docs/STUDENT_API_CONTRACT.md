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
- `totalBookings`, `completedExposures`, `certificatesEarned`, and `activeProjects` are returned as `null` until the Booking, Attendance, Certificate, and Project backend stages are implemented (matching `StudentOverview` in `frontend/src/types/student.ts`, where `null` displays `—` instead of simulated zeros).
- `upcomingSessions` is currently `[]`.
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
| `activeProjects` | `number` | Yes | Currently `null` (pending Projects stage) |
| `upcomingSessions` | `UpcomingSession[]` | No | Currently `[]` (pending Booking/Opportunity stage) |
| `recentActivity` | `StudentActivity[]` | No | Real stored student verification review activity |

---

## 2. Student Profile

`GET /api/v1/student/profile`

Returns the authenticated student's personal, academic, college, department, roll number, verification status, and account status information.

### Implementation Status Notes for Frontend Integration
- `emergencyContact` and `safetyConsent` are returned as `null` until dedicated persistence tables and `PUT`/`POST` endpoints are added in a subsequent stage (matching `StudentProfile` in `frontend/src/types/student.ts`).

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
  "emergencyContact": null,
  "safetyConsent": null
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
| `emergencyContact` | `EmergencyContact` | Yes | Currently `null` (pending Emergency Contact stage) |
| `safetyConsent` | `SafetyConsent` | Yes | Currently `null` (pending Safety Consent stage) |

---

## 3. Error Responses

| HTTP Status | Condition |
| --- | --- |
| `401 Unauthorized` | Missing, expired, invalid, or revoked Bearer JWT / inactive `auth_sessions` row |
| `403 Forbidden` | Authenticated user does not hold an active `STUDENT` role or verified college membership |

---

## 4. Suggested `studentService.ts` Wiring (Frontend Reference)

```ts
export async function getStudentOverview(): Promise<ServiceResult<StudentOverview>> {
  const data = await authorized<StudentOverview>('get', '/student/overview')
  return { status: 'available', data }
}

export async function getStudentProfile(): Promise<ServiceResult<StudentProfile>> {
  const data = await authorized<StudentProfile>('get', '/student/profile')
  return { status: 'available', data }
}
```

Emergency contact saving (`updateEmergencyContact`) and safety consent submission (`submitSafetyConsent`) remain deferred until their persistence tables and write endpoints are added.
