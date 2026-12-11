# ExpoSync Certificates and Public Verification API Contract (Phase 7)

## Overview

Phase 7 implements database-backed **Certificate Issuance, PDF Export, QR Verification, Reissuance Lineage, Revocation, and Privacy-Preserving Public Verification** (`feature/backend`, Flyway `V13__exposure_passports_and_certificates.sql`) in `com.exposync.certificate`.

- **Mandatory credential eligibility**: Only `bp.is_active = TRUE` + `CONFIRMED`/`COMPLETED` booking + non-`CANCELLED` session + settled payment (`FREE`/`NOT_REQUIRED` or `PAID`/`SUCCEEDED`) + `AttendanceStatus.VERIFIED` + `AttendanceWindowStatus.FINALIZED` + current `AssessmentStatus.PUBLISHED` (`results_published = TRUE`) + College `AssessmentReviewDecision.APPROVED` qualifies. `COMPLETED` bookings alone never grant eligibility.
- **Immutable credential snapshots**: Issued rows in `certificates` freeze snapshot columns (`student_name_snapshot`, `college_name_snapshot`, `department_name_snapshot`, `industry_name_snapshot`, `opportunity_title_snapshot`, `exposure_type_snapshot`, `session_title_snapshot`, duration snapshots, assessment score/grade/skills snapshots) so profile edits or subsequent changes never mutate already-issued credentials.
- **Database uniqueness & revocation**: `certificates` stores `active_lock_participant_id` (`ISSUED`/`REISSUED` -> `booking_participant_id`, `REVOKED`/`EXPIRED` -> `NULL`) with unique key `uq_cert_active_participant`, preventing concurrent duplicate active issuance (`409 Conflict`).
- **Role-scoped issuance & privacy**:
  - Only `INDUSTRY_ADMIN` may issue, reissue, or revoke certificates for their own organization (`INDUSTRY_SUPERVISOR` and `INDUSTRY_MENTOR` receive `403 Forbidden`; unassigned mentors receive `403` on detail/eligibility queries).
  - `rollNumber` is returned to Students and Colleges, **suppressed (`null`) on Industry certificate views**, and **excluded from downloaded PDFs and public verification responses**.
- **Verification identifier persistence**: Generates a high-entropy 24-byte `SecureRandom` token (`verification_token`, URL-safe Base64) alongside its SHA-256 hex digest (`verification_token_digest`, indexed via `uq_cert_token_digest`). **Both** are persisted so public lookup queries the SHA-256 index (`verification_token_digest`) while authenticated detail views and repeated PDF downloads recover the exact `verificationUrl` and embedded QR payload without regenerating or mutating the credential. This is **not** hash-only token storage, and QR verification validates ExpoSync database evidence rather than providing a cryptographic PDF signature (PKI/PAdES).
- **QR & PDF portability and decoder disclosure**: `org.apache.pdfbox:pdfbox:3.0.8` is explicitly declared in `backend/pom.xml` (`BOOT-INF/lib/pdfbox-3.0.8.jar`, `pdfbox-io-3.0.8.jar`, `fontbox-3.0.8.jar`, `commons-logging-1.4.0.jar`). `CertificatePdfService` renders 1-page A4 landscape PDFs using adaptive text sizing and wrapped metadata/footer layout; it searches standard Windows (`arial.ttf`, `segoeui.ttf`) and Linux (`DejaVuSans.ttf`, `LiberationSans-Regular.ttf`) system fonts without redistributing font files, supporting Latin and extended Latin scripts when present and falling back safely to built-in `Helvetica` (`NFKD` normalization and `?` substitution for unsupported glyphs) if system TTF fonts are absent. Because no external standard QR library (e.g., ZXing, OpenCV, `pyzbar`) exists in the local offline Maven cache or Python environment, `QrCodeEncoder` implements pure-Java ISO/IEC 18004 Byte-mode ECC Level M encoding (Versions 1–10, 4-module quiet zones) verified pixel-by-pixel with independent GF(256) Reed-Solomon syndrome and format BCH checks across JUnit (`CertificatePdfAndQrTests`) and Python (`scripts/verify_v13_credentials.py`); external third-party decoder verification remains pending.

---

## Enums & Lifecycle

- **`CertificateStatus`**: `ISSUED` | `REISSUED` | `REVOKED` | `EXPIRED`
- **`CertificateSource`**: `GENERATED`
- **`CertificateEligibilityStatus`**: `ELIGIBLE` | `INELIGIBLE` | `ISSUED`
- **`CertificateVerificationOutcome`**: `VALID` | `INVALID` | `REVOKED` | `NOT_FOUND`

### Key State Rules

1. **`POST /api/v1/industry/certificates`**: Requires live verified evidence (`409 Conflict` if `CHECKED_IN`, `ABSENT`, unfinalized window, unpublished/returned assessment, or unpaid `PAID` booking) and no existing active certificate (`409 Conflict` duplicate). Generates `EXP-CERT-YYYY-XXXXXXXXXXXX` serial + 24-byte `SecureRandom` `verification_token` and SHA-256 `verification_token_digest` (`uq_cert_token_digest`).
2. **`POST /api/v1/industry/certificates/{certificateId}/revoke`**: `INDUSTRY_ADMIN` only, transitions `ISSUED`/`REISSUED -> REVOKED`, records actor, UTC timestamp, `reason`, and audit event (`credential_audit_events`). Revoked PDF downloads carry a prominent `REVOKED - INVALID CREDENTIAL` banner.
3. **`POST /api/v1/industry/certificates/{certificateId}/reissue`**: `INDUSTRY_ADMIN` only, allowed strictly from `REVOKED` (when no active replacement exists for that participant and live evidence remains valid). Inserts a **new** certificate record (`status = ISSUED`, `replaces_certificate_id = certificateId`), leaving the revoked certificate permanently immutable (`REVOKED`) so old QR tokens continue returning `REVOKED`.

---

## API Endpoints (16 Certificate & Verification Endpoints; 21 Total with Phase 7 Passport)

All endpoints return `Cache-Control: no-store`. Only `GET /api/v1/public/certificates/verify` permits unauthenticated access (`SecurityConfiguration`).

### Industry (`/api/v1/industry/certificates`)

| Method | Path | Permitted Roles | Purpose | Success |
|---|---|---|---|---|
| `GET` | `/api/v1/industry/certificates/eligibility` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | Paginated eligibility roster (`search`, `exposureType`, `opportunityId`, `sessionId`) | `200 OK` |
| `GET` | `/api/v1/industry/certificates` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | List issued/revoked industry certificates | `200 OK` |
| `GET` | `/api/v1/industry/certificates/summary` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | Counts (`totalIssued`, `activeValid`, `revokedCount`, `eligiblePendingIssuance`) | `200 OK` |
| `GET` | `/api/v1/industry/certificates/{certificateId}` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | Certificate detail (`rollNumber = null`) | `200 OK` |
| `POST` | `/api/v1/industry/certificates` | `INDUSTRY_ADMIN` only | Issue certificate (`201 Created`) | `201 Created` |
| `POST` | `/api/v1/industry/certificates/{certificateId}/reissue` | `INDUSTRY_ADMIN` only | Issue replacement certificate for a `REVOKED` credential | `201 Created` |
| `POST` | `/api/v1/industry/certificates/{certificateId}/revoke` | `INDUSTRY_ADMIN` only | Revoke active certificate with mandatory `reason` | `200 OK` |
| `GET` | `/api/v1/industry/certificates/{certificateId}/download` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | Download PDF (`application/pdf`, `Cache-Control: no-store`) | `200 OK` |

### Student (`/api/v1/student/certificates`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/student/certificates/eligibility` | Personal credential eligibility & ineligibility explanations | `200 OK` |
| `GET` | `/api/v1/student/certificates` | List own certificates (`search`, `exposureType`, `status`, `page`, `size`) | `200 OK` |
| `GET` | `/api/v1/student/certificates/{certificateId}` | View own certificate detail (with `verificationQrDataUrl`) | `200 OK` |
| `GET` | `/api/v1/student/certificates/{certificateId}/download` | Download personal certificate PDF (`application/pdf`) | `200 OK` |

### College (`/api/v1/college/certificates`)

| Method | Path | Permitted Roles | Purpose | Success |
|---|---|---|---|---|
| `GET` | `/api/v1/college/certificates` | `COLLEGE_ADMIN`, scoped `FACULTY_COORDINATOR` | List institution or department certificates | `200 OK` |
| `GET` | `/api/v1/college/certificates/{certificateId}` | `COLLEGE_ADMIN`, scoped `FACULTY_COORDINATOR` | View student certificate detail | `200 OK` |
| `GET` | `/api/v1/college/certificates/{certificateId}/download` | `COLLEGE_ADMIN`, scoped `FACULTY_COORDINATOR` | Download student certificate PDF (`application/pdf`) | `200 OK` |

### Public Verification (`/api/v1/public/certificates`)

| Method | Path | Auth | Rate Limit | Purpose | Success |
|---|---|---|---|---|---|
| `GET` | `/api/v1/public/certificates/verify?reference=...` | Public (`permitAll`) | 60 req/min/IP (`429`) | Verify by certificate `serialNumber` OR QR `verificationToken` (SHA-256 lookup); revalidates live evidence (`underlyingEvidenceValid`); masks `recipientLabel` (`"A*** M***"`) unless Student opted in (`publicRecipientNameConsent = true`). Never returns `rollNumber`, email, scores, or feedback. | `200 OK` |

---

## Request & Response Examples

### Issue Certificate (`POST /api/v1/industry/certificates`)

Request:
```json
{
  "bookingParticipantId": 55,
  "title": "Industrial CNC Practical Certificate",
  "notes": "Awarded for verified workshop completion."
}
```

### Public Verification (`GET /api/v1/public/certificates/verify?reference=EXP-CERT-2026-3D9A1B7C2E10`)

Default response (`publicRecipientNameConsent = false`):
```json
{
  "outcome": "VALID",
  "serialNumber": "EXP-CERT-2026-3D9A1B7C2E10",
  "certificateTitle": "Industrial CNC Practical Certificate",
  "opportunityTitle": "Free CNC Practical",
  "exposureType": "PRACTICAL_TRAINING",
  "issuingOrganization": "Edunet Private Limited",
  "collegeName": "VNR Engineering College",
  "recipientLabel": "A*** M***",
  "completionDate": "2026-12-11T14:20:00Z",
  "issuedAt": "2026-12-11T14:25:00Z",
  "expiresAt": null,
  "status": "ISSUED",
  "revokedAt": null,
  "revocationReason": null,
  "underlyingEvidenceValid": true,
  "message": "Certificate is active and backed by verified ExpoSync attendance and college-approved assessment records."
}
```

---

## Frontend Integration Notes & Limitations

- **`origin/feature/frontend` (`91488a9`) compatibility**: Matches `frontend/src/services/certificateService.ts` role workflows (`canIssue={industryAdmin}`, `canRevoke={industryAdmin}`, public verification route `/verify-certificate?token=...`, serial or QR lookup via `reference`). `reissueIndustryCertificate` optionally accepts `{ title, notes }`. Student privacy consent is managed via `PUT /api/v1/student/passport/preferences`.
- **Rate limiter & deployment notes**: `GET /api/v1/public/certificates/verify` computes its `60 req/min/IP` rate limit from `request.getRemoteAddr()`, ignores untrusted `X-Forwarded-For` headers (no `server.forward-headers-strategy` configured), and caps in-memory IP tracking at `10,000` active buckets (`429` fail-safe when saturated). Rate state is per-JVM instance: multi-instance deployments require distributed rate-limiting (e.g., Redis), and reverse-proxy setups require explicit trusted-proxy forwarded header handling. Public internet reachability has not been verified (all verification used `localhost` / `127.0.0.1`).
- **Verification**: Verified by `CredentialServiceTests` (3), `CredentialControllerTests` (17), `CertificatePdfAndQrTests` (3), updated `AuthSecurityTests` (17), **236 total Maven tests passing**, cleanly rebuilt `exposync-0.1.0.jar`, and isolated `scripts/verify_v13_credentials.py` (`exit code 0`), including PDFBox 3.0.8 page/text/overflow validation and independent 300-DPI pixel decoding of both PNG Data URL QR and the vector QR rendered inside the downloaded PDF.
- **Remaining limitations**: External standard QR decoder (ZXing/OpenCV) verification, public internet verification, live `V8`–`V13` migrations, backend restart, frontend wiring on `feature/frontend`, and live integrated browser acceptance remain pending.
