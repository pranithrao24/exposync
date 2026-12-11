# ExpoSync Frontend — Deployment Readiness Guide

This document summarizes the environment configuration, routing, security, and verification checklist for deploying the ExpoSync frontend (`frontend/`).

## 1. Environment Variables & API Base URL

| Variable | Scope | Default | Purpose |
| --- | --- | --- | --- |
| `VITE_API_URL` | Build-time (client bundle) | `/api/v1` | Base URL used by `src/services/api.ts` for all backend requests. |
| `EXPOSYNC_BACKEND_URL` | Dev server only (`vite.config.ts`) | `http://127.0.0.1:8080` | Proxy target for `/api/v1` when running `npm run dev` on `http://localhost:5173`. Not bundled into `dist/`. |

- Do **not** store backend secrets, database credentials, Razorpay secret keys, or webhook secrets in `VITE_*` environment variables (everything prefixed with `VITE_` is embedded in client-side JavaScript).
- `frontend/.gitignore` excludes `.env`, `.env.*`, and `*.local` while preserving `frontend/.env.example`.

## 2. Production Routing: Same-Origin vs Split-Origin

### Recommended: Same-Origin HTTPS Reverse Proxy
Serve `frontend/dist` and proxy `/api/v1/*` on the same origin (`https://app.example.com`):
- Set `VITE_API_URL=/api/v1` (or leave unset).
- Avoids cross-origin preflight requests and preserves first-party `HttpOnly` refresh cookies without relaxing cookie `SameSite` attributes.

### Split-Origin Deployment (e.g. CDN Frontend + Cloud API Domain)
If `VITE_API_URL` points to a separate API origin (for example `https://api.example.com/api/v1`):
- Backend CORS must explicitly allow the frontend origin (no wildcard `*` with credentials) and `Access-Control-Allow-Credentials: true`.
- Backend CORS must allow custom request headers including `Authorization`, `Content-Type`, and `X-ExpoSync-Auth`.
- Refresh cookies must use `Secure` + `SameSite=None` over HTTPS.
- Set `EXPOSYNC_PUBLIC_VERIFY_BASE_URL=https://<frontend-domain>/verify-certificate` on the backend so QR verification links inside generated certificates resolve to the deployed frontend instead of `http://localhost:5173/verify-certificate`.

## 3. SPA History Fallback

Because ExpoSync uses React Router browser history routes (`/`, `/login`, `/register`, `/verify-certificate`, `/portals/student/*`, `/portals/college/*`, `/portals/industry/*`, `/portals/admin/*`):
- Configure the static host / reverse proxy to fall back non-file routes to `/index.html` with HTTP 200.
- Do **not** rewrite `/api/v1/*` requests to `/index.html`.

## 4. Razorpay Test-Mode Checkout & CSP

- `src/utils/razorpayCheckout.ts` dynamically loads Razorpay's official `checkout.js` script only when a college administrator initiates payment (never on the landing page or unauthenticated routes).
- Razorpay public key ID, order ID, currency, and smallest-unit amount are supplied dynamically by the backend payment initiation response.
- If deploying a Content Security Policy (CSP), allow `https://checkout.razorpay.com` in `script-src` and `frame-src`, and `https://api.razorpay.com` / `https://lumberjack.razorpay.com` in `connect-src` alongside the ExpoSync API origin.

## 5. Pre-Deployment Verification Checklist

```powershell
npm --prefix frontend run lint
npm --prefix frontend run build
node --test frontend/tests/apiContracts.test.ts
npm --prefix frontend audit
```

- Confirm zero lint errors/warnings, clean Vite production build (`dist/`), passing API contract tests, and zero `npm audit` vulnerabilities.
- Verify `/api/v1/health` returns HTTP 200 from the deployed origin so the landing page reflects live backend availability.
