# ExpoSync — Industry Project API Contract (V16)

This contract documents the Phase 13.1 Live Industry Project Management backend APIs implemented in `com.exposync.project` on branch `feature/backend` with Flyway migration `V16__industry_projects.sql`.

---

## 1. Compatibility with Frontend Contracts

All core DTOs match `frontend/src/types/project.ts` and `frontend/src/services/projectService.ts`:

- `ProjectMode`: `INDIVIDUAL` | `TEAM`
- `ProjectStatus`: `DRAFT` | `ACTIVE` | `IN_REVIEW` | `REVISION_REQUESTED` | `COMPLETED` | `ARCHIVED` | `CANCELLED`
- `MilestoneStatus`: `PENDING` | `SUBMITTED` | `REVISION_REQUESTED` | `APPROVED`
- `SubmissionStatus`: `DRAFT` | `SUBMITTED` | `UNDER_REVIEW` | `REVISION_REQUESTED` | `APPROVED`
- `ProjectParticipationStatus`: `SUBMITTED` | `NOMINATED` | `APPROVED` | `REJECTED` | `WITHDRAWN`
- `ProjectPage<T>`: `{ items, total, page, size }`
- `Project`: `{ id, title, description, opportunityId, opportunityTitle, exposureType, industryId, industryName, mentorUserId, mentorName, mentorEmail, mode, teamName, objectives, requirements, submissionInstructions, capacity, enrolledCount, startDate, deadline, progressPercent, status, participants, milestones, submissions, feedbackHistory, updatedAt }`
- `CollegeProjectMonitorRecord`: `{ id, studentUserId, studentName, studentEmail, rollNumber, departmentId, departmentName, projectId, projectTitle, opportunityTitle, exposureType, industryName, mentorName, deadline, progressPercent, submissionStatus, projectStatus }`

All JSON responses carry `Cache-Control: no-store`. Attachment downloads carry `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, and `Content-Disposition: attachment`.

---

## 2. Authorization & Isolation Rules

- **Industry Portal (`/api/v1/industry/projects/**`)**:
  - `INDUSTRY_ADMIN` and active `INDUSTRY_SUPERVISOR` (same verified industry): create, edit, publish, allocate mentors, add milestones, assign/remove eligible participants, review submissions, complete, close (`ARCHIVED`), and cancel (`CANCELLED`).
  - Active `INDUSTRY_MENTOR` (same verified industry): view and review **only** projects where `mentorUserId` equals the authenticated mentor user ID. Cannot create/edit/publish/allocate/close/cancel (`403 Forbidden`).
  - `mentorUserId` must belong to an `ACTIVE`, email-verified `INDUSTRY_MENTOR` or `INDUSTRY_SUPERVISOR` in the same industry.
- **College Portal (`/api/v1/college/projects/**`)**:
  - `COLLEGE_ADMIN`: monitor college student project participation and submission statuses across all departments, view available `ACTIVE` projects, nominate/approve/reject verified college students.
  - Active `FACULTY_COORDINATOR`: scoped strictly to students and requests in their assigned active `departmentId` (`403 Forbidden` for cross-department nominations or attachments).
- **Student Portal (`/api/v1/student/projects/**`)**:
  - College-verified `STUDENT` (`ACTIVE`, email-verified, approved registration at a verified non-suspended `COLLEGE`): discover `ACTIVE` projects, submit/withdraw participation requests, view assigned project details, submit deliverables (`multipart/form-data` or `application/json`), view mentor review feedback, and download own/team attachments.
  - In `INDIVIDUAL` mode, each student sees only their own participation entry and submissions.
  - `GET /api/v1/student/overview` computes `activeProjects` from active assignments on projects in `ACTIVE`, `IN_REVIEW`, or `REVISION_REQUESTED`.
- **Platform Admin Portal (`/api/v1/admin/projects/**`)**:
  - `PLATFORM_ADMIN`: read-only oversight listing and detail view across projects (`filterable by industryId`, `exposureType`, `status`, `opportunityId`, `search`).

---

## 3. Deliverable Attachment Validation

- Accepted extensions & formats: `.pdf`, `.jpg`, `.jpeg`, `.png`
- Maximum size: `2 MB` (`2,097,152` bytes)
- Images (`JPG`/`JPEG`/`PNG`) are decoded via `ImageIO` (bounding pixels `<= 12,000,000`) and re-encoded safely as PNG.
- PDFs are parsed via Apache PDFBox: encrypted PDFs, pages `< 1` or `> 25`, interactive forms (`AcroForm`/`XFA`), JavaScript/actions (`A`, `AA`, `OpenAction`, `JS`, `JavaScript`), annotations, `URI`, and embedded files are rejected (`400 Bad Request`).
- Submissions without a file attachment are accepted when at least one of `textContent` (`10..5000` chars), `repositoryUrl` (`http`/`https`), or `demonstrationUrl` (`http`/`https`) is provided. If the project defines milestones, `milestoneId` is required.

---

## 4. Endpoints

### Industry (`/api/v1/industry`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/projects` | Admin, Supervisor, Assigned Mentor | List scoped projects (`search`, `exposureType`, `status`, `opportunityId`, `page`, `size`) |
| `GET` | `/projects/{projectId}` | Admin, Supervisor, Assigned Mentor | Get hydrated project details |
| `POST` | `/projects` | Admin, Supervisor | Create project (`DRAFT` or `publish: true` -> `ACTIVE`) with optional `milestones[]` |
| `PUT` | `/projects/{projectId}` | Admin, Supervisor | Update project fields/dates/capacity (rejected if `COMPLETED`/`ARCHIVED`/`CANCELLED` or `capacity < enrolledCount`) |
| `POST` | `/projects/{projectId}/publish` | Admin, Supervisor | Transition `DRAFT` -> `ACTIVE` |
| `POST` | `/projects/{projectId}/mentor` | Admin, Supervisor | Assign or reassign active industry mentor (`{ mentorUserId }`) |
| `POST` | `/projects/{projectId}/milestones` | Admin, Supervisor | Add milestone (`{ title, description, dueDate, sequenceNo }`) |
| `POST` | `/projects/{projectId}/participants` | Admin, Supervisor | Assign college-approved/eligible booked student (`{ studentUserId, bookingId, teamName }`) |
| `DELETE` | `/projects/{projectId}/participants/{studentUserId}` | Admin, Supervisor | Remove active participant before completion |
| `POST` | `/projects/{projectId}/submissions/{submissionId}/review` | Admin, Supervisor, Assigned Mentor | Review deliverable (`{ decision: "APPROVE" \| "REQUEST_REVISION", feedback }`) |
| `GET` | `/projects/{projectId}/submissions/{submissionId}/attachment` | Admin, Supervisor, Assigned Mentor | Download submission attachment |
| `POST` | `/projects/{projectId}/complete` | Admin, Supervisor | Transition active/reviewed project to `COMPLETED` (`progressPercent = 100`, requires approved submission & resolved pending work) |
| `POST` | `/projects/{projectId}/close` | Admin, Supervisor | Archive project (`ARCHIVED`) |
| `POST` | `/projects/{projectId}/cancel` | Admin, Supervisor | Cancel active/draft project (`CANCELLED`, requires `{ reason }`) |

### College (`/api/v1/college`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/projects` | College Admin, Dept Faculty | List `CollegeProjectMonitorRecord` page (`search`, `exposureType`, `status`, `departmentId`, `opportunityId`, `page`, `size`) |
| `GET` | `/projects/available` | College Admin, Dept Faculty | List published `ACTIVE` industry projects |
| `GET` | `/projects/{projectId}` | College Admin, Dept Faculty | Get college/department-scoped project view |
| `GET` | `/projects/requests` | College Admin, Dept Faculty | List student project participation requests |
| `POST` | `/projects/requests/{requestId}/decision` | College Admin, Dept Faculty | `NOMINATE`, `APPROVE` (enrolls under `capacity` lock), or `REJECT` request (`{ decision, remarks, teamName }`) |
| `POST` | `/projects/{projectId}/nominations` | College Admin, Dept Faculty | Directly nominate & enroll eligible verified student (`{ studentUserId, bookingId, teamName, remarks }`) |
| `GET` | `/projects/{projectId}/submissions/{submissionId}/attachment` | College Admin, Dept Faculty | Download scoped student submission attachment |

### Student (`/api/v1/student`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/projects/discover` | Verified Student | List published `ACTIVE` projects |
| `GET` | `/projects` | Verified Student | List assigned projects |
| `GET` | `/projects/{projectId}` | Verified Student | View assigned project details or public overview of `ACTIVE` project |
| `GET` | `/projects/requests` | Verified Student | List own project participation requests |
| `POST` | `/projects/{projectId}/requests` | Verified Student | Submit participation request (`{ motivation, preferredTeamName, bookingId }`) |
| `POST` | `/projects/requests/{requestId}/withdraw` | Verified Student | Withdraw own `SUBMITTED`/`NOMINATED` request |
| `POST` | `/projects/{projectId}/submissions` | Verified Student | Submit deliverable revision (`multipart/form-data` with optional `attachment`, or `application/json`) |
| `GET` | `/projects/{projectId}/submissions/{submissionId}/attachment` | Verified Student | Download authorized project attachment |

### Platform Admin (`/api/v1/admin`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/projects` | Platform Admin | Cross-industry project oversight listing |
| `GET` | `/projects/{projectId}` | Platform Admin | Read-only project detail view |
