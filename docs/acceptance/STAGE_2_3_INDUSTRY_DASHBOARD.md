# Stage 2.3 — Industry Dashboard acceptance

## Result

**INDUSTRY_DASHBOARD_PROTOTYPE_COMPLETE.** Isolated migration/API/Chrome acceptance, live V7 migration/data preservation, service/CORS verification, and operator manual browser acceptance passed on 11 December 2026. Operator-supplied Flyway output confirms V1–V7 all succeeded. All 36 post-migration live aggregate values matched the restored pre-V7 backup exactly, and V7 backfill produced one Industry profile for one Industry organization with no missing profiles. Verified project completion is **36%**; **64% remains**.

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
- Live service & CORS check on 11 December 2026 (after operator-approved restart of backend PID `17500` with commit `929ef95`): `GET /api/v1/health`, `/api/v1/health/db`, Vite-proxied `/api/v1/health/db`, and `/api/v1/auth/google/status` returned HTTP 200; Google OAuth reported enabled for `http://localhost:5173`. Live `OPTIONS` CORS preflight on `/api/v1/industry/profile` for `GET`, `POST`, `PUT`, and `PATCH` from `http://localhost:5173` returned HTTP 200 with `Access-Control-Allow-Credentials: true`. Unauthenticated `/api/v1/auth/me` and `/portals/industry` returned HTTP 401 / redirected to `/login`.
- Live operator manual browser acceptance on 11 December 2026 (in the operator's authenticated browser session; the isolated browser subagent uses a separate cookie jar and remained at `/login` on `POST /api/v1/auth/refresh -> 401`):
  - **Industry overview:** Industry name `edunet private limited`, account name `edunet`, role `Industry Admin`, organization verification status `Verified`, active supervisors `0`, active mentors `0`, pending invitations `0`, recent industry activity `No activity recorded`.
  - **Navigation & pages:** `Industry Profile`, `Supervisors & Mentors`, and `Account Settings` loaded cleanly.
  - **Portal isolation:** Accessing `/portals/admin` and `/portals/college` redirected back to the Industry Dashboard.
  - **Sign-out protection:** Sign-out redirected to `/login`, and accessing the Industry Dashboard after sign-out redirected to `/login`.
- Untested live operations (not executed against live data): no live profile edits, staff invitations, staff status changes, or external emails were triggered, and separate live Platform Admin / College / Student sign-ins were not re-run in this session (those flows remain covered by the 81-test backend suite, isolated MySQL/API/Chrome harness, and Stage 2.1/2.2 acceptance).

## Live activation gate

**Satisfied on 11 December 2026.** Live V1–V7 Flyway migration, 36-aggregate preservation, service/DB health, `PUT`/`PATCH` CORS preflight, and operator-confirmed Industry Admin portal acceptance are complete. Stage 2.4 (Student Dashboard) can now proceed on `feature/backend`.

## Deferred

Industry opportunities, bookings, participation, attendance, assessments, exposure passports, certificates, payment, messaging, reviews, notifications and subscriptions remain later-stage integrations.
