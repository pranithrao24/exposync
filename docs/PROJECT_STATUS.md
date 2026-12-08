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
