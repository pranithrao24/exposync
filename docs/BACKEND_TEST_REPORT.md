# Backend and Automated Testing Report

This report records the historical verified automated test suites, build checks, and validation milestones across ExpoSync. No application source code was modified and no new backend test runs were executed during Phase 15.9.

---

## 1. Automated Test Summary (Historical Verified Checkpoints)

| Suite | Scope | Result | Notes |
|---|---|---|---|
| **Backend Automated Tests** | Spring Boot unit, security, controller, Flyway/service, and lifecycle tests | **366 passed** | Verified at backend checkpoint `b3c0a59` |
| **Frontend Contract Tests** | `node --test tests/apiContracts.test.ts` (API paths, methods, payloads, error handling) | **20 passed** | Verified at frontend checkpoint `e83aa9a` / `cd421f8` |
| **Combined Automated Tests** | Backend + Frontend automated suites | **386 passed** | Non-overlapping counts |

---

## 2. Coverage by Domain

- **Authentication & Authorization:** JWT issuance, `HttpOnly` refresh-cookie rotation, logout revocation, 7-role RBAC, organization/department scoping, cross-portal rejection.
- **Booking Lifecycle:** Participation requests, faculty nominations, industry approvals, college booking creation/submission, confirmation, and free-exposure `NOT_REQUIRED` payment flow.
- **Attendance & QR:** Session QR challenges, participant QR passes, verification, roster updates, and post-session finalization restrictions.
- **Assessments & Feedback:** Rubric scoring, skill ratings, college approval, official publication gating (`APPROVED` + `FINALIZED` attendance).
- **Certificates & Digital Exposure Passport:** PDF generation, public verification, private passport PDF export, `MINIMAL_VERIFIED` / `STANDARD` masking, expiration, and revocation (`404`).
- **Industry Projects (V16), Custom Requests (V17) & Safety Consent (V18):** Project milestones/submissions/attachments, custom request scheduling, emergency contacts, and versioned safety consent.

---

## 3. Build, Lint, Dependency & Migration Validation

- **Backend Maven Build:** Verified clean Java 21 / Spring Boot 4.2.0 build (`exposync-0.1.0.jar`).
- **Frontend Production Build & Lint:** `npm run lint` (`oxlint`, `0` errors/warnings) and `npm run build` (`tsc -b && vite build`) verified cleanly prior to `cd421f8` deployment.
- **Dependency Audit:** `npm audit` verified with `0` vulnerabilities prior to release.
- **Database Migration Validation:** `19/19` Flyway migrations (`V1`–`V19`) validated against `71` MySQL tables with `0` failed migrations.
- **Backup & Restore Validation:** Manual `mysqldump`, SHA-256 verification, and isolated MySQL restore previously verified for V19.

---

## 4. Separation of Test Categories

- **Automated Unit/Contract Tests (`386`):** Executed in isolated test environments (`mvn test`, `node --test`).
- **End-to-End Free-Exposure Lifecycle:** Executed against live Railway V19 prior to freeze (creating the `FINAL DEMO` demonstration records).
- **Hosted Browser Acceptance (`7/7` roles):** Executed read-only on `https://exposync.vercel.app` in Phases 15.6–15.8B (plus single authorized temporary passport share creation & immediate revocation in Phase 15.8 Task B).
