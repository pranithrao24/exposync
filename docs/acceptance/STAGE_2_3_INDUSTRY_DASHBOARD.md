# Stage 2.3 — Industry Dashboard acceptance

## Result

**Live database migration and preservation verified; authenticated live portal acceptance remains blocked.** Operator-supplied Flyway output confirms V1–V7 all succeeded. The protected pre-V7 backup restored to a separate disposable MySQL instance. All 36 post-migration live aggregate values matched the restored source values exactly. V7 backfill produced one Industry profile for one Industry organization, with no missing profiles; Industry staff, invitations and audit tables are empty. Verified project completion remains 31%, not 36%, until authenticated live portal acceptance passes.

## Acceptance criteria

- Protected Industry portal with database-backed overview, profile, staff and account settings.
- Industry Admins can update permitted profile fields and manage supervisor/mentor invitations and active status.
- Invitations support existing-account sign-in and new-account password setup; tokens are single-use, hashed at rest and expire.
- Supervisor/mentor access requires active Industry membership and is restricted from Industry Admin functions.
- All profile, staff and audit reads/writes are scoped to the authenticated Industry.
- Significant administration is recorded in stored Industry audit history.
- Existing authentication, email verification, Google OAuth, Platform Admin and College workflows remain intact.
- Live migration and services are not changed without explicit approval and a successful current backup/restore check.
- Live Industry Admin authentication, actual profile/overview/staff display, navigation and sign-out are verified against the migrated database.
- Backend, frontend proxy, MySQL readiness, Google OAuth status and protected-route authorization are healthy during the final browser acceptance.

## Isolated acceptance evidence

- Isolated MySQL applied the sequential V1–V7 migrations. V7 backfill and schema checks passed; a V6 backup was restored into a separate disposable schema and fixture data was checked before V7 acceptance.
- API acceptance passed Industry overview/profile/staff operations, invitation lifecycle, audit persistence, session revocation, unauthorized access rejection and cross-Industry isolation.
- Chrome acceptance passed Platform Admin, College and Industry Admin portal checks, profile management, coordinator and Industry staff invitation flows, role-scoped access, navigation and sign-out. A prior browser run exposed a rate-limit collision and an ambiguous link selector; the browser proxy now uses a dedicated loopback source address and selectors disambiguate exact navigation labels. The complete harness then passed.
- The acceptance harness reported: “Disposable MySQL upgrade, API authorization and lifecycle checks passed”, “Chrome passed Platform Admin, College and Industry portal sign-in, organization profile management, secure coordinator and industry staff invitations, role-scoped access, navigation and sign-out”, and “Concurrent administrator suspension retained one active administrator.”
- Java 21 Maven package passed all 79 backend tests. Frontend lint and production build passed; lint reports three non-blocking warnings in authentication/application pages. The backend test run emitted a non-blocking dynamic Mockito agent warning.
- Test emails were captured by the isolated loopback sink; no real email was sent. No live service or database was changed.
- Live backup and restore: the protected backup was verified at 35,896 bytes with SHA-256 `72B3D1BD651358DC3ADB1A2626D6E5B0CD8299F531D8ACCAFB06057B8032CF13`. A separate disposable MySQL instance restored V1–V6; restored Flyway history and schema were verified. The operator supplied the pre-migration live aggregates, which matched the restored instance.
- Live migration and preservation: operator-supplied post-migration history reports V1–V7 successful. The 36 pre-existing account, organization, registration, student, role, authentication-token/session, evidence/audit and College aggregate counts were unchanged after V7. V7 backfill counts: one Industry organization, one Industry profile, zero missing profiles, zero staff memberships, zero invitations and zero Industry audit events.
- Live service check on 11 December 2026: `GET /api/v1/health`, `/api/v1/health/db`, `/api/v1/auth/google/status`, and the Vite-proxied health endpoint returned HTTP 200; Google OAuth reported enabled for `http://localhost:5173`. Unauthenticated `/api/v1/auth/me`, Industry overview, Platform Admin overview and College overview returned HTTP 401. Direct navigation to Industry, Platform Admin and College protected routes redirected to `/login`.
- Authenticated live dashboard check is blocked: after two confirmations that sign-in was complete, the integrated browser still showed `/login`. The Industry Admin session is therefore not observable in this browser, and live overview statistics, profile, supervisors/mentors, invitations, recent activity, account settings, signed-in navigation and logout were not verified. The API health check is available at `/api/v1/health`; the unrelated `/actuator/health` URL returned 401.
- No live profile or staff mutation was attempted, no real invitation was sent, and no database backup, restore, migration, reset, or server restart was repeated.

## Live activation gate

Backup, restore, V7 migration and the post-migration data comparison are complete; do not repeat them. Remaining live checks are Industry Admin login, actual overview/profile/staff values, navigation/sign-out, protected route behavior, and current Platform Admin/College/student authentication/email regression checks. The immediate connectivity cause is confirmed: there is no reachable backend listener, so Vite returns 502. The configured proxy and bind addresses match. The startup script is foreground-bound; the operator reported it active, but the latest terminal listener/health output showed unavailable health. The underlying exit or pre-bind stall cannot be established without the startup terminal's non-secret error/output. No existing user, organization or student records were changed beyond V7's additive profile/membership backfill; no staff invitations or real emails were sent. No Stage 2.3 checkpoint or push was created.

**Current status supersedes the earlier connectivity diagnosis above:** On 11 December 2026, backend health, database readiness, Google OAuth status and the Vite health proxy returned HTTP 200. The integrated browser remained on `/login` despite two operator confirmations of sign-in. The backend is reachable; the remaining blocker is that no authenticated Industry Admin session is observable in this browser. The prior 79 backend tests and isolated Platform Admin, College, Industry and mutation workflow evidence are reused and were not rerun. No live profile/staff changes or real invitations were made.

## Deferred

Industry opportunities, bookings, participation, attendance, assessments, exposure passports, certificates, payment, messaging, reviews, notifications and subscriptions remain later-stage integrations.
