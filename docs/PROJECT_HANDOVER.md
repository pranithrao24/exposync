# Final Project Handover — ExpoSync

**Status:** Deployed & Verified Academic Prototype *(not a commercially certified production system)*

---

## 1. Project Identification & Live Endpoints

- **Project Name:** ExpoSync — Industry–Academia Exposure Management Platform
- **Purpose:** Connect colleges, industries, and students through structured industrial visits, practical training, live industry projects, custom exposure requests, QR attendance, assessments, verifiable certificates, and the Digital Exposure Passport.
- **Live Website (Vercel):** https://exposync.vercel.app
- **Backend Endpoint (Railway):** https://exposync-production.up.railway.app
- **GitHub Repository:** https://github.com/pranithrao24/exposync

---

## 2. Final Release Checkpoints

| Artifact | Checkpoint |
|---|---|
| **Validated `main` Commit** | `cd421f89c967b4935c3116a8eb9a6063732d2df6` |
| **Backend Deployment Commit (`feature/backend`)** | `b3c0a5982a0c1b95c8eb53909b06db9eafab369c` |
| **Frontend Feature Checkpoint (`feature/frontend`)** | `e83aa9a7729ff512b8031f51442f66dc224e0160` |
| **Railway Deployment ID** | `1ba868e4-42d0-4908-a3b6-e53c11e226e7` |
| **Vercel Deployment ID** | Unverified *(exact `dpl_...` ID is only visible in the Vercel Dashboard/API)* |
| **Database Schema** | Railway MySQL `9.7.4` — `71` tables, `19/19` Flyway migrations (`V1`–`V19`) |

---

## 3. Verification Summary

- **Combined Automated Tests:** `386` passed (`366` backend + `20` frontend contract tests).
- **Hosted Browser Acceptance:** `7/7` roles passed (Platform Admin, College Admin, Faculty Coordinator, Industry Admin, Industry Supervisor, Industry Mentor, Student) with `0` console errors and `0` unexpected network errors after settling.
- **Public & Passport Flows:** Certificate verification, certificate PDF download, private passport PDF export, masked public passport sharing, and immediate revocation (`HTTP 404`, `0` active temporary shares remaining) all verified.
- **Backup & Restore:** V19 `mysqldump`, SHA-256 verification, and isolated restore previously verified.

---

## 4. Implemented Features vs. Deferred Integrations

- **Implemented:** 7-role RBAC, org/student verification, opportunities/sessions, participation/nominations/bookings, free-exposure lifecycle, dual QR attendance, assessments/skills, certificates/public verify, Digital Exposure Passport (PDF + revocable masked sharing), V16 projects, V17 custom requests, V18 emergency contact & safety consent, messaging, notifications, reviews, subscriptions, audit logs.
- **Disabled in Prototype Mode:** Email delivery (`EXPOSYNC_EMAIL_MODE=disabled`), Google OAuth (`enabled: false`), Razorpay payment checkout.

---

## 5. Documentation & Screenshot Inventory

- Root overview: [README.md](../README.md)
- Setup & Operations: [BACKEND_SETUP.md](BACKEND_SETUP.md), [FRONTEND_SETUP.md](FRONTEND_SETUP.md), [DATABASE_GUIDE.md](DATABASE_GUIDE.md), [API_REFERENCE_INDEX.md](API_REFERENCE_INDEX.md), [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md), [BACKUP_AND_RECOVERY.md](BACKUP_AND_RECOVERY.md)
- QA & Security: [BACKEND_TEST_REPORT.md](BACKEND_TEST_REPORT.md), [HOSTED_ACCEPTANCE_REPORT.md](HOSTED_ACCEPTANCE_REPORT.md), [SECURITY_AND_LIMITATIONS.md](SECURITY_AND_LIMITATIONS.md)
- User & Academic Demo: [USER_GUIDE.md](USER_GUIDE.md), [DEMO_GUIDE.md](DEMO_GUIDE.md), [SCREENSHOT_INDEX.md](SCREENSHOT_INDEX.md) (`13` sanitized screenshots in `docs/screenshots/`)

---

## 6. Operations, Monitoring & Maintenance Recommendations

- **Local Startup:** See [BACKEND_SETUP.md](BACKEND_SETUP.md) and [FRONTEND_SETUP.md](FRONTEND_SETUP.md).
- **Production Monitoring:** Poll `GET https://exposync.vercel.app/api/v1/health` and `GET https://exposync.vercel.app/api/v1/health/db` (`HTTP 200`, `UP`).
- **Backup & Recovery:** Follow [BACKUP_AND_RECOVERY.md](BACKUP_AND_RECOVERY.md) before any schema migration.
- **Future Maintenance:** Deduplicate concurrent `/api/v1/auth/refresh` calls on the frontend, configure SMTP/OAuth/Razorpay when moving beyond academic prototype scope, and review [SECURITY_AND_LIMITATIONS.md](SECURITY_AND_LIMITATIONS.md).

---

## 7. Final Release Checklist

- [x] `386/386` automated tests passing (historical verified checkpoint)
- [x] `7/7` hosted role acceptance passed on `https://exposync.vercel.app`
- [x] Temporary passport shares revoked (`0` active)
- [x] Production frontend, backend, and database health `UP`
- [x] Complete documentation, screenshot index, and academic demo/viva guide prepared
