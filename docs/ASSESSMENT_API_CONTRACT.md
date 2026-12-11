# ExpoSync Assessments and Feedback API Contract (Phase 6)

## Overview

Phase 6 implements database-backed **Assessments and Mentor Feedback** (`feature/backend`, Flyway `V12__assessment_and_feedback.sql`) aligned with `AGENTS.md` Rule 10 (*Industry assessments require college review*) and `DATABASE_ARCHITECTURE.md`.

- Derives evaluator, college reviewer, and student identity exclusively from authenticated JWT principals (`principal.getName()`).
- Enforces `AttendanceStatus.VERIFIED` on creation, updates, submission, and publication, and additionally enforces finalized attendance (`AttendanceWindowStatus.FINALIZED`) before publishing official assessment results (`PUBLISHED`).
- Enforces `PaymentStatus.SUCCEEDED` for `PAID` bookings and `CONFIRMED` or `COMPLETED` booking state across all evaluations.
- Preserves prior assessment versions (`version 1, 2, ...`) upon college `RETURNED` decisions rather than mutating historical records (`uq_assessment_current_participant` guarantees at most one active draft/review/published version per participant).
- Redacts `internalNotes` from College and Student views, and hides unpublished `DRAFT` records from Colleges and non-`PUBLISHED` records from Students.

---

## Lifecycle & Enums

### `AssessmentStatus`

`DRAFT` | `SUBMITTED` | `COLLEGE_REVIEW` | `APPROVED` | `RETURNED` | `REJECTED` | `PUBLISHED`

1. **`DRAFT`**: Created and updated by authorized Industry evaluators for eligible `VERIFIED` participants (`resultsPublished = false`).
2. **`SUBMITTED`**: Submitted by Industry for College review (requires all 6 criteria scored, >= 1 skill rating, and written `mentorFeedback >= 10` chars). Editing via `PUT` is locked (`409 Conflict`).
3. **`COLLEGE_REVIEW`**: Reserved status when a college opens formal review (`SUBMITTED` and `COLLEGE_REVIEW` are both reviewable).
4. **`RETURNED`**: College requests revision (`assessment_reviews` rationale recorded). Industry produces a new draft version via `POST .../revise` (`version + 1`), keeping the returned version immutable for history.
5. **`REJECTED`**: College rejects assessment (`assessment_reviews` rationale recorded). Terminal for that version.
6. **`APPROVED`**: College approves the Industry evaluation without modifying marks, skill ratings, or feedback. Not yet student-visible (`resultsPublished = false`).
7. **`PUBLISHED`**: Published/finalized exclusively by `INDUSTRY_ADMIN` after College `APPROVED` status and finalized session attendance (`AttendanceWindowStatus.FINALIZED`), setting `resultsPublished = true`, `finalized_by`, and `finalized_at`.

### `AssessmentReviewDecision`

`APPROVED` | `RETURNED` | `REJECTED`

---

## Scoring Model & Server-Side Formula

All 6 prototype criteria use a strict **1–5 integer scale** (`maxScore = 5` each, `maxTotalScore = 30`):

1. `TECHNICAL_UNDERSTANDING` — Technical Understanding
2. `PRACTICAL_PERFORMANCE` — Practical Performance
3. `PROFESSIONAL_BEHAVIOUR` — Professional Behaviour
4. `COMMUNICATION` — Communication
5. `SAFETY_AWARENESS` — Safety Awareness
6. `PARTICIPATION_ENGAGEMENT` — Participation and Engagement

**Authoritative server calculation** (`BigDecimal`, `RoundingMode.HALF_UP`, never trusting client totals/grades):

- `totalScore` = sum of all 6 criterion scores (`6..30`, `null` on partial drafts with `< 6` criteria)
- `overallScore` = `totalScore / 6` rounded to 2 decimal places (`1.00..5.00`)
- `overallPercentage` = `(totalScore * 100) / 30` rounded to 2 decimal places (`20.00..100.00`)
- `grade` descriptive classification band (for evaluation display only; **not** a certificate passing threshold):
  - `overallScore >= 4.50` -> `EXCELLENT`
  - `overallScore >= 3.75` -> `PROFICIENT`
  - `overallScore >= 2.75` -> `COMPETENT`
  - `overallScore >= 1.75` -> `DEVELOPING`
  - `< 1.75` -> `NEEDS_IMPROVEMENT`

Skill ratings (`1..5` integers, 1–15 items per assessment) are linked to catalog `skills` rows by canonical skill code so future Phase 7 Exposure Passports can reference verified skills cleanly.

---

## Role Permissions & Eligibility Rules

| Capability | Roles Permitted | Enforcement Notes |
|---|---|---|
| Assign/remove session mentors (`session_mentor_assignments`) | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR` | Target mentor must be active `INDUSTRY_MENTOR` with verified registration & role in same industry (`403` for mentors). |
| View candidates, create/update draft, submit, revise, summary | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | Unassigned or removed mentors receive `403` on session-scoped queries and filtered-out lists. Tenant-isolated (`404` across industries). |
| Publish / finalize `APPROVED` assessment (`PUBLISHED`) | `INDUSTRY_ADMIN` only | `INDUSTRY_SUPERVISOR` & `INDUSTRY_MENTOR` receive `403 Forbidden`. |
| List/view submitted/reviewed assessments & session/booking summaries | `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` | `DRAFT` & `internalNotes` excluded. Coordinators strictly restricted via `COALESCE(sp.department_id, b.department_id)` (current student profile department with fallback to non-null booking department; changing profile department moves coordinator visibility to the new department). |
| Submit formal College review (`APPROVED` / `RETURNED` / `REJECTED`) | `COLLEGE_ADMIN`, scoped `FACULTY_COORDINATOR` | Preserves marks & feedback unmodified; rejects `DRAFT`, non-current versions, or already reviewed (`409`). |
| View personal finalized results (`PUBLISHED`) & verified skills | `STUDENT` | Sees own current-version `PUBLISHED` eligible records only; `404` on drafts, unfinalized reviews, or other students. |

**Eligibility rules**:
- `CONFIRMED` or `COMPLETED` booking + `FREE` (`NOT_REQUIRED`) or `PAID` (`SUCCEEDED`) + session not `CANCELLED` + `AttendanceStatus.VERIFIED`.
- Rejected (`409`): `EXPECTED`, `CHECKED_IN`, `CHECKED_OUT`, `ABSENT`, unsettled `PAID` (`PENDING`/`INITIATED`/`FAILED`), cancelled/rejected/expired bookings.
- `publishAssessment` additionally requires `AttendanceWindowStatus.FINALIZED` (`409` if session attendance window is not finalized).

---

## Complete API Endpoints (21 Primary Endpoints / 22 Route Paths)

### Industry (`/api/v1/industry`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/industry/assessments/candidates` | List eligible & ineligible candidates across sessions (`sessionId`, `eligibleOnly`, filters) | `200 OK` |
| `GET` | `/api/v1/industry/sessions/{sessionId}/assessments/candidates` | List candidates for specific session | `200 OK` |
| `GET` | `/api/v1/industry/sessions/{sessionId}/mentors` | List active assigned mentors for session | `200 OK` |
| `POST` | `/api/v1/industry/sessions/{sessionId}/mentors` | Assign active `INDUSTRY_MENTOR` (`mentorUserId`) | `201 Created` |
| `DELETE` | `/api/v1/industry/sessions/{sessionId}/mentors/{mentorUserId}` | Unassign mentor from session | `204 No Content` |
| `GET` | `/api/v1/industry/assessments` | List current-version industry assessments (`status`, `exposureType`, `sessionId`, pagination) | `200 OK` |
| `GET` | `/api/v1/industry/assessments/{assessmentId}` | Get full detail (criteria, skills, review, `internalNotes`, audit trail) | `200 OK` |
| `GET` | `/api/v1/industry/sessions/{sessionId}/assessments/summary` | Session assessment completion counts & published average score | `200 OK` |
| `POST` | `/api/v1/industry/assessments` | Create `DRAFT` assessment (`201`) for eligible `VERIFIED` participant | `201 Created` |
| `PUT` | `/api/v1/industry/assessments/{assessmentId}` | Update `DRAFT` assessment scores, skills, feedback, and notes | `200 OK` |
| `POST` | `/api/v1/industry/assessments/{assessmentId}/submit` | Submit `DRAFT -> SUBMITTED` for College review | `200 OK` |
| `POST` | `/api/v1/industry/assessments/{assessmentId}/revise` | Create `DRAFT` v(n+1) from `RETURNED` assessment (`201`) | `201 Created` |
| `POST` | `/api/v1/industry/assessments/{assessmentId}/publish` (alias `/finalize`) | Publish `APPROVED -> PUBLISHED` (`INDUSTRY_ADMIN` only, requires finalized attendance) | `200 OK` |

### College (`/api/v1/college`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/college/assessments` | List institution/department assessments (`DRAFT` hidden) + `summary` | `200 OK` |
| `GET` | `/api/v1/college/assessments/{assessmentId}` | Get assessment detail (without `internalNotes`) | `200 OK` |
| `GET` | `/api/v1/college/bookings/{bookingId}/assessments` | List booking assessment records & summary | `200 OK` |
| `GET` | `/api/v1/college/sessions/{sessionId}/assessments/summary` | College/department-scoped session summary | `200 OK` |
| `POST` | `/api/v1/college/assessments/{assessmentId}/review` | Submit formal `APPROVED` / `RETURNED` / `REJECTED` decision with rationale | `200 OK` |

### Student (`/api/v1/student`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/student/assessments` | List personal finalized (`PUBLISHED`) assessments (`search`, `exposureType`, pagination) | `200 OK` |
| `GET` | `/api/v1/student/assessments/{assessmentId}` | View personal finalized assessment details & credential readiness flag | `200 OK` |
| `GET` | `/api/v1/student/skills` | List verified skill ratings from `PUBLISHED` assessments (with finalized `VERIFIED` attendance) | `200 OK` |

---

## Request & Response Examples

### Create Assessment (`POST /api/v1/industry/assessments`)

Request:
```json
{
  "bookingParticipantId": 101,
  "criterionScores": [
    {"criterionCode": "TECHNICAL_UNDERSTANDING", "score": 5, "comment": "Accurate blueprint reading"},
    {"criterionCode": "PRACTICAL_PERFORMANCE", "score": 5},
    {"criterionCode": "PROFESSIONAL_BEHAVIOUR", "score": 4},
    {"criterionCode": "COMMUNICATION", "score": 4},
    {"criterionCode": "SAFETY_AWARENESS", "score": 5, "comment": "Full PPE compliance"},
    {"criterionCode": "PARTICIPATION_ENGAGEMENT", "score": 4}
  ],
  "skillRatings": [
    {"skillCode": "INDUSTRIAL_SAFETY", "skillName": "Industrial Safety Compliance", "rating": 5},
    {"skillName": "CNC Tooling Setup", "category": "Machining", "rating": 4}
  ],
  "mentorFeedback": "Strong practical grasp and strict adherence to shop floor safety.",
  "improvementRecommendations": "Include tolerance checks on setup sheets.",
  "internalNotes": "Top performer in morning batch."
}
```

Response (`201 Created` excerpt):
```json
{
  "id": 15,
  "version": 1,
  "status": "DRAFT",
  "resultsPublished": false,
  "totalScore": 27,
  "maxTotalScore": 30,
  "overallScore": 4.50,
  "overallPercentage": 90.00,
  "grade": "EXCELLENT",
  "attendanceStatus": "VERIFIED",
  "attendanceWindowStatus": "FINALIZED"
}
```

### College Review (`POST /api/v1/college/assessments/{assessmentId}/review`)

Request:
```json
{
  "decision": "APPROVED",
  "rationale": "Verified mechanical skill rubric and mentor evaluation completeness."
}
```

---

## Frontend Integration Notes & Future Phase 7 Readiness

- **Frontend Contract Alignment**: `origin/feature/frontend` (`91488a9`) `frontend/src/services/assessmentService.ts` currently returns `status: 'unavailable'` stubs shaped around assignment-level file uploads (`createIndustryAssessment`, `submitStudentAssessment`). Because Phase 6 prototype scope prioritizes participant-level mentor evaluations anchored on `VERIFIED` session attendance (`EXPOSURE_SESSIONS` / `ATTENDANCE_RECORDS`) and explicitly excludes LMS assignment/exam workflows, Developer 2 should bind the React Assessment panels to the `/api/v1/industry/assessments*`, `/api/v1/college/assessments*`, and `/api/v1/student/assessments*` endpoints documented above (`status`, `criterionScores`, `skillRatings`, `overallScore`, `grade`, `mentorFeedback`).
- **Phase 7 Passport & Certificate Integration**: Phase 7 credential issuance queries can join `assessments` (`status = 'PUBLISHED' AND results_published = TRUE AND is_current_version = TRUE`) with `attendance_records` (`status = 'VERIFIED'`), `attendance_windows` (`status = 'FINALIZED'`), `bookings` (`pricing_type = 'FREE' OR payment_status = 'SUCCEEDED'`), and `assessment_skill_ratings` without schema migration ambiguity. Student records expose `eligibleForCredentialEvidence` directly.

---

## Verification Evidence & Known Limitations

- **Maven automated test suite (`.\mvnw.cmd ... test`)**: **213 tests passed**, `0` failures, `0` errors, `0` skipped (`AssessmentControllerTests`: 17, `AssessmentServiceTests`: 5, `AuthSecurityTests`: 17, plus all Phase 1–5 suites).
- **Packaging (`.\mvnw.cmd ... package`)**: Built `backend/target/exposync-0.1.0.jar` cleanly.
- **Isolated MySQL V12 verification ([verify_v12_assessments.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v12_assessments.py))**: Completed with **exit code 0**, verifying V11 backup/restoration, V12 record-content preservation, mentor session assignment & immediate revocation access (`403` unassigned/removed), `CHECKED_IN`/`ABSENT`/unpaid booking eligibility rejections (`409`), score validation (`400`), 2-thread concurrent creation lock (`201` x 1, `409` x 1), 2-thread concurrent revision lock (`201` x 1, `409` x 1), server-side calculation, draft/unpublished invisibility (`404`), `SUBMITTED -> RETURNED -> revise v2 -> APPROVED -> PUBLISHED` full cycle, duplicate review & old-version publication rejections (`409`), `REJECTED` terminal immutability (`409`), role-gated publish (`403` for mentor/supervisor), post-publish immutability (`409`), unfinalized attendance publication block (`409`), department-scoped Faculty Coordinator access (`404` across depts), Student finalized results & verified skill retrieval (`404` across students), and unchanged `booked_count` / `payment_transactions` records.
- **Remaining Limitations**: Live `V8`–`V12` database migrations, backend restart, frontend `assessmentService.ts` API wiring on `feature/frontend`, Exposure Passports & Certificates (Phase 7+), and live browser acceptance remain pending.
