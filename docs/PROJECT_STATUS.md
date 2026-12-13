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

## Stage 2.1 — Platform Admin dashboard

Implemented on 10 December 2026. This stage corresponds to the project plan's estimated move from 24% to 26%. The College dashboard has not started.

| Area | Result |
| --- | --- |
| Dashboard | Responsive administration layout, database-backed overview, paginated directories, verification requests, evidence review, user controls, audit logs and account settings. |
| Database | V4 adds organization rejection and suspension timestamps, private verification image storage and administrative audit events. The disposable V3-to-V4 upgrade preserved previously approved institutions and created no historical evidence or audit records. V1–V3 were left intact. |
| Backend and API | 73 tests passed on Java 21 and Maven packaged the JAR. Disposable MySQL verified authorization, cross-college isolation, private download scoping, upload validation, search and pagination, approval and rejection, transaction rollback, concurrent approval, institution suspension and reactivation, email token single use, refresh rotation, replay revocation and logout. |
| Frontend and linking regression | Lint and production build passed. All six isolated Google linking scenarios passed. |
| Live acceptance | V4 still requires an approved deployment. Existing MySQL records and running services were left untouched, and no external email was sent. Real Gmail and Google flows were not rerun for this stage. |

See [Platform Admin dashboard](PLATFORM_ADMIN.md) for supported endpoints, image evidence limits and manual acceptance. PDF, evidence replacement and applicant resubmission after rejection are outside this stage.

### Stage 2.1 verification follow-up

Verified on 10 December 2026 from the working tree based on authentication checkpoint `464046d`. The dashboard covers the overview, organization and user directories, student directory, evidence review, organization and account decisions, audit logs and account settings. Prompt 018 was unavailable in the ExpoSync workspace and Git history checked, so completeness against its acceptance criteria remains open.

| Check | Result |
| --- | --- |
| V3 to V4 upgrade | Passed on a disposable MySQL 8.0 instance with a DML-only runtime account and a separate scoped Flyway account using the documented migration privileges. Flyway recorded V1–V4 successfully. The fixture preserved the legacy organization and role rows, left new review timestamps null, and created no historical evidence or audit entries. V1–V3 match the authentication checkpoint. |
| Backend and security | All 73 tests passed and Maven packaged the Java 21 backend. The isolated API suite passed authorization, cross-college isolation, upload and download scoping, verification decisions, transaction rollback, suspension, session controls and concurrent administrator protection. |
| Frontend and browser | Lint and production build passed. Chrome exercised the built dashboard with the isolated API, including sign-in, search, evidence download and review, approval, account changes, audit, responsive navigation and sign-out. Six Google linking fixture scenarios also passed. |
| Deployment | Pending operator approval. V4 adds columns, an index and two tables without updating existing records. MySQL commits individual DDL statements, so an interrupted migration can leave partial schema changes. Take a verified pre-deployment backup and inspect schema and Flyway history on failure before any retry. The old application lacks organization suspension enforcement, which makes a binary-only rollback unsafe after administrators start using that control. |

The running backend, live schema and live records were untouched. Live Google sign-in and Gmail delivery were outside this follow-up. The only working-tree edits for this follow-up are this entry and the stronger disposable migration checks.

### Stage 2.1 Prompt 021 — final local verification

Verified on 10 December 2026 against the current dirty working tree. All technical checks possible without operator authorization passed. The result is **ready for live test**, not platform-admin prototype complete. The current working tree already contained substantial staged, unstaged and untracked work; those changes were preserved. No Git checkpoint was created.

| Check | Result |
| --- | --- |
| Backend | Java 21 `mvnw package` passed all 76 tests (zero failures, errors or skips) and produced the executable JAR. This exceeds the earlier 73-test report because the current working tree includes additional tests. |
| Frontend | Oxlint and TypeScript/Vite production build passed. Oxlint reports three existing auth-page warnings: one effect/state warning and two fast-refresh warnings. |
| Disposable MySQL/API | The isolated acceptance harness applied V1–V5 on its own MySQL instance and passed authorization, admin statistics/directories, organization approval/rejection, evidence review/download, account and organization controls, audit checks, session revocation, student/college approval isolation, and concurrent administrator protection. |
| Backup/restore | The harness created a V4 synthetic dump, restored it into a separate disposable schema, and verified existing fixture rows and Flyway history before continuing through V5. No backup of live data was created. |
| Browser | Chrome against the built frontend and isolated API passed admin login, overview, organization search, evidence download/review, approval, account suspend/reactivate, audit, Google linked-state display, responsive navigation, sign-out and protected-route rejection. |
| Existing services/live database | Existing local services remained responsive. No existing backend was stopped, no live record or migration was changed, and no external email or live Google flow was exercised. Live migration history and live admin acceptance remain unverified. |

#### Migration and release gate

V4 was reused, not edited. V5 was already present as untracked working-tree content before this verification and introduces application revisions and evidence media type; the current admin queries depend on its columns. Therefore the current working tree requires both V4 and V5, even though V5's applicant-resubmission behavior is outside the required Stage 2.1 scope. The disposable chain and restore were verified, but the live V4/V5 status is not known. The last report said V4 deployment was pending. Do not start the current admin API on a V4-only live schema.

The live release gate was satisfied: the operator inspected Flyway history, confirmed backup restoration, approved V4/V5 and the service window, and completed the live checklist in [Stage 2.1 acceptance](acceptance/STAGE_2_1_PLATFORM_ADMIN.md). Checkpoint `4c6029e` was created after acceptance. No College dashboard work starts before this stage's acceptance.

Deferred items: advanced PDF inspection, complex evidence versioning, rejected-application resubmission as a required feature, enterprise analytics, production deployment infrastructure, and the future College dashboard and exposure workflows. Basic evidence file validation and human document review are not official-record verification.

### Stage 2.1 live activation — ACCEPTED

Live acceptance completed on 10 December 2026 after explicit operator approval. The operator supplied non-secret Flyway output confirming V1, V2, V3, V4 and V5 all succeeded. The operator also confirmed that the protected live backup restored to a separate disposable schema and that source/restored migration history plus users, organizations and roles counts matched.

| Live check | Result |
| --- | --- |
| Backend and database | The existing backend was stopped only after approval and restarted on port 8080 using the existing Java 21 startup script. Backend health and MySQL readiness returned HTTP 200. Frontend and MySQL remained running. |
| Google OAuth | `GET /api/v1/auth/google/status` returned HTTP 200 with `enabled: true`. This confirms configured availability, not a separate interactive Google sign-in test. |
| Authorization | Unauthenticated `GET /api/v1/admin/overview` returned HTTP 401. |
| Admin browser acceptance, operator-confirmed | Existing Platform Admin login succeeded; dashboard statistics reconciled with the college, industry, student and user directories; previously approved organizations remained approved; verification and audit checks passed using designated test records only; navigation and sign-out passed and the signed-out protected route was rejected. |
| Data and email | No legitimate records were used for decisions. No claim is made that an external email was sent. Gmail and Google configuration remained enabled. |

Local checkpoint `4c6029e` was created after this acceptance from the already-staged Platform Admin implementation. Other pre-existing staged, unstaged and untracked work was preserved and is not included. No push was made.

## Stage 2.2 — College dashboard — complete

Live acceptance completed on 10 December 2026 after explicit approval for the protected backup, backend restart and V6 migration. **Result: `COLLEGE_DASHBOARD_PROTOTYPE_COMPLETE`. Verified project completion is 31%; 69% remains.** Stage 2.3 Industry Dashboard implementation follows; its isolated acceptance is complete, but live activation and acceptance remain pending.

| Area | Result |
|---|---|
| Migration and data preservation | Operator-supplied read-only Flyway output confirmed V1–V6 successful. A fresh protected backup restored successfully to a separate disposable database; migration history and representative user, organization, role, registration and approval counts matched. Existing approved organizations and account records were preserved. |
| Live services | Java 21 backend `/api/v1/health`, frontend API proxy health and MySQL readiness/listener returned healthy results. Google OAuth status remained enabled. Actuator health URLs return 401 without authorization; the application health endpoint is available and returned 200. |
| College overview | Live College Admin login succeeded. Overview showed 0 departments, 3 registered students, 3 verified students, 0 pending verification requests and 0 active faculty coordinators. No recent college activity was recorded. |
| Profile and departments | College profile displayed Verified status and kept institution identity read-only. The departments page loaded its empty state. Profile updates and department mutations were not performed against live data; these flows passed isolated acceptance. |
| Faculty coordinators | The coordinator page loaded with no coordinators or pending invitations. Invitation was not submitted and no email was sent. Department assignment and invitation acceptance passed isolated acceptance. |
| Students and verification | The directory showed 3 active, approved, unassigned students with search and status/department filters. The verification queue was empty. No live student records or decisions were changed; approval, rejection, history and tenant-isolation flows passed isolated acceptance. |
| Account and access | Account settings displayed the existing account; Google linking was not connected and no linking action was taken. Navigation across all College sections worked. Sign-out returned to `/login`; the operator confirmed a signed-out request to `/portals/college` redirected to login without displaying College data. |
| Regression and automated checks | Existing Platform Admin live acceptance was reused from Stage 2.1. Java 21 package passed all 78 backend tests; isolated MySQL/API and Chrome acceptance passed; frontend lint and production build passed. Three existing auth-page lint warnings remain. |
| Live data and email | No live organization or student decisions, profile edits, department changes or coordinator invitations were made. No real email was sent. |

Two defects found during isolated acceptance were fixed: student approval now accepts the nonzero affected-row result from MySQL's multi-table update, and College Profile/Department row mappings use aliases matching their DTO fields. Chrome acceptance also restores desktop navigation before College Admin checks; mobile navigation remains covered by isolated browser acceptance.

See [College dashboard](COLLEGE_DASHBOARD.md) for functionality and API paths, and [Stage 2.2 acceptance](acceptance/STAGE_2_2_COLLEGE_DASHBOARD.md) for the full criteria and live evidence.

Deferred integrations remain industrial opportunities, participation requests, bookings, attendance, certificates and other exposure workflows. Advanced enterprise analytics and production deployment are also outside this prototype stage. Do not present these as implemented.

## Stage 2.3 — Industry dashboard — complete

Live acceptance completed on 11 December 2026 after an operator-approved backend restart (`PID 17500`) loaded commit `929ef95` (`PUT`/`PATCH` development CORS) alongside the previously verified live V7 migration. **Result: `INDUSTRY_DASHBOARD_PROTOTYPE_COMPLETE`. Verified project completion is 36%; 64% remains.**

| Area | Result |
|---|---|
| Industry portal | Industry Admin overview, profile, staff and account settings; navigation and sign-out. |
| Staff | Supervisors and mentors can be invited; authorized Industry Admins can search, filter, activate/deactivate staff, and revoke invitations. Existing and new invitees use the secure acceptance flow. |
| Scope and permissions | Data access is scoped to the caller's verified Industry; supervisor/mentor capabilities require an active Industry membership. Cross-Industry and unauthorized access checks passed. |
| Persistence and audit | V7 profile, membership, invitation and audit schema/backfill passed disposable MySQL checks; profile and staff lifecycle changes were persisted and audited. |
| Email and credentials | Invitation acceptance passed with the isolated mail sink. No external email was sent and no default password or credential was exposed. |
| Regression | Existing Platform Admin and College browser/API checks passed in the isolated acceptance harness; Java 21 backend suite passed **81 tests** (`0` failures, `0` errors, `0` skipped) including `PUT`/`PATCH` CORS preflight tests. |
| Live database migration and preservation | Operator-confirmed V1–V7 history is successful. All 36 post-migration source aggregates exactly match the protected backup restored to the disposable instance. V7 reports 1 Industry profile for 1 Industry organization, 0 missing profiles, 0 Industry staff, 0 invitations and 0 Industry audit events. |
| Live service and CORS verification | On 11 December, backend `/api/v1/health`, `/api/v1/health/db`, Vite proxy `/api/v1/health/db`, and `/api/v1/auth/google/status` returned HTTP 200 (`enabled: true` for `http://localhost:5173`). Live `OPTIONS` CORS preflight for `GET`, `POST`, `PUT`, and `PATCH` on `/api/v1/industry/profile` returned HTTP 200 with `Access-Control-Allow-Credentials: true`. Unauthenticated `/api/v1/auth/me` and `/portals/industry` returned 401 / redirected to `/login`. |
| Live browser acceptance (operator manual observations) | In the operator's authenticated browser session: Industry name `edunet private limited`, account name `edunet`, role `Industry Admin`, verification status `Verified`, active supervisors `0`, active mentors `0`, pending invitations `0`, recent industry activity `No activity recorded`. Industry Profile, Supervisors & Mentors, and Account Settings loaded successfully. Accessing Admin and College portals redirected to Industry Dashboard. Sign-out redirected to `/login`, and accessing Industry Dashboard after sign-out redirected to `/login`. *(The isolated browser subagent uses a separate cookie jar and stayed at `/login` on `401` refresh.)* |
| Untested live operations | No live profile edits, staff invitations, staff status changes, or external emails were submitted; separate live Platform Admin, College, and Student sign-ins were not re-run in this session (reused from Stage 2.1/2.2 and isolated regression checks). |

See [Industry dashboard](INDUSTRY_DASHBOARD.md) and [Stage 2.3 acceptance](acceptance/STAGE_2_3_INDUSTRY_DASHBOARD.md). With Stage 2.3 complete, Student Dashboard backend development (`Stage 2.4`) proceeds on `feature/backend`.

## Stage 2.4 — Student dashboard backend (in progress)

Implemented the initial Student Dashboard backend endpoints on `feature/backend`:
- `GET /api/v1/student/overview` and `GET /api/v1/student/profile` ([StudentController.java](../backend/src/main/java/com/exposync/student/StudentController.java), [StudentService.java](../backend/src/main/java/com/exposync/student/StudentService.java), [StudentModels.java](../backend/src/main/java/com/exposync/student/StudentModels.java), [StudentOperations.java](../backend/src/main/java/com/exposync/student/StudentOperations.java)).
- Enforced strict `STUDENT` role access in [SecurityConfiguration.java](../backend/src/main/java/com/exposync/security/SecurityConfiguration.java) and self-only, active, college-verified isolation in `StudentService` using existing tables (`users`, `user_roles`, `roles`, `account_registrations`, `organizations`, `college_student_profiles`, `college_departments`, `college_student_verification_reviews`).
- Documented the API contract for Developer 2 in [STUDENT_API_CONTRACT.md](STUDENT_API_CONTRACT.md). Exposure counters (`totalBookings`, `completedExposures`, `certificatesEarned`, `activeProjects`), `emergencyContact`, and `safetyConsent` remain `null` until their respective backend stages are implemented.
- **Backend tests:** Full Maven suite passed **93 tests** (`0` failures, `0` errors, `0` skipped), including 12 new Student security, controller, and service tests (`AuthSecurityTests`, `StudentControllerTests`, `StudentServiceTests`). Live Student portal verification remains pending backend restart/reload and frontend service wiring on `feature/frontend`.

## Phase 2 - Opportunity and Exposure Session Management

### Backend implementation status

- Industry Opportunity management implemented.
- Exposure Session scheduling and management implemented.
- Student and College published opportunity discovery implemented.
- Pricing, capacity, location and date validation implemented.
- Industry ownership and role-based access restrictions implemented.
- Flyway V8 migration adds industry_opportunities and exposure_sessions.
- 14 API endpoints implemented and functionally verified.

### Verification evidence

- Maven automated tests: 119 passed, zero failures.
- Backend JAR packaging: successful.
- Disposable MySQL V7 backup and restoration: passed.
- Isolated Flyway V8 migration: passed.
- Existing database record-count preservation: passed.
- Student overview and profile APIs: passed in isolation.
- Opportunity creation and updates: passed.
- Session creation, updates and validation: passed.
- Student and College discovery: passed.
- Cross-industry isolation and archival restrictions: passed.

### Documentation and reproducibility

- API contract: docs/OPPORTUNITY_API_CONTRACT.md
- Isolated verification: scripts/verify_v8_opportunities.py
- Development branch: feature/backend

### Pending acceptance

- Live database V8 migration and backend restart.
- Frontend integration and browser acceptance.
- Live Google-authenticated Student portal verification.
- Record-content preservation beyond the verified record counts.

Phase 2 backend implementation and isolated verification are complete.
Full integrated acceptance remains pending.
The existing overall project completion percentage is unchanged.

## Phase 3 - Booking and Approval Management (Isolated Backend)

### Stage-gating authorization

- Operator-approved limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 3 isolated backend development and verification while Stage 2.4 and Phase 2 live acceptance remain pending.
- Live backend restart, live V8/V9 database migration, and frontend edits were withheld under this authorization.

### Backend implementation status

- Participation requests (`SUBMITTED`, `UNDER_REVIEW`, `NOMINATED`, `APPROVED`, `REJECTED`, `WITHDRAWN`) implemented without seat reservation and with active-request deduplication.
- College-only booking creation (`DRAFT`, `REQUESTED`) and group participant rosters implemented in strict compliance with `AGENTS.md` Rule 3 (**Only colleges can create industrial bookings**).
- Industry booking confirmation (`FREE -> CONFIRMED`), paid approval gate (`PAID -> APPROVED` with `paymentStatus = PENDING` pending future payment phase), rejection, and Student/College/Industry cancellation implemented with status history tracking (`booking_status_history`).
- Transactional seat reservation/release (`READ_COMMITTED` + `FOR UPDATE`), single-release protection (`seats_reserved`), and active `(session_id, student_user_id)` uniqueness implemented.
- Flyway `V9__booking_and_approval_management.sql` adds `participation_requests`, `bookings`, `booking_participants`, and `booking_status_history`.
- 23 API endpoints implemented across `/api/v1/student`, `/api/v1/college`, and `/api/v1/industry`.
- Role-based authorization, `FACULTY_COORDINATOR` department isolation, and cross-student/college/industry data isolation enforced.

### Verification evidence

- Maven automated tests: 144 passed (`0` failures, `0` errors, `0` skipped).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`): successful.
- Disposable MySQL V8 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V9 migration and existing record-content preservation: passed.
- Student participation lifecycle, college-nomination gating, deduplication, withdrawal/re-submission, and zero seat consumption: passed.
- Draft submission, `approvedParticipationRequestId` binding checks, group booking, active participant deduplication, and `FULL` / `OPEN` transitions: passed.
- `FREE` booking confirmation, `PAID` pricing snapshot (`APPROVED` + `PENDING`), and single-release cancellation/rejection: passed.
- Student group-participant privacy, cross-student, cross-college, cross-industry, supervisor/mentor write restriction, and coordinator department isolation: passed.
- Concurrent booking race test (5 simultaneous requests against capacity-2 session): passed (`201` x 2, `409` x 3, `booked_count = 2/2`).

### Documentation and reproducibility

- API contract: `docs/BOOKING_API_CONTRACT.md`
- Isolated verification: `scripts/verify_v9_bookings.py`
- Development branch: `feature/backend` (committed at `425a409`)

### Pending acceptance

- Live database V8, V9, and V10 migrations (requiring separate operator approval and live DB backup/restoration verification) and backend restart.
- Frontend integration and browser acceptance for Stage 2.4, Phase 2, Phase 3, and Phase 4.
- Live Google-authenticated Student portal verification.

## Phase 4 - Payment Management (Isolated Backend)

### Stage-gating authorization

- Operator-approved limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 4 isolated backend development and verification while Stage 2.4 and Phase 2/Phase 3 live acceptance remain pending.
- Live backend restart, live V8/V9/V10 database migrations, real-money charges, and frontend edits were withheld under this authorization.

### Backend implementation status

- Razorpay Test Mode provider integration (`RazorpayProperties`, `PaymentProvider`, `RazorpayPaymentProvider`) enforces `rzp_test_*` keys via environment variables (`EXPOSYNC_RAZORPAY_KEY_ID`, `EXPOSYNC_RAZORPAY_KEY_SECRET`, `EXPOSYNC_RAZORPAY_WEBHOOK_SECRET`, optional `EXPOSYNC_RAZORPAY_API_BASE_URL`), constant-time HMAC-SHA256 checkout/webhook verification, and integer minor-unit (`amount_minor`) verification against stored booking fee snapshots.
- Transactional payment workflows (`PaymentService`) enforce `COLLEGE_ADMIN`-only initiation/verification/failure/retry, department-scoped `FACULTY_COORDINATOR` read-only access, Industry read-only summaries, Student read-only personal payment status with sensitive provider references redacted, `FREE`/unapproved rejection, active-booking locking (`uq_payment_active_booking`), retry attempts (`FAILED -> INITIATED`), unchanged session seat counts upon settlement (`APPROVED -> CONFIRMED`), and cancellation-vs-payment reconciliation (`reconciliation_required = TRUE`).
- Flyway `V10__payment_management.sql` adds `payment_transactions`, `payment_attempts`, and `payment_webhook_events`.
- 13 API endpoints implemented across `/api/v1/college`, `/api/v1/industry`, `/api/v1/student`, and `POST /api/v1/payments/webhooks/razorpay`.

### Verification evidence

- Maven automated tests: 168 passed (`0` failures, `0` errors, `0` skipped).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`): successful.
- Disposable MySQL V9 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V10 migration and existing V9 record-content preservation: passed.
- `FREE`/unapproved eligibility guards, `COLLEGE_ADMIN` vs `FACULTY_COORDINATOR` authorization, and concurrent initiation lock (`201` x 1, `409` x 1): passed.
- Provider order-status check blocking failure/retry over authorized orders (`409`), failure and retry attempt #2 creation, tampered HMAC/amount rejection, concurrent verification (`200` x 2), `CONFIRMED` settlement without seat double-counting, Industry reads, Student redaction/isolation, and webhook raw-byte HMAC + deduplication + cancellation & late duplicate-attempt reconciliation: passed against an isolated loopback Razorpay Test Mode stub.
- Actual external Razorpay Test Mode sandbox verification: pending valid operator Razorpay test credentials (`EXPOSYNC_RAZORPAY_*` currently unset in the workspace environment).

### Documentation and reproducibility

- API contract: `docs/PAYMENT_API_CONTRACT.md`
- Isolated verification: `scripts/verify_v10_payments.py`
- Development branch: `feature/backend` (committed at `04c9232`)

## Phase 5 - Attendance and QR Verification (Isolated Backend)

### Stage-gating authorization

- Operator-approved limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 5 isolated backend development and verification while Stage 2.4 and Phase 2–4 live acceptance remain pending.
- Live backend restart, live V8/V9/V10/V11 database migrations, and frontend edits were withheld under this authorization.

### Backend implementation status

- Preserved established lifecycle statuses (`EXPECTED`, `CHECKED_IN`, `CHECKED_OUT`, `VERIFIED`, `ABSENT`) and methods (`SESSION_QR`, `PARTICIPANT_QR`, `MANUAL`).
- Cryptographically random opaque QR tokens (`AttendanceQrTokenService`, 32-byte `SecureRandom`, default 300s / configurable `[60..3600]s` TTL via `EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS`) persisted exclusively as SHA-256 digests (`uq_attendance_qr_digest`) with bounded session timing windows (`EXPOSYNC_ATTENDANCE_EARLY_OPEN_MINUTES=30`, `EXPOSYNC_ATTENDANCE_LATE_CLOSE_MINUTES=60`).
- Dual QR flows (`SESSION_QR` student submit with JWT-derived identity + `PARTICIPANT_QR` read-only `GET` metadata / `POST` issuance & industry scan verify, all with `Cache-Control: no-store`), attendance window lifecycle (`OPEN`, `CLOSED`, `FINALIZED`), audited manual marking/corrections (`attendance_audit_events` with student-side actor redaction), finalization guards (blocking premature finalization and sessions with unresolved `REQUESTED`/`APPROVED` bookings; preserving incomplete `CHECKED_IN` participants with `FINALIZATION_INCOMPLETE_CHECKIN` rather than auto-verifying; transitioning eligible `CONFIRMED -> COMPLETED` and `exposure_sessions.state -> COMPLETED` with seats & payment records untouched), and read-only college/department monitoring.
- Flyway `V11__attendance_and_qr_verification.sql` adds `attendance_windows`, `attendance_qr_tokens`, `attendance_records`, and `attendance_audit_events`.
- 19 API endpoints implemented across `/api/v1/student`, `/api/v1/college`, and `/api/v1/industry`.

### Verification evidence

- Maven automated tests: 191 passed (`0` failures, `0` errors, `0` skipped).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`): successful.
- Disposable MySQL V10 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V11 migration and V10 record-content preservation: passed.
- Confirmed `FREE` and settled `PAID` booking eligibility vs unsettled `PAID` rejection, `INDUSTRY_MENTOR` read-only / `INDUSTRY_SUPERVISOR` verify+manual / `INDUSTRY_ADMIN` finalization boundaries, and `FACULTY_COORDINATOR` department isolation: passed.
- `SESSION_QR` and `PARTICIPANT_QR` issuance (`POST` vs read-only `GET`), cross-type token rejection (`400`), check-out before check-in rejection (`409`), session timing bounds & premature/unresolved finalization guards (`409`), SHA-256 digest-only DB storage, regeneration revocation, 2-thread concurrent check-in deduplication (`200` x 1, `409` x 1), expiry rejection, student privacy (`404`) & redacted audit actor labels, incomplete `CHECKED_IN` preservation, manual audit history, window closure, and finalization completion: passed.

### Documentation and reproducibility

- API contract: `docs/ATTENDANCE_API_CONTRACT.md`
- Isolated verification: `scripts/verify_v11_attendance.py`
- Development branch: `feature/backend` (committed at `dcd3b49`)

## Phase 6 - Assessments and Feedback (Isolated Backend)

### Stage-gating authorization

- Operator-approved limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 6 isolated backend development and verification while Stage 2.4 and Phase 2–5 live acceptance remain pending.
- Live backend restart, live V8–V12 database migrations, and frontend edits were withheld under this authorization.

### Backend implementation status

- Implemented full College-reviewed Assessment and Mentor Feedback lifecycle (`DRAFT`, `SUBMITTED`, `COLLEGE_REVIEW`, `APPROVED`, `RETURNED`, `REJECTED`, `PUBLISHED`) in `com.exposync.assessment` aligned with `AGENTS.md` Rule 10 and `DATABASE_ARCHITECTURE.md`.
- Enforced `AttendanceStatus.VERIFIED` and settled booking eligibility across creation/updates/submission/publication, plus finalized session attendance (`AttendanceWindowStatus.FINALIZED`) and prior College `APPROVED` review before `INDUSTRY_ADMIN` publication (`PUBLISHED`).
- Enforced server-side scoring across 6 standard 1–5 integer criteria (`totalScore`, `overallScore`, `overallPercentage`, `grade`), catalog-backed skill ratings (`1..5`), session-level mentor assignments (`session_mentor_assignments`), versioned revisions upon `RETURNED` feedback (`uq_assessment_current_participant`), redacted `internalNotes`, and immutable audit trails (`assessment_audit_events`).
- Flyway `V12__assessment_and_feedback.sql` adds `skills` (seeded), `session_mentor_assignments`, `assessments`, `assessment_criterion_scores`, `assessment_skill_ratings`, `assessment_reviews`, and `assessment_audit_events`.
- 21 primary API endpoints (22 route mappings including `/publish` alias `/finalize`; 13 Industry, 5 College, 3 Student) implemented across `/api/v1/industry`, `/api/v1/college`, and `/api/v1/student`.

### Verification evidence

- Maven automated tests: 213 passed (`0` failures, `0` errors, `0` skipped).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`): successful.
- Disposable MySQL V11 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V12 migration and V11 record-content preservation: passed.
- Mentor assignment scoping & immediate removal (`403` unassigned/removed), `CHECKED_IN`/`ABSENT`/unpaid rejections (`409`), score validation & rounding boundaries (`400`), 2-thread concurrent creation & revision locks (`201` x 1, `409` x 1), server score calculation, `DRAFT` invisibility (`404`), `SUBMITTED -> RETURNED -> v2 revision -> APPROVED -> PUBLISHED` workflow, `REJECTED` terminal immutability (`409`), role-gated `INDUSTRY_ADMIN` publish (`403` mentor/supervisor), unfinalized attendance block (`409`), Faculty Coordinator department isolation (`404`), and Student privacy/verified skills (`404`): passed.

### Documentation and reproducibility

- API contract: `docs/ASSESSMENT_API_CONTRACT.md`
- Isolated verification: `scripts/verify_v12_assessments.py`
- Development branch: `feature/backend` (committed at `4c8997a`)

## Phase 7 - Exposure Passports and Certificates (Isolated Backend)

### Stage-gating authorization

- Operator-approved limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 7 isolated backend development and verification while Stage 2.4 and Phase 2–6 live acceptance remain pending.
- Live backend restart, live `V8`–`V13` database migrations, and frontend edits were withheld under this authorization.

### Backend implementation status

- Implemented database-backed **Exposure Passports** (`com.exposync.passport`) and **Certificates / Public Verification / PDF & QR Generation** (`com.exposync.certificate`) aligned with `DATABASE_ARCHITECTURE.md` and `origin/feature/frontend` (`91488a9`).
- Flyway `V13__exposure_passports_and_certificates.sql` adds `exposure_passports` (`public_recipient_name_consent` default `FALSE`), `certificates` (with frozen credential snapshots, `active_lock_participant_id` generated unique constraint `uq_cert_active_participant`, `uq_cert_serial`, persisted `verification_token` + SHA-256 `uq_cert_token_digest`, `replaces_certificate_id` reissuance lineage), and `credential_audit_events`.
- Enforced strict live eligibility across all Passport and Certificate queries: active booking participant (`CONFIRMED` or `COMPLETED`), non-`CANCELLED` session, settled payment (`FREE`/`NOT_REQUIRED` or `PAID`/`SUCCEEDED`), individual `AttendanceStatus.VERIFIED`, finalized `AttendanceWindowStatus.FINALIZED`, current `AssessmentStatus.PUBLISHED` (`results_published = TRUE`), and recorded College `APPROVED` review.
- Distinguished scheduled session minutes from `verifiedDurationMinutes` (derived strictly when `check_in_at` and `check_out_at` timestamps exist; `null` for manual attendance without timestamps) and prevented duplicate duration/skill counting across revised assessments or reissued certificates.
- Built A4 landscape PDF generation with declared `org.apache.pdfbox:pdfbox:3.0.8` (`CertificatePdfService`, adaptive sizing, Windows/Linux system font probing + `Helvetica` fallback, `REVOKED - INVALID CREDENTIAL` banner) and pure-Java ISO/IEC 18004 Byte-mode Error-Correction-Level-M QR generation (`QrCodeEncoder`, V1–V10 with 4-module quiet zones, offline fallback because no external QR JAR exists in the local cache; not a cryptographic PDF signature).
- Restricted certificate issuance, reissuance, and revocation to `INDUSTRY_ADMIN` (`403` for supervisor/mentor), suppressed `rollNumber` from Industry/PDF/public views, exposed public verification (`GET /api/v1/public/certificates/verify?reference=...`) with default masked `recipientLabel` (`"A*** M***"`), `Cache-Control: no-store`, live evidence revalidation, and `60 req/min/IP` rate limiting keyed from `request.getRemoteAddr()` (ignoring `X-Forwarded-For`, capped at `10,000` active IP buckets per JVM).
- Fixed a stale-compile typo in `AssessmentService.queryCollegeAssessments` caught during clean rebuild from empty `backend/target`.
- 21 new Phase 7 API endpoints implemented across `/api/v1/student`, `/api/v1/college`, `/api/v1/industry`, and `/api/v1/public`.

### Verification evidence

- Maven automated tests (after final source edits and clean `target/` rebuild): **236 passed** (`0` failures, `0` errors, `0` skipped — including `CertificatePdfAndQrTests` (3), `CredentialControllerTests` (17), `CredentialServiceTests` (3), and `AuthSecurityTests` (17)).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`, embedding `pdfbox-3.0.8.jar`, `pdfbox-io-3.0.8.jar`, `fontbox-3.0.8.jar`, `commons-logging-1.4.0.jar`): successful.
- Disposable MySQL V12 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V13 migration and V12 record-content preservation: passed (`scripts/verify_v13_credentials.py`, exit code `0`).
- Passport aggregation, non-duplicate v2/duration/skill counting, `null` duration for timestamp-less manual verification, Industry Admin role lock, 2-thread concurrent issuance lock (`201` x 1, `409` x 1), snapshot immutability, Faculty Coordinator department isolation (`404`), Student/Industry privacy (`rollNumber` suppressed for Industry), PDFBox 3.0.8 page/Unicode/160-char overflow inspection, independent pixel-by-pixel GF(256)/BCH decoding across V1–V10 PNG QR and PDF-embedded 300-DPI vector QR, public masking vs opt-in consent, untrusted `X-Forwarded-For` + bounded rate-limiter verification, revocation + PDF banner + reissuance lineage: passed.
- **Pending limitations**: External standard QR decoder (ZXing/OpenCV) verification, standalone passport public share links, public internet verification (`localhost` only tested), multi-instance rate limiting, live `V8`–`V13` migrations, live backend restart, `feature/frontend` wiring, and live browser acceptance remain pending.

### Documentation and reproducibility

- API contracts: `docs/PASSPORT_API_CONTRACT.md`, `docs/CERTIFICATE_API_CONTRACT.md`
- Isolated verification: `scripts/verify_v13_credentials.py`
- Development branch: `feature/backend` (committed at `51230c6`)

## Phase 8 - Messaging, Notifications and Reviews (Isolated Backend)

### Stage-gating authorization

- Operator-approved limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 8 isolated backend development and verification while Stage 2.4 and Phase 2–7 live acceptance remain pending.
- Live backend restart, live `V8`–`V14` database migrations, and frontend edits were withheld under this authorization.

### Backend implementation status

- **Module A — Authorized Messaging (`com.exposync.messaging`)**: Implemented REST context-bound conversations (`BOOKING`, `PARTICIPATION_REQUEST`, `OPPORTUNITY`), plain-text message validation (`1..2000` chars), `clientRequestId` idempotency (`uq_message_idempotency`, rejecting payload mismatch with `409`), unique context/pair locks (`uq_conversation_context_pair`), per-member monotonic `last_read_message_id` unread tracking (preserving prior unread messages on reply and excluding sender's own messages via SQL filter), College-mediated Student rules, post-cancellation read-only preservation vs `409` send blocking, coordinator department/mentor session scoping, and strict `PLATFORM_ADMIN` exclusion (`403`).
- **Module B — Event-Driven In-App Notifications (`com.exposync.notification`)**: Implemented `notifications` table, `NotificationEventSink` (`NotificationService`) with pre-V14 `information_schema.tables` readiness guard, `ON DUPLICATE KEY UPDATE id = id` event-key deduplication (`uq_notif_recipient_event`, failing loudly on non-duplicate DB errors), and in-transaction event hooks across `CollegeService`, `AdminService`/`AdminRepository`, `BookingService`, `PaymentService`, `AttendanceService`, `AssessmentService`, `CertificateService`, `MessagingService`, and `ReviewService`.
- **Module C — Verified Reviews & Moderation (`com.exposync.review`)**: Implemented verified-participation reviews (`COMPLETED` + settled payment + `VERIFIED` & `FINALIZED` attendance), duplicate participant prevention (`uq_review_participant`), `1..5` rating validation, authoritative `RoundingMode.HALF_UP` averages & `1..5` distributions (`null` when unrated), privacy-masked non-owner `reviewerDisplayName`, industry response/single-reporter flagging (`REPORTED` kept counted until Admin review), and `PLATFORM_ADMIN` moderation (`PUBLISH`/`HIDE`/`REMOVE`) preserving original student rating/text and recording `review_moderation_events`.
- **Database & Security**: Flyway `V14__messaging_notifications_and_reviews.sql` adds `conversations`, `conversation_members`, `messages`, `notifications`, `reviews`, `review_reports`, and `review_moderation_events`. `SecurityConfiguration` gates `/api/v1/notifications/**`, `/api/v1/messages/conversations/**` (excluding `PLATFORM_ADMIN`), and authenticated discovery ratings (`/api/v1/opportunities/*/reviews`, `/api/v1/industries/*/rating-summary`).
- **32 new Phase 8 API endpoints** implemented (`16` messaging, `4` notification, `12` review/discovery).

### Verification evidence

- Clean Maven build (`backend/target` cleared; `123` main Java files, `42` test classes): **269 passed** (`0` failures, `0` errors, `0` skipped — including `MessagingControllerTests` (17), `MessagingServiceTests` (3), `NotificationControllerTests` (1), `NotificationServiceTests` (2), `ReviewControllerTests` (8), `ReviewServiceTests` (2), and updated `AuthSecurityTests` (17)).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`): `BUILD SUCCESS`.
- Disposable MySQL V13 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V14 migration, V13 record-content preservation, and zero fabricated historical notifications: passed ([verify_v14_communication.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v14_communication.py), exit code `0`).
- Live isolated verification of College-mediated messaging, duplicate/idempotency/concurrency, unread counts, payment webhook deduplication, verified vs incomplete/unpaid review eligibility, concurrent review lock, rating averages & distributions, privacy masking, and Admin moderation: passed.
- **Pending limitations**: Plain-text REST polling only (WebSockets, attachments, SMS/push, and AI moderation excluded); `CUSTOM_REQUEST`/`PROJECT` messaging contexts deferred; live `V8`–`V14` migrations, live backend restart, `feature/frontend` service integration, and live browser acceptance remain pending.

### Documentation and reproducibility

- API contracts: `docs/MESSAGING_API_CONTRACT.md`, `docs/NOTIFICATION_API_CONTRACT.md`, `docs/REVIEW_API_CONTRACT.md`
- Isolated verification: `scripts/verify_v14_communication.py`
- Development branch: `feature/backend` (Phase 8 Git checkpoint)

Official verified project completion remains **36%** until live migrations and integrated browser acceptance pass.

---

## Phase 9 — Subscription Management and Final Integration Preparation (Isolated Backend Verification)

- **Operator-approved exception**: Limited exception to `AGENTS.md` Rule 19 and `PROTOTYPE_SCOPE.md` release discipline applies exclusively to Phase 9 isolated backend development and integration preparation while Stage 2.4 and Phase 2–8 live acceptance remain pending.
- Live backend restart, live `V8`–`V15` database migrations, branch merging, and frontend edits were strictly withheld.

### Backend implementation status

- **Subscription Plans & Lifecycle (`com.exposync.subscription`)**: Implemented `subscription_plans` (4 demonstration-only catalog tiers matching `AGENTS.md` Rule 15 free initial access without fabricating org rows), `subscription_plan_features`, `organization_subscriptions` (`uq_org_sub_active`, `uq_org_sub_pending` generated-column uniqueness locks, immutable pricing/quota snapshots), `subscription_transactions`, `subscription_payment_attempts`, and `subscription_status_history`.
- **Validity, Entitlements & Notifications**: Implemented UTC `Clock`-based calendar validity (`ZonedDateTime.plusMonths`), idempotent boundary `EXPIRED` sync, pre/post-expiration renewal, `FREE_INITIAL_POLICY` entitlement & usage readouts without hard blockers, and deduplicated `NotificationType.SUBSCRIPTION_UPDATE` alerts restricted to active verified org admins (`COLLEGE_ADMIN`/`INDUSTRY_ADMIN`).
- **Razorpay Test Mode Separation & Webhook Routing**: Added `SubscriptionWebhookRouter` dispatching `POST /api/v1/payments/webhooks/razorpay` cleanly between `BOOKING` (`payment_transactions`) and `SUBSCRIPTION` (`subscription_transactions`) with shared `payment_webhook_events` replay protection and zero new unauthenticated endpoints. Fixed a latent column defect in `AssessmentService.java` (`a.created_by` -> `a.evaluator_user_id` on College review notification lookup).
- **28 new Phase 9 API endpoints** implemented (`8` Platform Admin, `10` College, `10` Industry; 233 total controller handlers / 235 distinct HTTP method+path mappings backend-wide across 47 controllers).

### Verification evidence

- Clean Maven build (`backend/target` cleared; `130` main Java files, `44` test classes): **296 passed** (`0` failures, `0` errors, `0` skipped — including `SubscriptionControllerTests` (19), `SubscriptionServiceTests` (6), `PaymentServiceTests` (6), `AssessmentServiceTests` (6), and `AuthSecurityTests` (17)).
- Backend JAR packaging (`backend/target/exposync-0.1.0.jar`): `BUILD SUCCESS`.
- Disposable MySQL V14 backup, restoration, and record-content comparison: passed.
- Isolated Flyway V15 migration, V14 preservation, zero fabricated subscriptions, plan/role/concurrency checks, loopback Razorpay checkout & webhook dedupe, booking payment regression, expiration boundary sync, post-expiration credential access, and admin notifications: passed ([verify_v15_subscriptions.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v15_subscriptions.py), exit code `0`).
- **Pending limitations**: Real-money billing, recurring mandates, tax invoices, external Razorpay sandbox checkout (credentials unset), `feature/frontend` stub wiring (`passportService.ts`, `certificateService.ts`, `messageService.ts`, `notificationService.ts`, `reviewService.ts`, `subscriptionService.ts`), deferred modules (`studentService` emergency/safety writes, custom exposure requests, projects, passport share links/PDF), live `V8`–`V15` migrations, live backend restart, and live browser acceptance remain pending.

### Documentation and integration readiness

- Subscription contract & inventory: [SUBSCRIPTION_API_CONTRACT.md](SUBSCRIPTION_API_CONTRACT.md), [BACKEND_API_INVENTORY.md](BACKEND_API_INVENTORY.md)
- Frontend readiness & runbooks: [FRONTEND_BACKEND_INTEGRATION_CHECKLIST.md](FRONTEND_BACKEND_INTEGRATION_CHECKLIST.md), [FINAL_INTEGRATION_RUNBOOK.md](FINAL_INTEGRATION_RUNBOOK.md), [EXPO_DEMO_CHECKLIST.md](EXPO_DEMO_CHECKLIST.md)
- Isolated verification: [verify_v15_subscriptions.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v15_subscriptions.py)
- Development branch: `feature/backend` (Phase 9 Git checkpoint)

Official verified project completion remains **36%** until live migrations and integrated browser acceptance pass.

---

## Phase D1 & Phase D3 — Railway Cloud Deployment Preparation (Isolated Verification)

- **Scope**: Prepared production deployment assets and verified production-profile behavior without modifying frontend files, merging branches, touching the live local database/backend, or deploying to Railway yet.
- **Files prepared**:
  - `backend/Dockerfile`: Multi-stage `eclipse-temurin:21-jdk-jammy` -> `eclipse-temurin:21-jre-jammy` build running `./mvnw -B package` (with Windows CRLF cleanup and tests enabled), `fonts-dejavu-core` for Unicode certificate PDFs, non-root user `exposync`, container-aware JVM memory caps (`-XX:InitialRAMPercentage=25.0 -XX:MaxRAMPercentage=60.0 -XX:+ExitOnOutOfMemoryError`), and default `SPRING_PROFILES_ACTIVE=mysql`.
  - `backend/pom.xml`: Configured `maven-dependency-plugin` (`properties`) and `maven-surefire-plugin` (`-javaagent:${net.bytebuddy:byte-buddy-agent:jar}`) so Linux/Docker Maven builds run all Mockito/ByteBuddy tests cleanly without manual `-DargLine` overrides.
  - `backend/.dockerignore`: Excludes `target/`, `.git/`, `.cache/`, `.env*`, key/certificate/credential files, local DB dumps/files (`*.sql` except `src/main/resources/db/migration/*.sql`), logs, backups, temporary files, generated PDFs, and IDE metadata while preserving Maven wrapper (`mvnw`, `.mvn/`) and sources/migrations.
  - `backend/src/main/resources/application.yml`: Added `server.port: ${PORT:8080}` and explicit `server.error` non-disclosure defaults (`include-message: never`, `include-binding-errors: never`, `include-stacktrace: never`, `include-exception: false`); retained conservative forwarded-header behavior (`request.getRemoteAddr()`) to prevent client `X-Forwarded-For` spoofing from bypassing auth or certificate rate limits.
  - `backend/src/main/java/com/exposync/auth/AdministratorProvisioning.java` & `AdministratorProvisioningTests.java`: Added explicit one-time headless `mysql & provision-admin` provisioning via `EXPOSYNC_ADMIN_EMAIL` / `EXPOSYNC_ADMIN_PASSWORD` (no default password, no log leakage, duplicate prevention without password reset, clean JVM exit, strictly inactive during normal `mysql` startup).
  - `backend/src/main/java/com/exposync/auth/GoogleOAuthProperties.java` & `GoogleOAuthPropertiesTests.java`: Fixed a latent production-startup bug caught by isolated `mysql`-only testing where disabled Google OAuth (`EXPOSYNC_GOOGLE_CLIENT_ID` unset) outside `dev` still validated the localhost dev fallback redirect URI and blocked startup; HTTPS validation when enabled or configured remains strictly enforced.
  - `docs/RAILWAY_DEPLOYMENT_GUIDE.md`: Documented Railway service architecture, `feature/backend` + `/backend` settings, private MySQL networking (`useSSL=false` strictly limited to internal network assumptions; Railway `${{MySQL.*}}` references noted for dashboard confirmation), least-privilege DB accounts, exact env var template, local JWT secret generation, headless admin bootstrap, disabled-SMTP limitation, Developer 2 Vite proxy acceptance checklist, trial credit monitoring, and rollback steps.
- **Verification evidence**:
  - Clean disposable Maven package build (`130` main Java files, `45` test classes, no CLI `-DargLine` override): **302 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS`.
  - Temporary isolated MySQL 8.0 verification script (executed against a disposable MySQL 8.0 instance and deleted cleanly afterward): verified fresh `V1`–`V15` migration via separate `exposync_migrator` vs DML-only `exposync_app`, headless admin provisioning + clean exit + duplicate non-reset guard, sole `mysql` profile startup on dynamic `PORT`, `/api/v1/health` & `/api/v1/health/db`, `EXPOSYNC_ADMIN_*` ignored on normal startup, `HttpOnly; Secure; SameSite=Strict` refresh cookie + rotation + replay rejection, `X-ExpoSync-Auth: 1` CSRF guard, `/api/v1/auth/google/status` (`enabled=false`), public verify (`outcome=NOT_FOUND`), safe error responses, and local Windows JVM process memory under `-Xmx358m` (**273.5 MB** Working Set / **314.2 MB** Private Bytes); exited `0`.
  - **Pending / unverified**: Actual Linux Docker container build/execution and actual Linux container cgroup memory usage remain unverified (`docker` CLI absent on workstation) until live Railway deployment; remote MySQL `V1`–`V15` provisioning and Developer 2 HTTPS-proxied browser acceptance await Phase D4/integration.

Official verified project completion remains **36%** until live/cloud deployment and end-to-end browser acceptance pass.

---

## Phase 12.2C — Logical Cloud Backup Procedure & Controlled Demo Provisioning (Isolated Verification)

- **Live Railway baseline verified read-only (`https://exposync-production.up.railway.app`)**:
  - `GET /api/v1/health` -> `200 UP`, `GET /api/v1/health/db` -> `200 UP`, `GET /api/v1/auth/colleges` -> `200 []`, `GET /api/v1/auth/google/status` -> `200 {"enabled":false,"browserOrigin":""}`.
  - Operator-reported live Railway runtime: Java `21.0.13.1`, Spring Boot `4.2.0`, active profile `mysql`, MySQL **`9.7.4`**, `15/15` Flyway migrations validated, managed backups gated behind Pro ($4.81 trial credits remaining).
- **Controlled Demo Provisioning Implementation**:
  - Added [DemoAccountProvisioning.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/DemoAccountProvisioning.java) and [DemoAccountProvisioningTests.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/test/java/com/exposync/auth/DemoAccountProvisioningTests.java), plus mutual-exclusion `@ConditionalOnProperty` gating on [AdministratorProvisioning.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/AdministratorProvisioning.java) / [AdministratorProvisioningTests.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/test/java/com/exposync/auth/AdministratorProvisioningTests.java).
  - Supports strictly CLI-only `--spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none` modes `verify-registered-emails` (allowlisted solely to `college.admin@exposync.example`, `industry.admin@exposync.example`, `student@exposync.example` with role/org/evidence binding checks, `PENDING_VERIFICATION` preserved, explicit `DEMO_EMAIL_VERIFIED` / `DEMO_STUDENT_EMAIL_VERIFIED` audit records) and `provision-staff` (`faculty@exposync.example`, `supervisor@exposync.example`, `mentor@exposync.example` with `BCrypt(12)`, distinct strong passwords, idempotent duplicate non-reset checks, atomic rollback, and org audit records).
  - Updated [RAILWAY_DEPLOYMENT_GUIDE.md](file:///c:/Users/sajeed/OneDrive/Documents/expo/docs/RAILWAY_DEPLOYMENT_GUIDE.md) with Railway MySQL `9.7.4` logical `mysqldump` export/restore verification steps and one-time CLI demo execution sequence.
- **Verification evidence**:
  - Clean disposable Maven package build (`131` main Java files, `46` test classes): **307 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS`.
  - Temporary isolated **MySQL `8.0.46`** (distinct from Railway MySQL **`9.7.4`**) verification script (cleanly deleted afterward): passed `AdministratorProvisioning`, normal `mysql` startup without demo auto-run, negative allowlist/external-email rejection, real College & Industry multipart registration + `verify-registered-emails` + real Platform Admin document/org approvals + CSE department creation + Student registration/verification/college approval + `provision-staff` rollback on conflict + idempotent non-reset re-run + all 7 role logins (`200`), portal checks (`200`), cross-role denials (`403`), zero secret output, and local `mysqldump` (`132,571` bytes, `sha256:7b14c3712e7c...`) -> restore (`58` tables, `7` users, `V15`) + restored server health/login verification (exit `0`).
  - **Pending**: Direct cloud `mysqldump` export, MySQL `9.7.4` matching restore verification, and authorized cloud seven-role provisioning await Railway SSH / operator backup execution (`0` cloud DB records modified).

Official verified project completion remains **36%**.

---

## Phase 12.2D & 12.2E — Live Cloud Logical Backup & Isolated MySQL `9.7.4` Restoration Verification

- **Live Railway backup exported & verified locally outside Git**:
  - Export timestamp UTC: `20261212-133456Z` (`C:\Users\sajeed\exposync-backups\exposync-railway-20261212-133456Z.sql`, `120,733` bytes, SHA-256 `a5a30b2cfc411fde6865fb95aef8be568ccc1d642a910b60a1d1c1ab9cd10a55`; `.sql.gz`, `14,386` bytes, SHA-256 `d5f5e8428d5b5931b5f435134b0e1e1c4acc7773850fc87b3a4431d8b743c185`).
  - Backup directory ACLs hardened exclusively to the current Windows user; zero SSH private/public keys (`railway ssh --service MySQL`, `railway ssh --service MySQL.pub`, or `.pem`/`.key`) present in Git working tree or history.
- **Official MySQL `9.7.4` Windows ZIP verified & isolated restoration passed**:
  - Downloaded `mysql-9.7.4-winx64.zip` (`344,052,123` bytes, official Oracle MD5 `e05aaa40639d8548e0f68b7a70685a3b` matched; locally computed ZIP SHA-256 `641bdaf01004927194c561b956f14f915a3166c9b0f9b1b5464ae63152bf4b96`; PGP `.asc` verification skipped because `gpg` is absent locally) into `C:\Users\sajeed\mysql-9.7.4-isolated` without altering existing local MySQL `8.0.46` (`port 3306`) or Windows services.
  - Restored full production dump into a disposable isolated `9.7.4` instance (`127.0.0.1`, ephemeral port, `--mysqlx=0`): verified **`58` tables**, **`15/15` successful Flyway migrations (`V1`–`V15`)**, **`166` foreign keys**, **`0` orphaned roles**, **`1` user**, **`0` organizations**, and **`4` subscription plans**.
  - Existing production user confirmed as **`PLATFORM_ADMIN`** (`status = ACTIVE`, `email_verified = true`, `matches_demo_admin = false` against `admin@exposync.example`, sanitized domain `gmail.com`, zero credentials/hashes disclosed).
  - Booted isolated `SPRING_PROFILES_ACTIVE=mysql` backend instance against the restored `9.7.4` schema: zero extra Flyway migrations applied, `GET /api/v1/health` -> `200 UP`, `GET /api/v1/health/db` -> `200 UP`. Temporary restoration processes and data directory cleanly stopped/removed afterward.
- **Pre-commit safeguard review note**: Before committing/deploying `DemoAccountProvisioning.java`, tighten identity-binding safeguards to support operator-confirmed `user_id` / `organization_id` bindings (protecting against preemptive public self-registration of allowlisted `.example` addresses) and allow binding `admin_audit_events.actor_id` to an operator-confirmed active `PLATFORM_ADMIN` ID/email (matching the existing production admin rather than requiring `admin@exposync.example`).

Official verified project completion remains **36%**.

---

## Phase 12.2F — Demo Provisioning Security Hardening & Isolated MySQL `9.7.4` Regression

- **Security hardening implemented in [DemoAccountProvisioning.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/DemoAccountProvisioning.java)**:
  - Removed hardcoded `admin@exposync.example` assumption; requires explicit `--exposync.demo.admin-user-id=<id>` (never hardcoded in source) validated inside `FOR UPDATE` (`PLATFORM_ADMIN`, `ACTIVE`, verified email, standalone with no `account_registrations` row) and attributed to all `admin_audit_events`.
  - Hardened `verify-registered-emails` to require explicit operator-confirmed target IDs (`--exposync.demo.college-admin-user-id`, `--exposync.demo.college-id`, `--exposync.demo.industry-admin-user-id`, `--exposync.demo.industry-id`, `--exposync.demo.student-user-id`, `--exposync.demo.student-college-id`), `organization_verification_documents.uploaded_by = userId`, AND cryptographic registration password ownership verification (`PasswordEncoder.matches` against env-supplied `EXPOSYNC_DEMO_*_PASSWORD`) so preemptive public registration squatting by an external user is rejected atomically.
  - Bound `provision-staff` explicitly to `--exposync.demo.admin-user-id`, `--exposync.demo.college-id`, and `--exposync.demo.industry-id` with verified org/admin/department preconditions, distinct strong passwords, rollback on conflict, and idempotent non-reset retries.
- **Verification evidence**:
  - Clean disposable Maven package build (`131` main Java files, `46` test classes): **310 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS` (expanded [DemoAccountProvisioningTests.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/test/java/com/exposync/auth/DemoAccountProvisioningTests.java)).
  - Isolated **MySQL `9.7.4`** restoration & attack regression suite against restored production backup `exposync-railway-20261212-133456Z.sql`: verified existing `id=1` production admin (`PLATFORM_ADMIN`, `ACTIVE`, email verified) authorized `verify-registered-emails` (`actor_id=1`) and `provision-staff`; verified preemptive public registration squatting rejected (`Registered account credentials do not match operator registration`), nonexistent/non-admin/inactive/unverified admin IDs rejected, mismatched user/org/student-college IDs rejected, cross-tenant swapped org IDs rejected, conflict rollback (`0` partial rows), idempotent non-reset retries, 7-role RBAC/auth isolation (using separate synthetic test admin fixture for HTTP `/admin` so `id=1` hash remained untouched), `15` Flyway migrations unchanged, original backup SHA-256 unchanged, and clean shutdown/cleanup (exit `0`).

Official verified project completion remains **36%**.

---

## Phase 12.2I-B/C — Secure Platform Administrator Password Recovery & Auth Concurrency Fix (Local Verified; Production Untouched)

- **Controlled CLI recovery implemented in [AdminPasswordRecovery.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/AdminPasswordRecovery.java)**:
  - Scoped strictly to `@Profile("mysql & provision-admin")` with `@ConditionalOnProperty(name = "exposync.admin.recover-user-id")` and non-web CLI execution (`WebApplicationContext` rejected; zero HTTP endpoints; inactive in normal `mysql` runtime).
  - Enforced 3-way mutual exclusion across [AdministratorProvisioning.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/AdministratorProvisioning.java), [DemoAccountProvisioning.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/DemoAccountProvisioning.java), and [AdminPasswordRecovery.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/AdminPasswordRecovery.java), plus CLI password argument rejection.
  - Validates exact user ID, normalized email, `CONFIRM_PASSWORD_RECOVERY`, `ACTIVE` status, verified email, sole `PLATFORM_ADMIN` role, standalone account integrity (no `account_registrations`), password rules (`12..72` UTF-8 bytes), and current-password non-reuse inside `TransactionTemplate` + `FOR UPDATE`, updates `users.password_hash` via `BCrypt`, revokes all active `auth_sessions`, and inserts `ADMIN_PASSWORD_RECOVERED` into `admin_audit_events`.
- **Auth concurrency fix in [AuthService.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/main/java/com/exposync/auth/AuthService.java)**:
  - Updated `login` / `lockAndLoadAccount` to re-verify `password_hash` after acquiring `SELECT ... FOR UPDATE` on the user row so an in-flight old-password login cannot mint a new active session concurrently with administrator password recovery.
- **Verification evidence**:
  - Clean disposable Maven package build (`132` main Java files, `47` test classes): **320 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS` (added [AdminPasswordRecoveryTests.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/test/java/com/exposync/auth/AdminPasswordRecoveryTests.java); updated [AdministratorProvisioningTests.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/test/java/com/exposync/auth/AdministratorProvisioningTests.java) and [DemoAccountProvisioningTests.java](file:///c:/Users/sajeed/OneDrive/Documents/expo/backend/src/test/java/com/exposync/auth/DemoAccountProvisioningTests.java)).
  - Isolated **MySQL `9.7.4`** restoration & recovery verification against restored production backup `exposync-railway-20261212-133456Z.sql` + 3-user / 2-org baseline: verified `6` real-CLI rejection cases exited non-zero with zero DB writes, valid recovery exited `0` without secret/hash leakage, pre-existing JWT (`401`), refresh cookie (`401`), and old password (`401`) failed immediately, new password login (`200`) and `/api/v1/admin/organizations` (`200`) succeeded, `ADMIN_PASSWORD_RECOVERED` audit row recorded (`actor_id=1`, `target_id=1`), unrelated users/orgs/plans and Flyway `V15` preserved, and original backup SHA-256 hashes verified unchanged.
  - **Production remains untouched**: no live password change, deployment, push, or database mutation was executed; production execution requires separate explicit operator authorization after Git checkpointing and Railway deployment.

Official verified project completion remains **36%**.

---

## Phase 13.1 & Phase 13.2 — Live Industry Projects (`V16`) & College Custom Exposure Requests (`V17`) (Local Verified; Production Untouched)

- **Branch & local checkpoint**: Developed on `feature/backend` (local commit `1f02df6` for V16 followed by V17 local implementation; **not pushed** to `origin/feature/backend` during Developer 2's live production testing window).
- **Phase 13.1 (`V16__industry_projects.sql`, `com.exposync.project`)**:
  - Implemented `industry_projects`, `project_milestones`, `project_participation_requests`, `project_participants`, `project_submissions`, `project_feedback`, and `project_audit_events`.
  - Implemented Industry (`create`, `edit`, `publish`, `mentor`, `milestones`, `participants`, `review`, `attachment`, `complete`, `close`, `cancel`), College (`monitoring`, `available`, `requests`, `decision`, `nominations`, `attachment`), Student (`discover`, `list`, `details`, `apply`, `withdraw`, `multipart/JSON deliverables`, `attachment`), and read-only Platform Admin oversight endpoints ([PROJECT_API_CONTRACT.md](PROJECT_API_CONTRACT.md)).
  - Enforced mentor ownership boundaries, department-scoped faculty nominations, active-capacity locks, `PDF`/`JPG`/`JPEG`/`PNG` (<= 2 MB) sanitization, mandatory milestone-approval gating on project completion, `StudentService.activeProjects` real DB calculation, `PROJECT_ASSIGNMENT` / `SUBMISSION_FEEDBACK` notifications, and audit logging.
- **Phase 13.2 (`V17__custom_exposure_requests.sql`, `com.exposync.customrequest`)**:
  - Implemented `custom_exposure_requests` and `custom_request_status_history`.
  - Implemented College (`GET /college/industries`, draft save/edit/submit, schedule proposal accept/decline, cancel/withdraw), Industry (`list`, `details`, `UNDER_REVIEW`/`APPROVE`/`REJECT` decisions with mandatory rejection reason, `propose-schedule`, transactional `schedule` creating or linking a `PUBLISHED` opportunity + `OPEN` session with `UNIQUE (resulting_session_id)`), and read-only Platform Admin oversight endpoints ([CUSTOM_EXPOSURE_REQUEST_API_CONTRACT.md](CUSTOM_EXPOSURE_REQUEST_API_CONTRACT.md)).
  - Enforced college/department isolation, `DRAFT` invisibility to industry, read-only `INDUSTRY_SUPERVISOR`/`INDUSTRY_MENTOR` bounds (`403` on mutations), `SELECT ... FOR UPDATE` concurrent-scheduling safety, `CUSTOM_REQUEST` notification deduplication, and integration with the existing college booking workflow.
- **Verification evidence (after final edits)**:
  - Clean disposable scratch JAR build (`146` main Java files, `51` test classes compiled cleanly): **339 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS`.
  - Isolated **MySQL `9.7.4`** restoration (`exposync-railway-20261212-164902Z.sql`) via [verify_v17_custom_requests.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v17_custom_requests.py) and [verify_v16_projects.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v16_projects.py): verified `V16` & `V17` applied cleanly (`67` tables, `17/17` migrations, `0` failures), all `7` users, `2` organizations, CSE department/student, `4` plans, `5` documents, and prior audits preserved; verified 4-thread concurrent scheduling race `[200, 409, 409, 409]`, end-to-end custom request -> opportunity/session -> FREE college booking (`CONFIRMED`, `NOT_REQUIRED`), V16 project/milestone/submission/completion lifecycle, and clean temporary process/directory cleanup (exit `0`).

---

## Phase 13.4 — Student Emergency Contact and Safety Consent (`V18`) (Local Verified; Production Untouched)

- **Branch & checkpoint**: Implemented locally on `feature/backend` after local Razorpay Test Mode readiness (`acd7fd2`); **not pushed** to `origin/feature/backend` and production Railway remains untouched on `16060e7` (`V15`).
- **Migration (`V18__student_emergency_contact_and_safety_consent.sql`)**:
  - Added `student_emergency_contacts` (unique per student, foreign-key bound to `account_registrations(organization_id, user_id)` and `users(id)`), `student_safety_consents` (unique per `(student_user_id, policy_version)` with database timestamp integrity constraint), and append-only `student_safety_consent_events` history table.
- **Endpoints (`com.exposync.student`)**:
  - `PUT /api/v1/student/emergency-contact`: creates/updates emergency contact (`contactName`, `relationship`, `phone`), normalizing whitespace and validating character bounds and `7..15` digit phone numbers (`400 Bad Request` on invalid input), returning `Cache-Control: no-store`.
  - `POST` and `PUT /api/v1/student/safety-consent`: records explicit acceptance or withdrawal (`accepted`, `policyVersion`) using server-generated `UTC_TIMESTAMP(6)` (`acceptedAt` cleared on withdrawal, client timestamps ignored), writing immutable `student_safety_consent_events` rows, returning `Cache-Control: no-store`.
  - `GET /api/v1/student/profile`: now returns persisted `emergencyContact` and most recently updated `safetyConsent`, or `null` when unrecorded without synthesizing placeholders ([STUDENT_API_CONTRACT.md](STUDENT_API_CONTRACT.md)).
  - Security & privacy: strict self-only JWT `sub` scope and active verified `STUDENT` + active verified `COLLEGE` gate; non-PII `college_audit_events` logging only; zero leakage to public certificates, exposure passports, or college/industry endpoints; existing bookings and attendance remain unaffected.
- **Verification evidence**:
  - Offline workspace and clean disposable scratch JAR builds (`146` main Java files, `51` test classes): **348 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS`.
  - Isolated **MySQL `9.7.4`** restoration (`exposync-railway-20261212-164902Z.sql`) via [verify_v18_student_profile.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v18_student_profile.py): verified `V16`–`V18` applied cleanly (`70` tables, `18/18` migrations, `0` failures), all `7` users, `2` organizations, `4` subscription plans, and `5` verification docs preserved; verified `null` initial state, `401`/`403`/`400` negative gates, emergency contact create/update persistence, explicit consent accept -> withdraw -> re-accept with `3` consent history events, zero PII leakage in logs/audits/unrelated endpoints, and clean teardown (exit `0`).

---

## Phase 13.5 — Exposure Passport PDF Export and Revocable Sharing (`V19`) (Local Verified; Production Untouched)

- **Branch & checkpoint**: Implemented locally on `feature/backend` after Phase 13.4 (`4f021b4`); **not pushed** to `origin/feature/backend` and production Railway remains untouched on `16060e7` (`V15`).
- **Migration (`V19__passport_sharing.sql`)**:
  - Added `passport_share_links` storing hash-only `token_digest` (`CHAR(64)` SHA-256), non-secret `token_prefix`, `visibility_scope` (`MINIMAL_VERIFIED`/`FULL_PORTFOLIO`), optional `label`, optional `expires_at`, `revoked_at`/`revocation_reason`, and access metrics, foreign-key bound to `account_registrations(organization_id, user_id)` and `users(id)`.
- **PDF Export & Sharing (`com.exposync.passport`)**:
  - Added `GET /api/v1/student/passport/export/pdf` generating paginated PDFBox dossiers (reusing `CertificatePdfService` font detection/wrapping), handling empty passports gracefully, including only verified exposures/skills, published assessments, and non-revoked/non-expired certificate links while omitting emails, roll numbers, emergency contacts, consent records, internal mentor remarks, payments, and DB IDs.
  - Added `POST /api/v1/student/passport/shares`, `GET /api/v1/student/passport/shares`, and `POST /api/v1/student/passport/shares/{shareId}/revoke` using high-entropy tokens returned once at creation, plus public endpoints `GET /api/v1/public/passport` and `GET /api/v1/public/passport/pdf` with `Cache-Control: no-store`, `Referrer-Policy: no-referrer`, sliding-window rate limiting, default masked student identity (`CredentialEligibilityService.maskRecipientName`), and uniform `404` anti-enumeration for invalid/revoked/expired/suspended tokens ([PASSPORT_API_CONTRACT.md](PASSPORT_API_CONTRACT.md)).
- **Verification evidence**:
  - Clean disposable scratch JAR build (`148` main Java files, `54` test classes): **363 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS`.
  - Isolated **MySQL `9.7.4`** restoration (`exposync-railway-20261212-164902Z.sql`) via [verify_v19_passport_export_and_sharing.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v19_passport_export_and_sharing.py): verified `V16`–`V19` applied cleanly (`71` tables, `19/19` migrations, `0` failures), baseline rows preserved; executed a full FREE exposure workflow waiting past real `session.endAt()` before attendance finalization -> assessment approval/publication -> certificate issuance -> PDFBox parsing of owner/public/empty PDFs -> share link creation -> masked public retrieval -> immediate revocation (`404`) -> natural expiration (`EXPIRED`/`404`) -> revoked certificate exclusion + public certificate verification regression, zero PII/token leakage in logs/audits, and clean teardown (exit `0`).

---

## Phase 13.6 — Final Authentication and External Service Readiness (Local Verified; Production Untouched)

- **Branch & checkpoint**: Audited and hardened locally on `feature/backend` after Phase 13.5 (`25a48ec`); **not pushed** to `origin/feature/backend` and production Railway remains untouched on `16060e7` (`V15`).
- **Audit findings & resolved defects**:
  - Verified existing Email Verification (`VerificationMail`, `EmailVerificationService`, `EmailVerificationController`), Staff Invitations (`CollegeService`/`FacultyInvitationController` and `IndustryService`/`IndustryInvitationController`), and Google OAuth (`GoogleOAuthProperties`, `GoogleIdentityVerifier`, `GoogleOAuthFlow`, `GoogleOAuthSuccessHandler`, `IdentityAccounts`) enforce cryptographic single-use hashed tokens, cooldowns/rate limits, approval separation (`email_verified_at` never bypasses college/admin approval), and fail-closed startup configuration. Confirmed public non-admin self-service user password reset via HTTP is not part of the prototype (only gated CLI `AdminPasswordRecovery` exists for `PLATFORM_ADMIN`).
  - **Fixed `payment.failed` webhook status persistence** in `PaymentService.processRazorpayWebhook`: now calls `markWebhookStatus(webhookRowId, "PROCESSED")` after recording failed payment events (`PaymentServiceTests`).
  - **Tightened `TEAM` project attachment isolation** in `ProjectService.downloadStudentAttachment`: when participants belong to named sub-teams (`team_name`), prevents students in one team from downloading another team's deliverable attachment (`ProjectServiceTests`).
  - Verified all retained `scripts/verify_*.py` scripts isolate loopback MySQL/scratch runtime and strip inherited `RAILWAY_*`/`EXPOSYNC_*`/`SPRING_*` environment variables with no embedded production credentials.
- **Verification evidence**:
  - Offline workspace and clean disposable scratch JAR builds (`148` main Java files, `54` test classes): **366 passed** (`0` failures, `0` errors, `0` skipped), `BUILD SUCCESS` (including new tests for `payment.failed` webhook status, `TEAM` cross-team & `INDIVIDUAL` attachment download rejection, bounded `PassportService` public share rate-limiter buckets, and repeated multi-version safety consent audits).
  - Isolated **MySQL `9.7.4`** verification via [verify_v19_auth_email_invitations_oauth.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v19_auth_email_invitations_oauth.py): verified loopback SMTP capture (not external delivery) for student registration email verification (`<60s` resend cooldown, single-use replay rejection, approval gating), faculty coordinator invitation (`FACULTY_COORDINATOR`, hash-only digest, duplicate `409`, replay `400`), industry staff invitations (`INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR`, `INDUSTRY_ADMIN` escalation rejected `400`, revocation `204` -> `400`), disabled-email mode safe `503` behavior, and fail-closed startup on partial Google OAuth configuration (exit `0`).
  - Updated [RAILWAY_DEPLOYMENT_GUIDE.md](RAILWAY_DEPLOYMENT_GUIDE.md) with beginner-friendly SMTP and Google Cloud Console setup steps without assuming unprovisioned frontend production URLs.

Official verified project completion remains **36%** pending live deployment and authenticated end-to-end acceptance.

