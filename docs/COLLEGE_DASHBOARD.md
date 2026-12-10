# College dashboard

## Stage and boundary

The College portal is a functional prototype for college administrators and faculty coordinators. It uses the existing `/portals/college` route and authentication/session flow. College administrators can manage their own college profile, departments, coordinators and students; faculty coordinators are restricted to their assigned department. The backend derives these scopes from persisted registration and coordinator records, never from client-supplied college IDs.

The dashboard links Overview, College Profile, Departments, Faculty Coordinators, Students, Student Verification and Account Settings. Overview statistics and recent activity are read from MySQL. Directories, profile changes, assignments and student decisions use the API and persisted records. Loading, empty, error and success states are shown where data is fetched or changed. Unsupported exposure workflows are presented as deferred integrations rather than nonfunctional navigation.

## Implemented workflows

- **Overview:** department count, registered and verified students, pending student verification requests, active coordinators and stored college activity.
- **College profile:** view institution identity and verification status; edit address, contact email, phone and website. College name, verification status and account privileges remain outside administrator control.
- **Departments:** create, search, rename, activate and deactivate departments. Normalized names are unique per college. Departments with associated records are not deleted.
- **Faculty coordinators:** invite an existing or new faculty coordinator by email, assign a department, search, reassign and activate/deactivate. Invitations use a one-time token digest with a 24-hour expiry; the recipient sets a password. No default password is issued.
- **Students:** paginated/searchable directory with verification and department filters, detail and verification history. College administrators can update roll number and department; cross-college records are not exposed.
- **Student verification:** existing college-controlled approval remains at its existing endpoint. Approval requires a verified email and explicit identity/affiliation confirmation. Rejection requires a reason and is recorded in review history. Platform Admin cannot approve students.
- **Audit:** profile, department, coordinator, student-profile and verification changes append college-scoped events in the same transaction as the change.

## API

All paths are under `/api/v1` and require the existing authenticated access token.

| Method and path | Purpose |
|---|---|
| `GET /college/overview` | Database-backed college summary and recent activity |
| `GET, PUT /college/profile` | Read or update permitted profile fields |
| `GET, POST /college/departments` | Search/list or create departments |
| `PUT /college/departments/{id}` | Rename a department |
| `PATCH /college/departments/{id}/status` | Activate or deactivate a department |
| `GET /college/students` | Search, filter and paginate the scoped student directory |
| `GET /college/students/{id}` | Student details and verification history |
| `PATCH /college/students/{id}` | Update roll number and department |
| `GET, POST /college/coordinators` | List coordinators/invitations or issue an invitation |
| `PUT /college/coordinators/{id}/department` | Change a coordinator's department |
| `PATCH /college/coordinators/{id}/status` | Activate or deactivate a coordinator |
| `GET /verification/students` | Existing pending-student queue, scoped to the caller's college/department |
| `POST /verification/students/{id}/approve` | Existing approval contract; requires confirmation |
| `POST /verification/students/{id}/reject` | Reject with a recorded reason |
| `POST /auth/faculty-invitations/accept` | Accept an invitation and set a password |

College-wide management endpoints require `COLLEGE_ADMIN`. Faculty coordinators can access only permitted student and overview data for their active assigned department. The service validates ownership for every requested record and returns no cross-college details.

## Database

V6 adds `college_profiles`, `college_departments`, `college_student_profiles`, `college_faculty_coordinators`, `college_faculty_invitations`, `college_student_verification_reviews` and `college_audit_events`. It adds the composite registration key needed for tenant-safe profile relationships and backfills college profiles and student profile rows from existing records. V1–V5 remain unchanged. V6 passed disposable and live MySQL data-preservation acceptance after a protected backup restore; live Flyway history confirms V1–V6 are successful.

## Live acceptance

Live acceptance confirmed the College Admin overview and all portal sections, the verified college profile, empty department/coordinator/verification states, the three active and approved student records, settings, navigation, sign-out and signed-out route protection. No live records were modified and no invitation email was sent. Detailed results and the regression evidence are in [Stage 2.2 acceptance](acceptance/STAGE_2_2_COLLEGE_DASHBOARD.md).

## Deferred integrations

Industrial opportunities, participation requests, bookings, attendance, certificates and other exposure workflows are not implemented in the College dashboard stage. Their navigation is intentionally not presented as working functionality. No live emails or live account decisions were performed during acceptance.
