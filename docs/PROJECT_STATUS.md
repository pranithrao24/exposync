# Project status

**Day 1, Stage 1.3 — SUCCESS** · Verified on 8 December 2026.

The foundation includes a root Git repository, a React and TypeScript landing page, a Java 21 Spring Boot health endpoint, development CORS, and a process-local Java 21 setup script. The five-day plan is tracked in [DEVELOPMENT_PLAN.md](DEVELOPMENT_PLAN.md).

| Check | Result |
| --- | --- |
| Java runtime and compiler | Eclipse Temurin 21.0.13.1 |
| Maven Wrapper | Wrapper 3.3.4 launched Apache Maven 3.10.2 under Java 21 |
| Backend tests | 3 passed, including the health payload, allowed origin, and rejected origin |
| Backend package | Built the executable backend/target/exposync-0.1.0.jar |
| Frontend lint | Passed with Oxlint 1.97.0 |
| Frontend production build | Passed with TypeScript 7.0.2 and Vite 8.4.1 |
| HTTP checks | Frontend and health endpoint both returned HTTP 200 |
| Browser integration | Chrome displayed Backend unavailable with the API stopped and Backend connected after the real cross-origin health request returned HTTP 200 |
| Server cleanup | Both temporary processes stopped. Ports 5173 and 8080 had no IPv4 or IPv6 listeners afterward. |
| Git | One repository at the workspace root on main. Project files are untracked and no commits were made. |

Health response from http://localhost:8080/api/v1/health:

```json
{"status":"UP","application":"ExpoSync","version":"0.1.0"}
```

Frontend dependencies include React and React DOM 19.3.1, React Router 8.5.3, Axios 1.22.0, Tailwind CSS and its Vite plugin 4.3.5, and Lucide React 1.89.0. The backend uses Spring Boot 4.2.0 with Web MVC and Validation. The published Maven Central version replaced the unresolved 4.2.0.RELEASE identifier emitted by Initializr.

Mockito emitted a non-blocking warning about dynamically attaching a Java agent. MySQL setup, database migrations, authentication, and portal features are planned for later stages.

## Day 1, Stage 1.4 — PARTIAL

Implementation and isolated verification completed on 8 December 2026. Live MySQL verification is pending. The dedicated ExpoSync schema and credentials were unavailable for this run. No database or account was created or changed.

| Check | Result |
| --- | --- |
| Stage 1.3 checkpoint | c069d78 on main, chore: initialize ExpoSync project foundation |
| Migration | V1__identity_foundation.sql defines users, roles and user_roles and seeds seven role codes |
| Persistence | Spring Data JPA 4.2.0, Hibernate ORM 7.4.15.Final, MySQL Connector/J 9.7.0 and Flyway core and MySQL support 12.11.0 |
| Java and Maven | Temurin 21.0.13.1, Maven Wrapper 3.3.4 and Apache Maven 3.10.2 |
| Backend tests | 9 passed, zero failures, errors or skips. Covers the existing health API, development CORS, isolated readiness, JDBC success and failure behavior, role seeds and Hibernate MySQL mappings. |
| Backend package | Passed, producing backend/target/exposync-0.1.0.jar |
| Frontend | npm run lint and npm run build passed |
| Packaged app | Original health HTTP 200 with development CORS. Database readiness returned HTTP 503 and status DOWN without a database. Temporary process stopped. |
| Live MySQL | Pending private provisioning and verification. No H2 was used. |
| Git hygiene | Local environment files, caches, dependencies and build artifacts are ignored. Stage 1.4 remains uncommitted. |

The MySQL profile uses separate application and Flyway credentials, UTC timestamps, Hibernate schema validation and disabled Open Session in View. Connector/J uses the documented MySQL 8.0-compatible 9.7.0 release through the Spring Boot version property. [Connector/J release notes](https://dev.mysql.com/doc/relnotes/connector-j/en/news-9-7-0.html)

The [database architecture](DATABASE_ARCHITECTURE.md) distinguishes the identity migration from planned entities and documents the booking, attendance and assessment lifecycles. The [MySQL setup guide](MYSQL_SETUP.md) contains the private startup and exact live verification commands.

Non-blocking warnings appeared for optional Flyway repository metadata, Mockito dynamic agent loading and explicit dialect selection in the offline mapping test.

## Day 1, Stage 1.5A — SUCCESS

Verified on 8 December 2026. Dot-sourcing the Java 21 helper ran its JDK search loop in the startup script's scope and overwrote the ExpoSync root with C:\Program Files\Java. The helper did not change the current directory.

The startup script now derives its root from its own location, validates the backend and wrapper before prompting, invokes the Java helper in a separate script scope while retaining process-local Java settings, uses the workspace Maven cache, and cleans up the working directory and credential environment on exit. The MySQL profile still uses private password prompts.

Windows PowerShell 5.1 parsed both scripts and ran the credential-free -Check from the workspace root, docs and backend. Each run resolved the same backend and cache and invoked Apache Maven 3.10.2 with Temurin 21.0.13.1. Temporary fixtures verified missing paths stop before prompting and that wrapper success and failure restore the working directory and environment. All 9 offline backend regression tests passed.

The user confirmed manual authentication for both existing ExpoSync accounts. Application startup against live MySQL remains to be verified with private prompts. No passwords were printed, no database or account was changed, and no commit was made.

## Day 1, Stage 1.5E — SUCCESS

Verified on 8 December 2026. Live MySQL integration and the application account privilege check passed.

| Evidence | Result |
| --- | --- |
| Running services, checked directly | Frontend HTTP 200. Both /api/v1/health and /api/v1/health/db returned HTTP 200 with status UP. Headless Chrome observed a successful cross-origin health request and displayed Backend connected. Existing servers were left running. |
| Live MySQL, reported by the user | Both scoped accounts authenticated. A private read-only MySQL session confirmed migration 1, identity foundation, with success = 1, seven stored roles, and zero users. |
| Migration source and JPA mappings | V1 creates users, roles and user_roles. The JPA table mappings, keys and foreign keys match. The sole seed insert creates seven roles and no default users. This is a statement about migration behavior, independent of the current user count. |
| Live application account grants | The user confirmed SHOW GRANTS for exposync_app returned only global USAGE and SELECT on exposync_db.*, with no write or DDL privileges. The application and Flyway use separate credentials. |
| Startup fix | Credential-free startup check resolved the correct workspace, backend and Maven cache, and ran Maven 3.10.2 under Temurin 21.0.13.1. |
| Backend | 9 tests passed, with zero failures, errors or skips. Executable JAR build passed. |
| Frontend | Lint and production build passed. |
| Git | Reviewed tracked files and eligible changes for credential literals and generated paths. Environment files, caches and build artifacts are ignored. Foundation checkpoint message: feat: establish ExpoSync MySQL database foundation. |

The seven seed roles are STUDENT, COLLEGE_ADMIN, FACULTY_COORDINATOR, INDUSTRY_ADMIN, INDUSTRY_SUPERVISOR, INDUSTRY_MENTOR and PLATFORM_ADMIN.

## Day 1, Stage 1.6 — PARTIAL

Implementation and isolated verification completed on 8 December 2026. Manual acceptance against the existing ExpoSync database remains pending. No Stage 1.6 commit was created.

| Check | Result |
| --- | --- |
| Baseline and grants | Started from checkpoint 754c75d. The user confirmed SELECT, INSERT, UPDATE and DELETE on exposync_db.* for the existing runtime account. The existing database, accounts, grants and V1 migration were preserved. |
| Implementation | Spring Security protects all four portals across the seven roles. Public student, college and industry registration enters verification. JWT access tokens, BCrypt hashing, rotating refresh cookies, replay revocation and logout are implemented. A console-only command provisions platform administrators after operator verification. |
| Automated backend | 24 tests passed, zero failures, errors or skips. The executable Spring Boot JAR build passed. |
| Frontend | Lint and production build passed. A headless Chrome smoke check with API fixtures passed registration, login, session restoration, portal routing and logout. |
| Isolated MySQL | Real MySQL using a disposable loopback instance returned readiness UP and applied V1 and V2. Registration, pending login denial, institution approval, cross-college isolation, portal access, rotation, replay revocation and logout passed. The fixture seeded a synthetic platform administrator directly to exercise the platform portal. |
| Manual acceptance | Apply V2 through the updated backend and exercise the interactive administrator provisioning command and browser flows on the existing ExpoSync instance. See [AUTHENTICATION.md](AUTHENTICATION.md). |

The Windows credential-free startup check passed with Java 21 and the workspace Maven cache. Temporary verification processes were cleaned up. Existing services were left running.

## Day 1, Stage 1.6J — SUCCESS

Final authentication verification completed on 8 December 2026. The Stage 1.6 checkpoint is ready for Stage 1.7.

| Evidence | Result |
| --- | --- |
| Live manual acceptance, reported by the user | Administrator provisioning and address correction, Platform Admin sign-in, session persistence after refresh, logout, and denial of protected access after logout passed. College registration and College Admin sign-in passed. Student registration, same-college approval and post-approval sign-in passed. Platform Admin approval of an industry and Industry Admin sign-in passed. All four portal shells were accessible to the accepted users. |
| Live service checks | The existing frontend, API health and database readiness endpoints returned HTTP 200. Both health endpoints reported UP. Existing services were left running. |
| Backend tests and packaging | 24 tests passed on Temurin 21.0.13.1, with zero failures, errors or skips. Maven packaged the executable JAR. |
| Frontend | Lint and production build passed. |
| Security tests and isolated MySQL | Verified the seven role definitions and portal restrictions, BCrypt behavior, JWT rejection cases, pending-account login denial, cross-college approval isolation, refresh rotation, replay revocation and immediate session revocation at logout. The disposable MySQL instance applied V1 and V2 successfully. |
| Git and migrations | Reviewed the checkpoint files for secrets, password hashes, personal email addresses, local environment files and generated artifacts. V1 matches the foundation checkpoint and the V2 migration was preserved throughout verification. No live data, user accounts or grants were changed during this stage. |

Automated email verification, email delivery, Google OAuth and staff appointment workflows are outside the implemented stage. Faculty coordinator, industry supervisor and industry mentor were verified by authorization tests using fixtures. No live sign-in for those three staff roles was reported.

## Day 1, Stage 1.7A — implementation and isolated verification complete

Verified on 8 December 2026 against the Stage 1.6 checkpoint. The change remains uncommitted pending manual acceptance.

| Check | Result |
| --- | --- |
| Migration | V3 added email_verification_tokens. V1 and V2 match checkpoint c299022. A disposable MySQL instance applied V1 and V2 first, then V3. A preverified administrator retained the same identity, status, verification timestamp and password hash and signed in after V3. |
| Java 21 backend | All 33 tests passed with zero failures, errors or skips. Maven packaged the executable JAR. |
| Frontend | Lint and production build passed. Chrome with synthetic API fixtures verified explicit confirmation, URL fragment removal, invalid links, resend, same-tab link replacement and the approval-pending message. |
| Isolated MySQL and SMTP | Using synthetic accounts and a non-relaying loopback SMTP sink, all three registration flows completed. Verified independent email and institutional approval, generic resend responses, cooldown, hourly and per-source limits, invalid and expired link rejection, account and address binding even after address reassignment, concurrent single use and safe recovery after a simulated SMTP rejection. |
| Live environment | The existing database, migrations, accounts and running services were left untouched. No external email was sent. |

Email delivery defaults to disabled. Mail queue processing is in-memory, and users can request replacement links after the cooldown. Real SMTP setup and manual acceptance are pending separate authorization. See [EMAIL_VERIFICATION.md](EMAIL_VERIFICATION.md).

## Day 1, Stage 1.7B — Gmail configuration prepared

Verified on 8 December 2026. Authenticated Gmail SMTP uses port 587 with required STARTTLS and certificate hostname verification. The dev profile permits the exact localhost verification page over HTTP. SMTP verification links outside dev still require HTTPS.

The Java 21 backend package passed all 42 tests. The Windows PowerShell 5.1 credential-free check passed. A synthetic startup fixture passed the launch gate, private prompts, process-only Gmail configuration and cleanup checks. V1 and V2 match the existing checkpoint. V3 adds the verification token table without updating existing users and was verified in isolated MySQL in Stage 1.7A.

Live V3 deployment, actual Gmail authentication and delivery remain pending authorization. No live migration, credential prompt, external email, server stop or commit was performed. See [Email verification](EMAIL_VERIFICATION.md) for the guarded manual launch.

## Day 1, Stage 1.7D — verification transport fix

Verified on 9 December 2026. The user confirmed the failing page origin was `http://localhost:5173` and the verification request failed with `net::ERR_FAILED`.

| Check | Result |
| --- | --- |
| Root cause | The frontend called `http://localhost:8080/api/v1`, while the dev backend listens only on `127.0.0.1:8080`. The user's browser reported a network failure. Routing through Vite to the explicit IPv4 listener removes this address-family ambiguity. |
| Fix | The frontend now defaults to same-origin `/api/v1`; Vite proxies that prefix to `http://127.0.0.1:8080`. This keeps browser requests and the refresh cookie on the frontend's localhost origin. Dev CORS also permits the exact IPv6 loopback origin, with no wildcard. Network and server errors now have clearer, non-enumerating messages. |
| Browser workflow | With synthetic tokens, browser automation confirmed fragment extraction before URL cleanup and `POST` JSON `{ "token": ... }` via same-origin `/api/v1/auth/email/verify` from both `localhost` and `[::1]`. Both reached the backend and returned the expected HTTP 400 for an unknown token. A mocked HTTP 204 displayed the verified state and the separate approval message. |
| Token behavior | Isolated backend tests verify SHA-256 digest lookup, successful email-only update, replay/expiry/invalidation rejection, and resend invalidation. They do not use a live account or database. |
| Verification tests | All 44 backend tests passed. Frontend lint and production build passed. |
| Live database and migration | `/api/v1/health/db` returned UP. The MySQL CLI is installed, but the passwordless read-only query was denied; V3 history remains unverified because no authorized database credential was available. No credentials were requested or inspected. |
| Live data/processes | No live token or user record was read or modified, and no Gmail mail was sent. The existing backend process was not stopped; Vite reloaded its config without replacing the process. |

The separate CORS failure for direct requests from `http://[::1]:5173` was also reproduced and is covered by the exact-origin CORS fix. The real verification token was not inspected or replayed; a live database-backed confirmation remains unverified. See [Email verification](EMAIL_VERIFICATION.md).

## Day 1, Stage 1.7D — college student approval queue investigation — BLOCKED

Source and isolated regression checks completed on 9 December 2026. The reported live student is not yet cleared for manual approval because the required account and college association could not be verified.

| Evidence | Result |
| --- | --- |
| Reported manual observations | The user reported successful email verification, correct login rejection before college approval, successful College Admin login, and an empty pending-student section. These observations were not independently reproduced against the live account. |
| Queue workflow | Registration associates a student with the selected verified college. Email verification updates only `email_verified_at`. The queue requires the reviewer's verified college, a student registration for that same organization, an unapproved registration, `PENDING_VERIFICATION` account status, a verified email, and the STUDENT role. Approval repeats these constraints in its update. Source review found no queue or cross-college isolation defect. |
| Frontend and security | The frontend queue uses the authenticated `authorized` helper and same-origin `/api/v1` proxy. Student queue routes require College Admin or Faculty Coordinator authority. The API is stateless with CSRF disabled; the proxy removes direct-browser CORS from this request. A route/API health check cannot establish a particular user's authorization or data. |
| Services | `localhost` and `[::1]` served `/verify-email` with HTTP 200; `127.0.0.1:5173` was not listening. Vite-proxied health and DB readiness both returned HTTP 200 / UP. Direct API health and DB readiness also returned HTTP 200 / UP. |
| Database and V3 | The V3 migration source file exists, but live `flyway_schema_history` and student/reviewer records were not inspected. The available MySQL client did not have an authorized read-only login. DB readiness UP proves connectivity only. No account data or migration was changed. |
| Tests | New isolated controller tests cover queue filters, organization scoping, approval predicates and rejection when an approval update matches no student. Full backend tests passed. Frontend lint and production build passed. No combined live or disposable-database registration-to-login run was performed in this investigation. |
| Finding and blocker | The source implementation is consistent with the expected lifecycle, so no production fix was justified. The actual cause of this student's absence cannot be confirmed without checking the student's status, `email_verified_at`, registration organization, reviewer organization and V3 history using authorized read-only access. |

No manual approval, college reassociation, database write, migration, server stop, commit or push was performed. Keep the student pending until their account and college association are verified. See [AUTHENTICATION.md](AUTHENTICATION.md#student-approval-queue-investigation) for the investigated workflow and remaining checks.

### Later operator confirmation

The user subsequently reported successful receipt of a real Gmail verification message, successful email verification, V1–V3 migration verification, and the student's later approval and successful login. This confirmation supersedes the earlier lack of live verification evidence, but does not establish when the approval took place or why the queue was empty during the earlier test. No live database records were changed during the Google Sign-In implementation.

## Day 1, Stage 1.8 — Google Sign-In implementation

Backend and frontend implementation plus isolated automated checks completed on 9 December 2026. Google Cloud credentials were not configured, no production service was restarted, and real Google authentication has not been tested.

| Area | Result |
| --- | --- |
| Backend | Conditional Spring Security OpenID Connect authorization-code flow, Google identity validation, student/college/industry registration, password-confirmed account linking, and integration with existing JWT and refresh-session handling. |
| Security | Session-bound state, nonce, S256 PKCE, one-time server-side flow intent, issuer/audience/`azp`/expiry/signature/email-verification checks, stable Google subject association, no email-based auto-link, and active-institution checks before portal access. No access token is placed in a redirect URL. |
| Database | V1 already defines a unique `users.google_subject`. No V4 migration is needed; V1–V3 were reported by the user as applied. |
| Frontend | Google login and registration entry points, registration details and role selection, callback result states, role-based portal routing, and account linking. Google buttons are disabled when credentials are absent or the configured browser origin differs. |
| Configuration | `scripts/start-backend-mysql.ps1 -Google` prompts for the Google client ID and privately for the client secret. Values are process-local and restored on exit. Gmail configuration can be combined with `-Google` using its existing explicit live-email authorization switch. |
| Automated verification | Focused Google OAuth tests passed; the complete Maven test/package command passed; frontend lint and production build passed. Browser automation with mocked API responses verified the login initiation request, industry registration payload, refresh-cookie callback handling, and student portal redirect. |
| Manual verification pending | Create/configure the Google OAuth web client, enter credentials privately, and run the real login, registration, and account-linking checks in [GOOGLE_AUTHENTICATION.md](GOOGLE_AUTHENTICATION.md). Real Google authentication is not claimed complete. |

## Stage 1.7F — Authentication checkpoint

Verified on 10 December 2026. The Platform Admin dashboard can build on the protected admin portal and existing approval API. Dashboard development has not started.

| Evidence | Result |
| --- | --- |
| Account linking UI | Login, refresh, and `/api/v1/auth/me` return `googleLinked` and `passwordAvailable` booleans. Linked accounts show **Google account connected**. The password form appears only for an explicitly unlinked account with password authentication available. |
| Backend regression | 69 tests passed with zero failures, errors or skips on Java 21. Maven packaged the executable JAR. The suite covers all seven roles and protected portals, JWT validation, OAuth state, nonce, signature and PKCE, public registration role restrictions, password reauthentication, inactive Google account denial, revoked and duplicate linking attempts, and result-only OAuth redirects. |
| Disposable MySQL and packaged API | V1–V3 applied successfully. Password sign-in and the four-portal access matrix passed for all seven roles. Confirmed safe account metadata, rejection of pending, suspended and disabled accounts, registration and institution approval gates, cross-college queue and approval restrictions, email token expiry and single use, refresh rotation, replay revocation and logout invalidation. Fixtures used a separate MySQL instance and email delivery was disabled. |
| Frontend | Lint and production build passed. Six isolated Chrome scenarios passed, covering linked password accounts, return after linking, Google-only sign-in, eligible password submission, accounts without a password, and older responses without the flags. Browser fixtures intercepted API and OAuth navigation. |
| Running services | The Vite proxy returned HTTP 200 for app health, database readiness and Google configuration. Google reported enabled. Existing services were left running. No live records or migrations were changed, and no external mail was sent. |
| Operator-reported live acceptance | V1–V3 migration verification, Gmail delivery and email confirmation, Google account linking, student Google registration, login denial before institutional approval, and Student portal access after the requested approval workflow. The checkpoint has no direct evidence of the exact live approval request, who approved it, when it occurred, or the sign-in exchange that opened the portal. |
| Remaining live acceptance | After an approved deployment, verify the new portal UI with linked password and Google-only accounts. Live staff sign-ins, Google college and industry registration through approval, a clean linked-password-account Google sign-in, and live negative linking and refresh-replay cases remain outside this checkpoint's directly observed evidence. |
