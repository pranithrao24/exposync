# ExpoSync — Railway Backend Deployment Guide

This guide covers preparing and operating the ExpoSync Spring Boot backend (`exposync-0.1.0.jar`, Flyway migrations `V1`–`V15` live; `V16`–`V19` ready on local `feature/backend` awaiting coordinated deploy) on Railway without deploying `origin/main` prematurely or storing credentials in Git.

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
EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL=https://<FINAL_OR_LOCAL_FRONTEND_HOST>/shared-passport
```

Notes:
- `PORT` is injected automatically by Railway at runtime and read by `server.port: ${PORT:8080}`. Do **not** hardcode `PORT` unless overriding for testing.
- During Developer 2's initial local Vite testing (`http://localhost:5173`), `EXPOSYNC_PUBLIC_VERIFY_BASE_URL` and `EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL` may temporarily remain on `http://localhost:5173/...` so QR/share links open locally. Switch to the actual deployed HTTPS frontend origin once provisioned; do not assume an unverified production frontend URL.

### Optional Integration Variables & External Setup Steps (Add Only When Ready)

#### A. Google OAuth 2.0 (OpenID Connect)

*Keep `EXPOSYNC_GOOGLE_CLIENT_ID` and `EXPOSYNC_GOOGLE_CLIENT_SECRET` unset until a same-origin HTTPS frontend domain is live (or local Vite `dev` proxy is used).* Partial configuration fails startup cleanly; leaving both unset starts safely with `GET /api/v1/auth/google/status` returning `{"enabled":false}`.

```env
EXPOSYNC_GOOGLE_CLIENT_ID=<GOOGLE_CLIENT_ID>
EXPOSYNC_GOOGLE_CLIENT_SECRET=<GOOGLE_CLIENT_SECRET>
EXPOSYNC_GOOGLE_REDIRECT_URI=https://<PUBLIC_FRONTEND_ORIGIN>/api/v1/login/oauth2/code/google
```

Beginner Google Cloud Console setup steps (create manually under your organization/project — never commit secrets):
1. Open Google Cloud Console → **APIs & Services → Google Auth platform → Audience / Branding** and configure the consent screen (scopes requested by ExpoSync: `openid`, `email`, `profile`).
2. Under **Clients → Create Client**, choose **Web application**.
3. Under **Authorized JavaScript origins**, add your exact origin:
   - Production (once deployed): `https://<PUBLIC_FRONTEND_ORIGIN>`
   - Local development: `http://localhost:5173`
4. Under **Authorized redirect URIs**, add the exact callback path `/api/v1/login/oauth2/code/google`:
   - Production (once deployed): `https://<PUBLIC_FRONTEND_ORIGIN>/api/v1/login/oauth2/code/google`
   - Local development: `http://localhost:5173/api/v1/login/oauth2/code/google`
5. Ensure your reverse proxy or frontend origin forwards `/api/v1/*` and `/api/v1/oauth2/authorization/google` + `/api/v1/login/oauth2/code/google` same-origin with cookies intact.
6. Set `EXPOSYNC_GOOGLE_CLIENT_ID`, `EXPOSYNC_GOOGLE_CLIENT_SECRET`, and `EXPOSYNC_GOOGLE_REDIRECT_URI` in Railway service variables. Note that Google OAuth requires college approval for new students and Platform Admin approval for new organizations; password accounts must re-enter their password to link Google.

#### B. SMTP Email Delivery (Verification & Staff Invitations)

*Uses Spring Mail (`JavaMailSenderImpl`) over authenticated `STARTTLS` (`587`). Keep `EXPOSYNC_EMAIL_MODE=disabled` until SMTP credentials and a verified sender domain are ready.* In `disabled` mode, self-registration remains `PENDING_VERIFICATION` and staff invitation endpoints return `503 SERVICE_UNAVAILABLE` safely without failing startup or logging tokens.

```env
EXPOSYNC_EMAIL_MODE=smtp
EXPOSYNC_SMTP_HOST=<SMTP_HOST>
EXPOSYNC_SMTP_PORT=587
EXPOSYNC_SMTP_USERNAME=<SMTP_USERNAME>
EXPOSYNC_SMTP_PASSWORD=<SMTP_PASSWORD>
EXPOSYNC_SMTP_FROM=no-reply@<VERIFIED_SENDER_DOMAIN>
EXPOSYNC_EMAIL_VERIFY_URL=https://<PUBLIC_FRONTEND_ORIGIN>/verify-email
EXPOSYNC_EMAIL_TOKEN_MINUTES=30
```

Beginner SMTP setup prerequisites:
1. Choose an authenticated SMTP relay provider (e.g., Gmail App Password on `smtp.gmail.com:587` for small tests, or Brevo / Resend SMTP / Postmark / Amazon SES on port `587` with `STARTTLS` and TLS certificate hostname match).
2. Verify your sender identity/domain in the SMTP provider dashboard (for custom domains, configure DNS SPF and DKIM records so `EXPOSYNC_SMTP_FROM` is authorized; `EXPOSYNC_SMTP_FROM` must be a single mailbox address without display-name wrapping).
3. Ensure your Railway tier permits outbound TCP egress on port `587` (some trial environments restrict SMTP ports; verify with an authorized recipient email test before declaring external delivery operational).
4. Set `EXPOSYNC_EMAIL_VERIFY_URL` to the exact `/verify-email` route on your frontend (`https://<PUBLIC_FRONTEND_ORIGIN>/verify-email`). Staff invitation links automatically derive `/faculty-invite#token=...` and `/industry-invite#token=...` on that same origin.

#### C. Razorpay Test Mode

*(Strictly `rzp_test_*`; live keys are rejected and unconfigured returns HTTP `503`)*:
```env
EXPOSYNC_RAZORPAY_KEY_ID=rzp_test_<KEY_ID>
EXPOSYNC_RAZORPAY_KEY_SECRET=<KEY_SECRET>
EXPOSYNC_RAZORPAY_WEBHOOK_SECRET=<WEBHOOK_SECRET>
```

#### D. Attendance QR Tuning *(optional overrides)*:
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
2. **Forwarded headers & per-IP rate limiting**: `server.forward-headers-strategy` is intentionally **not** set to `framework` because blind header trust allows client-supplied `X-Forwarded-For` headers to bypass login and public certificate verification (`60 req/min/IP`) rate limits. Until Railway's ingress trusted-proxy CIDR model is explicitly validated, `request.getRemoteAddr()` sees Railway's reverse-proxy peer IP (so `/api/v1/auth/login` allows `10` attempts per `60s` window per proxy peer — avoid rapid bursts across accounts within 60 seconds during manual demos).
3. **Google OAuth disabled during localhost Vite testing**: Non-`dev` profiles enforce HTTPS redirect URIs (`https://.../api/v1/login/oauth2/code/google`). Keep `EXPOSYNC_GOOGLE_CLIENT_ID` unset until deployed behind a same-origin HTTPS frontend domain.
4. **Local Docker container execution unverified**: `docker` CLI is not installed on the development workstation, so `backend/Dockerfile` image builds and Linux container runtime execution remain to be verified during Railway deployment build logs.
5. **Razorpay Test Mode unconfigured by default**: Leave `EXPOSYNC_RAZORPAY_*` unset until test credentials are provisioned; payment order endpoints safely return HTTP `503`.

---

## 16. Rollback Procedure

1. **Application rollback**: In Railway → `exposync-backend` → **Deployments**, click **Redeploy / Rollback** on the last healthy deployment, or temporarily disable public networking under **Settings → Networking** while diagnosing.
2. **Configuration rollback**: Revert erroneous environment variable edits or remove lingering `EXPOSYNC_ADMIN_*`, `EXPOSYNC_DEMO_*`, or custom `Start Command` flags and redeploy.
3. **Database safety (`flyway.clean-disabled: true`)**: Never run `flyway clean`. Restore from a verified logical `mysqldump` backup (or Railway snapshot on Pro) before any destructive schema change.

---

## 17. Logical Cloud Backup (MySQL 9.7.4 Trial Plan)

Railway Trial runs **MySQL `9.7.4`** and restricts managed snapshots to Pro plans. Export and verify a logical backup cleanly before writing cloud demo data:

1. **Read-only inspection over `railway ssh` (using `bash` with `set -euo pipefail`; zero CLI password args)**:
   ```powershell
   railway ssh -s MySQL -- "echo c2V0IC1ldW8gcGlwZWZhaWwKTVlTUUxfUFdEPSIkTVlTUUxfUk9PVF9QQVNTV09SRCIgbXlzcWwgLWggMTI3LjAuMC4xIC11IHJvb3QgLUQgIiRNWVNRTERBVEFCQVNFIiAtZSAiU0VMRUNUIFZFUlNJT04oKSBBUyBteXNxbF92ZXJzaW9uOyBTRUxFQ1QgQ09VTlQoKikgQVMgdGFibGVfY291bnQgRlJPTSBpbmZvcm1hdGlvbl9zY2hlbWEudGFibGVzIFdIRVJFIHRhYmxlX3NjaGVtYSA9IERBVEFCQVNFKCk7IFNFTEVDVCBpbnN0YWxsZWRfcmFuaywgdmVyc2lvbiwgZGVzY3JpcHRpb24sIHN1Y2Nlc3MgRlJPTSBmbHl3YXlfc2NoZW1hX2hpc3RvcnkgT1JERVIgQlkgaW5zdGFsbGVkX3Jhbms7IFNFTEVDVCAoU0VMRUNUIENPVU5UKCopIEZST00gdXNlcnMpIEFTIHVzZXJzLCAoU0VMRUNUIENPVU5UKCopIEZST00gb3JnYW5pemF0aW9ucykgQVMgb3JncywgKFNFTEVDVCBDT1VOVCgqKSBGUk9NIHN1YnNjcmlwdGlvbl9wbGFucykgQVMgc3Vic2NyaXB0aW9uX3BsYW5zOyIK | base64 -d | bash"
   ```
2. **Export transactional backup outside Git with ACL enforcement, `set -euo pipefail`, completion markers, and cleanup on failure**:
   ```powershell
   $ErrorActionPreference = 'Stop'
   $backupDir = Join-Path $env:USERPROFILE "exposync-backups"
   New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
   icacls $backupDir /inheritance:r /grant "$($env:USERNAME):(OI)(CI)F" | Out-Null
   if ($LASTEXITCODE -ne 0) { throw "Failed to restrict ACLs on $backupDir (exit $LASTEXITCODE)" }

   $stamp = (Get-Date).ToUniversalTime().ToString("yyyyMMdd-HHmmssZ")
   $sqlPath = Join-Path $backupDir "exposync-railway-$stamp.sql"
   $gzPath  = "$sqlPath.gz"
   $b64Path = "$sqlPath.b64.tmp"

   try {
       railway ssh -s MySQL -- "echo c2V0IC1ldW8gcGlwZWZhaWwKcHJpbnRmICdFWFBPU1lOQ19CQUNLVVBfQkVHSU5cbicKTVlTUUxfUFdEPSIkTVlTUUxfUk9PVF9QQVNTV09SRCIgbXlzcWxkdW1wIC0tc2luZ2xlLXRyYW5zYWN0aW9uIC0tcm91dGluZXMgLS10cmlnZ2VycyAtLWV2ZW50cyAtLWhleC1ibG9iIC0tc2V0LWd0aWQtcHVyZ2VkPU9GRiAiJE1ZU1FMREFUQUJBU0UiIHwgZ3ppcCAtOSB8IGJhc2U2NApwcmludGYgJ1xuRVhQT1NZTkNfQkFDS1VQX0VORFxuJwo= | base64 -d | bash" | Set-Content -Path $b64Path -Encoding Ascii
       if ($LASTEXITCODE -ne 0) { throw "Remote mysqldump pipeline failed with exit code $LASTEXITCODE" }

       python -c "import base64, gzip, hashlib, pathlib, sys
raw = pathlib.Path(sys.argv[1]).read_text(encoding='ascii')
b = raw.find('EXPOSYNC_BACKUP_BEGIN')
e = raw.find('EXPOSYNC_BACKUP_END', b if b >= 0 else 0)
assert b != -1 and e > b, 'Missing backup markers (remote export aborted cleanly)'
payload = ''.join(raw[b + len('EXPOSYNC_BACKUP_BEGIN'):e].split())
gz = base64.b64decode(payload, validate=True)
sql = gzip.decompress(gz)
text = sql.decode('utf-8')
assert '-- MySQL dump' in text and '-- Dump completed on' in text[-512:] and 'flyway_schema_history' in text, 'Backup verification failed'
pathlib.Path(sys.argv[2]).write_bytes(gz)
pathlib.Path(sys.argv[3]).write_bytes(sql)
print('TIMESTAMP_UTC:', sys.argv[4])
print('SQL_PATH:', sys.argv[3])
print('GZ_PATH:', sys.argv[2])
print('GZ_BYTES:', len(gz))
print('SQL_BYTES:', len(sql))
print('SQL_SHA256:', hashlib.sha256(sql).hexdigest())
print('GZ_SHA256:', hashlib.sha256(gz).hexdigest())" $b64Path $gzPath $sqlPath $stamp
       if ($LASTEXITCODE -ne 0) { throw "Backup decoding/validation failed with exit code $LASTEXITCODE" }
   } catch {
       Remove-Item -Force $gzPath, $sqlPath -ErrorAction SilentlyContinue
       throw
   } finally {
       Remove-Item -Force $b64Path -ErrorAction SilentlyContinue
   }
   ```
   - **Fallback only if SSH streaming is unavailable**: Briefly enable Railway Public Networking TCP Proxy, export from a MySQL 9.7-compatible client via `MYSQL_PWD` / `--defaults-extra-file` (with TLS enforced, **not** `useSSL=false`), checksum, and **disable Public Networking immediately**.
3. **Verify backup recoverability against an isolated disposable local MySQL `9.7.4` instance ($0.00 cloud cost)**:
   - Lowest-cost exact match: extract Oracle's official MySQL `9.7.4` Win64 ZIP archive into a disposable directory outside Git (`C:\Users\sajeed\mysql-9.7.4-isolated`), initialize via `mysqld.exe --no-defaults --initialize-insecure` on `127.0.0.1` + an ephemeral port (`--mysqlx=0`), restore `.sql` into an empty disposable schema (never live Railway or local dev schema), and verify table counts (`58` tables), record counts, FK constraints (`166` FKs), `flyway_schema_history` (`15` successful migrations, max version `15`), `ExpoSyncApplication` boot with `SPRING_PROFILES_ACTIVE=mysql`, `/api/v1/health` (`200`), and `/api/v1/health/db` (`200`).
   - **Verified baseline (2026-12-12, timestamp `20261212-133456Z`)**: Restored `120,733`-byte production export onto isolated MySQL `9.7.4` (`58` tables, `V1`–`V15` successful, `166` FKs, `1` `ACTIVE` verified `PLATFORM_ADMIN`, `0` orgs, `4` plans) and verified isolated `mysql`-profile backend `/api/v1/health` (`200`) and `/api/v1/health/db` (`200`).

---

## 18. Controlled One-Time Demo Provisioning Procedure (`DemoAccountProvisioning`)

`DemoAccountProvisioning` runs **strictly** inside `@Profile("mysql & provision-admin")` with `--spring.main.web-application-type=none` and `--exposync.demo.mode=...` (mutually exclusive with `AdministratorProvisioning`, rejects `WebApplicationContext`, inactive during normal `mysql` web runtime, zero public endpoints).

Because public `POST /api/v1/auth/register/*` endpoints return `202 Accepted` with empty bodies (preserving registration email privacy), `verify-registered-emails` enforces **both** explicit operator-confirmed IDs and cryptographic `BCrypt` password ownership proof (`PasswordEncoder.matches`) so an external attacker preemptively squatting an `@exposync.example` email cannot hijack verification:

1. **Step 1 (Confirm Existing `PLATFORM_ADMIN` Identity — Do Not Hardcode IDs in Source)**:
   - Use your existing verified `ACTIVE` `PLATFORM_ADMIN` account (confirmed `User ID = 1` in Railway MySQL `9.7.4`) or, only if desired separately, provision an administrator via `AdministratorProvisioning`. Pass its ID explicitly via `--exposync.demo.admin-user-id=<ADMIN_USER_ID>`.
2. **Step 2 (Organization Registrations via Real Public APIs)**:
   - Register `college.admin@exposync.example` (`ExpoSync Demo Institute of Technology`) and `industry.admin@exposync.example` (`ExpoSync Demo Manufacturing Technologies`) via `POST /api/v1/auth/register/{college|industry}` with `DEMONSTRATION ONLY` PNG/PDF verification fixtures and strong generated passwords (`EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD`, `EXPOSYNC_DEMO_INDUSTRY_ADMIN_PASSWORD`).
   - Query `GET /api/v1/admin/users?search=@exposync.example` and `GET /api/v1/admin/organizations?search=ExpoSync%20Demo` (or inspect `users` / `account_registrations` read-only) as your authenticated `PLATFORM_ADMIN` to note exact `<COLLEGE_ADMIN_USER_ID>`, `<COLLEGE_ID>`, `<INDUSTRY_ADMIN_USER_ID>`, and `<INDUSTRY_ID>`.
3. **Step 3 (Bounded Email-Verification Exception with ID + Password Ownership)**:
   Pass the registration passwords via transient subshell env (never saved permanently on the Railway service):
   ```sh
   railway ssh --service ExpoSync -- 'EXPOSYNC_DEMO_COLLEGE_ADMIN_PASSWORD=<COL_SECRET> EXPOSYNC_DEMO_INDUSTRY_ADMIN_PASSWORD=<IND_SECRET> java $JAVA_OPTS -jar /app/exposync-0.1.0.jar --spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none --exposync.demo.mode=verify-registered-emails --exposync.demo.admin-user-id=<ADMIN_USER_ID> --exposync.demo.emails=college.admin@exposync.example,industry.admin@exposync.example --exposync.demo.college-admin-user-id=<COLLEGE_ADMIN_USER_ID> --exposync.demo.college-id=<COLLEGE_ID> --exposync.demo.industry-admin-user-id=<INDUSTRY_ADMIN_USER_ID> --exposync.demo.industry-id=<INDUSTRY_ID>'
   ```
   - Validates `admin_user_id` (`PLATFORM_ADMIN`, `ACTIVE`, verified, standalone), IDs, roles, org bindings, uploaded document `uploaded_by`, and `BCrypt` password match atomically before setting `email_verified_at`. Records `DEMO_EMAIL_VERIFIED` attributed to `actor_id = <ADMIN_USER_ID>`.
   - **Idempotency**: Retrying an already email-verified matching account reports `0 account(s) updated`; any mismatch rolls back the entire transaction cleanly.
4. **Step 4 (Normal Platform Admin Org Approvals)**:
   - Log in as your verified `PLATFORM_ADMIN`, accept all uploaded verification documents, and approve both organizations via normal `/admin` APIs/UI (`GET /api/v1/auth/colleges` now lists the demo college).
5. **Step 5 (Department + Student Registration + Verification + Approval)**:
   - Log in as `college.admin@exposync.example`, create `Computer Science and Engineering` (`POST /api/v1/college/departments`), and register `student@exposync.example` (`POST /api/v1/auth/register/student`) with strong `<STU_SECRET>`.
   - Obtain `<STUDENT_USER_ID>` (`GET /api/v1/admin/users` or `/api/v1/college/students`) and verify atomically:
     ```sh
     railway ssh --service ExpoSync -- 'EXPOSYNC_DEMO_STUDENT_PASSWORD=<STU_SECRET> java $JAVA_OPTS -jar /app/exposync-0.1.0.jar --spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none --exposync.demo.mode=verify-registered-emails --exposync.demo.admin-user-id=<ADMIN_USER_ID> --exposync.demo.emails=student@exposync.example --exposync.demo.student-user-id=<STUDENT_USER_ID> --exposync.demo.student-college-id=<COLLEGE_ID>'
     ```
   - Approve the student via `POST /api/v1/verification/students/<STUDENT_USER_ID>/approve` and assign `Computer Science and Engineering` + roll number (`PATCH /api/v1/college/students/<STUDENT_USER_ID>`).
6. **Step 6 (One-Time Demo Staff Provisioning Bound to Confirmed Org IDs)**:
   Pass three distinct strong passwords via transient subshell env:
   ```sh
   railway ssh --service ExpoSync -- 'EXPOSYNC_DEMO_FACULTY_PASSWORD=<FAC_SECRET> EXPOSYNC_DEMO_SUPERVISOR_PASSWORD=<SUP_SECRET> EXPOSYNC_DEMO_MENTOR_PASSWORD=<MEN_SECRET> java $JAVA_OPTS -jar /app/exposync-0.1.0.jar --spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none --exposync.demo.mode=provision-staff --exposync.demo.admin-user-id=<ADMIN_USER_ID> --exposync.demo.college-id=<COLLEGE_ID> --exposync.demo.industry-id=<INDUSTRY_ID>'
   ```
   - Atomic transaction rolls back completely on conflicts; idempotent retry skips consistent existing staff (`0 account(s) created`) without resetting password hashes.
7. **Step 7 (Credential Handoff)**: Verify all role logins (`POST /api/v1/auth/login` with `X-ExpoSync-Auth: 1`, spacing logins across the 10 req/min proxy rate limit), and store credentials strictly in an encrypted private password manager outside Git.

---

## 19. Controlled One-Time Platform Administrator Password Recovery (`AdminPasswordRecovery`)

Use [`AdminPasswordRecovery.java`](../backend/src/main/java/com/exposync/auth/AdminPasswordRecovery.java) **only** when email delivery is disabled and an authorized operator needs to recover the password of an existing verified `ACTIVE` `PLATFORM_ADMIN` account (for example, `User ID = 1`):

- **Strict isolation & mutual exclusion**:
  - Runs **only** with `@Profile("mysql & provision-admin")` and `--spring.main.web-application-type=none`; never activates during normal `mysql` web startup and exposes no HTTP endpoints.
  - Mutually exclusive with `AdministratorProvisioning` (`--exposync.admin.recover-user-id` disables normal admin creation) and `DemoAccountProvisioning` (rejects `exposync.demo.mode` / `EXPOSYNC_ADMIN_*` conflicts before touching the database).
  - Rejects `WebApplicationContext` and rejects any password argument on the CLI (`--password=...`, `--EXPOSYNC_RECOVER_ADMIN_PASSWORD=...`, etc.).
- **Required explicit target parameters**:
  - `--exposync.admin.recover-user-id=<ADMIN_USER_ID>` (positive integer)
  - `--exposync.admin.recover-email=<ADMIN_EMAIL>` (validated and normalized to match `users.email_normalized`)
  - `--exposync.admin.recover-confirm=CONFIRM_PASSWORD_RECOVERY`
- **Recommended interactive execution (hidden console prompt, zero secrets in shell history or env)**:
  ```sh
  railway ssh --service ExpoSync -- 'java $JAVA_OPTS -jar /app/exposync-0.1.0.jar --spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none --exposync.admin.recover-user-id=<ADMIN_USER_ID> --exposync.admin.recover-email=<ADMIN_EMAIL> --exposync.admin.recover-confirm=CONFIRM_PASSWORD_RECOVERY'
  ```
- **Non-interactive subshell alternative (when `System.console()` is unavailable)**:
  Pass `EXPOSYNC_RECOVER_ADMIN_PASSWORD` and `EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM` strictly as transient one-shot subshell variables (never persist them in Railway service variables):
  ```sh
  railway ssh --service ExpoSync -- 'EXPOSYNC_RECOVER_ADMIN_PASSWORD=<NEW_STRONG_SECRET> EXPOSYNC_RECOVER_ADMIN_PASSWORD_CONFIRM=<NEW_STRONG_SECRET> java $JAVA_OPTS -jar /app/exposync-0.1.0.jar --spring.profiles.active=mysql,provision-admin --spring.main.web-application-type=none --exposync.admin.recover-user-id=<ADMIN_USER_ID> --exposync.admin.recover-email=<ADMIN_EMAIL> --exposync.admin.recover-confirm=CONFIRM_PASSWORD_RECOVERY'
  ```
- **Transactional guarantees & verification**:
  - Inside `FOR UPDATE`, verifies exact ID + normalized email, `ACTIVE` status, `email_verified_at IS NOT NULL`, sole `PLATFORM_ADMIN` role, zero `account_registrations`, password policy (`12` chars minimum, `72` UTF-8 bytes maximum, non-blank), and non-reuse (`!PasswordEncoder.matches`).
  - Updates `users.password_hash` with `BCrypt`, immediately revokes all active `auth_sessions` rows for that user (`AuthService.login` also re-checks `password_hash` after `FOR UPDATE` to prevent concurrent old-password logins), and records `ADMIN_PASSWORD_RECOVERED` in `admin_audit_events`.
  - After recovery, verify `POST /api/v1/auth/login` (`X-ExpoSync-Auth: 1`) succeeds with the new password, previous sessions/passwords fail with `401`, and no recovery env vars remain saved.
