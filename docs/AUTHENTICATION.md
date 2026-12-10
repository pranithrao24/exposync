# Stage 1.6 authentication and portal foundation

Stage 1.6 uses the existing ExpoSync schema and scoped accounts. Flyway V2 creates organizations, registration verification records, session records, and refresh token digests. V1 and its role catalog remain as applied. Running the current MySQL-backed build applies V2 on first startup. The JDBC authentication transactions use the existing identity tables and the V2 tables.

Stage 1.7A adds an email confirmation step before institutional approval for new registrations. The procedures below describe the Stage 1.6 checkpoint. See [Email verification](EMAIL_VERIFICATION.md) for the updated lifecycle and mail setup.

## Registration and authorization

| Account | Registration and verification | Portal |
|---|---|---|
| Student | Self-register with a verified college. An authorized reviewer at that college verifies the student's identity, affiliation, and email ownership through an out-of-band process before approval. | Student |
| College administrator | Register a college. A platform administrator checks the institution and verifies the representative's identity, authority and email ownership before approving it. | College |
| Faculty coordinator | Protected role scoped to its approved college. Staff appointment is outside public registration. | College |
| Industry administrator | Register an industry. A platform administrator checks the institution and verifies the representative before approval. | Industry |
| Industry supervisor and mentor | Protected roles scoped to their approved industry. Staff appointment is outside public registration. | Industry |
| Platform administrator | An authorized operator provisions the account locally after independently verifying the administrator and their email. | Platform Admin |

The verification queues show pending records to authorized reviewers. Student approvals are scoped to the reviewer's college on the backend. An approval records the reviewer and timestamp. Email delivery, Google sign-in, internal staff appointment UI, and future portal workflows are outside this stage.

## Sessions

Passwords are hashed with BCrypt cost 12. Use at least 12 characters and at most 72 UTF-8 bytes. Login and registration use bounded per-address limits in the local API process. Login sends the same error for unknown credentials and unverified accounts.

JWT access tokens expire after five minutes and are held in browser memory. Spring Security validates the signature, issuer and audience, then checks the session and current approved roles in MySQL on every protected request. Refresh tokens are independent random values. Only SHA-256 digests reach the database. The HttpOnly, SameSite=Strict refresh cookie rotates on use, expires with the server-side seven-day session limit, and uses Secure outside local development. Refresh reuse revokes the entire session. Logout revokes that session, clears the cookie and invalidates associated access tokens. In local development, the browser uses the Vite origin and Vite proxies `/api/v1` to the backend's IPv4 loopback listener. Browser refresh, login and logout require a custom request header; production must use same-origin HTTPS or an explicitly approved browser origin.

The Windows startup script can generate a process-local JWT key for development. A backend restart can invalidate JWTs with the old key. The browser can use its valid refresh cookie to obtain a new access token. For a deployment, provide `EXPOSYNC_JWT_SECRET` through the deployment secret store as standard Base64 containing at least 32 random bytes, use HTTPS, and serve frontend and API on the same origin or explicitly configure an approved browser origin.

## Build and start

When you are ready to run acceptance testing, use a new build. If you already run older ExpoSync processes on the default ports, stop those processes in their own terminals when you are ready to replace them.

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
. .\scripts\use-java21.ps1
$env:MAVEN_USER_HOME = Join-Path (Get-Location).Path '.cache\maven'
$repo = Join-Path $env:MAVEN_USER_HOME 'repository'
Push-Location backend
try { .\mvnw.cmd "-Dmaven.repo.local=$repo" package } finally { Pop-Location }
.\scripts\start-backend-mysql.ps1
```

The script prompts privately for the existing database passwords. Flyway applies V2 and Hibernate validates the V1 entity mappings during backend startup.

For administrator provisioning, run this in a separate interactive Windows PowerShell terminal after a successful package build. The command prompts for both existing database passwords, then prompts for the administrator email and password and asks for password confirmation. Choose an unused email you have independently verified. It runs without opening an HTTP listener and does not change existing accounts.

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
.\scripts\start-backend-mysql.ps1 -ProvisionAdmin
```

Start the frontend with `npm.cmd run dev` from `frontend` and open http://localhost:5173.

## Manual acceptance with the ExpoSync database

Use test identities you control. Approve them only after confirming identity, affiliation, and email ownership.

1. Check `http://localhost:8080/api/v1/health` and `http://localhost:8080/api/v1/health/db`. Both should return HTTP 200 and `UP`. Run the read-only MySQL command below and confirm Flyway versions 1 and 2 both succeeded.
2. Register one college and one industry. Attempts to sign in as either representative should fail while pending. Sign in as the provisioned platform administrator, approve the two independently verified applications, and confirm that both representatives can now access their respective portals.
3. Register a student against the approved college. Verify that student login fails until the same college approves the student. An unrelated college must not see or approve that registration. After approval, confirm the student's portal opens and access to an unrelated portal API returns HTTP 403.
4. Reload a protected page after sign-in and verify the browser restores the session. In browser network tools, confirm the refresh response sets an HttpOnly cookie and only the access token appears in the JSON. Sign out, confirm the protected route redirects to sign-in, and confirm the old access token receives HTTP 401 if retried privately.
5. To check refresh replay privately, save the old refresh cookie value in a local session before one successful refresh. Send the old value to POST `/api/v1/auth/refresh` with `X-ExpoSync-Auth: 1`. It should receive HTTP 401, and subsequent calls using the replacement token or that session's access token must also receive HTTP 401. Keep token values out of shell history and shared output.

```powershell
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe' --no-defaults --host=localhost --port=3306 --user=exposync_app --password --database=exposync_db --execute='SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;'
```

## Stage 1.6J acceptance record

On 8 December 2026, the operator reported successful administrator provisioning, correction of the administrator address, sign-in, session persistence after refresh, logout and denial of protected access after logout. They also reported college registration and College Admin sign-in, student registration and college approval followed by student sign-in, industry approval by Platform Admin followed by Industry Admin sign-in, and access to all four portal shells.

The Java 21 backend suite passed 24 tests. Maven packaging, frontend lint and the production build passed. A disposable MySQL run independently verified V1 and V2 migration execution, organization and student registration, pending login denial, cross-college approval isolation, portal access, refresh rotation, replay revocation and logout invalidation. JWT validation, BCrypt behavior and permissions for all seven roles were checked in the automated suite. The three staff roles were exercised as test fixtures. Operator acceptance did not include live staff sign-in or a live refresh replay test.

## Student approval queue investigation

The College portal loads `GET /api/v1/verification/students` with the current bearer token. The backend derives the reviewer's college from the reviewer's own approved registration, then returns only students registered to that organization whose college registration is unapproved, account status is `PENDING_VERIFICATION`, email is verified, and role is `STUDENT`. Approval repeats those conditions in a college-scoped update. A student with a different college association cannot be listed or approved by this reviewer.

Email confirmation sets `users.email_verified_at`; it does not activate the student or approve the college registration. The expected lifecycle is student registration → email confirmation → college queue → college approval → student login.

In the 9 December 2026 investigation, source review found the queue and approval predicates consistent with this lifecycle. The frontend uses the same-origin Vite `/api/v1` proxy and bearer authorization; no CSRF or direct browser CORS requirement applies to that proxied request. A focused controller regression test now covers the pending/email-verified/role filters, reviewer-college scoping, and rejection of an update that affects no row.

The running Vite frontend returned HTTP 200 for `/verify-email` over `localhost` and `[::1]`; direct `127.0.0.1:5173` was not listening. The Vite-proxied health and database-readiness endpoints returned HTTP 200 / `UP`. These checks establish service connectivity, not the state of a particular student or whether V3 is recorded as applied.

The reported empty queue remains unresolved at the data level. A read-only database check of the student's account status, email-verification timestamp, college registration association and reviewer association, together with `flyway_schema_history`, was unavailable because the available MySQL client had no authorized read-only login. No credentials were requested, and no records or migrations were changed. Do not manually approve or re-associate the student to address this; first verify the two organization IDs and account/registration flags privately, then inspect the authenticated queue response.

## Google Sign-In

Google Sign-In uses a server-side OpenID Connect authorization-code flow. The provider returns to the Vite origin through its `/api/v1` proxy; the browser never receives an access token in a redirect URL. After login, the backend sets an HttpOnly refresh cookie and the frontend obtains the short-lived ExpoSync access token through the existing refresh endpoint. Normal password-based sessions keep their existing `SameSite=Strict` refresh cookie.

Google identity is validated using Spring Security's OIDC token signature, issuer, timestamp, and nonce validation, plus explicit checks for the configured audience, `azp` where present, expiration, stable `sub`, and `email_verified=true`. OAuth `state` is stored in the browser's server session and consumed once; PKCE uses S256. Flow intent is also server-side, single-use, and expires after ten minutes.

Google login finds accounts only by the unique `google_subject`. A matching email does not link an existing account. Account linking requires an active signed-in session and password reauthentication, then rechecks the session and lets the unique database constraint reject an already linked Google identity. Public Google registration is limited to students, college administrators, and industry administrators. Students must select a verified college. New accounts remain pending institutional approval; Google email verification does not activate or approve them. Internal staff and platform administrators cannot use public Google registration.

The V1 `users.google_subject` column already has a unique constraint. No V4 migration is required. With Google credentials absent, the status endpoint reports the disabled state and the frontend disables Google actions; existing password authentication remains available.

Successful login and refresh responses, and the protected `GET /api/v1/auth/me` endpoint, expose `googleLinked` and `passwordAvailable` as booleans. The portal shows **Google account connected** for linked accounts and offers password-confirmed linking only when Google is unlinked and a password is available. The API returns no provider subject, password hash, or password. Refresh tokens travel in HttpOnly cookies, and short-lived access tokens remain in browser memory.

To rerun the linking UI regression, start the Vite development server and run the commands below with Chrome installed. The test intercepts API requests in a separate browser context, including the OAuth authorization navigation.

```powershell
npm.cmd install --prefix .cache/browser playwright-core
node --test scripts/test-google-linking.cjs
```

See [Google authentication](GOOGLE_AUTHENTICATION.md) for startup, operator-reported acceptance, and remaining live checks.

The user later confirmed successful real Gmail verification and email confirmation, successful V1–V3 migration verification, and the student's subsequent approval/sign-in. The earlier approval-queue investigation did not establish when the approval occurred or why the queue was empty at the time.
