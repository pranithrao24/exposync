# Stage 2.2 — Functional College Dashboard acceptance

## Result

**COLLEGE_DASHBOARD_PROTOTYPE_COMPLETE.** Implementation, isolated acceptance, live activation and operator acceptance passed on 10 December 2026. Verified project completion is **31%**; **69% remains**. The next planned stage is the Industry Dashboard and has not started.

## Required acceptance criteria

- Protected, responsive College portal with overview, profile, departments, faculty coordinators, students, student verification and account settings.
- Database-backed overview statistics and real stored activity; appropriate loading, empty, success and error states.
- College administrators can update permitted profile fields without changing institutional identity or verification status.
- Departments support create, search, rename and activate/deactivate; duplicates within a college are rejected and departments are not deleted.
- Coordinators are onboarded through expiring, single-use email invitations where the invitee sets a password; assignment and active status are college-controlled.
- Student directory search/filter/detail and permitted department/roll-number updates are tenant-scoped.
- Student approval remains college-controlled; approval requires verified email and explicit confirmation; rejection requires a stored reason.
- Faculty coordinator access is constrained to its college and active department. Unauthorized and cross-college reads/changes are denied or not found.
- Existing Platform Admin, authentication, email verification, Google OAuth and portal access behavior remain intact.
- Industrial opportunities, participation requests, bookings, attendance and certificates are deferred unless pre-existing modules are available; no placeholder controls claim they work.

## Implemented acceptance evidence

Verified on Java 21 against disposable MySQL 8 and isolated fixture data:

- Flyway applied V1–V6; the pre-V5 fixture backup restored to a separate disposable schema and existing fixture records were checked before the upgrade continued. V1–V5 migrations were not edited.
- Packaged backend test suite: **78 tests passed**, no failures, errors or skips.
- Maven produced the executable backend JAR.
- Frontend lint and production build passed. Oxlint reports three existing warnings in authentication pages; no lint errors.
- The disposable API suite passed college-scoped overview/profile/department/student/coordinator flows, duplicate prevention, student approval/rejection and review history, invitation and password setup, authorization, isolation, audit activity, session checks and concurrent administrator protection.
- Chrome against the production frontend and the isolated API passed Platform Admin and College Admin sign-in, student verification, department/profile management, coordinator invitation and acceptance, department-scoped coordinator access, responsive navigation and sign-out.
- Existing synthetic Platform Admin migration, API and browser regression flows passed in the same isolated harness.
- Isolated fixtures and disposable databases were kept separate from live data. The live V6 migration was applied only after explicit approval, protected backup and restore verification. No legitimate organization or student records were modified and no real invitation email was sent.

## Live migration and acceptance

V6 is additive. It backfills college/student profiles and adds tenant-safe department, coordinator, review and audit data. After explicit approval, a fresh protected backup restored to a separate disposable MySQL database. The restored migration history and representative user, organization, role, registration and verification counts matched the live source. The existing Java 21 startup procedure applied V6; operator-supplied read-only Flyway history confirmed V1–V6 successful. Existing records and approved organizations were preserved.

| Live check | Result |
|---|---|
| Services | Backend `/api/v1/health` and frontend API proxy health returned HTTP 200; MySQL remained ready. Google OAuth status remained enabled. Actuator health endpoints returned 401 without authorization; this did not affect the application health endpoint. |
| College login and overview | College Admin login succeeded. Overview showed 0 departments, 3 registered students, 3 verified students, 0 pending requests, 0 active faculty coordinators and no recent activity. |
| Profile and directories | College profile showed Verified status with institution identity read-only. Department and faculty-coordinator pages loaded their empty states. Student directory displayed 3 active, approved, unassigned students; student verification queue was empty. |
| Settings and navigation | Account settings displayed the account and an unlinked Google option. All College portal sections loaded. No profile changes, department changes, coordinator invitations or student decisions were submitted. |
| Sign-out and protection | Sign-out returned to `/login`. The operator confirmed that opening `/portals/college` after sign-out redirected to login without exposing College data. |
| Existing functionality | Stage 2.1 Platform Admin live acceptance was reused. Existing Platform Admin and authentication regressions also passed in the isolated API/browser acceptance suite. |

The UI showed no pending records for department creation, coordinator invitations or student verification. Those mutation flows were not attempted against live data; they passed isolated MySQL/API/browser acceptance. No real email was sent. Frontend lint/build and all 78 Java 21 backend tests passed; the three existing authentication-page lint warnings remain. No blocking live warnings remain.

Do not begin the Industry Dashboard until this accepted checkpoint is complete. Do not push to GitHub.

## Deferred integrations

Opportunity directory, participation requests, bookings, attendance, certificates, and other exposure workflows remain later-stage work. Advanced enterprise analytics and production deployment work are also out of scope.
