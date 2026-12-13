# Security and Known Limitations

ExpoSync is an academic prototype deployed for demonstration and evaluation. This document records the implemented security controls, all known unresolved limitations, and the read-only investigation of the booking status display discrepancy.

---

## 1. Verified Security Mechanisms

- **JWT Authentication:** Access tokens are kept in client memory (`frontend/src/context/authSession.ts`) and sent via `X-ExpoSync-Auth` (or Bearer) rather than `localStorage`.
- **Refresh-Token Rotation & Cookie Hardening:** Refresh tokens are issued in a **host-only**, **`HttpOnly`**, **`Secure`**, **`SameSite=Strict`** cookie scoped to path **`/api/v1/auth`**, rotated on `/api/v1/auth/refresh`, and invalidated on `POST /api/v1/auth/logout` (`HTTP 204`).
- **Role-Based Access Control (RBAC) & Scoping:** Spring Security and service-layer checks enforce the 7 roles plus organization-level (College/Industry) and department-level (Faculty Coordinator) scoping. Cross-portal routes redirect unauthorized users back to their own portal.
- **Same-Origin API Proxy:** `frontend/vercel.json` proxies `/api/v1/*` on `https://exposync.vercel.app`, keeping authentication cookies first-party and same-origin.
- **Public Passport Privacy Controls:**
  - `MINIMAL_VERIFIED` shares mask student names (`E*** D*** S***`) and omit roll numbers, emails, emergency contacts, safety consent, and numeric grades.
  - `SharedPassportPage` enforces `<meta name="referrer" content="no-referrer">` so share tokens in query strings are not leaked via HTTP `Referer` headers.
  - Shares support expiration timestamps and instant revocation (returning `HTTP 404` on both `/api/v1/public/passport` and `/api/v1/public/passport/pdf`).
- **Audit Logging:** Platform administration and assessment lifecycle transitions record audit trail entries.

---

## 2. Known Unresolved Limitations

1. **Refresh-Token Race During Rapid Navigation or Interrupted Refresh Requests (Unresolved):** Triggering a browser reload or rapid consecutive `page.goto()` redirects while `POST /api/v1/auth/refresh` is still in flight can abort the request client-side before the rotated `Set-Cookie` is stored, causing the next refresh attempt to fail with `HTTP 401`.
2. **Five-Second Frontend API Timeout:** `frontend/src/services/api.ts` configures `timeout: 5000`. Under cold-start or high-latency conditions, mutations can time out client-side even if the backend succeeds (`CollegeBookingPanel` includes GET-based recovery for ambiguous booking timeouts).
3. **Razorpay Production Payment Integration Disabled:** Paid checkout keys are not configured in production; only the free exposure (`NOT_REQUIRED`) lifecycle is active.
4. **Production Email Delivery Disabled:** `EXPOSYNC_EMAIL_MODE=disabled`; email verification and SMTP notifications are inactive in production.
5. **Google OAuth Disabled:** `GET /api/v1/auth/google/status` returns `{"enabled":false,"browserOrigin":""}`; Google Sign-In/linking buttons remain disabled.
6. **Hosted Multipart Upload Not Independently Verified:** Project attachment downloads were verified, while live multipart file uploads were not re-executed during read-only hosted acceptance.
7. **Downloaded PDF Internal Contents Not Programmatically Parsed:** Certificate (`27.9 kB`), private passport (`24,108` bytes), and public passport (`23.1 kB`) PDFs returned `HTTP 200` with `application/pdf`, but embedded URLs inside the binary PDFs were not parsed byte-by-byte during Phase 15.8B.
8. **Organization Verification Document Local Rendering:** `GET /api/v1/admin/organizations/1/documents/2` returned `HTTP 200` (`verification-2.png`, `20.5 kB`) in Platform Admin acceptance, but local viewer readability of the binary image was not separately inspected.
9. **Exact Vercel Deployment ID Unverified:** Public HTTP headers expose `x-vercel-id` edge request identifiers rather than the `dpl_...` deployment ID from the Vercel Dashboard.
10. **Railway and Vercel Hosting Constraints:** Subject to Hobby/prototype resource limits, cold-start latency, and storage caps.
11. **Temporary Passport Share Count History:** During earlier testing phases prior to Phase 15.8 Task B, two temporary shares existed/were created and revoked across test runs; both were revoked and `0` active shares remain.
12. **Booking Status Display Discrepancy (`EXP-1E754D7C53`):** Reported `Completed` in College Admin acceptance vs. `Confirmed` in Faculty Coordinator summary (see Section 3 below).

---

## 3. Read-Only Investigation: Booking Status Discrepancy (`EXP-1E754D7C53`)

- **Observed Symptom:** In Phase 15.8B, College Admin (`/portals/college/bookings`) reported `EXP-1E754D7C53` as `Completed`, whereas Faculty Coordinator (`/portals/college/bookings`) reported `EXP-1E754D7C53` as `Confirmed`.
- **Source Code Findings (`CollegeBookingController.java` & `CollegeBookingPanel.tsx`):**
  - Both `COLLEGE_ADMIN` and `FACULTY_COORDINATOR` call the same backend endpoint (`GET /api/v1/college/bookings`) and render the exact same React component (`CollegeBookingPanel.tsx`).
  - `CollegeBookingPanel.tsx` renders `item.bookingStatus` directly via `<Status value={item.bookingStatus} />` with no role-based status remapping between College Admin and Faculty Coordinator.
  - `BookingModels.BookingStatus` defines `CONFIRMED` and `COMPLETED` as distinct states; `EXP-1E754D7C53` reached `COMPLETED` after attendance finalization (also observed as `Completed` on Industry Admin and Student portals).
- **Status:** **Unresolved pending live API comparison.** Both `COLLEGE_ADMIN` and `FACULTY_COORDINATOR` use `GET /api/v1/college/bookings` (`CollegeBookingController.java`) and `CollegeBookingPanel.tsx`, which renders `item.bookingStatus` without role-based status remapping. Because live `GET /api/v1/college/bookings` JSON for `faculty@exposync.example` was not separately captured for side-by-side comparison, the root cause of the `Completed` vs. `Confirmed` difference has not been established and remains unresolved.
