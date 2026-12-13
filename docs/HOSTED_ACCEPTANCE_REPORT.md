# Hosted Production Acceptance Report (`https://exposync.vercel.app`)

This report consolidates hosted production browser acceptance across **Phases 15.6, 15.7, 15.8, 15.8A, and 15.8B** on `https://exposync.vercel.app` backed by `https://exposync-production.up.railway.app`.

> [!NOTE]
> Hosted acceptance in Phases 15.8, 15.8A, and 15.8B was strictly **read-only** against existing `FINAL DEMO` demonstration records (except the single explicitly authorized temporary `MINIMAL_VERIFIED` passport share created and immediately revoked in Phase 15.8 Task B). No new bookings, attendance mutations, assessments, projects, or certificates were created during read-only acceptance.

---

## 1. Seven-Role Hosted Acceptance Matrix

| Role | Account | Dashboard & Modules | Reload Persistence (`200`) | Cross-Portal Rejection | Mobile (`390x844`) | Logout (`204`) & Post-Logout (`401`) | Console / Unexpected Network Errors | Status |
|---|---|---|---|---|---|---|---|---|
| **Platform Admin** | Admin account | **PASS** (13 sections + org doc `200` + `All` reviews) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |
| **College Admin** | `college.admin@exposync.example` | **PASS** (18 modules) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |
| **Faculty Coordinator** | `faculty@exposync.example` | **PASS** (15 modules, dept-scoped) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |
| **Industry Admin** | `industry.admin@exposync.example` | **PASS** (14 modules) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |
| **Industry Supervisor** | `supervisor@exposync.example` | **PASS** (13 modules, Attendance & QR UI) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |
| **Industry Mentor** | `mentor@exposync.example` | **PASS** (13 modules, Assessments & Projects) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |
| **Student** | `student@exposync.example` | **PASS** (all modules + Certificate PDF + Private Passport PDF) | **PASS** | **PASS** | **PASS** (`<= 390px`) | **PASS** | `0` / `0` | **PASS** |

---

## 2. Verified Public Flows, PDF Downloads & Passport Sharing

- **Same-Origin API Routing:** All browser API requests targeted `https://exposync.vercel.app/api/v1/...` (`0` direct `railway.app` browser calls).
- **Secure Refresh Cookie:** Verified functional host-only `HttpOnly` `Secure` `SameSite=Strict` refresh behavior (`/api/v1/auth/refresh` returning `200` across clean reloads and `401` after `/api/v1/auth/logout` `204`).
- **Public Certificate Verification (`/verify-certificate?reference=EXP-CERT-2026-B54A7E67562F`):** Returned `HTTP 200`, rendered `"Verified authentic ExpoSync certificate"` with masked recipient `E*** D*** S***`, and survived deep-link reload.
- **Official Certificate PDF Download:** `GET /api/v1/student/certificates/1/download` returned `HTTP 200` (`EXP-CERT-2026-B54A7E67562F.pdf`, `27.9 kB`).
- **Private Passport PDF Export:** `GET /api/v1/student/passport/export/pdf` returned `HTTP 200` (`exposync-exposure-passport.pdf`, `24,108` bytes).
- **Controlled Public Passport Sharing & Revocation (Phase 15.8 Task B):**
  - Created 1 temporary `MINIMAL_VERIFIED` share (`HTTP 201`) → `GET /api/v1/public/passport` **HTTP 200** (`no-referrer`, private PII/grades masked) → `GET /api/v1/public/passport/pdf` **HTTP 200** (`23.1 kB`).
  - Immediately revoked (`HTTP 200`) → re-requesting the exact same token returned **HTTP 404** on both `/api/v1/public/passport` and `/api/v1/public/passport/pdf`; active temporary share count returned to **`0`**.

---

## 3. Verified Demonstration Records Used

- **Industrial Visit & Free Lifecycle:** `FINAL DEMO — Industrial Automation & Embedded Systems Visit` (`EXP-1E754D7C53`, `1/1` verified attendance, `28/30 Excellent` published assessment, certificate `EXP-CERT-2026-B54A7E67562F`, verified `5/5` review).
- **Live Industry Project (V16):** `FINAL DEMO — Vibration Telemetry Classifier` (`Completed`, `100%`, `Revision #1` reviewed).
- **Custom Exposure Request (V17):** `FINAL DEMO — Custom PLC & Telemetry Workshop` (`Scheduled`).
