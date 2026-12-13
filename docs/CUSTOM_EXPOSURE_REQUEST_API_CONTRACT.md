# ExpoSync — College Custom Exposure Requests API Contract (V17)

This contract documents the Phase 13.2 College Custom Exposure Requests backend APIs implemented in `com.exposync.customrequest` on branch `feature/backend` with Flyway migration `V17__custom_exposure_requests.sql`.

---

## 1. Compatibility with Frontend Contracts

All DTOs match `frontend/src/types/request.ts` (`CustomExposureRequest`, `IndustryOption`, `CustomRequestStatus`, `CustomRequestDecisionAction`, `RequestPage<CustomExposureRequest>`):

- `CustomRequestStatus`: `DRAFT` | `SUBMITTED` | `UNDER_REVIEW` | `APPROVED` | `REJECTED` | `SCHEDULED` | `WITHDRAWN` | `CANCELLED`
- `CustomRequestDecisionAction`: `UNDER_REVIEW` | `APPROVE` | `REJECT`
- `CollegeScheduleResponseAction`: `ACCEPT` | `DECLINE`
- `IndustryOption`: `{ id, name }`
- `CustomExposureRequest`: `{ id, collegeId, collegeName, industryId, industryName, requestedByName, title, exposureType, description, departmentId, departmentName, participantCount, preferredStartDate, preferredEndDate, learningObjectives, specialRequirements, additionalNotes, status, reviewerRemarks, reviewedByName, reviewedAt, proposedStartAt, proposedEndAt, proposedDeliveryMode, proposedLocation, proposedCapacity, proposedPricingType, proposedPrice, proposedCurrency, scheduleProposalNotes, collegeScheduleResponse, collegeScheduleRemarks, collegeScheduleRespondedAt, resultingOpportunityId, resultingSessionId, scheduledAt, history, createdAt, updatedAt }`
- `CustomRequestPage`: `{ items, total, page, size }`

All responses carry `Cache-Control: no-store`.

---

## 2. Role Permissions & Tenant Isolation

- **College Portal (`/api/v1/college/industries`, `/api/v1/college/custom-requests/**`)**:
  - `COLLEGE_ADMIN`: lists verified target industries, creates drafts or submitted requests for any active department (or custom program name), edits drafts, submits drafts, responds to schedule proposals, and cancels/withdraws eligible requests across their college.
  - Active `FACULTY_COORDINATOR`: restricted strictly to their assigned active `departmentId` across listing, details, creation, draft edits, submission, schedule response, and cancellation (`403 Forbidden` if targeting another department; `404 Not Found` for requests outside their college/department).
- **Industry Portal (`/api/v1/industry/custom-requests/**`)**:
  - `INDUSTRY_ADMIN`: views incoming submitted/decided requests addressed to their own verified industry (`DRAFT` requests remain hidden from industry with `404`), decides (`UNDER_REVIEW`, `APPROVE`, `REJECT`), proposes scheduling slots, and confirms scheduling (creating/linking a `PUBLISHED` opportunity + `OPEN` session).
  - Active `INDUSTRY_SUPERVISOR` & `INDUSTRY_MENTOR`: read-only access to incoming requests for their own industry; mutations return `403 Forbidden`.
- **Platform Admin (`/api/v1/admin/custom-requests/**`)**:
  - `PLATFORM_ADMIN`: read-only cross-tenant oversight listing & detail view.

---

## 3. Server-Enforced Lifecycle & Validation Rules

```
DRAFT ──(submit)──▶ SUBMITTED ──▶ UNDER_REVIEW ──▶ APPROVED ──(schedule)──▶ SCHEDULED
  │                    │               │               │
  └──(cancel/withdraw)─┴───────────────┴───────────────┴──▶ CANCELLED / WITHDRAWN
                                       │
                                       └──(reject + reason >= 3 chars)──▶ REJECTED
```

- Repeated approvals, editing non-`DRAFT` requests, cancelling `SCHEDULED`/`REJECTED`/`WITHDRAWN`/`CANCELLED` requests, or scheduling before `APPROVED` / more than once return `409 Conflict`.
- Concurrent scheduling attempts lock `custom_exposure_requests` with `SELECT ... FOR UPDATE` and enforce `UNIQUE (resulting_session_id)` at database level so duplicate opportunities/sessions cannot be created.
- Scheduling validates `endAt > startAt` (and `endAt > now`), `capacity >= participantCount`, valid delivery mode/location (`location` mandatory unless `REMOTE`), and pricing rules (`FREE` forces `0.00`; `PAID` requires `> 0.00`).
- Scheduling does **not** automatically create or confirm `bookings`; once `SCHEDULED`, colleges use the existing `POST /api/v1/college/bookings` flow against `resultingOpportunityId` and `resultingSessionId`.

---

## 4. Endpoints

### College (`/api/v1/college`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/industries` | College Admin, Dept Faculty | List verified active industries (`IndustryOption[]`) |
| `GET` | `/custom-requests` | College Admin, Dept Faculty | List college/department custom requests (`search`, `exposureType`, `status`, `industryId`, `page`, `size`) |
| `GET` | `/custom-requests/{requestId}` | College Admin, Dept Faculty | Get detailed request + status history |
| `POST` | `/custom-requests` | College Admin, Dept Faculty | Create request (`submitImmediately` defaults `true` -> `SUBMITTED`, `false` -> `DRAFT`) |
| `PUT` | `/custom-requests/{requestId}` | College Admin, Dept Faculty | Edit `DRAFT` custom request |
| `POST` | `/custom-requests/{requestId}/submit` | College Admin, Dept Faculty | Submit `DRAFT` request to verified target industry |
| `POST` | `/custom-requests/{requestId}/respond-schedule` | College Admin, Dept Faculty | `ACCEPT` or `DECLINE` proposed schedule (`DECLINE` requires remarks >= 3 chars) |
| `POST` | `/custom-requests/{requestId}/cancel` | College Admin, Dept Faculty | Cancel eligible request (`CANCELLED`) |
| `POST` | `/custom-requests/{requestId}/withdraw` | College Admin, Dept Faculty | Withdraw eligible request (`WITHDRAWN`) |

### Industry (`/api/v1/industry`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/custom-requests` | Industry Admin, Supervisor, Mentor | List incoming non-draft requests for own industry |
| `GET` | `/custom-requests/{requestId}` | Industry Admin, Supervisor, Mentor | Get incoming non-draft request detail |
| `POST` | `/custom-requests/{requestId}/decision` | Industry Admin | Record `UNDER_REVIEW`, `APPROVE`, or `REJECT` (`remarks` required on `REJECT`) |
| `POST` | `/custom-requests/{requestId}/propose-schedule` | Industry Admin | Propose schedule slot (`startAt`, `endAt`, `deliveryMode`, `location`, `capacity`, `pricingType`, `price`, `currency`, `notes`) |
| `POST` | `/custom-requests/{requestId}/schedule` | Industry Admin | Confirm schedule on `APPROVED` request, linking/creating `PUBLISHED` opportunity + `OPEN` session (`resultingOpportunityId`, `resultingSessionId`) |

### Platform Admin (`/api/v1/admin`)

| Method | Path | Role(s) | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/custom-requests` | Platform Admin | Cross-organization custom request oversight listing |
| `GET` | `/custom-requests/{requestId}` | Platform Admin | Read-only request detail view |

---

## 5. Developer 2 Frontend Integration Notes

1. `listVerifiedIndustriesForCustomRequest()` (`requestService.ts`) can now call `GET /api/v1/college/industries`.
2. `listCollegeCustomRequests(filters)` -> `GET /api/v1/college/custom-requests`.
3. `submitCollegeCustomRequest(values)` -> `POST /api/v1/college/custom-requests` (pass `departmentId` if selected, plus `departmentName`, dates `YYYY-MM-DD`, numeric `participantCount`, and omit or pass `submitImmediately: true`).
4. `listIncomingCustomRequests(filters)` -> `GET /api/v1/industry/custom-requests`.
5. `decideCustomRequest(requestId, action, remarks)` -> `POST /api/v1/industry/custom-requests/{id}/decision`.
6. Schedule negotiation and slot confirmation map cleanly to `POST /api/v1/industry/custom-requests/{id}/propose-schedule`, `POST /api/v1/college/custom-requests/{id}/respond-schedule`, and `POST /api/v1/industry/custom-requests/{id}/schedule`.
