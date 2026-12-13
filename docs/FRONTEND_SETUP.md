# Frontend Setup Guide

This guide explains how to install dependencies, configure the development proxy, build, test, and deploy the ExpoSync React + TypeScript frontend.

---

## 1. Prerequisites

- **Node.js:** Node.js 20+ (LTS) with `npm`.
- **Repository Directory:** `frontend/`

---

## 2. Dependencies (`frontend/package.json`)

- **Runtime:** `react` (`^19.3.1`), `react-dom` (`^19.3.1`), `react-router` (`8.5.3`), `axios` (`1.22.0`), `lucide-react` (`1.89.0`), `uqr` (`0.1.3`).
- **Tooling:** `vite` (`^8.4.0`), `@vitejs/plugin-react` (`^6.3.0`), `typescript` (`~7.0.2`), `tailwindcss` (`4.3.5`), `@tailwindcss/vite` (`4.3.5`), `oxlint` (`^1.94.0`).

Install dependencies with:
```powershell
cd frontend
npm ci
```

---

## 3. Source Structure (`frontend/src/`)

- `App.tsx`: Top-level `BrowserRouter`, `AuthProvider`, `RouteLoadGuard`, and lazy-loaded routes (`/`, `/login`, `/register`, `/verify-certificate`, `/shared-passport`, `/portals/admin/*`, `/portals/college/*`, `/portals/industry/*`, `/portals/student/*`).
- `context/AuthContext.tsx` & `context/authSession.ts`: Access token memory state, `X-ExpoSync-Auth` injection, and refresh-cookie session lifecycle.
- `services/api.ts`: Shared Axios instance (`baseURL: import.meta.env.VITE_API_URL || '/api/v1'`, `timeout: 5000`).
- `services/*.ts`: Domain API clients covering V8–V19 contracts.
- `components/*`: Lazy-loaded domain panels for opportunities, requests, bookings, payments, attendance/QR, assessments, certificates, passports, projects, messaging, notifications, reviews, and subscriptions.
- `pages/*`: Public pages, auth pages, and the four role-based portal dashboards.

---

## 4. Environment Variables & Development Proxy

### `frontend/.env.example`
```dotenv
VITE_API_URL=/api/v1
# EXPOSYNC_BACKEND_URL=http://127.0.0.1:8080
```

- `frontend/vite.config.ts` loads `EXPOSYNC_BACKEND_URL` via `loadEnv(mode, process.cwd(), '')` (defaulting to `http://127.0.0.1:8080`) and proxies `/api/v1` requests from `http://localhost:5173` to `backendTarget` with `changeOrigin: true`.
- Vite pre-bundles `uqr` via `optimizeDeps: { include: ['uqr'] }` to prevent lazy-chunk resolution failures in Attendance panels.
- Store local overrides in git-ignored `frontend/.env.local` (for example, pointing `EXPOSYNC_BACKEND_URL` to a remote backend during integration testing).

### Why Production Uses Same-Origin Vercel Proxy
In production (`https://exposync.vercel.app`), the browser sends all API calls to `/api/v1/...` on the Vercel origin rather than directly to `https://exposync-production.up.railway.app`. Because the refresh cookie is **host-only, `HttpOnly`, `Secure`, `SameSite=Strict`, and scoped to `/api/v1/auth`**, keeping API traffic same-origin ensures the browser attaches the refresh cookie reliably on `/api/v1/auth/refresh` and `/api/v1/auth/logout` without third-party cookie blocking.

---

## 5. Local Development, Build, Lint, and Contract Tests

```powershell
cd frontend

# Start Vite dev server on http://localhost:5173
npm run dev

# Run linter (oxlint)
npm run lint

# Type-check and create production bundle in frontend/dist
npm run build

# Preview production bundle locally
npm run preview

# Run isolated frontend API contract tests
node --test tests/apiContracts.test.ts
```

---

## 6. SPA Routing & Vercel Configuration (`frontend/vercel.json`)

- `/api/v1/:path*` is rewritten to `https://exposync-production.up.railway.app/api/v1/:path*` **before** the SPA fallback rule.
- `/((?!api/v1(?:/|$)).*)` falls back to `/index.html`, enabling deep-link refreshes on routes like `/verify-certificate`, `/shared-passport`, `/login`, and `/portals/*` while ensuring unknown `/api/v1/*` paths reach the backend instead of returning HTML.

---

## 7. Troubleshooting

- **5-second request timeouts:** `frontend/src/services/api.ts` enforces `timeout: 5000`. Slow cold starts or heavy queries may trigger client timeouts; `CollegeBookingPanel.tsx` includes safe GET-based recovery for ambiguous booking creation timeouts.
- **Session loss on rapid reload:** Reloading while `POST /api/v1/auth/refresh` is still in flight can abort the rotating refresh request. Wait for initial dashboard requests to settle before reloading.
- **Stale Vite dependency cache:** If lazy chunks fail in dev mode, stop Vite, delete `frontend/node_modules/.vite`, and restart `npm run dev`.
