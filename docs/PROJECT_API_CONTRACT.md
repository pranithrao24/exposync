# ExpoSync — Industry Project API Contract (V16)

- **Backend Module:** `com.exposync.project` (`AdminProjectController`, `CollegeProjectController`, `IndustryProjectController`, `StudentProjectController`, `ProjectService`, `ProjectAttachmentValidator`, `ProjectModels`)
- **Flyway Migration:** `V16__industry_projects.sql` (`industry_projects`, `project_milestones`, `project_participation_requests`, `project_participants`, `project_submissions`, `project_feedback`, `project_audit_events`)
- **Backend Source Checkpoints:** Documented from `feature/backend` at commit `25a48ec`, including the `31f7d45` team attachment isolation hardening in `ProjectService.downloadStudentAttachment`.
- **Availability Status:** Implemented and verified locally on `feature/backend` (and `V16` published on `origin/integration/v16-projects` at `1f02df6`). **Not yet deployed to Railway** (production remains on `V15` commit `16060e7`).
- **Total Endpoints:** **31** distinct HTTP endpoints (`32` Spring `@*Mapping` handler methods counting `multipart/form-data` + `application/json` overloads on `POST /api/v1/student/projects/{projectId}/submissions`: `14` Industry, `7` College, `8` Student [`9` handlers], `2` Platform Admin).

---

## 1. Global Authentication, Headers, Error Format & Pagination

- **Authentication:** Every endpoint in this contract requires `Authorization: Bearer <accessToken>` (short-lived HS256 JWT mapped by `SecurityConfiguration` via `AuthService.accessAccount(sub, sid)`). Unauthenticated or revoked-session requests return **`401 Unauthorized`**.
- **Spring Security Path Gating (`SecurityConfiguration`):**
  - `/api/v1/industry/**`: `ROLE_INDUSTRY_ADMIN`, `ROLE_INDUSTRY_SUPERVISOR`, `ROLE_INDUSTRY_MENTOR`
  - `/api/v1/college/**`: `ROLE_COLLEGE_ADMIN`, `ROLE_FACULTY_COORDINATOR`
  - `/api/v1/student/**`: `ROLE_STUDENT`
  - `/api/v1/admin/**`: `ROLE_PLATFORM_ADMIN`
  - Beyond path role gating, `ProjectService` enforces active user (`status = 'ACTIVE'`), verified email (`email_verified_at IS NOT NULL`), verified organization (`verified_at IS NOT NULL`, `suspended_at IS NULL`), verified registration (`account_registrations.verified_at IS NOT NULL`), active staff/faculty assignments, and tenant/ownership scoping. Violations return **`403 Forbidden`** or **`404 Not Found`**.
- **Response Headers:**
  - All JSON endpoints return `Content-Type: application/json` and `Cache-Control: no-store`.
  - All attachment download endpoints return `Cache-Control: no-store`, `Content-Disposition: attachment; filename="<sanitized>"`, `X-Content-Type-Options: nosniff`, and stored binary MIME (`application/pdf` or `image/png`).
- **Error Responses:** `application.yml` configures `server.error.include-message: never`, `include-binding-errors: never`, `include-stacktrace: never`, `include-exception: false`. Invalid payloads, `@Valid`/`@Validated` failures, `ResponseStatusException`, state conflicts (`409`), and authorization failures (`401`/`403`/`404`) return standard HTTP status codes without leaking internal exception messages in the JSON body.
- **Pagination (`ProjectPage<T>`):**
  - Envelope: `{ "items": T[], "total": number, "page": number, "size": number }`.
  - Query parameter rules: `page >= 0` (`page < 0` returns `400 Bad Request`). `size <= 0` falls back to endpoint default (`10`, except `GET /api/v1/college/projects` default `15` and `GET /api/v1/admin/projects` default `20`); `size > 50` is clamped to **`50`**.
  - Filter validation: non-blank `exposureType` / `status` must match enum names case-insensitively (`400 Bad Request` otherwise); non-blank `opportunityId` / `departmentId` / `industryId` must parse as positive `long` (`> 0`, otherwise `400 Bad Request`).

---

## 2. Enums & Lifecycle State Machines

### Enums (`ProjectModels.java`)
- `ExposureType`: `"INDUSTRIAL_VISIT" | "PRACTICAL_TRAINING" | "PROFESSIONAL_SHADOWING" | "LIVE_INDUSTRY_PROJECT" | "SUPERVISED_EQUIPMENT_USAGE"`
- `ProjectMode`: `"INDIVIDUAL" | "TEAM"`
- `ProjectStatus`: `"DRAFT" | "ACTIVE" | "IN_REVIEW" | "REVISION_REQUESTED" | "COMPLETED" | "ARCHIVED" | "CANCELLED"`
- `MilestoneStatus`: `"PENDING" | "SUBMITTED" | "REVISION_REQUESTED" | "APPROVED"`
- `SubmissionStatus`: `"DRAFT" | "SUBMITTED" | "UNDER_REVIEW" | "REVISION_REQUESTED" | "APPROVED"`
- `SubmissionDecision`: `"APPROVE" | "REQUEST_REVISION"`
- `ProjectParticipationStatus`: `"SUBMITTED" | "NOMINATED" | "APPROVED" | "REJECTED" | "WITHDRAWN"`
- `ProjectParticipantStatus`: `"ACTIVE" | "REMOVED" | "COMPLETED"` *(persisted in `project_participants.assignment_status`)*
- `CollegeRequestDecision` *(accepted strings on college decision endpoint, case-insensitive)*: `"NOMINATE" | "NOMINATED" | "APPROVE" | "APPROVED" | "REJECT" | "REJECTED"`

### Project Status Transitions (`ProjectService`)
```
DRAFT ──(publish / create publish=true)──▶ ACTIVE ◀──▶ IN_REVIEW ◀──▶ REVISION_REQUESTED
  │                                          │             │                  │
  ├──(cancel)────────────────────────────────┴─────────────┴──────────────────┴──▶ CANCELLED
  │                                          │             │                  │
  │                                          └─────────────┴──(complete)──────┴──▶ COMPLETED
  │                                          │             │                  │        │
  └───────────────────(close)────────────────┴─────────────┴──────────────────┴────────┴──▶ ARCHIVED
```
- **Editable (`MUTABLE_STATUSES`):** `DRAFT`, `ACTIVE`, `IN_REVIEW`, `REVISION_REQUESTED`.
- **Active execution (`ACTIVE_EXECUTION_STATUSES`):** `ACTIVE`, `IN_REVIEW`, `REVISION_REQUESTED` (required for assigning/removing participants, applying/nominating, submitting deliverables, reviewing submissions, completing).
- **Dynamic recalculation (`recalculateProjectStateAndProgress`):** On deliverable submission, project moves to `IN_REVIEW`. After review, if any `SUBMITTED`/`UNDER_REVIEW` submission remains -> `IN_REVIEW`; else if any latest submission per `(student, milestone)` has `REVISION_REQUESTED` -> `REVISION_REQUESTED`; else -> `ACTIVE`. `completeProject` requires at least 1 active participant, at least 1 approved submission, zero unresolved latest submissions, all milestones `APPROVED` (if milestones exist), and for `INDIVIDUAL` mode every active participant having approved submissions across every milestone (or >= 1 overall if no milestones). Sets `status = COMPLETED`, `progressPercent = 100`.
- **`cancelProject` side effects:** Marks `ACTIVE` participants as `REMOVED`, sets `enrolledCount = 0`, auto-rejects `SUBMITTED`/`NOMINATED` participation requests, and sets project status `CANCELLED`.

### Participation Request Transitions
- Student applies -> `SUBMITTED` (blocked with `409 Conflict` if already enrolled or an active request `SUBMITTED`/`NOMINATED`/`APPROVED` exists via `uq_project_active_request`).
- Student withdraws -> `SUBMITTED` | `NOMINATED` -> `WITHDRAWN`.
- College decides (`NOMINATE` only from `SUBMITTED`; `APPROVE` / `REJECT` from `SUBMITTED` or `NOMINATED`). `APPROVE` or direct college nomination enrolls the student immediately under row capacity lock (`FOR UPDATE`), incrementing `enrolledCount`.

---

## 3. Shared Data Contracts (Exact Response DTOs)

### `Project`
| Field | Type | Nullable | Description |
| :--- | :--- | :--- | :--- |
| `id` | `number` | No | Project ID |
| `title` | `string` | No | Project title |
| `description` | `string` | No | Project description |
| `opportunityId` | `number \| null` | Yes | Linked industry opportunity ID |
| `opportunityTitle` | `string \| null` | Yes | Linked opportunity title (`null` when unlinked in `Project` detail/list) |
| `exposureType` | `ExposureType` | No | One of the 5 exposure types |
| `industryId` | `number` | No | Owning industry organization ID |
| `industryName` | `string` | No | Owning industry organization name |
| `mentorUserId` | `number \| null` | Yes | Assigned industry mentor/supervisor user ID |
| `mentorName` | `string \| null` | Yes | Mentor display name (fallback email) |
| `mentorEmail` | `string \| null` | Yes | Mentor normalized email |
| `mode` | `ProjectMode` | No | `"INDIVIDUAL"` or `"TEAM"` |
| `teamName` | `string \| null` | Yes | Default project team label |
| `objectives` | `string` | No | Project learning/technical objectives |
| `requirements` | `string \| null` | Yes | Prerequisite requirements |
| `submissionInstructions` | `string \| null` | Yes | Submission instructions |
| `capacity` | `number` | No | Max participants (`1..500`) |
| `enrolledCount` | `number` | No | Count of `ACTIVE` + `COMPLETED` participants |
| `startDate` | `string` | No | ISO date `YYYY-MM-DD` |
| `deadline` | `string` | No | ISO date `YYYY-MM-DD` |
| `progressPercent` | `number` | No | `0..100` (schema `NOT NULL`, Java `Integer`) |
| `status` | `ProjectStatus` | No | Lifecycle status |
| `participants` | `ProjectParticipant[]` | No | Scoped list (`[]` on discovery/available or un-assigned student views) |
| `milestones` | `ProjectMilestone[]` | No | Ordered by `sequenceNo ASC, id ASC` |
| `submissions` | `ProjectSubmission[]` | No | Scoped submissions (`[]` on discovery/available or un-assigned views) |
| `feedbackHistory` | `ProjectFeedback[]` | No | Flattened scoped review comments (`[]` on discovery/available) |
| `updatedAt` | `string` | No | UTC ISO-8601 (`YYYY-MM-DDTHH:mm:ssZ`) |

### Nested & Sibling Records
- **`ProjectParticipant`:** `{ userId: number, name: string, email: string, rollNumber: string | null, collegeName: string, departmentName: string | null, teamName: string | null }`
- **`ProjectMilestone`:** `{ id: number, sequenceNo: number, title: string, description: string | null, dueDate: string | null, status: MilestoneStatus }`
- **`ProjectSubmission`:** `{ id: number, projectId: number, milestoneId: number | null, milestoneTitle: string | null, revision: number, textContent: string | null, reportFileName: string | null, repositoryUrl: string | null, demonstrationUrl: string | null, notes: string | null, status: SubmissionStatus, submittedByName: string, submittedAt: string, feedback: ProjectFeedback[] }`
- **`ProjectFeedback`:** `{ id: number, authorName: string, authorRole: string, comment: string, revisionRequested: boolean, createdAt: string }`
- **`CollegeProjectMonitorRecord`:** `{ id: number, studentUserId: number, studentName: string, studentEmail: string, rollNumber: string | null, departmentId: number | null, departmentName: string | null, projectId: number, projectTitle: string, opportunityTitle: string, exposureType: ExposureType, industryName: string, mentorName: string | null, deadline: string, progressPercent: number, submissionStatus: SubmissionStatus | "NOT_SUBMITTED", projectStatus: ProjectStatus }` *(note: `opportunityTitle` defaults to `"Independent Industry Project"` when unlinked)*
- **`ProjectParticipationRequest`:** `{ id: number, projectId: number, projectTitle: string, exposureType: ExposureType, industryId: number, industryName: string, collegeId: number, collegeName: string, departmentId: number | null, departmentName: string | null, studentUserId: number, studentName: string, studentEmail: string, rollNumber: string | null, bookingId: number | null, motivation: string, preferredTeamName: string | null, status: ProjectParticipationStatus, reviewerRemarks: string | null, reviewedAt: string | null, createdAt: string, updatedAt: string }`

---

## 4. Industry Project Endpoints (`/api/v1/industry`)

### 4.1 `GET /api/v1/industry/projects`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR` (all projects in their industry), active `INDUSTRY_MENTOR` (**only** projects where `mentorUserId` matches actor ID).
- **Query Params:** `search` (`""`, max `160`), `exposureType` (`""`, max `32`), `status` (`""`, max `24`), `opportunityId` (`""`, max `32`), `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `ProjectPage<Project>` with hydrated `participants`, `milestones`, `submissions`, `feedbackHistory`.
- **Errors:** `400`, `401`, `403`.

### 4.2 `GET /api/v1/industry/projects/{projectId}`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`, or assigned `INDUSTRY_MENTOR`.
- **Path Param:** `projectId` (`@Positive`, `>= 1`).
- **Response `200 OK`:** Single hydrated `Project`.
```json
{
  "id": 14,
  "title": "Predictive Bearing Fault Classifier",
  "description": "Build and validate a vibration anomaly classifier from telemetry samples.",
  "opportunityId": 9,
  "opportunityTitle": "Smart Plant Telemetry Cohort",
  "exposureType": "LIVE_INDUSTRY_PROJECT",
  "industryId": 2,
  "industryName": "ExpoSync Demo Manufacturing Technologies",
  "mentorUserId": 7,
  "mentorName": "Priya Mentor",
  "mentorEmail": "mentor@exposync.example",
  "mode": "TEAM",
  "teamName": "Reliability Squad",
  "objectives": "Deliver a documented model and failure-mode evaluation report.",
  "requirements": "Python 3.11 and basic FFT fundamentals.",
  "submissionInstructions": "Attach PDF evaluation report and Git repository URL.",
  "capacity": 5,
  "enrolledCount": 1,
  "startDate": "2027-02-01",
  "deadline": "2027-03-15",
  "progressPercent": 50,
  "status": "IN_REVIEW",
  "participants": [
    {
      "userId": 4,
      "name": "Asha Student",
      "email": "student@exposync.example",
      "rollNumber": "23CS101",
      "collegeName": "ExpoSync Demo Institute of Technology",
      "departmentName": "Computer Science and Engineering",
      "teamName": "Reliability Squad"
    }
  ],
  "milestones": [
    {
      "id": 21,
      "sequenceNo": 1,
      "title": "Baseline Feature Extraction",
      "description": "Submit exploratory FFT plots and summary.",
      "dueDate": "2027-02-15",
      "status": "APPROVED"
    }
  ],
  "submissions": [
    {
      "id": 31,
      "projectId": 14,
      "milestoneId": 21,
      "milestoneTitle": "Baseline Feature Extraction",
      "revision": 1,
      "textContent": "Extracted RMS, kurtosis and dominant spectral peaks across all bearings.",
      "reportFileName": "baseline-report.pdf",
      "repositoryUrl": "https://github.com/example/bearing-fft",
      "demonstrationUrl": null,
      "notes": "Verified on test bench dataset A.",
      "status": "APPROVED",
      "submittedByName": "Asha Student",
      "submittedAt": "2027-02-10T11:20:00Z",
      "feedback": [
        {
          "id": 18,
          "authorName": "Priya Mentor",
          "authorRole": "INDUSTRY_MENTOR",
          "comment": "Clean feature methodology and clear plots.",
          "revisionRequested": false,
          "createdAt": "2027-02-11T09:05:00Z"
        }
      ]
    }
  ],
  "feedbackHistory": [
    {
      "id": 18,
      "authorName": "Priya Mentor",
      "authorRole": "INDUSTRY_MENTOR",
      "comment": "Clean feature methodology and clear plots.",
      "revisionRequested": false,
      "createdAt": "2027-02-11T09:05:00Z"
    }
  ],
  "updatedAt": "2027-02-11T09:05:00Z"
}
```
- **Errors:** `400` (invalid `projectId`), `401`, `403` (unassigned mentor / non-industry role), `404` (missing or other industry's project).

### 4.3 `POST /api/v1/industry/projects`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR` (`INDUSTRY_MENTOR` -> `403`).
- **Content-Type:** `application/json`.
- **Request Fields:**
  - `title` (`string`, required, `@NotBlank`, `3..160` chars)
  - `description` (`string`, required, `@NotBlank`, `10..2000` chars)
  - `opportunityId` (`number | null`, optional, `@Positive`; if provided, must belong to same industry and not `ARCHIVED`)
  - `exposureType` (`ExposureType | null`, optional; defaults to `LIVE_INDUSTRY_PROJECT` if unlinked, or must match linked `opportunityId` exposure type -> `400` on mismatch)
  - `mode` (`ProjectMode | null`, optional; defaults `INDIVIDUAL`)
  - `teamName` (`string | null`, optional for `INDIVIDUAL` max `120`; **required** `2..120` chars when `mode == "TEAM"`)
  - `mentorUserId` (`number | null`, optional, `@Positive`; must be `ACTIVE`, email-verified, verified `INDUSTRY_MENTOR` or `INDUSTRY_SUPERVISOR` of same industry -> `400` otherwise)
  - `objectives` (`string`, required, `@NotBlank`, `10..1500` chars)
  - `requirements` (`string | null`, optional, max `1500` chars)
  - `submissionInstructions` (`string | null`, optional, max `1000` chars)
  - `capacity` (`number | null`, optional, `1..500`; defaults `1` for `INDIVIDUAL`, `5` for `TEAM`)
  - `startDate` (`string`, required, `@NotBlank`, ISO `YYYY-MM-DD`, max `24`)
  - `deadline` (`string`, required, `@NotBlank`, ISO `YYYY-MM-DD`, max `24`, must be `>= startDate`)
  - `publish` (`boolean | null`, optional; `true` -> `ACTIVE` with `publishedAt`, otherwise `DRAFT`)
  - `milestones` (`MilestoneRequest[] | null`, optional): each `{ title: required 3..160, description: optional <=1000, dueDate: optional YYYY-MM-DD within [startDate, deadline], sequenceNo: optional 1..100 (auto-incremented if omitted) }`.
- **Request Example:**
```json
{
  "title": "Predictive Bearing Fault Classifier",
  "description": "Build and validate a vibration anomaly classifier from telemetry samples.",
  "opportunityId": 9,
  "exposureType": "LIVE_INDUSTRY_PROJECT",
  "mode": "TEAM",
  "teamName": "Reliability Squad",
  "mentorUserId": 7,
  "objectives": "Deliver a documented model and failure-mode evaluation report.",
  "requirements": "Python 3.11 and basic FFT fundamentals.",
  "submissionInstructions": "Attach PDF evaluation report and Git repository URL.",
  "capacity": 5,
  "startDate": "2027-02-01",
  "deadline": "2027-03-15",
  "publish": true,
  "milestones": [
    {
      "title": "Baseline Feature Extraction",
      "description": "Submit exploratory FFT plots and summary.",
      "dueDate": "2027-02-15",
      "sequenceNo": 1
    }
  ]
}
```
- **Response `201 Created`:** Hydrated `Project`.
- **Errors:** `400`, `401`, `403`, `404` (unowned/missing `opportunityId`), `409` (duplicate milestone `sequenceNo`).

### 4.4 `PUT /api/v1/industry/projects/{projectId}`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body:** Same `ProjectRequest` schema as `POST /api/v1/industry/projects` (note `publish` and `milestones` on `ProjectRequest` are not applied by `updateProject`; use `/publish` and `/milestones`).
- **Validation/Conflict Rules:** Rejected with `409 Conflict` if project is `COMPLETED`, `ARCHIVED`, or `CANCELLED`, or if `capacity < enrolledCount`.
- **Response `200 OK`:** Hydrated `Project`.

### 4.5 `POST /api/v1/industry/projects/{projectId}/publish`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`. Empty body.
- **Transition:** Only `DRAFT` -> `ACTIVE` (`409 Conflict` otherwise). Re-validates assigned mentor if non-null; notifies assigned mentor.
- **Response `200 OK`:** Hydrated `Project`.

### 4.6 `POST /api/v1/industry/projects/{projectId}/mentor`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body:** `{ "mentorUserId": 7 }` (`@NotNull @Positive`).
- **Constraints:** Cannot reassign on `COMPLETED`, `ARCHIVED`, or `CANCELLED` (`409`). Mentor must belong to same industry as active `INDUSTRY_MENTOR` or `INDUSTRY_SUPERVISOR` (`400`). Notifies new mentor if project is non-`DRAFT` and mentor changed.
- **Response `200 OK`:** Hydrated `Project`.

### 4.7 `POST /api/v1/industry/projects/{projectId}/milestones`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body:** `{ "title": "Model Validation Report", "description": "Optional summary", "dueDate": "2027-03-01", "sequenceNo": 2 }` (`title` required `3..160`; `dueDate` if present must lie within `[project.startDate, project.deadline]`; `sequenceNo` in `1..100`, defaults to `MAX(sequence_no) + 1`).
- **Response `201 Created`:** Single `ProjectMilestone`.
- **Errors:** `400`, `401`, `403`, `404`, `409` (finished/closed project or duplicate `sequenceNo`).

### 4.8 `POST /api/v1/industry/projects/{projectId}/participants`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body:** `{ "studentUserId": 4, "bookingId": 12, "teamName": "Reliability Squad" }` (`studentUserId` required `@Positive`; `bookingId` optional `@Positive`; `teamName` optional max `120`).
- **Eligibility & Isolation:** Project must be `ACTIVE`, `IN_REVIEW`, or `REVISION_REQUESTED` (`409`), capacity not exceeded (`409`), student must not already have `ACTIVE`/`COMPLETED` row (`409`). If `bookingId` is omitted, requires an existing college-nominated/approved project participation request OR an eligible `CONFIRMED`/`COMPLETED` booking on linked `opportunityId` (`409`).
- **Response `201 Created`:** Hydrated `Project`.

### 4.9 `DELETE /api/v1/industry/projects/{projectId}/participants/{studentUserId}`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Query Param:** `reason` (optional, default `"Removed by industry manager."`, max `200`).
- **Constraints:** Project must be `ACTIVE`, `IN_REVIEW`, or `REVISION_REQUESTED` (`409`). Participant must currently be `ACTIVE` (`404` otherwise). Sets `assignment_status = 'REMOVED'`, recalculates `enrolledCount` and project status/progress.
- **Response `200 OK`:** Hydrated `Project`.

### 4.10 `POST /api/v1/industry/projects/{projectId}/submissions/{submissionId}/review`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`, or assigned `INDUSTRY_MENTOR` (unassigned mentor -> `403`).
- **Request Body:** `{ "decision": "APPROVE", "feedback": "Meets accuracy criteria." }` (`decision`: `@NotNull SubmissionDecision` (`"APPROVE"` | `"REQUEST_REVISION"`); `feedback`: `@NotBlank` `3..2000` chars).
- **Constraints:** Project must be `ACTIVE`/`IN_REVIEW`/`REVISION_REQUESTED` (`409`); already-`APPROVED` submissions cannot be re-reviewed (`409`). Updates milestone status (`APPROVED` or `REVISION_REQUESTED`), inserts `project_feedback`, recalculates project `status`/`progressPercent`, notifies submitting student.
- **Response `200 OK`:** Updated `ProjectSubmission`.

### 4.11 `GET /api/v1/industry/projects/{projectId}/submissions/{submissionId}/attachment`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`, or assigned `INDUSTRY_MENTOR`.
- **Response `200 OK`:** Binary download (`application/pdf` or `image/png`) with `Content-Disposition: attachment; filename="..."` and `X-Content-Type-Options: nosniff`.
- **Errors:** `401`, `403`, `404` (project/submission/attachment missing).

### 4.12 `POST /api/v1/industry/projects/{projectId}/complete`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body (optional):** `{ "reason": "All milestones verified." }` (`reason` optional `3..500` when non-blank; defaults to `"Project deliverables verified and completed."`). Empty body allowed.
- **Preconditions (`409` on failure):** Project in `ACTIVE`/`IN_REVIEW`/`REVISION_REQUESTED`; `>= 1` `ACTIVE` participant; `>= 1` `APPROVED` submission; zero latest `SUBMITTED`/`UNDER_REVIEW`/`REVISION_REQUESTED` submissions; all milestones `APPROVED`; in `INDIVIDUAL` mode, every `ACTIVE` participant has approved deliverables across every milestone (or >=1 if no milestones). Transitions project to `COMPLETED` (`progressPercent = 100`) and active participants to `COMPLETED`.
- **Response `200 OK`:** Hydrated `Project`.

### 4.13 `POST /api/v1/industry/projects/{projectId}/close`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body (optional):** `{ "reason": "Term ended." }` (`reason` optional `3..500` when non-blank; defaults to `"Project archived by industry administrator."`).
- **Transition:** Sets `ARCHIVED` from any state except `ARCHIVED` or `CANCELLED` (`409`).
- **Response `200 OK`:** Hydrated `Project`.

### 4.14 `POST /api/v1/industry/projects/{projectId}/cancel`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`.
- **Request Body (required):** `{ "reason": "Equipment line decommissioned." }` (`@Valid`, `reason` required `3..500` non-blank chars -> `400`).
- **Transition:** Allowed from `DRAFT`, `ACTIVE`, `IN_REVIEW`, `REVISION_REQUESTED` (`409` if `COMPLETED`, `ARCHIVED`, or `CANCELLED`). Sets status `CANCELLED`, removes active participants, resets `enrolledCount = 0`, rejects pending/nominated participation requests, notifies affected students.
- **Response `200 OK`:** Hydrated `Project`.

---

## 5. College Project Endpoints (`/api/v1/college`)

### 5.1 `GET /api/v1/college/projects`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR` (forced to coordinator's active `departmentId`).
- **Query Params:** `search` (matches student name, email, rollNumber, project title, opportunity title; max `160`), `exposureType` (max `32`), `status` (`ProjectStatus`, max `24`), `departmentId` (ignored/overridden by coordinator's own `departmentId`; max `32`), `opportunityId` (max `32`), `page` (`0`), `size` (`15`, max `50`).
- **Response `200 OK`:** `ProjectPage<CollegeProjectMonitorRecord>`.

### 5.2 `GET /api/v1/college/projects/available`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`.
- **Query Params:** `search`, `exposureType`, `opportunityId`, `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `ProjectPage<Project>` covering `ACTIVE` projects only (`participants`, `submissions`, `feedbackHistory` returned as `[]` for privacy/overview scoping).

### 5.3 `GET /api/v1/college/projects/requests`
- **Roles:** `COLLEGE_ADMIN` (all college requests), active `FACULTY_COORDINATOR` (own `departmentId` only).
- **Query Params:** `search` (matches project title, student name, rollNumber; max `160`), `exposureType`, `status` (`ProjectParticipationStatus`), `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `ProjectPage<ProjectParticipationRequest>`.

### 5.4 `GET /api/v1/college/projects/{projectId}`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`.
- **Visibility & Isolation:** Returns `404` unless project has enrolled participants from caller's college/department OR project status is `ACTIVE`. Hydrated `participants` and `submissions` are filtered strictly to caller's `collegeId` (and `departmentId` for `FACULTY_COORDINATOR`).
- **Response `200 OK`:** Scoped `Project`.

### 5.5 `POST /api/v1/college/projects/requests/{requestId}/decision`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR` (request must belong to caller's college & department -> `404` otherwise).
- **Request Body:**
```json
{
  "decision": "APPROVE",
  "remarks": "Approved for capstone credit.",
  "teamName": "Reliability Squad"
}
```
  - `decision` (`string`, required, `@NotBlank`, max `24`): accepted values `"NOMINATE"`, `"NOMINATED"`, `"APPROVE"`, `"APPROVED"`, `"REJECT"`, `"REJECTED"` (case-insensitive; `400` otherwise).
  - `remarks` (`string | null`, optional max `500` except **required `>= 3` chars** when rejecting).
  - `teamName` (`string | null`, optional max `120`; overrides `preferredTeamName` upon `APPROVE`).
- **Constraints:** `409 Conflict` if request is already `APPROVED`/`REJECTED`/`WITHDRAWN`, or if `NOMINATE` is called when status != `SUBMITTED`, or if project is not open/capacity reached upon `APPROVE`.
- **Response `200 OK`:** Updated `ProjectParticipationRequest`.

### 5.6 `POST /api/v1/college/projects/{projectId}/nominations`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR` (cannot nominate student outside coordinator's department -> `403`, student outside college -> `404`).
- **Request Body:** `{ "studentUserId": 4, "bookingId": null, "teamName": "Reliability Squad", "remarks": "Department recommendation." }` (`studentUserId` required `@Positive`; `bookingId` optional `@Positive`; `teamName` max `120`; `remarks` max `500`, defaults `"Nominated and approved by college."`).
- **Behavior:** Acquires project enrollment lock, checks `bookingId` eligibility if present, blocks already-enrolled student (`409`) or full project (`409`), transitions existing `SUBMITTED`/`NOMINATED` request to `APPROVED` (or inserts an `APPROVED` request record), and enrolls student into `project_participants`.
- **Response `201 Created`:** `ProjectParticipationRequest`.

### 5.7 `GET /api/v1/college/projects/{projectId}/submissions/{submissionId}/attachment`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR` (participant must belong to caller's college and, for faculty, caller's active `departmentId` -> `403` otherwise).
- **Response `200 OK`:** Binary download (`application/pdf` or `image/png`) with `Content-Disposition: attachment` and `nosniff`.

---

## 6. Student Project Endpoints (`/api/v1/student`)

### 6.1 `GET /api/v1/student/projects/discover`
- **Roles:** Verified `STUDENT`.
- **Query Params:** `search`, `exposureType`, `opportunityId`, `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `ProjectPage<Project>` (`ACTIVE` projects only; `participants`, `submissions`, `feedbackHistory` are `[]`).

### 6.2 `GET /api/v1/student/projects`
- **Roles:** Verified `STUDENT`.
- **Query Params:** `search`, `exposureType`, `status` (`ProjectStatus`), `opportunityId`, `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `ProjectPage<Project>` covering projects where the student has `ACTIVE` or `COMPLETED` participation. In `INDIVIDUAL` mode, `participants`, `submissions`, and `feedbackHistory` contain **only** the authenticated student's own records.

### 6.3 `GET /api/v1/student/projects/requests`
- **Roles:** Verified `STUDENT`.
- **Query Params:** `search`, `exposureType`, `status` (`ProjectParticipationStatus`), `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `ProjectPage<ProjectParticipationRequest>` for authenticated student only.

### 6.4 `GET /api/v1/student/projects/{projectId}`
- **Roles:** Verified `STUDENT`.
- **Visibility:** If enrolled (`ACTIVE`/`COMPLETED`), returns hydrated `Project` (filtered to self when `mode == INDIVIDUAL`). Otherwise, if project status is `ACTIVE`, returns public overview with empty `participants`/`submissions`/`feedbackHistory`. Non-enrolled access to `DRAFT`/`CANCELLED`/unassigned non-`ACTIVE` projects returns `404`.
- **Response `200 OK`:** `Project`.

### 6.5 `POST /api/v1/student/projects/{projectId}/requests`
- **Roles:** Verified `STUDENT`.
- **Request Body:**
```json
{
  "motivation": "Completed bearing vibration lab and eager to work on FFT classification.",
  "preferredTeamName": "Reliability Squad",
  "bookingId": 12
}
```
  - `motivation` (`string`, required, `@NotBlank`, `10..1000` chars)
  - `preferredTeamName` (`string | null`, optional, max `120`)
  - `bookingId` (`number | null`, optional, `@Positive`; if provided, must be student's own active participant `CONFIRMED`/`COMPLETED` booking matching project's industry and `opportunityId` -> `409` otherwise).
- **Idempotency / Duplicate Handling:** Enforced via DB generated column `uq_project_active_request`; duplicate active (`SUBMITTED`, `NOMINATED`, `APPROVED`) application or already-enrolled student or full project returns `409 Conflict`.
- **Response `201 Created`:** `ProjectParticipationRequest` (`status: "SUBMITTED"`).

### 6.6 `POST /api/v1/student/projects/requests/{requestId}/withdraw`
- **Roles:** Verified `STUDENT` (owner only -> `404` otherwise). Empty body.
- **Constraints:** Only `SUBMITTED` or `NOMINATED` requests can be withdrawn (`409` otherwise).
- **Response `200 OK`:** Updated `ProjectParticipationRequest` (`status: "WITHDRAWN"`).

### 6.7 `POST /api/v1/student/projects/{projectId}/submissions`
- **Roles:** Verified `STUDENT` with `ACTIVE` participant row on `projectId` (`403` otherwise).
- **Accepted Content-Types (two overloaded handler mappings on same route):**
  1. `multipart/form-data`: form parts `milestoneId` (`Long`, optional unless milestones exist), `textContent` (`max 5000`), `repositoryUrl` (`max 500`), `demonstrationUrl` (`max 500`), `notes` (`max 1000`), `attachment` (`MultipartFile`, optional).
  2. `application/json`: JSON `{ milestoneId, textContent, repositoryUrl, demonstrationUrl, notes }` (no file attachment).
- **Validation & Upload Rules (`ProjectService` + `ProjectAttachmentValidator` + `application.yml`):**
  - If project defines `>= 1` milestones, `milestoneId` is **required** (`400`); milestone cannot be `APPROVED` (`409`). Project must be in `ACTIVE`/`IN_REVIEW`/`REVISION_REQUESTED` (`409`).
  - At least one of `textContent`, `repositoryUrl`, `demonstrationUrl`, or `attachment` must be provided (`400`).
  - When provided: `textContent` must be `10..5000` chars; `repositoryUrl` and `demonstrationUrl` must be valid `http://` or `https://` URLs with non-null host (`400`).
  - **File Attachment Limits:** Spring multipart max file `2 MB` / max request `7 MB`; `ProjectAttachmentValidator` enforces non-empty `<= 2,097,152` bytes, clean filename (no `/`, `\`, `:`, or control chars, `<= 255`), extension in `.pdf`, `.jpg`, `.jpeg`, `.png` matching declared MIME (`image/jpeg`, `image/png`, `application/pdf`). Images must have `width * height <= 12,000,000` pixels and are re-encoded cleanly to PNG (`image/png`). PDFs are parsed via PDFBox: encrypted PDFs, `< 1` or `> 25` pages, `AcroForm`, `XFA`, `JavaScript`/`JS`, `A`/`AA`/`OpenAction`, `EmbeddedFiles`/`EF`, `AF`, `Collection`, `RichMedia`, `Annots`, `URI`, `Encrypt` are rejected (`400`).
  - Revision number increments atomically per `(projectId, submittedByUserId)`.
- **Response `201 Created`:** Created `ProjectSubmission` (`status: "SUBMITTED"`).

### 6.8 `GET /api/v1/student/projects/{projectId}/submissions/{submissionId}/attachment`
- **Roles:** Verified `STUDENT` who is `ACTIVE` or `COMPLETED` on `projectId` (`403` if unassigned).
- **Team / Individual Isolation (Hardened in `31f7d45`):**
  - In `INDIVIDUAL` mode, only `submitted_by_user_id == actorId` is allowed (`403` otherwise).
  - In `TEAM` mode, if caller has a non-empty `team_name`, download is permitted only for caller's own submissions or teammates with matching normalized `team_name`; **students with blank/unassigned `team_name` in `TEAM` mode are restricted to their own submissions** (`403` otherwise).
- **Response `200 OK`:** Binary download (`application/pdf` or `image/png`) with `Content-Disposition: attachment` and `X-Content-Type-Options: nosniff`.

---

## 7. Platform Admin Project Endpoints (`/api/v1/admin`)

### 7.1 `GET /api/v1/admin/projects`
- **Roles:** `PLATFORM_ADMIN` (read-only oversight).
- **Query Params:** `search`, `exposureType`, `status`, `industryId`, `opportunityId`, `page` (`0`), `size` (`20`, max `50`).
- **Response `200 OK`:** `ProjectPage<Project>` (fully hydrated).

### 7.2 `GET /api/v1/admin/projects/{projectId}`
- **Roles:** `PLATFORM_ADMIN`.
- **Response `200 OK`:** Full hydrated `Project` (`404` if missing).

---

## 8. Frontend Integration Notes (`origin/feature/frontend` Audit)

1. **`frontend/src/types/project.ts` gaps & mismatches:**
   - Add `'CANCELLED'` to `ProjectStatus` and `PROJECT_STATUSES`.
   - Add `capacity: number` and `enrolledCount: number` to `Project`.
   - Add DTO definitions for `ProjectParticipationRequest`, `ProjectParticipationStatus` (`SUBMITTED | NOMINATED | APPROVED | REJECTED | WITHDRAWN`), `MilestoneSave` / `MilestoneRequest`, and `Project filters` (`opportunityId`, `industryId`).
   - Replace `milestonesSummary: string` on `ProjectFormValues` with structured `milestones: MilestoneRequest[]` and add optional `capacity` & `publish` boolean before calling `POST /api/v1/industry/projects`.
2. **`frontend/src/services/projectService.ts` gaps:**
   - Currently all project operations (`listStudentProjects`, `submitProjectDeliverable`, `listIndustryProjects`, `createIndustryProject`, `reviewProjectSubmission`, `completeIndustryProject`, `listCollegeProjectMonitoring`) return hardcoded `{ status: 'unavailable' }` stubs and must be wired to the endpoints above.
   - Missing helper wrappers that need to be added for complete integration: `publishProject`, `updateProject`, `assignMentor`, `addMilestone`, `assignParticipant`, `removeParticipant`, `closeProject`, `cancelProject`, `discoverStudentProjects`, `applyForProject`, `withdrawProjectRequest`, `listCollegeAvailableProjects`, `listCollegeProjectRequests`, `reviewCollegeProjectRequest`, `nominateCollegeStudent`, attachment blob downloads (`/submissions/{id}/attachment` with `responseType: 'blob'`), and `/admin/projects*`.
   - For `POST /api/v1/student/projects/{projectId}/submissions`: omit `Content-Type` header (or set `multipart/form-data` boundary via Axios `FormData`) only when an `attachment` File is present, or send JSON directly when submitting links/text without files.
3. **Production availability:** `V16` is live locally on `feature/backend` and published for code inspection on `origin/integration/v16-projects` (`1f02df6`), **not** yet deployed to Railway (`https://exposync-production.up.railway.app` runs `V15`).
