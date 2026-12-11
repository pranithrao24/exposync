# ExpoSync — Final Controlled Integration Runbook

> **Status**: Runbook prepared only. **Do not execute branch merging, live database migration, or live server restarts without explicit operator approval.** Official verified project completion remains **36%** until live migrations and end-to-end integrated browser acceptance pass.

## Phase A — Pre-Integration Branch & Working Tree Verification

1. **Confirm Developer 1 (`feature/backend`) checkpoint**: Ensure `git status --short` is clean on `feature/backend` at the approved Phase 9 backend commit.
2. **Confirm Developer 2 (`feature/frontend`) checkpoint**: Ensure `feature/frontend` working tree is clean at the agreed frontend commit (`948600a` or newer verified commit).
3. **Fetch remote branches**: Run `git fetch origin --no-tags` to synchronize `origin/main`, `origin/feature/backend`, and `origin/feature/frontend`.
4. **Inspect branch differences**:
   - `git diff --stat origin/main..origin/feature/backend`
   - `git diff --stat origin/main..origin/feature/frontend`
   - Verify Developer 1 modified zero `frontend/` files and Developer 2 modified zero `backend/` files.
5. **Identify potential merge conflicts**: Compare overlapping paths (`docs/`, `.gitignore`, scripts, root config files) before selecting merge order.
6. **Select authorized integration branch**: Create or designate an integration branch (e.g., `integration/exposync-prototype`) from the approved base rather than merging directly onto `main`.
7. **Execute controlled branch integration (requires explicit operator approval)**: Merge `feature/backend` and `feature/frontend` onto the integration branch cleanly, wire the pending frontend service adapters per [FRONTEND_BACKEND_INTEGRATION_CHECKLIST.md](FRONTEND_BACKEND_INTEGRATION_CHECKLIST.md), and resolve any conflicts without dropping security controls.

## Phase B — Clean Offline & Local Build Verification

8. **Clean backend verification**:
   - Activate Temurin Java 21 via `. .\scripts\use-java21.ps1`.
   - Remove `backend/target` and execute clean `mvnw.cmd package` with offline repository & ByteBuddy agent flags. Confirm zero compilation errors, zero test failures, zero skips.
9. **Frontend verification**:
   - Run `npm ci` / `npm run lint`, `npx tsc --noEmit`, `npm run build`, and any configured frontend tests under `frontend/`.
10. **Verify required environment variable names (never log or commit values)**:
    - Database: `EXPOSYNC_DB_URL`, `EXPOSYNC_DB_USERNAME`, `EXPOSYNC_DB_PASSWORD`, `EXPOSYNC_FLYWAY_USERNAME`, `EXPOSYNC_FLYWAY_PASSWORD`
    - Security: `EXPOSYNC_JWT_SECRET`, `EXPOSYNC_PLATFORM_ADMIN_EMAIL`, `EXPOSYNC_PLATFORM_ADMIN_PASSWORD`
    - Email/SMTP: `EXPOSYNC_EMAIL_MODE`, `EXPOSYNC_SMTP_HOST`, `EXPOSYNC_SMTP_PORT`, `EXPOSYNC_SMTP_FROM`, `EXPOSYNC_EMAIL_VERIFY_URL`
    - Google OAuth: Google client ID/secret configured for redirect URI
    - Razorpay Test Mode: `EXPOSYNC_RAZORPAY_KEY_ID` (`rzp_test_*`), `EXPOSYNC_RAZORPAY_KEY_SECRET`, `EXPOSYNC_RAZORPAY_WEBHOOK_SECRET`, `EXPOSYNC_RAZORPAY_API_BASE_URL` (optional; defaults to `https://api.razorpay.com/v1`)
    - Certificates & Attendance: `EXPOSYNC_PUBLIC_VERIFY_BASE_URL`, `EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS`
11. **Verify host toolchain prerequisites**: Confirm Java 21 LTS (`21.0.13.1`), Node.js LTS, Maven wrapper + local cache, and MySQL Server 8.0 (`mysqldump` / `mysql` CLI available).
12. **Verify Google OAuth configuration**: Confirm authorized origin (`http://localhost:5173`) and callback path (`/api/v1/login/oauth2/code/*`).
13. **Verify Razorpay Test Mode configuration**: Confirm keys begin strictly with `rzp_test_` (live keys are rejected at startup by `RazorpayProperties`) and webhook secret matches Razorpay dashboard configuration; keep external sandbox checkout explicitly pending if keys are omitted.
14. **Verify certificate public verification URL**: Confirm `EXPOSYNC_PUBLIC_VERIFY_BASE_URL` points to the live frontend public verification page (`/verify-certificate`) matching embedded QR URLs (`?reference=...&token=...`).

## Phase C — Live Database Backup, Restoration Drill, & Migration (`V8`–`V15`)

15. **Prepare pre-migration backup**: Execute `mysqldump --single-transaction --routines --triggers` of the live `exposync` schema before stopping or migrating anything.
16. **Verify backup restoration against a disposable MySQL instance**: Restore the dump into a temporary MySQL instance and confirm schema + row counts match the backup source.
17. **Compare baseline live records**: Capture counts and row checksums/samples for `users`, `organizations`, `account_registrations`, `college_*`, and `industry_*` tables prior to applying `V8`–`V15`.
18. **Obtain explicit operator approval**: Do not apply pending migrations or stop/restart the live port `8080` backend until the operator explicitly authorizes the maintenance window.
19. **Apply pending migrations (`V8`–`V15`)**: Start the updated backend JAR against the backed-up MySQL database with Flyway enabled (`migrator` credentials) so `V8` through `V15` apply in sequence without altering `V1`–`V7`.

## Phase D — Live Health, Multi-Portal Acceptance & Completion Update

20. **Verify live health endpoints**: Confirm `GET /api/v1/health` (`status: "UP"`) and `GET /api/v1/health/db` (`status: "UP"`), plus CORS preflight (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`).
21. **Verify Flyway migration history**: Confirm `flyway_schema_history` shows `1` through `15` with `success = 1`.
22. **Verify existing records remain intact**: Re-compare post-migration row contents of `users`, `organizations`, `account_registrations`, `college_student_profiles`, `industry_profiles`, etc. against Step 17 baseline. Confirm zero fabricated paid subscriptions or historical notifications.
23. **Verify all four portals in the browser**: Student (`http://localhost:5173/student`), College (`http://localhost:5173/college`), Industry (`http://localhost:5173/industry`), Platform Admin (`http://localhost:5173/admin`), plus Public certificate verification (`http://localhost:5173/verify-certificate`).
24. **Verify all seven roles**: Exercise least-privilege enforcement across `STUDENT`, `COLLEGE_ADMIN`, `FACULTY_COORDINATOR`, `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR`, and `PLATFORM_ADMIN`.
25. **Execute end-to-end demonstration workflows**: Follow every item in [EXPO_DEMO_CHECKLIST.md](EXPO_DEMO_CHECKLIST.md).
26. **Record actual acceptance evidence**: Save real HTTP/browser verification observations, screenshots, and failed/pending checks in [PROJECT_STATUS.md](PROJECT_STATUS.md).
27. **Update official completion percentage**: Only after genuine live acceptance passes across portals and stages may official verified completion move above **36%**.
