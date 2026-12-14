# ExpoSync — Royal Black & Gold Edition Release Handover

## 1. Release Objective
Transform the ExpoSync frontend into a cohesive, luxury-inspired **Royal Black & Gold** educational and industrial-exposure platform while preserving all existing V1–V19 API contracts, role permissions, security controls, and backend integrations without modifying Java source code, Flyway migrations, or deployment configurations.

## 2. Design System & Typography
- **Royal Midnight (Dark Theme):** Obsidian Navigation (`#080808`), Midnight Page (`#101010`), Elevated Surfaces (`#171717` / `#1C1C1C` / `#242424`), Royal Gold (`#B68B35`), Champagne Gold (`#E8C779`), Ivory Text (`#FAF7F0` / `#D4C5AA` / `#B9AD98`).
- **Royal Ivory (Light Theme):** Ivory Page (`#FAF7F0`), Secondary (`#F2EDE3`), Surface (`#FFFFFF` / `#FFFDF8`), Accessible Dark Gold (`#805B16`), Royal Gold (`#B68B35`), Ink Text (`#211B12` / `#574A36` / `#716553`).
- **Semantic Status Separation:** Emerald (verified/success), Amber (warnings/pending), Rose (errors/destructive), Sky/Blue (info) remain distinct from brand gold.
- **Typography:** Locally hosted variable WOFF2 fonts (`Outfit` for headings, `DM Sans` for body/UI) under SIL Open Font License 1.1 with `font-display: swap` and zero external runtime font requests.

## 3. Landing Page & Authentication Enhancements
- **Landing Page (`LandingPage.tsx`):** Floating rounded `.expo-glass` navbar, Royal Midnight editorial hero (`Beyond the Classroom. Towards Excellence.`), asymmetric bento About section, five interactive exposure-type cards with `.expo-tilt-card` & hover zoom, two-sided 3D stakeholder `Flashcard` grid (with `prefers-reduced-motion` expandable fallback), 8-stage golden workflow timeline, illustrative Digital Exposure Passport preview (`ILLUSTRATIVE SAMPLE`), and Wikimedia Commons / SIL OFL attribution footer.
- **Authentication & Public Pages:** Split-screen Royal Midnight brand panel on `AuthPages.tsx`, metallic `.expo-btn-gold` & `.expo-btn-outline-gold` controls, and consistent theme tokens across `LoginPage`, `RegistrationPage`, `EmailVerificationPage`, `ApplicationPage`, `FacultyInvitationPage`, `IndustryInvitationPage`, `CertificateVerificationPage`, and `SharedPassportPage`.

## 4. Seven-Role Dashboards & Domain Transformation
- **Floating Portal Chrome (`DashboardChrome.tsx`, `dashboardChromeStyles.ts`):** Rounded Obsidian floating sidebar (`#080808`), desktop collapse (`256px` <-> `80px`), `320px`-safe top bar (`relative z-30` header stacking), mobile slide-in drawer with `Escape` focus restoration and desktop resize scroll-lock cleanup, and role-specific Royal Midnight welcome banners across all seven roles (`Platform Admin`, `College Admin`, `College Faculty`, `Industry Admin`, `Industry Supervisor`, `Industry Mentor`, `Student`).
- **Domain Modules:** All 50+ domain panels migrated to semantic theme tokens (including dark-mode fixes in `IndustryOpportunitiesPanel` and `IndustryAssessmentPanel`), signature Royal Midnight `PassportSummary` credential header, preserved `#FFFFFF` QR quiet zones in `AttendanceQrView`, `SlideOverPanel` integrations (`OpportunityCatalogPanel`, `ExposureHistory`), `ActionDialog` mobile bottom-sheet & pending-action locks, `NotificationBell` `Escape`/outside-click focus restoration, and `ToastProvider` (`useToast`) with persistent error retention (`StudentPassportPanel`, `MessagingPanel`).

## 5. Verification Summary
- **Automated Checks:**
  - `npm run lint` (`oxlint`): `0` warnings, `0` errors.
  - `npm run build` (`tsc -b && vite build`): Pass.
  - `node --test tests/apiContracts.test.ts`: `20/20` passed.
  - `node --test tests/interactions.test.ts`: `3/3` passed (Toast error-retention & capping, sidebar/top-bar chrome classes, and `13/13` Royal Midnight & Royal Ivory WCAG 2.2 AA relative-luminance contrast pairs `>= 4.5:1`).
  - `npm audit`: `0` vulnerabilities.
- **Authenticated Live Acceptance (Read-Only vs Railway Production):** All 7 roles (`Platform Admin`, `College Admin`, `College Faculty`, `Industry Admin`, `Industry Supervisor`, `Industry Mentor`, `Student`) verified read-only across Royal Midnight & Royal Ivory themes, cross-portal RBAC redirects, mobile/desktop viewports (`320x568`–`1920x1080`), `SlideOverPanel`, `NotificationBell`, and account dropdowns with `0` console errors. (No transactional mutations were executed during this visual redesign.)

## 6. Asset Licensing (`frontend/src/assets/images/ASSET_LICENSES.md`)
- `hero-robotics.jpg` — Henrysz, Wikimedia Commons (`CC BY 4.0`).
- `engineering-lab.jpg` — AIU Kuwait, Wikimedia Commons (`CC BY-SA 4.0`).
- `students-collab.jpg` — Southern Arkansas University, Wikimedia Commons (`CC BY-SA 3.0`).
- `outfit-latin-wght-normal.woff2` & `dm-sans-latin-wght-normal.woff2` — Fontsource (`SIL OFL 1.1`).

## 7. Remaining Non-Blocking Limitations
1. Local photography retains the 3 optimized JPEGs (`798.17 kB`) because local WebP conversion tools (`cwebp`, `ffmpeg`, `magick`, Python `PIL`) were unavailable without adding new dependencies.
2. Reduced-motion CSS/component fallback and live mutating `ToastProvider` notifications were verified via unit tests and source inspection rather than live `page.emulateMedia` or production record mutations.

## 8. Deployment & Rollback Plan
- **Frontend Deployment (Vercel):** Root directory `frontend`, Framework `Vite`, Build `npm run build`, Output `dist`, `VITE_API_URL=/api/v1`, same-origin `/api/v1/*` proxy in `frontend/vercel.json` targeting `https://exposync-production.up.railway.app`.
- **Backend (Railway):** Unchanged (`feature/backend` / Railway production untouched).
- **Rollback:** Revert the Vercel deployment to the prior known-good `main` commit (`9cec4ca3a2df1d759f5409ea78498885cd05082f`) or `git revert` the Royal Edition merge commit cleanly.
