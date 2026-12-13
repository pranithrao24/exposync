# ExpoSync — College Custom Exposure Requests API Contract (V17)

- **Backend Module:** `com.exposync.customrequest` (`CollegeCustomRequestController`, `IndustryCustomRequestController`, `AdminCustomRequestController`, `CustomRequestService`, `CustomRequestModels`)
- **Flyway Migration:** `V17__custom_exposure_requests.sql` (`custom_exposure_requests`, `custom_request_status_history`)
- **Backend Source Checkpoint:** Verified on `feature/backend` at commit `25a48ec` (unchanged through `31f7d45`).
- **Availability Status:** Implemented and verified locally on `feature/backend`. **Not yet deployed to Railway** (production remains on `V15` commit `16060e7`).
- **Total Endpoints:** **16** (`9` College, `5` Industry, `2` Platform Admin).

---

## 1. Authentication, Isolation, Error Format & Pagination

- **Authentication:** All routes require `Authorization: Bearer <accessToken>` (short-lived HS256 JWT; `401 Unauthorized` if missing/expired/inactive session).
- **Authorization & Tenant Isolation (`SecurityConfiguration` + `CustomRequestService`):**
  - `COLLEGE_ADMIN` & `FACULTY_COORDINATOR`: `/api/v1/college/industries`, `/api/v1/college/custom-requests/**`.
    - `FACULTY_COORDINATOR` must hold an active `college_faculty_coordinators` assignment tied to an active department (`is_active = TRUE`), and is strictly scoped to that `departmentId` (`403 Forbidden` if creating/editing with another `departmentId`; `404 Not Found` for another department's request).
  - `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`, active `INDUSTRY_MENTOR`: read incoming non-`DRAFT` requests addressed to their own verified active `industryId` (`DRAFT` requests are hidden with `404 Not Found`). **Only `INDUSTRY_ADMIN`** can decide, propose schedules, or confirm schedules (`INDUSTRY_SUPERVISOR` / `INDUSTRY_MENTOR` get `403 Forbidden` on writes).
  - `PLATFORM_ADMIN`: read-only cross-organization oversight under `/api/v1/admin/custom-requests/**`.
- **Headers & Error Envelope:** All responses return `Content-Type: application/json` and `Cache-Control: no-store`. Standard Spring error responses omit exception messages (`server.error.include-message: never`).
- **Pagination (`CustomRequestPage`):** `{ "items": CustomExposureRequest[], "total": number, "page": number, "size": number }`.
  - `page >= 0` (`< 0` -> `400`).
  - `size <= 0` defaults to `10` (College/Industry) or `20` (Admin); `size > 50` is clamped to **`50`**.
  - Filter validation: non-blank `exposureType` / `status` must match enum names case-insensitively (`400` otherwise); `industryId` / `collegeId` must parse as positive `long` (`> 0`, otherwise `400`).

---

## 2. Enums & State Lifecycle

### Enums (`CustomRequestModels.java`)
- `ExposureType`: `"INDUSTRIAL_VISIT" | "PRACTICAL_TRAINING" | "PROFESSIONAL_SHADOWING" | "LIVE_INDUSTRY_PROJECT" | "SUPERVISED_EQUIPMENT_USAGE"`
- `DeliveryMode`: `"ON_SITE" | "HYBRID" | "REMOTE"`
- `PricingType`: `"FREE" | "PAID"`
- `CustomRequestStatus`: `"DRAFT" | "SUBMITTED" | "UNDER_REVIEW" | "APPROVED" | "REJECTED" | "SCHEDULED" | "WITHDRAWN" | "CANCELLED"`
- `CustomRequestDecisionAction`: `"UNDER_REVIEW" | "APPROVE" | "REJECT"`
- `CollegeScheduleResponseAction`: `"ACCEPT" | "DECLINE"`
- Persisted `collegeScheduleResponse` values (`V17`): `null | "PENDING" | "ACCEPTED" | "DECLINED"`

### Lifecycle State Machine
```
DRAFT ──(submit)──▶ SUBMITTED ──▶ UNDER_REVIEW ──▶ APPROVED ──(schedule)──▶ SCHEDULED
  │                    │               │               │
  ├──(cancel)──────────┴───────────────┴───────────────┴──▶ CANCELLED
  └──(withdraw)────────┴───────────────┴───────────────┴──▶ WITHDRAWN
                                       │
                                       └──(decision: REJECT, remarks >= 3)──▶ REJECTED
```
- `UPDATE` (`PUT`) allowed **only** in `DRAFT` (`409` otherwise).
- `SUBMIT` (`POST .../submit`) allowed **only** in `DRAFT` (`409` otherwise).
- `UNDER_REVIEW` allowed from `SUBMITTED`; `APPROVE`/`REJECT` allowed from `SUBMITTED` or `UNDER_REVIEW` (`409` otherwise).
- `propose-schedule` allowed in `UNDER_REVIEW` or `APPROVED` (`409` otherwise). Sets `collegeScheduleResponse = "PENDING"`, clears prior college response remarks/timestamp, and emits notification.
- `respond-schedule` allowed in `UNDER_REVIEW` or `APPROVED` when a `PENDING` schedule proposal exists (`409` otherwise).
- `schedule` allowed **only** in `APPROVED` (`409` if non-`APPROVED` or already `SCHEDULED`). If college declined (`"DECLINED"`), caller must provide updated `startAt` or `endAt` (`409` otherwise). Acquires `SELECT ... FOR UPDATE` row lock + DB `UNIQUE (resulting_session_id)` so concurrent scheduling cannot duplicate opportunities/sessions.
- `cancel` / `withdraw` allowed only in `DRAFT`, `SUBMITTED`, `UNDER_REVIEW`, `APPROVED` (`409` otherwise).

---

## 3. Data Contracts

### `IndustryOption`
`{ "id": number, "name": string }`

### `CustomRequestHistoryEntry`
| Field | Type | Nullable | Description |
| :--- | :--- | :--- | :--- |
| `id` | `number` | No | History event ID |
| `actorId` | `number` | No | Acting user ID |
| `actorName` | `string` | No | Actor display name (or normalized email) |
| `fromStatus` | `string \| null` | Yes | Prior `CustomRequestStatus` (`null` on initial creation) |
| `toStatus` | `string` | No | New `CustomRequestStatus` |
| `eventType` | `string` | No | e.g. `DRAFT_CREATED`, `SUBMITTED`, `MARKED_UNDER_REVIEW`, `APPROVED`, `REJECTED`, `SCHEDULE_PROPOSED`, `SCHEDULE_ACCEPTED`, `SCHEDULE_DECLINED`, `SCHEDULED`, `CANCELLED`, `WITHDRAWN` |
| `remarks` | `string \| null` | Yes | Remarks recorded at transition |
| `occurredAt` | `string` | No | UTC ISO-8601 (`YYYY-MM-DDTHH:mm:ssZ`) |

### `CustomExposureRequest`
| Field | Type | Nullable | Description |
| :--- | :--- | :--- | :--- |
| `id` | `number` | No | Request ID |
| `collegeId` | `number` | No | Requesting college ID |
| `collegeName` | `string` | No | Requesting college name |
| `industryId` | `number` | No | Target verified industry ID |
| `industryName` | `string` | No | Target verified industry name |
| `requestedByName` | `string` | No | Submitter display name (or email) |
| `title` | `string` | No | Request title (`3..160` chars) |
| `exposureType` | `ExposureType` | No | One of 5 exposure types |
| `description` | `string \| null` | Yes | Detailed description |
| `departmentId` | `number \| null` | Yes | Linked college department ID |
| `departmentName` | `string` | No | Resolved department or program name (`2..120` chars) |
| `participantCount` | `number` | No | Requested cohort count (`1..500`) |
| `preferredStartDate` | `string` | No | ISO `YYYY-MM-DD` |
| `preferredEndDate` | `string` | No | ISO `YYYY-MM-DD` (`>= preferredStartDate`) |
| `learningObjectives` | `string` | No | `10..1500` chars |
| `specialRequirements` | `string \| null` | Yes | Max `1000` chars |
| `additionalNotes` | `string \| null` | Yes | Max `1000` chars |
| `status` | `CustomRequestStatus` | No | Current workflow status |
| `reviewerRemarks` | `string \| null` | Yes | Industry review remarks |
| `reviewedByName` | `string \| null` | Yes | Industry reviewer display name |
| `reviewedAt` | `string \| null` | Yes | UTC ISO-8601 |
| `proposedStartAt` | `string \| null` | Yes | UTC ISO-8601 (`YYYY-MM-DDTHH:mm:ssZ`) |
| `proposedEndAt` | `string \| null` | Yes | UTC ISO-8601 |
| `proposedDeliveryMode` | `DeliveryMode \| null` | Yes | `ON_SITE`, `HYBRID`, or `REMOTE` |
| `proposedLocation` | `string \| null` | Yes | Max `255` chars (`null` allowed when `REMOTE`) |
| `proposedCapacity` | `number \| null` | Yes | `participantCount..5000` |
| `proposedPricingType` | `PricingType \| null` | Yes | `FREE` or `PAID` |
| `proposedPrice` | `number \| null` | Yes | Decimal with scale 2 (`0.00` for `FREE`, `0.01..99999999.99` for `PAID`) |
| `proposedCurrency` | `string \| null` | Yes | 3-letter uppercase ISO currency (default `"INR"`) |
| `scheduleProposalNotes` | `string \| null` | Yes | Industry proposal notes |
| `collegeScheduleResponse` | `string \| null` | Yes | `PENDING`, `ACCEPTED`, `DECLINED`, or `null` |
| `collegeScheduleRemarks` | `string \| null` | Yes | College schedule response remarks |
| `collegeScheduleRespondedAt` | `string \| null` | Yes | UTC ISO-8601 |
| `resultingOpportunityId` | `number \| null` | Yes | Created or linked `PUBLISHED` opportunity ID once `SCHEDULED` |
| `resultingSessionId` | `number \| null` | Yes | Created `OPEN` exposure session ID once `SCHEDULED` |
| `scheduledAt` | `string \| null` | Yes | UTC ISO-8601 when confirmed `SCHEDULED` |
| `history` | `CustomRequestHistoryEntry[]` | No | Ordered oldest-first (`history.id ASC`) |
| `createdAt` | `string` | No | UTC ISO-8601 |
| `updatedAt` | `string` | No | UTC ISO-8601 |

---

## 4. College Endpoints (`/api/v1/college`)

### 4.1 `GET /api/v1/college/industries`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`.
- **Response `200 OK`:** `IndustryOption[]` containing verified non-suspended industries sorted by `name ASC, id ASC`.
```json
[
  { "id": 2, "name": "ExpoSync Demo Manufacturing Technologies" }
]
```

### 4.2 `GET /api/v1/college/custom-requests`
- **Roles:** `COLLEGE_ADMIN` (college-wide), active `FACULTY_COORDINATOR` (own active `departmentId` only).
- **Query Params:** `search` (matches title, department name, college name, industry name; max `160`), `exposureType` (max `32`), `status` (max `24`), `industryId` (max `32`), `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `CustomRequestPage`.

### 4.3 `GET /api/v1/college/custom-requests/{requestId}`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR` (own department only -> `404` otherwise).
- **Response `200 OK`:** Single `CustomExposureRequest` including full `history`.

### 4.4 `POST /api/v1/college/custom-requests`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`.
- **Content-Type:** `application/json`.
- **Request Fields (`CollegeRequestBody`):**
  - `industryId` (`number`, required, `@NotNull @Positive`; must be verified active `INDUSTRY` -> `400` otherwise)
  - `title` (`string`, required, `@NotBlank`, `3..160`)
  - `exposureType` (`ExposureType`, required, `@NotNull`)
  - `description` (`string | null`, optional, max `2000`)
  - `departmentId` (`number | null`, optional, `@Positive`; if omitted for `COLLEGE_ADMIN`, `departmentName` is used directly; for `FACULTY_COORDINATOR`, non-matching `departmentId` returns `403`)
  - `departmentName` (`string | null`, required `2..120` when `departmentId` is `null`; ignored/overridden by active department's persisted name when `departmentId` resolves)
  - `participantCount` (`number`, required, `@NotNull @Min(1) @Max(500)`)
  - `preferredStartDate` (`string`, required, `@NotBlank`, ISO `YYYY-MM-DD`, max `24`)
  - `preferredEndDate` (`string`, required, `@NotBlank`, ISO `YYYY-MM-DD`, max `24`, `>= preferredStartDate`)
  - `learningObjectives` (`string`, required, `@NotBlank`, `10..1500`)
  - `specialRequirements` (`string | null`, optional, max `1000`)
  - `additionalNotes` (`string | null`, optional, max `1000`)
  - `submitImmediately` (`boolean | null`, optional; defaults to `true` -> `SUBMITTED`; pass `false` to save `DRAFT`)
- **Request Example:**
```json
{
  "industryId": 2,
  "title": "CNC Metrology & SPC Cohort Visit",
  "exposureType": "INDUSTRIAL_VISIT",
  "description": "Guided batch tour of CNC machining cells and metrology QA lab.",
  "departmentId": 1,
  "departmentName": "Computer Science and Engineering",
  "participantCount": 30,
  "preferredStartDate": "2027-02-10",
  "preferredEndDate": "2027-02-12",
  "learningObjectives": "Understand ISO tolerances, SPC control charts and CNC calibration.",
  "specialRequirements": "Safety shoes and PPE goggles checklist needed.",
  "additionalNotes": "Morning half preferred.",
  "submitImmediately": true
}
```
- **Response `201 Created`:** Created `CustomExposureRequest`.
- **Errors:** `400`, `401`, `403`, `404`.

### 4.5 `PUT /api/v1/college/custom-requests/{requestId}`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR` (own department).
- **Request Body:** `CollegeRequestBody` (same validation as `POST`). `submitImmediately` is ignored; edits only `DRAFT` requests (`409` otherwise).
- **Response `200 OK`:** Updated `CustomExposureRequest`.

### 4.6 `POST /api/v1/college/custom-requests/{requestId}/submit`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`. Empty body.
- **Behavior:** Transitions `DRAFT` -> `SUBMITTED` (`409` otherwise), verifies target industry is still active/un-suspended (`400` otherwise), notifies industry admins.
- **Response `200 OK`:** Updated `CustomExposureRequest`.

### 4.7 `POST /api/v1/college/custom-requests/{requestId}/respond-schedule`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`.
- **Request Body:** `{ "decision": "ACCEPT", "remarks": "Confirmed for morning batch." }` (`decision`: `@NotNull CollegeScheduleResponseAction` (`"ACCEPT"` | `"DECLINE"`); `remarks`: optional max `500`, **required `>= 3` chars when `DECLINE`**).
- **Constraints:** Request must be `UNDER_REVIEW` or `APPROVED` with `collegeScheduleResponse == "PENDING"` (`409` otherwise).
- **Response `200 OK`:** Updated `CustomExposureRequest`.

### 4.8 `POST /api/v1/college/custom-requests/{requestId}/cancel`
### 4.9 `POST /api/v1/college/custom-requests/{requestId}/withdraw`
- **Roles:** `COLLEGE_ADMIN`, active `FACULTY_COORDINATOR`.
- **Request Body (optional):** `{ "reason": "Semester calendar revised." }` (`reason` optional max `500`). Empty body allowed.
- **Transitions:** Only `DRAFT`, `SUBMITTED`, `UNDER_REVIEW`, `APPROVED` (`409` otherwise). `/cancel` -> `CANCELLED`; `/withdraw` -> `WITHDRAWN`. Notifies industry admins if request was beyond `DRAFT`.
- **Response `200 OK`:** Updated `CustomExposureRequest`.

---

## 5. Industry Endpoints (`/api/v1/industry`)

### 5.1 `GET /api/v1/industry/custom-requests`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`, active `INDUSTRY_MENTOR` (read-only for staff). Excludes `DRAFT` requests.
- **Query Params:** `search`, `exposureType`, `status`, `collegeId`, `page` (`0`), `size` (`10`, max `50`).
- **Response `200 OK`:** `CustomRequestPage`.

### 5.2 `GET /api/v1/industry/custom-requests/{requestId}`
- **Roles:** `INDUSTRY_ADMIN`, active `INDUSTRY_SUPERVISOR`, active `INDUSTRY_MENTOR`.
- **Response `200 OK`:** `CustomExposureRequest` (`404` if `DRAFT`, missing, or another industry's request).

### 5.3 `POST /api/v1/industry/custom-requests/{requestId}/decision`
- **Roles:** **`INDUSTRY_ADMIN` only** (`INDUSTRY_SUPERVISOR`/`INDUSTRY_MENTOR` -> `403`).
- **Request Body:**
```json
{
  "action": "APPROVE",
  "remarks": "Batch approved for February slot."
}
```
  - `action` (`CustomRequestDecisionAction`, required, `@NotNull`): `"UNDER_REVIEW" | "APPROVE" | "REJECT"`
  - `remarks` (`string | null`, optional max `500`; **required `>= 3` chars when `action == "REJECT"`**).
- **Response `200 OK`:** Updated `CustomExposureRequest` (`409` on invalid prior state).

### 5.4 `POST /api/v1/industry/custom-requests/{requestId}/propose-schedule`
- **Roles:** **`INDUSTRY_ADMIN` only**.
- **Request Body:**
```json
{
  "startAt": "2027-02-11T09:30:00Z",
  "endAt": "2027-02-11T13:30:00Z",
  "deliveryMode": "ON_SITE",
  "location": "Plant 2 Metrology Wing, Pune",
  "capacity": 35,
  "pricingType": "FREE",
  "price": 0.00,
  "currency": "INR",
  "notes": "Please arrive 15 minutes early for gate passes."
}
```
  - `startAt`, `endAt` (`string`, required `@NotBlank` max `40`; UTC ISO-8601 `...Z`, offset `+-HH:mm`, or `YYYY-MM-DDTHH:mm[:ss]`; `endAt > startAt` and `endAt > now`).
  - `deliveryMode` (`DeliveryMode`, required `@NotNull`: `"ON_SITE" | "HYBRID" | "REMOTE"`).
  - `location` (`string | null`, max `255`; **required** unless `deliveryMode == "REMOTE"`).
  - `capacity` (`number | null`, optional; defaults to `participantCount`; must be in `[participantCount, 5000]`).
  - `pricingType` (`PricingType | null`, optional; defaults `"FREE"`).
  - `price` (`number | null`, optional; for `FREE` must be `null` or `0.00`; for `PAID` required `> 0.00` and `<= 99999999.99`).
  - `currency` (`string | null`, optional max `3`; defaults `"INR"`, normalized uppercase `[A-Z]{3}`).
  - `notes` (`string | null`, optional max `500`).
- **Response `200 OK`:** Updated `CustomExposureRequest` (`collegeScheduleResponse: "PENDING"`).

### 5.5 `POST /api/v1/industry/custom-requests/{requestId}/schedule`
- **Roles:** **`INDUSTRY_ADMIN` only**.
- **Request Body (`ScheduleConfirmBody`, entirely optional — pass `{}` or `null` to confirm previously proposed schedule, or override fields):**
```json
{
  "opportunityId": null,
  "opportunityTitle": "CNC Metrology & SPC Cohort Visit",
  "sessionTitle": "CNC Metrology Batch 1",
  "startAt": "2027-02-11T09:30:00Z",
  "endAt": "2027-02-11T13:30:00Z",
  "deliveryMode": "ON_SITE",
  "location": "Plant 2 Metrology Wing, Pune",
  "capacity": 35,
  "pricingType": "FREE",
  "price": 0.00,
  "currency": "INR",
  "eligibilityCriteria": "Final-year mechanical and CS students with PPE compliance.",
  "safetyNotes": "Closed-toe safety shoes required."
}
```
- **Behavior:**
  - Request must be `APPROVED` (`409` otherwise) and not already `SCHEDULED` (`409`). If `collegeScheduleResponse == "DECLINED"`, body must include new `startAt` or `endAt` (`409` otherwise).
  - Any omitted schedule field falls back to `proposed*` terms stored on the request (and must satisfy `validateScheduleTerms`).
  - If `opportunityId` is provided: validates same industry, non-`ARCHIVED` (`409`), matching `exposureType` (`400`), and auto-publishes `DRAFT`/`PAUSED` opportunities to `PUBLISHED`. If omitted: creates a new `PUBLISHED` `industry_opportunities` row (ensuring description >= 20 chars).
  - Inserts a new `OPEN` `exposure_sessions` row (`booked_count = 0`) and transitions request to `SCHEDULED`. Does **not** create bookings automatically (college creates booking via `POST /api/v1/college/bookings`).
- **Response `200 OK`:** Updated `CustomExposureRequest` (`resultingOpportunityId`, `resultingSessionId`, `scheduledAt`, status `"SCHEDULED"`).
```json
{
  "id": 7,
  "collegeId": 1,
  "collegeName": "ExpoSync Demo Institute of Technology",
  "industryId": 2,
  "industryName": "ExpoSync Demo Manufacturing Technologies",
  "requestedByName": "Dr. Meera College",
  "title": "CNC Metrology & SPC Cohort Visit",
  "exposureType": "INDUSTRIAL_VISIT",
  "description": "Guided batch tour of CNC machining cells and metrology QA lab.",
  "departmentId": 1,
  "departmentName": "Computer Science and Engineering",
  "participantCount": 30,
  "preferredStartDate": "2027-02-10",
  "preferredEndDate": "2027-02-12",
  "learningObjectives": "Understand ISO tolerances, SPC control charts and CNC calibration.",
  "specialRequirements": "Safety shoes and PPE goggles checklist needed.",
  "additionalNotes": "Morning half preferred.",
  "status": "SCHEDULED",
  "reviewerRemarks": "Batch approved for February slot.",
  "reviewedByName": "Vikram Industry",
  "reviewedAt": "2027-01-12T10:00:00Z",
  "proposedStartAt": "2027-02-11T09:30:00Z",
  "proposedEndAt": "2027-02-11T13:30:00Z",
  "proposedDeliveryMode": "ON_SITE",
  "proposedLocation": "Plant 2 Metrology Wing, Pune",
  "proposedCapacity": 35,
  "proposedPricingType": "FREE",
  "proposedPrice": 0.00,
  "proposedCurrency": "INR",
  "scheduleProposalNotes": "Please arrive 15 minutes early for gate passes.",
  "collegeScheduleResponse": "ACCEPTED",
  "collegeScheduleRemarks": "Confirmed for morning batch.",
  "collegeScheduleRespondedAt": "2027-01-13T08:15:00Z",
  "resultingOpportunityId": 24,
  "resultingSessionId": 31,
  "scheduledAt": "2027-01-14T06:45:00Z",
  "history": [
    {
      "id": 10,
      "actorId": 2,
      "actorName": "Dr. Meera College",
      "fromStatus": null,
      "toStatus": "SUBMITTED",
      "eventType": "SUBMITTED",
      "remarks": "College submitted custom exposure request.",
      "occurredAt": "2027-01-11T09:00:00Z"
    },
    {
      "id": 11,
      "actorId": 3,
      "actorName": "Vikram Industry",
      "fromStatus": "SUBMITTED",
      "toStatus": "APPROVED",
      "eventType": "APPROVED",
      "remarks": "Batch approved for February slot.",
      "occurredAt": "2027-01-12T10:00:00Z"
    },
    {
      "id": 12,
      "actorId": 3,
      "actorName": "Vikram Industry",
      "fromStatus": "APPROVED",
      "toStatus": "SCHEDULED",
      "eventType": "SCHEDULED",
      "remarks": "Scheduled session #31 on opportunity #24.",
      "occurredAt": "2027-01-14T06:45:00Z"
    }
  ],
  "createdAt": "2027-01-11T09:00:00Z",
  "updatedAt": "2027-01-14T06:45:00Z"
}
```

---

## 6. Platform Admin Endpoints (`/api/v1/admin`)

### 6.1 `GET /api/v1/admin/custom-requests`
- **Roles:** `PLATFORM_ADMIN`.
- **Query Params:** `search`, `exposureType`, `status`, `industryId`, `collegeId`, `page` (`0`), `size` (`20`, max `50`).
- **Response `200 OK`:** `CustomRequestPage`.

### 6.2 `GET /api/v1/admin/custom-requests/{requestId}`
- **Roles:** `PLATFORM_ADMIN`.
- **Response `200 OK`:** `CustomExposureRequest` (`404` if missing).

---

## 7. Frontend Integration Notes (`origin/feature/frontend` Audit)

1. **`frontend/src/types/request.ts` gaps & mismatches:**
   - Add `'DRAFT'` and `'CANCELLED'` to `CustomRequestStatus` and `CUSTOM_REQUEST_STATUSES`.
   - `RequestDecisionAction` only defines `'APPROVE' | 'REJECT'`; backend `CustomRequestDecisionAction` requires `action` (NOT `decision`) with `'UNDER_REVIEW' | 'APPROVE' | 'REJECT'`.
   - Add `CustomRequestHistoryEntry`, `description`, `proposedStartAt`, `proposedEndAt`, `proposedDeliveryMode`, `proposedLocation`, `proposedCapacity`, `proposedPricingType`, `proposedPrice`, `proposedCurrency`, `scheduleProposalNotes`, `collegeScheduleResponse`, `collegeScheduleRemarks`, `collegeScheduleRespondedAt`, `scheduledAt`, and `history` to `CustomExposureRequest`.
2. **`frontend/src/services/requestService.ts` & `CollegeCustomRequestsPanel.tsx`:**
   - All 5 custom request methods in `requestService.ts` (`listVerifiedIndustriesForCustomRequest`, `listCollegeCustomRequests`, `submitCollegeCustomRequest`, `listIncomingCustomRequests`, `decideCustomRequest`) are currently disabled `{ status: 'unavailable' }` stubs and need wiring to `/college/industries`, `/college/custom-requests`, and `/industry/custom-requests`.
   - `CollegeCustomRequestsPanel.tsx` currently blocks `FACULTY_COORDINATOR` from submitting via `canSubmit`, whereas the backend supports department-scoped `FACULTY_COORDINATOR` creation/editing/submission/schedule-response/cancellation.
   - Additional backend capabilities not yet wired in frontend service: `DRAFT` creation (`submitImmediately: false`), draft edit (`PUT`), draft `submit`, `respond-schedule`, `cancel`, `withdraw`, `propose-schedule`, `schedule`, and `/admin/custom-requests*`.
3. **Production availability:** `V17` endpoints are local to `feature/backend` only and **not yet deployed to Railway** (production remains on `V15`).
