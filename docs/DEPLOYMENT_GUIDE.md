# Deployment Guide

This document describes ExpoSync's production cloud architecture, environment configuration, routing rules, and safe operational procedures.

---

## 1. Production Architecture & Checkpoints

| Component | Platform | URL / Identifier |
|---|---|---|
| **Frontend SPA & Proxy** | Vercel | `https://exposync.vercel.app` |
| **Backend API** | Railway | `https://exposync-production.up.railway.app` |
| **Database** | Railway MySQL (`9.7.4`) | Flyway `V1`–`V19` (`71` tables) |
| **GitHub Repository** | GitHub | `https://github.com/pranithrao24/exposync` |
| **Validated `main` Commit** | Git | `cd421f89c967b4935c3116a8eb9a6063732d2df6` |
| **Backend Deployment Commit** | Git (`feature/backend`) | `b3c0a5982a0c1b95c8eb53909b06db9eafab369c` |
| **Railway Deployment ID** | Railway | `1ba868e4-42d0-4908-a3b6-e53c11e226e7` |
| **Vercel Deployment ID** | Vercel | Unverified *(exact `dpl_...` ID is only visible in the Vercel Dashboard/API, not public HTTP headers)* |

---

## 2. Vercel Frontend Configuration

- **Framework:** Vite (`npm ci`, `npm run build`, output directory `dist`)
- **Root Directory:** `frontend`
- **Production Branch:** `main`
- **Environment Variable:** `VITE_API_URL=/api/v1`
- **Routing (`frontend/vercel.json`):**
  1. `/api/v1/:path*` → `https://exposync-production.up.railway.app/api/v1/:path*` (evaluated first so unknown `/api/v1/*` paths reach the backend and return JSON/401 instead of `index.html`).
  2. `/((?!api/v1(?:/|$)).*)` → `/index.html` (SPA fallback for deep links like `/verify-certificate`, `/shared-passport`, and `/portals/*`).

### Same-Origin Authentication & Secure Cookies
Routing `/api/v1/*` through Vercel keeps all API requests same-origin with `https://exposync.vercel.app`. This allows the browser to store and transmit the backend's host-only, `HttpOnly`, `Secure`, `SameSite=Strict` refresh cookie scoped to `/api/v1/auth` without cross-site cookie restrictions.

---

## 3. Railway Backend Configuration

- **Monitored Branch:** `feature/backend` (see also [RAILWAY_DEPLOYMENT_GUIDE.md](RAILWAY_DEPLOYMENT_GUIDE.md))
- **Spring Profile:** `mysql`
- **Required Public Link Variables:**
  ```dotenv
  EXPOSYNC_PUBLIC_VERIFY_BASE_URL=https://exposync.vercel.app/verify-certificate
  EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL=https://exposync.vercel.app/shared-passport
  ```
- **Database & Security Variables:** `EXPOSYNC_DB_URL`, `EXPOSYNC_DB_USERNAME`, `EXPOSYNC_DB_PASSWORD`, `EXPOSYNC_FLYWAY_USERNAME`, `EXPOSYNC_FLYWAY_PASSWORD`, `EXPOSYNC_JWT_SECRET`.
- **Prototype Disabled Integrations:** `EXPOSYNC_EMAIL_MODE=disabled`, Google OAuth unconfigured, Razorpay Test Mode unconfigured.

---

## 4. Health Verification & Safe Redeployment

### Production Health Checks
```powershell
curl.exe -i https://exposync-production.up.railway.app/api/v1/health
curl.exe -i https://exposync-production.up.railway.app/api/v1/health/db
curl.exe -i https://exposync.vercel.app/api/v1/health
curl.exe -i https://exposync.vercel.app/api/v1/health/db
```
All four endpoints must return `HTTP 200` with `{"status":"UP",...}`.

### Safe Redeployment & Rollback Considerations
1. **Before any backend change:** Take a verified MySQL backup (see [BACKUP_AND_RECOVERY.md](BACKUP_AND_RECOVERY.md)).
2. **Backend deploy:** Push validated commits to `feature/backend` (or merge to `main`), verify Flyway migration logs (`19/19` or higher, `0` failed), and confirm `/api/v1/health` and `/api/v1/health/db` return `HTTP 200`.
3. **Frontend deploy:** Merge tested `feature/frontend` commits into `main` so Vercel builds `frontend/dist` with `VITE_API_URL=/api/v1`.
4. **Rollback risk:** Rolling back the backend JAR after a new Flyway migration has already modified the MySQL schema can break `hibernate.ddl-auto: validate` or Flyway checksum/version validation. Prefer **forward-fix** migrations or full database restore to a pre-migration backup when rolling back schema changes.
