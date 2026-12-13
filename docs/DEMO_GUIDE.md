# Academic Project Demonstration & Viva Guide

This guide provides an **8â€“10 minute live presentation script** using existing `FINAL DEMO` records on `https://exposync.vercel.app` (no new bookings, payments, certificates, or public passport shares need to be created during the demo), followed by **28 viva questions and answers**.

---

## 1. Presentation Overview (8â€“10 Minutes)

| Section | Time | Key Talking Points |
|---|---|---|
| **1. Introduction & Problem** | 1.5 min | What ExpoSync is; why manual collegeâ€“industry coordination, paper attendance, and unverified certificates fail. |
| **2. Solution, Tech Stack & Architecture** | 1.5 min | 7-role RBAC; React/Vite + Spring Boot 4.2 + MySQL/Flyway (19 migrations, 71 tables); Vercel same-origin proxy â†’ Railway. |
| **3. Live Walkthrough (Existing Records)** | 5.0 min | Public landing/verify â†’ Student portal (opportunities, booking `EXP-1E754D7C53`, attendance, `28/30` assessment, certificate PDF, Digital Exposure Passport PDF, project `Vibration Telemetry Classifier`) â†’ brief Admin/Custom Request view. |
| **4. Limitations, Future Work & Conclusion** | 1.5 min | Disabled email/OAuth/Razorpay in prototype mode, refresh-race awareness, future enhancements. |

---

## 2. Step-by-Step Live Demonstration Sequence

1. **Open `https://exposync.vercel.app/` (0:30):** Point out the `Backend connected` badge confirming live Railway backend health.
2. **Public Certificate Verification (0:45):** Open `/verify-certificate`, enter `EXP-CERT-2026-B54A7E67562F`, and show `"Verified authentic ExpoSync certificate"` with masked recipient `E*** D*** S***`.
3. **Sign in as Student (`student@exposync.example`) (0:30):** Show `/portals/student` (`Approved` status, dashboard cards).
4. **Opportunities & Participation Request (0:40):** Open `Opportunities` (`FINAL DEMO â€” Industrial Automation & Embedded Systems Visit`) and `My Requests & Bookings` (Participation Requests tab showing `Approved`).
5. **Completed Booking & Verified Attendance (0:45):** Show `EXP-1E754D7C53` (`Completed`) in Bookings and `Verified` attendance in `Attendance`.
6. **Published Assessment & Certificate PDF (0:45):** Open `Assessments` (`28/30 (93.3%) Excellent`, `Published`, verified skill) and `Certificates` (preview/download `EXP-CERT-2026-B54A7E67562F.pdf`).
7. **Digital Exposure Passport & Private PDF Export (0:45):** Open `Exposure Passport`, explain dynamic assembly from verified records, and click `Download official passport PDF`.
8. **Live Industry Project (0:30):** Open `Projects` â†’ `FINAL DEMO â€” Vibration Telemetry Classifier` (`Completed`, `100%`).
9. **Custom Exposure Request & Platform Admin Oversight (0:45):** (Optional role switch or screenshot) Show `FINAL DEMO â€” Custom PLC & Telemetry Workshop` (`Scheduled`) and Platform Admin verification/audit logs.
10. **Conclusion (0:30):** Summarize benefits, prototype limitations, and future scope.

### Offline / Connectivity Fallback
If internet connectivity fails during evaluation, walk through the numbered sanitized screenshots in `docs/screenshots/` (`01-landing-page.png` through `18-mobile-layout.png`) in the exact same sequence.

---

## 3. Viva Questions and Answers (28 Q&As)

1. **Why was ExpoSync developed?**
   To replace fragmented, manual coordination between colleges and industries with a unified platform covering opportunity discovery, bookings, QR attendance, assessments, certificates, and verified student exposure records.
2. **What are the limitations of the existing manual system?**
   No centralized opportunity catalog, slow email/spreadsheet approvals, easily forged paper attendance and certificates, and no portable student exposure history.
3. **How does ExpoSync solve these problems?**
   Through 7 role-scoped dashboards, structured state-machine workflows, dual QR attendance, rubric assessments, backend-verified certificates, and the Digital Exposure Passport.
4. **Why did you choose React and TypeScript for the frontend?**
   React provides modular reusable components and lazy-loaded portal chunks; TypeScript catches API contract mismatches at compile time.
5. **Why did you choose Spring Boot for the backend?**
   Spring Boot provides mature REST controllers, Spring Security JWT/OAuth2 support, Bean Validation, JPA, and seamless Flyway integration on Java 21.
6. **Why did you choose MySQL?**
   MySQL provides strong relational integrity (foreign keys across 71 tables), ACID transactions for seat bookings and attendance, and wide cloud support.
7. **How is the API structured?**
   RESTful JSON endpoints under `/api/v1/...`, separated by portal/domain controllers with DTO validation and standard HTTP status codes (`200`, `201`, `204`, `400`, `401`, `403`, `404`, `409`).
8. **How does JWT authentication work in ExpoSync?**
   The backend issues short-lived signed JWT access tokens (kept in memory and sent in `X-ExpoSync-Auth`) paired with `HttpOnly` refresh cookies.
9. **Why use `HttpOnly` cookies for refresh tokens instead of `localStorage`?**
   `HttpOnly` cookies cannot be read by JavaScript, protecting refresh tokens from XSS theft. In production, the cookie is also `Secure`, `SameSite=Strict`, host-only, and scoped to `/api/v1/auth`.
10. **What is refresh-token rotation?**
    Each `/api/v1/auth/refresh` call issues a new refresh token and invalidates the previous one, limiting replay windows if a token is intercepted.
11. **How is Role-Based Access Control (RBAC) enforced?**
    Spring Security enforces role permissions on every endpoint, and service methods additionally check organization (College/Industry) and department (Faculty Coordinator) ownership.
12. **Why use Flyway for database migrations?**
    Flyway versions every schema change (`V1`â€“`V19`) deterministically across local and cloud environments, paired with `hibernate.ddl-auto: validate` to prevent drift.
13. **How does dual QR attendance work?**
    Industries display a session QR challenge while verified participants hold QR passes (`uqr`). Supervisors/Admins verify attendance during the active window, and only Industry Admins can finalize attendance after the session ends.
14. **How does public certificate verification work?**
    Anyone can visit `/verify-certificate?reference=...` and query `/api/v1/public/certificates/verify` to confirm authenticity against live attendance, assessment, and revocation status, with masked student names.
15. **What is the Digital Exposure Passport?**
    A dynamically compiled, verified student record aggregating finalized attendance, published assessments, verified skills, valid certificates, and completed industry projects.
16. **How does privacy-controlled passport sharing work?**
    Students generate time-limited share links (`MINIMAL_VERIFIED` or `STANDARD`) that mask PII/grades in minimal mode, enforce `meta[name="referrer"]` = `no-referrer`, and can be revoked immediately (`HTTP 404` thereafter).
17. **What are Live Industry Projects (V16)?**
    Structured industry-mentored projects supporting student applications, college approvals, mentor assignments, milestones, text/URL/file submissions, and mentor reviews.
18. **What are Custom Exposure Requests (V17)?**
    A workflow allowing colleges to request tailored visits or workshops from industries, which industries can review and schedule into linked opportunities and sessions.
19. **How is ExpoSync deployed in the cloud?**
    The React frontend is hosted on Vercel, the Spring Boot backend and MySQL database are hosted on Railway, and `vercel.json` proxies `/api/v1/*` same-origin to Railway.
20. **Why proxy `/api/v1/*` through Vercel instead of calling Railway directly from the browser?**
    Same-origin proxying avoids CORS/third-party cookie blocking so `SameSite=Strict` `HttpOnly` refresh cookies work reliably in all browsers.
21. **What happens if someone visits a deep link like `/portals/student` directly on Vercel?**
    `vercel.json` evaluates `/api/v1/:path*` first, then falls back all non-API routes to `/index.html` so React Router handles the route cleanly.
22. **How was ExpoSync tested?**
    366 backend automated tests, 20 frontend API contract tests (386 combined), an end-to-end free-exposure lifecycle test, and 7-role hosted production acceptance on Vercel.
23. **How is the production database backed up and verified?**
    Using `mysqldump --single-transaction`, gzip (`.sql.gz`) compression, SHA-256 checksum verification, and isolated local MySQL restore testing (`71` tables, `19/19` Flyway migrations).
24. **How are student safety and emergency details handled?**
    V18 stores student emergency contacts and versioned safety consent (`2026-v1`), keeping them private from public passport shares.
25. **What security protections exist against unauthorized access?**
    JWT + `HttpOnly` `SameSite=Strict` cookies, server-side RBAC + tenant scoping, `no-referrer` on shared passport pages, and audit logging.
26. **What are the current known limitations?**
    Email delivery, Google OAuth, and Razorpay payments are disabled in prototype mode; rapid overlapping reloads can race rotating refresh tokens; Axios uses a 5-second timeout.
27. **What future enhancements are planned?**
    Enabling SMTP email, Google OAuth, and Razorpay checkout; adding client-side refresh deduplication; and adding automated Playwright CI checks.
28. **Is ExpoSync ready for commercial production?**
    Noâ€”ExpoSync is a verified, deployed **academic prototype** demonstrating end-to-end functionality, not a commercially certified production system.
