# Industry dashboard

## Stage and boundary

The Industry portal is implemented as a functional prototype using the existing authenticated `/portals/industry` route. Industry scope is resolved by the backend from persisted organization registration and membership data; client-provided organization IDs do not authorize access. Industry Admins manage their profile and supervisors/mentors. Supervisors and mentors require an active Industry membership and have restricted portal permissions.

The portal includes Overview, Industry Profile, Supervisors & Mentors (Industry Admin only), Account Settings, navigation and sign-out. The overview reads real counts and stored Industry audit activity. Loading, empty, success and error states are provided for data operations.

## Implemented workflows

- **Overview:** active supervisor and mentor counts, pending staff invitations, and recent stored Industry audit activity. Non-admin Industry staff see the Industry account summary and profile navigation without staff administration.
- **Industry profile:** view Industry identity and Platform Admin verification status; Industry Admins can update Industry type, description, address, contact email, phone and website. Industry name and verification status remain Platform Admin-controlled.
- **Supervisors and mentors:** Industry Admins can search/filter staff and invitations, invite staff, activate/deactivate memberships, and revoke outstanding invitations. Deactivation revokes affected sessions.
- **Invitations:** random single-use tokens are stored as SHA-256 digests and expire after 24 hours. Existing users must authenticate to the same Industry account; new invitees choose a password. No default password is issued. Automated acceptance used an isolated mail sink; no real email was sent.
- **Audit:** important profile, staff and invitation actions are stored as Industry-scoped events.
- **Account settings:** uses the existing authentication/account-linking UI and reports the current Google connection state.

## API

All authenticated endpoints are under `/api/v1` and use the existing access token.

| Method and path | Purpose |
|---|---|
| `GET /industry/overview` | Industry summary, staff counts and recent activity |
| `GET, PUT /industry/profile` | Read or update permitted Industry profile fields |
| `GET /industry/staff` | Search/filter staff and invitations by query, role and status |
| `POST /industry/staff` | Invite a supervisor or mentor |
| `PATCH /industry/staff/{userId}/status` | Activate or deactivate a staff membership |
| `POST /industry/invitations/{id}/revoke` | Revoke an outstanding invitation |
| `POST /auth/industry-invitations/accept` | Accept an invitation using its token and, for new accounts, a chosen password |

Industry Admins are required for profile updates and staff management. Cross-Industry records are not returned; role access requires the appropriate active membership. Invitation acceptance does not grant access to an existing account in a different Industry.

## Database and release status

V7 adds `industry_profiles`, `industry_staff`, `industry_staff_invitations` and `industry_audit_events`. It backfills Industry profile rows and existing supervisor/mentor memberships without changing organization verification or identity. Operator-supplied live Flyway history confirms V1–V7 succeeded. After a protected pre-V7 backup was restored to a separate disposable instance, all 36 post-migration live aggregate values matched the restored source. Live counts show one Industry organization, one profile, zero missing profiles, and zero staff, invitations or Industry audit events.

On 11 December 2026, backend health (`/api/v1/health`), MySQL readiness (`/api/v1/health/db`), the Vite-proxied health endpoint and Google OAuth status all returned HTTP 200; Google OAuth was enabled for `http://localhost:5173`. Unauthenticated auth-me, Industry, Platform Admin and College endpoints returned HTTP 401, and protected Industry/Admin/College routes redirected to `/login`. The integrated browser remained at `/login` even after the operator twice confirmed that sign-in had completed, so an authenticated Industry Admin session could not be inspected. Consequently, live overview/profile/staff values, account settings, signed-in navigation, logout and current authenticated Platform Admin/College regressions remain unverified. No live records were altered, no invitations were sent, and previously completed backup, restore and migration procedures were not repeated.

## Deferred integrations

Opportunities, participation requests, bookings, attendance, assessments, exposure passports, certificates, payments, messaging, reviews, notifications and subscriptions are outside Stage 2.3 and must not be presented as working Industry dashboard features.
