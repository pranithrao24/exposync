# ExpoSync — Railway Backend Deployment Guide

This guide covers preparing and operating the ExpoSync Spring Boot backend (`exposync-0.1.0.jar`, Flyway migrations `V1`–`V15`) on Railway without deploying `origin/main` prematurely or storing credentials in Git.

---

## 1. Required Railway Services

Create two services inside a single Railway project:

1. **MySQL 8 Managed Service** (`MySQL`): Persistent managed MySQL 8 database over Railway private networking.
2. **Backend Web Service** (`exposync-backend`): Built from `/backend/Dockerfile`, attached to the GitHub repository, single replica (`1`), exposed via a generated Railway public HTTPS domain.

---

## 2. Exact Deployment Branch

- **GitHub Repository**: `pranithrao24/exposync`
- **Branch**: `feature/backend`
- **Root Directory**: `/backend`
- **Important**: Do **not** deploy `main` yet. `origin/main` (`8e6c2f1`) stops at Phase 8 (`V14`) and does not include Phase 9 subscriptions (`V15`) or Railway deployment readiness (`Dockerfile`, `.dockerignore`, `PORT` binding, headless admin provisioning, production `GoogleOAuthProperties` fix).

---

## 3. Dockerfile Configuration

Build and runtime packaging live in `backend/Dockerfile` with exclusions in `backend/.dockerignore`:

- **Builder stage**: `eclipse-temurin:21-jdk-jammy` normalizes `mvnw` line endings (`CRLF -> LF`) and Linux execute bits, pre-fetches dependencies, and runs `./mvnw -B package` (automated tests run during image build; tests are never skipped).
- **Runtime stage**: `eclipse-temurin:21-jre-jammy` installs `fonts-dejavu-core` (for Unicode certificate PDF generation via PDFBox 3.0.8), creates a non-root system user `exposync`, copies only `target/exposync-0.1.0.jar` into `/app/exposync-0.1.0.jar`, and defaults `SPRING_PROFILES_ACTIVE=mysql` (without `dev`).
- **JVM memory flags**: `-XX:InitialRAMPercentage=25.0 -XX:MaxRAMPercentage=60.0 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom` (container cgroup detection is built into Java 21 on Linux; caps heap around ~307 MB on a 512 MB container to reserve ~205 MB native headroom for Metaspace, thread stacks, JDBC, and PDFBox).
- **Entrypoint**: Uses `exec java $JAVA_OPTS -jar /app/exposync-0.1.0.jar "$@"` so runtime arguments forward cleanly when appending CLI overrides without altering normal container startup. Note that in Railway Dashboard, clearing **Custom Start Command** restores the Dockerfile `ENTRYPOINT` cleanly for normal traffic.

---

## 4. MySQL Private Networking

Connect `exposync-backend` to the Railway `MySQL` service over Railway's private network (`*.railway.internal`), **not** a public TCP proxy.

**Assumed Railway Managed MySQL reference conventions (confirm exact service name and variable keys in your Railway MySQL service → *Variables* tab before deploying):**

```env
EXPOSYNC_DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true
```

Notes:
- Confirmed application/backend variable names: `EXPOSYNC_DB_URL`, `EXPOSYNC_DB_USERNAME`, `EXPOSYNC_DB_PASSWORD`, `EXPOSYNC_FLYWAY_USERNAME`, `EXPOSYNC_FLYWAY_PASSWORD`.
- Dashboard-confirmation assumptions: Railway service name (`MySQL`) and template variables (`MYSQLHOST`, `MYSQLPORT`, `MYSQLDATABASE`, `MYSQLUSER`, `MYSQLPASSWORD`) must match what Railway generated for your MySQL service.
- Keep Railway's managed MySQL **Public Networking disabled** by default. Only enable a temporary TCP proxy when explicitly performing an authorized remote administrative/migration task, then disable it immediately afterward.
- **`useSSL=false` assumption**: Acceptable **strictly** for traffic traversing Railway's isolated private network (`*.railway.internal`) where TLS is not configured on the internal socket. **Never** use `useSSL=false` over a public TCP proxy or external internet database connection (use `sslMode=REQUIRED` or `VERIFY_CA` / `VERIFY_IDENTITY` if ever connecting publicly).

---

## 5. Database Account Preparation

`application-mysql.yml` separates **runtime DML credentials** (`EXPOSYNC_DB_USERNAME`) from **Flyway DDL credentials** (`EXPOSYNC_FLYWAY_USERNAME`):

- **Option A — Least-Privilege Split (Recommended when you provision custom users via temporary admin access or `railway connect MySQL`)**:
  Create a Flyway migrator account (`exposync_migrator`) with schema privileges on the target database, and an application runtime account (`exposync_app`) limited strictly to `SELECT, INSERT, UPDATE, DELETE` on `<MYSQLDATABASE>.*` (no `CREATE`, `ALTER`, `DROP`, `GRANT`).
- **Option B — Managed Single-User Fallback (Railway Trial default `MYSQLUSER`)**:
  If no separate least-privilege runtime user has been created yet, point both `EXPOSYNC_DB_*` and `EXPOSYNC_FLYWAY_*` to `${{MySQL.MYSQLUSER}}` / `${{MySQL.MYSQLPASSWORD}}`. Follow up by creating a dedicated DML-only `exposync_app` user once initial schema `V1`–`V15` applies.

Confirm database encoding (`utf8mb4`) and UTC timezone enforcement (both Hikari `connectionTimeZone=UTC` and Flyway `SET time_zone = '+00:00'` are pre-configured in `application-mysql.yml`).

---

## 6. Required Environment Variables

Copy-ready Railway service template for `exposync-backend` (**replace placeholder values in Railway Dashboard; never commit real secrets**):

### Core Required Variables

```env
SPRING_PROFILES_ACTIVE=mysql
EXPOSYNC_DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?allowPublicKeyRetrieval=true&useSSL=false
EXPOSYNC_DB_USERNAME=<EXPOSYNC_APP_OR_MYSQL_USER>
EXPOSYNC_DB_PASSWORD=<EXPOSYNC_APP_OR_MYSQL_PASSWORD>
EXPOSYNC_FLYWAY_USERNAME=<EXPOSYNC_MIGRATOR_OR_MYSQL_USER>
EXPOSYNC_FLYWAY_PASSWORD=<EXPOSYNC_MIGRATOR_OR_MYSQL_PASSWORD>
EXPOSYNC_JWT_SECRET=<BASE64_ENCODED_32_PLUS_RANDOM_BYTES>
EXPOSYNC_EMAIL_MODE=disabled
EXPOSYNC_PUBLIC_VERIFY_BASE_URL=https://<FINAL_OR_LOCAL_FRONTEND_HOST>/verify-certificate
```

Notes:
- `PORT` is injected automatically by Railway at runtime and read by `server.port: ${PORT:8080}`. Do **not** hardcode `PORT` unless overriding for testing.
- During Developer 2's initial local Vite testing (`http://localhost:5173`), `EXPOSYNC_PUBLIC_VERIFY_BASE_URL` may temporarily remain `http://localhost:5173/verify-certificate` so QR verification links inside generated demo PDFs open locally. Switch to `https://<deployed-frontend-domain>/verify-certificate` before final deployment.

### Optional Integration Variables (Add Only When Ready)

**Google OAuth** *(keep unset until a same-origin HTTPS frontend domain is live)*:
```env
EXPOSYNC_GOOGLE_CLIENT_ID=<GOOGLE_CLIENT_ID>
EXPOSYNC_GOOGLE_CLIENT_SECRET=<GOOGLE_CLIENT_SECRET>
EXPOSYNC_GOOGLE_REDIRECT_URI=https://<PUBLIC_FRONTEND_OR_BACKEND_HTTPS_DOMAIN>/api/v1/login/oauth2/code/google
```

**Razorpay Test Mode** *(strictly `rzp_test_*`; unconfigured returns HTTP `503`)*:
```env
EXPOSYNC_RAZORPAY_KEY_ID=rzp_test_<KEY_ID>
EXPOSYNC_RAZORPAY_KEY_SECRET=<KEY_SECRET>
EXPOSYNC_RAZORPAY_WEBHOOK_SECRET=<WEBHOOK_SECRET>
```

**SMTP Email Delivery** *(only if outbound SMTP works on your hosting tier; otherwise keep `EXPOSYNC_EMAIL_MODE=disabled`)*:
```env
EXPOSYNC_EMAIL_MODE=smtp
EXPOSYNC_SMTP_HOST=<SMTP_HOST>
EXPOSYNC_SMTP_PORT=587
EXPOSYNC_SMTP_USERNAME=<SMTP_USERNAME>
EXPOSYNC_SMTP_PASSWORD=<SMTP_PASSWORD>
EXPOSYNC_SMTP_FROM=no-reply@<VERIFIED_SENDER_DOMAIN>
EXPOSYNC_EMAIL_VERIFY_URL=https://<PUBLIC_FRONTEND_DOMAIN>/verify-email
EXPOSYNC_EMAIL_TOKEN_MINUTES=30
```

**Attendance QR Tuning** *(optional overrides)*:
```env
EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS=300
EXPOSYNC_ATTENDANCE_EARLY_OPEN_MINUTES=30
EXPOSYNC_ATTENDANCE_LATE_CLOSE_MINUTES=60
```

---

## 7. Secure JWT Secret Generation

`AccessTokens` requires `EXPOSYNC_JWT_SECRET` to decode to at least **32 random bytes** (256-bit HS256 signing key). Generate one locally without printing or storing it in Git:

- **Linux / macOS / Git Bash**:
  ```bash
  openssl rand -base64 48
  ```
- **Windows PowerShell**:
  ```powershell
  [Convert]::ToBase64String((1..48 | ForEach-Object { [byte](Get-Random -Minimum 0 -Maximum 256) }))
  ```
  *(Prefer cryptographic RNG in PowerShell)*:
  ```powershell
  $bytes = New-Object byte[] 48; [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes); [Convert]::ToBase64String($bytes)
  ```

Paste the generated string directly into Railway's `EXPOSYNC_JWT_SECRET` variable field.

---

## 8. Administrator Provisioning

ExpoSync never seeds default administrator passwords. Inside a cloud container without an interactive TTY (`System.console() == null`), `AdministratorProvisioning` (`@Profile("mysql & provision-admin")`) supports **one-time headless execution**:

1. Ensure the service environment already has working `EXPOSYNC_DB_URL`, `EXPOSYNC_DB_USERNAME`, `EXPOSYNC_DB_PASSWORD`, `EXPOSYNC_FLYWAY_USERNAME`, and `EXPOSYNC_FLYWAY_PASSWORD`.
2. Add temporary Railway variables on the backend service (or pass them strictly inside an isolated `railway run` / one-time shell session):
   - `EXPOSYNC_ADMIN_EMAIL=<verified-admin-email>`
   - `EXPOSYNC_ADMIN_PASSWORD=<strong-12-to-72-byte-passphrase>`
3. Run the one-time provisioning command (either via Railway CLI `railway ssh` interactive prompt, or a temporary Start Command override for a single deploy, then immediately reverting):
   ```sh
   java $JAVA_OPTS -jar /app/exposync-0.1.0.jar --spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none
   ```
4. Confirm output reads `Administrator account provisioned.` (no email or password is ever logged). Flyway `V1`–`V15` also initializes cleanly on a fresh database during this first command.
5. **Immediately delete `EXPOSYNC_ADMIN_EMAIL` and `EXPOSYNC_ADMIN_PASSWORD`** from Railway variables and restore the default Docker `ENTRYPOINT` (clear any custom `Start Command` override) before resuming normal web traffic (`SPRING_PROFILES_ACTIVE=mysql`).

Safeguards verified in automated and isolated MySQL checks:
- Running duplicate emails fails (`DuplicateKeyException`) and **never resets** an existing administrator password.
- Normal web startup (`SPRING_PROFILES_ACTIVE=mysql`) never loads `AdministratorProvisioning`, even if env vars remain present.

---

## 9. Deployment Settings (Railway Dashboard)

Configure `exposync-backend` → **Settings**:

| Setting | Exact Value |
|---|---|
| Source Repo | `pranithrao24/exposync` |
| Branch | `feature/backend` |
| Root Directory | `/backend` |
| Builder | `Dockerfile` (`backend/Dockerfile`) |
| Custom Start Command | *(Leave empty so Dockerfile `ENTRYPOINT` runs)* |
| Healthcheck Path | `/api/v1/health/db` |
| Healthcheck Timeout | `120` seconds (allows cold JVM + initial Flyway check) |
| Replicas | `1` (required for per-JVM auth/verify rate-limiters & low cost) |
| Restart Policy | `On Failure` |

---

## 10. Health Endpoint Verification

Two unauthenticated GET endpoints are permitted in `SecurityConfiguration`:

1. `GET https://<RAILWAY_DOMAIN>/api/v1/health`
   - **200 OK**: `{"status":"UP","application":"ExpoSync","version":"0.1.0"}`
2. `GET https://<RAILWAY_DOMAIN>/api/v1/health/db`
   - **200 OK**: `{"status":"UP"}`
   - **503 Service Unavailable**: `{"status":"DOWN"}` (SQL/connection errors intentionally hidden).

Verify both return `200` right after the first deploy.

---

## 11. Public Domain Generation

In `exposync-backend` → **Settings → Networking → Public Networking**:
1. Click **Generate Domain** to obtain Railway's managed HTTPS domain (`https://<service>.up.railway.app`).
2. Share this HTTPS URL with Developer 2 for Vite proxy integration (`EXPOSYNC_BACKEND_URL`).
3. Confirm `EXPOSYNC_DB_URL` continues using private networking (`*.railway.internal`), keeping MySQL unreachable from the public internet.

---

## 12. Developer 2 Frontend Configuration & Acceptance Checks

Developer 2 configures local React + Vite without modifying committed frontend code:

```env
EXPOSYNC_BACKEND_URL=https://<ACTUAL_RAILWAY_DOMAIN>
VITE_API_URL=/api/v1
```

Vite proxies `/api/v1/*` with `changeOrigin: true` while keeping the browser on `http://localhost:5173`, preserving `HttpOnly`, `SameSite=Strict`, and `Secure` refresh cookies alongside `X-ExpoSync-Auth: 1`.

**Required live browser acceptance suite after Railway deployment (must all be executed, not assumed)**:
1. **Login**: Email/password login succeeds (`200`), returns JWT `accessToken`, and sets `exposync_refresh`.
2. **Authenticated API requests**: Portal and role-protected endpoints succeed with `Authorization: Bearer <token>`.
3. **Refresh-token rotation**: `POST /api/v1/auth/refresh` succeeds with `X-ExpoSync-Auth: 1`, rotates the refresh cookie, and rejects replay of the previous refresh cookie (`401`).
4. **Logout**: `POST /api/v1/auth/logout` clears `exposync_refresh` (`Max-Age=0`) and revokes session reuse.
5. **Secure cookies**: Verify `Set-Cookie` contains `HttpOnly`, `Secure`, `SameSite=Strict`, and `Path=/api/v1/auth`, and check whether Chrome/Vite localhost proxy retains `Secure` cookies over HTTP `localhost:5173`.
6. **CSRF header enforcement**: Requests to `/api/v1/auth/login`, `/refresh`, and `/logout` without `X-ExpoSync-Auth: 1` return `403`.
7. **File downloads**: Certificate PDF download (`application/pdf`) and org evidence downloads work through the Vite proxy without Axios `5000ms` timeout failures.
8. **Certificate verification**: `GET /api/v1/public/certificates/verify?reference=...` succeeds unauthenticated with masked privacy defaults and valid embedded QR navigation.

---

## 13. Troubleshooting

- **Startup fails with `AccessTokens` / `EXPOSYNC_JWT_SECRET`**: Ensure `EXPOSYNC_JWT_SECRET` is valid Base64 decoding to `>= 32` bytes.
- **Healthcheck fails `/api/v1/health/db` with `503`**: Verify `${{MySQL.MYSQLHOST}}` private hostname reference, confirm `MySQL` service is running in the same Railway environment, and check `EXPOSYNC_DB_USERNAME`/`EXPOSYNC_DB_PASSWORD`.
- **Flyway permission error on startup**: Confirm `EXPOSYNC_FLYWAY_USERNAME` has `CREATE`/`ALTER`/`INSERT` privileges on `${{MySQL.MYSQLDATABASE}}`.
- **`AdministratorProvisioning` throws `IllegalStateException`**: Both `EXPOSYNC_ADMIN_EMAIL` and `EXPOSYNC_ADMIN_PASSWORD` must be set together during one-time `provision-admin` execution when no interactive console exists.
- **`403` on `/api/v1/auth/login` or `/refresh` via Vite**: Confirm Vite sends `X-ExpoSync-Auth: 1` (`frontend/src/services/api.ts`) and `/api/v1` proxy has `changeOrigin: true` without stripping cookies.
- **5xx `/error` payload check**: `server.error.include-*` keeps stack traces, messages, binding errors, and exceptions suppressed; inspect Railway service deployment logs directly for root causes.

---

## 14. Trial Resource and Credit Monitoring

- Railway Free Trial grants **$5 credits** with tight RAM ceilings (~512 MB per container).
- Observed local Windows JVM baseline (with `-Xmx358m` under Java 21): **273.5 MB Working Set / 314.2 MB Private Bytes** at idle/after auth verification. **Actual Linux container cgroup memory compatibility has not yet been measured locally** (because Docker is unavailable here) and must be verified on live Railway Metrics upon first deploy.
- To preserve ~205 MB native memory headroom (Metaspace, thread stacks, JDBC buffers, PDFBox) on 512 MB containers, `Dockerfile` configures `-XX:InitialRAMPercentage=25.0 -XX:MaxRAMPercentage=60.0`. Monitor Railway **Metrics** (Memory + CPU + Disk I/O) and **Usage / Billing** daily:
  - Keep **Replicas = 1** (`mysql` + `exposync-backend`).
  - If PDFBox / concurrent traffic pushes container RSS near the ceiling, adjust `JAVA_OPTS` (`-XX:MaxRAMPercentage=55.0` or explicit `-Xmx256m`) in Railway service variables.
  - Enable **App Sleeping** only if acceptable for demos (cold JVM restart takes ~6–10s, which may hit Frontend Axios `5000ms` timeout on the first woken request).

---

## 15. Known Limitations

1. **Email delivery (`EXPOSYNC_EMAIL_MODE=disabled`)**: Railway trial containers may block outbound SMTP ports (`25`/`465`/`587`). When `EXPOSYNC_EMAIL_MODE=disabled`, public self-registration endpoints that depend on verification token delivery (`/api/v1/auth/register/student`, `/college`, `/industry`, `/email/resend`, `/email/verify`) cannot complete email verification without either a verified SMTP host/API relay or HTTPS-based email provider follow-up; accounts remain unverified (`PENDING_VERIFICATION`), and verification tokens are never logged or leaked.
2. **Forwarded headers & per-IP rate limiting**: `server.forward-headers-strategy` is intentionally **not** set to `framework` because blind header trust allows client-supplied `X-Forwarded-For` headers to bypass login and public certificate verification (`60 req/min/IP`) rate limits. Until Railway's ingress trusted-proxy CIDR model is explicitly validated, `request.getRemoteAddr()` sees Railway's reverse-proxy peer IP (causing rate-limit buckets to be shared per proxy peer across traffic behind that proxy).
3. **Google OAuth disabled during localhost Vite testing**: Non-`dev` profiles enforce HTTPS redirect URIs (`https://.../api/v1/login/oauth2/code/google`). Keep `EXPOSYNC_GOOGLE_CLIENT_ID` unset until deployed behind a same-origin HTTPS frontend domain.
4. **Local Docker container execution unverified**: `docker` CLI is not installed on the development workstation, so `backend/Dockerfile` image builds and Linux container runtime execution remain to be verified during Railway deployment build logs.
5. **Razorpay Test Mode unconfigured by default**: Leave `EXPOSYNC_RAZORPAY_*` unset until test credentials are provisioned; payment order endpoints safely return HTTP `503`.

---

## 16. Rollback Procedure

1. **Application rollback**: In Railway → `exposync-backend` → **Deployments**, click **Redeploy / Rollback** on the last healthy deployment, or temporarily disable public networking under **Settings → Networking** while diagnosing.
2. **Configuration rollback**: Revert erroneous environment variable edits or remove lingering `EXPOSYNC_ADMIN_*` / custom `Start Command` flags and redeploy.
3. **Database safety (`flyway.clean-disabled: true`)**: Never run `flyway clean`. Restore from a Railway MySQL snapshot taken before any schema upgrade if database rollback is required.
