# Screenshot Index

All screenshots below were captured during hosted production acceptance on `https://exposync.vercel.app` and inspected for privacy (no passwords, JWTs, cookies, QR tokens, passport share tokens, or private documents are exposed).

---

## 1. Included Sanitized Screenshots (`docs/screenshots/`)

| File | Description |
|---|---|
| `01-landing-page.png` | Public landing page (`https://exposync.vercel.app/`) with `Backend connected` indicator |
| `02-login-page.png` | Sign-in page (`https://exposync.vercel.app/login`) with empty credentials and Google Sign-In disabled |
| `04-college-admin-dashboard.png` | College Admin portal overview (`/portals/college`) |
| `05-faculty-dashboard.png` | Faculty Coordinator department-scoped overview (`/portals/college`) |
| `06-industry-admin-dashboard.png` | Industry Admin portal overview (`/portals/industry`) |
| `07-supervisor-dashboard.png` | Industry Supervisor portal overview (`/portals/industry`) |
| `08-mentor-dashboard.png` | Industry Mentor portal overview (`/portals/industry`) |
| `09-student-dashboard.png` | Student portal overview (`/portals/student`) |
| `13-assessment.png` | Industry assessments view (`28/30 Excellent`, `Published`) |
| `14-certificate-verification.png` | Public certificate verification (`/verify-certificate?reference=EXP-CERT-2026-B54A7E67562F`) |
| `15-digital-exposure-passport.png` | Public masked Digital Exposure Passport (`MINIMAL_VERIFIED`, `E*** D*** S***`) |
| `16-industry-project.png` | Live Industry Project (`FINAL DEMO — Vibration Telemetry Classifier`) |
| `18-mobile-layout.png` | Mobile responsive layout at `390x844` (Platform Admin overview) |

---

## 2. Missing Standalone Captures

The following items were functionally verified during hosted acceptance (with `0` console/network errors), but dedicated standalone desktop screenshots were not saved separately in `docs/screenshots/`:

- `03-platform-admin-dashboard.png` (Desktop `1280x800` Platform Admin overview; mobile `390x844` Platform Admin overview is captured in `18-mobile-layout.png`)
- `10-opportunities.png` (Standalone Opportunity Discovery capture)
- `11-bookings.png` (Standalone Booking Management capture)
- `12-attendance.png` (Standalone Attendance / QR interface capture)
- `17-custom-exposure-request.png` (Standalone Custom Exposure Request capture; `FINAL DEMO — Custom PLC & Telemetry Workshop` was verified in College Admin, Faculty Coordinator, Industry Admin, and Platform Admin views)
