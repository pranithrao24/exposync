# Google Sign-In

## Status and scope

ExpoSync implements Google Sign-In using Spring Security's server-side OpenID Connect authorization-code flow. Automated OAuth tests use synthetic identities and mocked services. At Stage 1.7F the operator reported successful Google enablement, real account linking, student Google registration, login denial before institutional approval, and the student portal opening after the requested approval workflow. The checkpoint did not independently observe the live approval request, reviewer, timestamp, or the session exchange that opened the portal.

Google authentication supplements, rather than replaces, password authentication. It does not activate pending accounts or bypass college or platform-administrator approval. Public registration is limited to students, college administrators, and industry administrators. Students select a verified college; college and industry representatives enter their organization name. Public registration cannot create faculty coordinators, industry supervisors, mentors, or platform administrators.

V1 already contains a unique `users.google_subject` column. No schema change or V4 migration is necessary. V1–V3 migration verification and the successful real email-verification workflow were later confirmed by the user. The prior student queue investigation did not establish when approval occurred or why the queue was empty at the time.

## OAuth flow

1. The frontend calls a same-origin `/api/v1/auth/google/.../start` endpoint and validates the returned local authorization path before navigating.
2. Spring Security creates the Google authorization-code request. The authorization request, unpredictable `state`, and OIDC `nonce` are session-bound; PKCE uses S256. The server-side flow intent is single-use and expires after ten minutes.
3. Google returns the authorization code to the proxied backend callback. Spring validates the OIDC signature, issuer, timestamps, and nonce using Google's configured HTTPS JWK endpoint. ExpoSync additionally checks issuer, audience, `azp` when present, expiration, stable `sub`, and verified email.
4. Login associates only by Google's stable `sub`. A Google email matching a password account does not link it. Registration creates a pending account with Google-verified email ownership, but institutional approval is still required.
5. Account linking requires a currently active ExpoSync session and password reauthentication before OAuth begins. The callback rechecks that session and the database's unique subject constraint prevents duplicate linking.
6. On successful login, the backend sets the HttpOnly refresh cookie and redirects to the frontend callback with only a result code. The frontend calls the existing refresh API and keeps the short-lived access token in memory. Access and refresh tokens are never put in a redirect URL.

When either Google credential is missing, Google OAuth is disabled. Login and registration remain available by password, and the frontend explains the disabled state.

## Google Cloud Console configuration

Create an OAuth 2.0 Client ID of type **Web application** in the Google Cloud project:

| Setting | Local development value |
| --- | --- |
| Authorized JavaScript origin | `http://localhost:5173` |
| Authorized redirect URI | `http://localhost:5173/api/v1/login/oauth2/code/google` |
| OIDC scopes requested by ExpoSync | `openid`, `email`, `profile` |

The callback is on the Vite origin because Vite proxies `/api/v1` to `http://127.0.0.1:8080`. Use `http://localhost:5173` in the browser; the configured browser origin is checked by the UI. Do not use the backend port as the Google redirect URI.

Configure the consent screen and audience for the intended Google account population. External apps in Testing can use these three basic identity scopes without a test-user list. Internal apps restrict sign-in to the owning organization. Keep the OAuth client secret private. [Google Auth Platform audience rules](https://support.google.com/cloud/answer/15549945?hl=en)

For a deployed HTTPS environment, set the exact public frontend origin as the authorized JavaScript origin and the corresponding HTTPS `/api/v1/login/oauth2/code/google` callback as an authorized redirect URI. Set `EXPOSYNC_GOOGLE_REDIRECT_URI` to that exact HTTPS callback. Public deployment and production configuration are not part of this verified stage.

## Local startup

From an interactive PowerShell window:

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
.\scripts\start-backend-mysql.ps1 -Google
```

The script preserves the existing private MySQL prompts and asks for a Google client ID and a masked Google client secret. It sets the values only in the backend process environment and restores the previous environment when the process exits. Do not put credentials in command-line arguments, repository files, terminal transcripts, or chat messages.

To combine Google with Gmail, use the existing Gmail switch and its explicit authorization guard:

```powershell
.\scripts\start-backend-mysql.ps1 -Gmail -Google -AuthorizeLiveEmailVerification
```

That switch applies pending database migrations and enables real external email delivery; use it only when those actions are separately authorized. Do not stop or replace a running backend without operator approval.

Without credentials, `/api/v1/auth/google/status` returns `enabled: false`; verify this safe state without configuring or restarting the live backend. The user's previously reported successful Gmail verification and V1–V3 migration verification are recorded in [EMAIL_VERIFICATION.md](EMAIL_VERIFICATION.md) and [PROJECT_STATUS.md](PROJECT_STATUS.md).

## Security and operations

- Google token signature/JWK, issuer, audience, expiry and nonce checks use Spring Security OIDC; ExpoSync adds its own verified-email and subject validation.
- `azp` must match the configured client when present; multiple audiences require a matching `azp`.
- State and OAuth intent are server-side, bound to the browser session, short-lived, and consumed once. PKCE uses S256.
- Google account lookup uses `google_subject`, never email matching. Existing password accounts require explicit authenticated linking and password reauthentication.
- Only active users with verified email and an approved, verified institution receive ExpoSync sessions. Suspended, disabled, or pending accounts cannot access a portal.
- Normal password-auth refresh cookies retain `SameSite=Strict`. Successful Google login uses an HttpOnly `SameSite=Lax` refresh cookie so the top-level provider callback can return to the app. The existing custom header requirement and exact-origin CORS policy continue to protect cookie-authenticated POST requests.
- OAuth callback errors use generic frontend messages; account existence is not exposed by registration.

## Minimum manual acceptance

Only perform these steps after Google Cloud configuration and private credential entry:

1. Start the already-built backend with `-Google` after confirming whether a backend restart is needed and obtaining approval. Confirm the status endpoint reports enabled without printing credentials.
2. In a clean browser session at `http://localhost:5173`, sign in with a Google identity linked to an active ExpoSync account. Confirm the expected portal opens and network redirects contain no ExpoSync access or refresh token. An unlinked Google identity should receive the generic account error.
3. Register a synthetic student with a verified college using Google. Confirm Google email verification does not bypass college approval and that login remains unavailable until approval. Verify the account appears only in the selected college's approval queue.
4. Register synthetic college and industry representatives. Confirm they remain pending until Platform Admin approval. Confirm the public UI/API cannot register internal staff or platform administrators.
5. Sign in to an existing active password account, link a Google identity after password reauthentication, and verify Google login works. Confirm a wrong password, a Google identity linked to another account, or an email-only match does not link accounts.
6. Confirm password login, access-token refresh, logout, revoked-session rejection, and cross-college isolation still work. Do not manually alter live rows or bypass institutional approval during these checks.

After an approved deployment of Stage 1.7F, confirm an already-linked password account and a Google-only student both show **Google account connected** with no linking form. An eligible unlinked password account should still be able to initiate linking after password confirmation. Chrome fixture tests cover those UI states. Live Google registration and approval for college and industry representatives, clean-session sign-in for the linked password account, and live negative linking cases were not independently observed at this checkpoint.
