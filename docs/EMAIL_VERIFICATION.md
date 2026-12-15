# Email verification

## Architecture and account lifecycle

Flyway V3 adds `email_verification_tokens`. Each row holds the SHA-256 digest of a 256-bit random token, user ID, normalized email, creation and expiry timestamps, and optional consumption and invalidation timestamps. V1 and V2 remain unchanged. V3 creates a table and index without rewriting existing users.

A new student, college or industry registration creates a pending account. With delivery enabled, registration commits a verification token and then queues the message. The applicant opens the link and confirms the email. This sets `users.email_verified_at` and leaves the account pending. A reviewer at the student's own college approves students. A platform administrator approves college and industry applications. Their approval requires an existing email verification timestamp and sets the institutional verification and account status. Existing verified accounts and the existing console-only administrator provisioning path keep their behavior.

## API

| Method and path | Request | Response |
| --- | --- | --- |
| POST /api/v1/auth/register/{student, college, industry} | Existing registration JSON | HTTP 202 for both newly accepted submissions and existing email addresses. Input validation still applies. |
| POST /api/v1/auth/email/verify | JSON with a token field | HTTP 204 on confirmation. HTTP 400 for invalid, expired, invalidated or consumed tokens. |
| POST /api/v1/auth/email/resend | JSON with an email field | Empty HTTP 202 for eligible, unknown, already verified or throttled accounts. The per-address limit can return HTTP 429 independently of account existence. |

The resend cooldown is 60 seconds with at most five issued links per account in a rolling hour. The per-source windows allow ten resends and thirty confirmations per minute per backend process. Row locks serialize verification and replacement for an account. An accepted resend invalidates previous links. The token must match both the account and its current normalized email. Replayed tokens fail without modifying the user.

The message is queued after the database transaction commits. A full queue, process restart or SMTP failure can prevent delivery. The user can resend after the cooldown. The API does not distinguish delivery outcomes and logs only a generic failure. Verification links use a URL fragment that remains in browser memory for confirmation and is removed from the address bar. Opening the page alone does not confirm the address. Keep SMTP protocol debugging, request-body tracing and analytics off on this route.

In local development, the frontend uses the same-origin `/api/v1` base path and Vite proxies it to the backend at `127.0.0.1:8080`. This avoids `localhost` address-family ambiguity and keeps refresh cookies on the frontend origin. The `dev` profile also allows only the exact direct-API origins `http://localhost:5173` and `http://[::1]:5173`; other origins remain rejected.

## Environment

| Variable | Description |
| --- | --- |
| EXPOSYNC_EMAIL_MODE | `disabled` by default. Use `development` for a private loopback SMTP sink with the dev profile, `smtp` for STARTTLS SMTP, or `brevo` for Brevo HTTPS transactional email delivery. |
| EXPOSYNC_EMAIL_TOKEN_MINUTES | Defaults to 30. Supports integer values from 1 through 120. |
| EXPOSYNC_EMAIL_VERIFY_URL | Exact frontend verification page, including `/verify-email`. Defaults to `http://localhost:5173/verify-email` in development. Non-dev `smtp` and `brevo` modes require HTTPS. Faculty (`/faculty-invite`) and industry staff (`/industry-invite`) links resolve against this URL's origin. |
| EXPOSYNC_BREVO_API_KEY | Required in `brevo` mode. Store privately in Railway/secret manager; never commit or log. |
| EXPOSYNC_EMAIL_FROM | Verified sender mailbox for `brevo` mode (falls back to `EXPOSYNC_SMTP_FROM` if unset). Must be a single mailbox address. |
| EXPOSYNC_EMAIL_FROM_NAME | Optional display name for `brevo` mode (defaults to `ExpoSync`). |
| EXPOSYNC_SMTP_HOST | Defaults to `127.0.0.1` in development and must remain loopback. Set the provider host in SMTP mode. |
| EXPOSYNC_SMTP_PORT | Defaults to 1025 for development and 587 in SMTP mode. The provider port must support STARTTLS. |
| EXPOSYNC_SMTP_FROM | Defaults to `verification@exposync.test` in development. SMTP mode requires a provider-approved sender. |
| EXPOSYNC_SMTP_USERNAME | Required in SMTP mode. |
| EXPOSYNC_SMTP_PASSWORD | Required in SMTP mode. Use a dedicated provider SMTP credential stored privately. |

## Production Brevo HTTPS Delivery

Railway Hobby/Free plans restrict outbound SMTP ports (`25`, `465`, `587`, `2525`). Setting `EXPOSYNC_EMAIL_MODE=brevo` routes student verification, organization representative verification, faculty coordinator invitations, and industry staff invitations over HTTPS (`POST https://api.brevo.com/v3/smtp/email`) with a 5-second timeout and no automatic retries.

1. **Production Setup:** Configure `EXPOSYNC_EMAIL_MODE=brevo`, `EXPOSYNC_BREVO_API_KEY=<BREVO_V3_API_KEY>`, `EXPOSYNC_EMAIL_FROM=<VERIFIED_SENDER_EMAIL>`, `EXPOSYNC_EMAIL_FROM_NAME=ExpoSync`, and `EXPOSYNC_EMAIL_VERIFY_URL=https://exposync.vercel.app/verify-email` in Railway environment variables.
2. **Sender & DKIM/DMARC Note:** Brevo allows Single Sender Verification on an existing `@gmail.com` address for academic prototype use, though strict inbox providers may route `@gmail.com` third-party relays to Spam due to DMARC/SPF alignment. For commercial production, authenticate a custom domain with DKIM/SPF in Brevo.
3. **API Key Security & Rotation:** Restrict the Brevo v3 API key to Transactional Email only. Never log the key or verification tokens. To rotate keys, generate a new Brevo v3 key, update `EXPOSYNC_BREVO_API_KEY` on Railway, redeploy, and revoke the old key.
4. **Error Handling & Troubleshooting:** Non-2xx responses (`400`/`401`/`403`/`429`/`500`) and network timeouts log only generic status/network warnings without provider response bodies or tokens; users can retry via **Resend verification email** after the 60-second cooldown.
5. **Rollback:** Set `EXPOSYNC_EMAIL_MODE=disabled` on Railway and redeploy to immediately disable email delivery without code or database changes.
6. **Pending Student Activation Procedure:** With `brevo` mode active, submit **Resend verification email** on `/verify-email` for each pending student, have the student open the `#token=...` link and click **Confirm email address**, then approve the student and assign their department from **College Portal → Student Verification / Students**.

## Test with a development sink

Use a disposable MySQL schema or the dedicated ExpoSync schema only after authorizing V3 deployment. Start a private, non-relaying SMTP capture service on loopback port 1025. In the backend's PowerShell terminal:

```powershell
$env:EXPOSYNC_EMAIL_MODE = 'development'
$env:EXPOSYNC_SMTP_HOST = '127.0.0.1'
$env:EXPOSYNC_SMTP_PORT = '1025'
$env:EXPOSYNC_EMAIL_VERIFY_URL = 'http://localhost:5173/verify-email'
.\scripts\start-backend-mysql.ps1
```

The normal script targets the configured ExpoSync local installation and applies pending Flyway migrations. For a disposable environment, point the packaged JAR directly at its separate database via the existing MySQL environment variables and activate `dev,mysql`. Use a separate server port to keep existing services running.

Register synthetic applicants, inspect captured mail privately, confirm an address, and verify login remains blocked until the appropriate approval. Verify that an old link fails after resend and that immediate resend produces no additional message. The capture service does not deliver real email.

## Local Gmail SMTP

Gmail uses authenticated STARTTLS at `smtp.gmail.com:587`. Use the Gmail account address as the sender and username, and enter the generated App Password at the private prompt. Use the 16-character App Password generated for SMTP.

The `dev` profile permits the exact verification URL `http://localhost:5173/verify-email` in SMTP mode. Other SMTP HTTP URLs are rejected. Outside `dev`, the frontend verification URL must use HTTPS. SMTP requires STARTTLS and certificate hostname verification in both profiles.

### Configuration-only check

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
.\scripts\start-backend-mysql.ps1 -Check
```

This checks Java and the Maven Wrapper. It makes no database or Gmail connection and requests no passwords.

### Restart only after authorizing V3 and real email

The Gmail startup switch targets the existing `exposync_db` schema. Flyway will apply pending V3, which creates the verification-token table and its index without updating existing account records. Starting the backend enables delivery for subsequent eligible registrations or resend requests. Wait until both operations are authorized before running the command. At that time, stop the previous backend yourself in its own terminal and leave the frontend running.

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
.\scripts\start-backend-mysql.ps1 -Gmail -AuthorizeLiveEmailVerification
```

The prompts collect the application database password, Flyway database password, Gmail address and Gmail App Password. The script passes the settings through the launch process environment and removes or restores them when it exits. It accepts the App Password with or without display spaces. Verify the health endpoints after startup. An authorized recipient test is the first check of Gmail authentication and external delivery.

## Test real email delivery

After authorizing V3 deployment and external email delivery, configure an SMTP provider with authenticated STARTTLS, a verified sender, and a reachable HTTPS ExpoSync frontend. In the backend launch terminal, set the following values before starting the authorized deployment. Inject the SMTP credential through your secret manager or the private prompt shown here.

```powershell
$env:EXPOSYNC_SMTP_HOST = '<provider-smtp-host>'
$env:EXPOSYNC_SMTP_PORT = '587'
$env:EXPOSYNC_SMTP_FROM = '<provider-approved-sender>'
$env:EXPOSYNC_SMTP_USERNAME = '<provider-smtp-username>'
$credential = Read-Host 'Provider SMTP credential' -AsSecureString
try {
    $env:EXPOSYNC_SMTP_PASSWORD = ([System.Net.NetworkCredential]::new('', $credential)).Password
} finally {
    $credential.Dispose()
}
$env:EXPOSYNC_EMAIL_VERIFY_URL = 'https://<exposync-host>/verify-email'
$env:EXPOSYNC_EMAIL_MODE = 'smtp'
```

Provide the existing MySQL connection and Flyway variables plus a persistent EXPOSYNC_JWT_SECRET through your deployment secret manager. Build the frontend with VITE_API_URL=/api/v1 and serve it with the API under the same HTTPS origin. After authorizing V3 on the selected database, start the packaged backend with the mysql profile from the workspace root:

```powershell
. .\scripts\use-java21.ps1
try {
    & (Join-Path $env:JAVA_HOME 'bin\java.exe') -jar .\backend\target\exposync-0.1.0.jar --spring.profiles.active=mysql
} finally {
    Remove-Item -LiteralPath Env:EXPOSYNC_SMTP_PASSWORD
}
```

Register one new address you control, confirm receipt and the expected sender, follow the link, and verify the separate approval gate. Avoid copying tokens, links or SMTP credentials into logs or messages.

## Later operator-confirmed result

After the earlier queue investigation, the user confirmed that a real Gmail verification email was received, email verification succeeded, V1–V3 migration history was verified, and the student was subsequently approved and signed in. These are operator-reported results, not a fresh inspection of live records in this implementation task. The earlier investigation did not establish when approval occurred or why the queue was empty at that time.

At Stage 1.7F, the packaged API rejected an expired fixture token and rejected reuse of a consumed token against disposable MySQL. A valid token verified the email, and student sign-in still required college approval. The checkpoint sent no external email and made no changes to live records.
