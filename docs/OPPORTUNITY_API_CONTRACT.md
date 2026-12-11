# Opportunity and Exposure Session API Contract

## Implementation status

Phase 2 backend implemented and verified against an isolated MySQL database.

- Flyway migration: V8__opportunities_and_sessions.sql
- Automated backend tests: 119 passed
- Functional API verification: 14 endpoints passed
- Live database migration: Pending
- Authentication: Bearer JWT
- Base URL: http://localhost:8080/api/v1
- Content-Type: application/json

## Industry endpoints

| Method | Endpoint | Success |
|---|---|---|
| GET | /industry/opportunities | 200 |
| GET | /industry/opportunities/{id} | 200 |
| POST | /industry/opportunities | 201 |
| PUT | /industry/opportunities/{id} | 200 |
| PATCH | /industry/opportunities/{id}/status | 200 |
| GET | /industry/sessions | 200 |
| GET | /industry/opportunities/{id}/sessions | 200 |
| POST | /industry/opportunities/{id}/sessions | 201 |
| PUT | /industry/opportunities/{id}/sessions/{sessionId} | 200 |
| PATCH | /industry/opportunities/{id}/sessions/{sessionId}/status | 200 |

Industry mutations require an authorized industry administrator.
Cross-industry resource access is rejected.

## Opportunity request

```json
{
  "title": "Industrial Manufacturing Visit",
  "exposureType": "INDUSTRIAL_VISIT",
  "description": "Supervised industrial exposure for engineering students.",
  "deliveryMode": "ON_SITE",
  "location": "Hyderabad",
  "pricingType": "FREE",
  "basePrice": 0,
  "currency": "INR",
  "eligibilityCriteria": "Engineering students",
  "safetyNotes": "Protective equipment required.",
  "status": "DRAFT"
}
```

## Opportunity response fields

- id
- industryId
- industryName
- title
- exposureType
- description
- deliveryMode
- location
- pricingType
- basePrice
- currency
- eligibilityCriteria
- safetyNotes
- status
- sessionCount
- availableSessionsCount
- nextSessionStartAt
- updatedAt

## Exposure types

- INDUSTRIAL_VISIT
- PRACTICAL_TRAINING
- PROFESSIONAL_SHADOWING
- LIVE_INDUSTRY_PROJECT
- SUPERVISED_EQUIPMENT_USAGE

## Publication statuses

- DRAFT
- PUBLISHED
- PAUSED
- ARCHIVED

New opportunities must start as DRAFT or PUBLISHED.

Publication status PATCH body:

```json
{
  "status": "PUBLISHED"
}
```

## Delivery modes

- ON_SITE
- HYBRID
- REMOTE

Location is required for ON_SITE and HYBRID.

## Pricing types

- FREE
- PAID

Paid programs require a positive amount with up to two decimal places
and a valid three-letter currency code.

## Session request

```json
{
  "title": "Morning Industrial Visit",
  "startAt": "2027-01-15T04:30:00Z",
  "endAt": "2027-01-15T07:30:00Z",
  "capacity": 40,
  "pricingType": "FREE",
  "price": 0,
  "currency": "INR",
  "state": "SCHEDULED"
}
```

The example timestamps are illustrative.
Use appropriate future session dates when creating sessions.

## Session response fields

- id
- opportunityId
- title
- startAt
- endAt
- capacity
- bookedCount
- pricingType
- price
- currency
- state

## Session states

- SCHEDULED
- OPEN
- FULL
- CANCELLED
- COMPLETED

Session status PATCH body:

```json
{
  "state": "OPEN"
}
```

Session capacity must be between 1 and 5000.
End time must be after start time.
Capacity cannot be reduced below existing booked seats.
Archived opportunities cannot receive new sessions.

## Student and College discovery

| Method | Endpoint | Success |
|---|---|---|
| GET | /student/opportunities | 200 |
| GET | /student/opportunities/{id} | 200 |
| GET | /college/opportunities | 200 |
| GET | /college/opportunities/{id} | 200 |

Discovery requires an authorized Student or College account.

Only published opportunities are discoverable.
Draft and archived opportunity details are not accessible.

## Industry listing filters

| Parameter | Default |
|---|---|
| search | Empty |
| exposureType | Empty |
| status | Empty |
| pricingType | Empty |
| page | 0 |
| size | 20 |

GET /industry/sessions also supports an optional opportunityId filter.

## Student and College discovery filters

| Parameter | Default |
|---|---|
| search | Empty |
| exposureType | Empty |
| location | Empty |
| deliveryMode | Empty |
| pricingType | Empty |
| startDate | Empty |
| endDate | Empty |
| availability | Empty |
| page | 0 |
| size | 12 |

Supported explicit availability values:

- AVAILABLE_ONLY
- UPCOMING
- ALL

## Pagination response

```json
{
  "items": [],
  "total": 0,
  "page": 0,
  "size": 12
}
```

The items array contains opportunity objects.

## Discovery details response

```json
{
  "opportunity": {},
  "sessions": []
}
```

The opportunity object and session array use the response fields
documented above.

Industry opportunity details return the opportunity object directly.
Industry session listings return a session array directly.

## Error handling

| Status | Meaning |
|---|---|
| 400 | Invalid request or validation failure |
| 401 | Authentication required |
| 403 | Insufficient authorization |
| 404 | Resource unavailable or outside authorized scope |
| 409 | Business-rule conflict |

## Frontend integration requirements

- Use the authenticated API client.
- Do not expose industry management controls to Student or College users.
- Handle loading, empty, error and success states.
- Display session timestamps in the appropriate local timezone.
- Do not assume that opportunity creation also creates a session.
- Do not simulate successful mutations when the API rejects a request.
- Use actual backend response IDs.

## Verification

Run from the repository root after packaging the backend:

    python -u scripts/verify_v8_opportunities.py

Verified against disposable MySQL and backend instances:

- V7 backup and restoration
- V8 migration
- Existing record-count preservation
- Opportunity creation and updates
- Session creation and updates
- Publication and session status changes
- Student and College discovery
- Invalid pricing, capacity and date rejection
- Cross-industry resource isolation
- Archival restrictions

## Remaining limitations

- Live V8 migration and backend restart are pending.
- Live Google-authenticated Student acceptance is pending.
- Record-count preservation does not prove complete record-content preservation.
- Functional verification is not exhaustive security testing.
- Booking, payment and attendance are outside this API contract.
