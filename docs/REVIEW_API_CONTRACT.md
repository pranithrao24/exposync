# ExpoSync Exposure Reviews, Ratings, and Moderation API Contract (Phase 8)

## Overview

Phase 8 Module C implements **Verified Exposure Reviews, Authoritative Rating Aggregates, Industry Responses/Reporting, and Platform Admin Moderation** (`feature/backend`, Flyway `V14__messaging_notifications_and_reviews.sql`) in `com.exposync.review`.

- **Separation from mentor evaluations**: Reviews reflect verified student experience feedback and never mutate published `assessments` or credential eligibility.
- **Strict verification eligibility**: Students can list eligibility and submit reviews (`1..5` rating + `10..1500` plain-text comment) **only** for active `booking_participants` on `COMPLETED` bookings with non-`CANCELLED` sessions, settled payments (`FREE`/`NOT_REQUIRED` or `PAID`/`SUCCEEDED`), finalized attendance windows (`FINALIZED`), and individual `AttendanceStatus.VERIFIED` attendance (`409 Conflict` for `CHECKED_IN`, `ABSENT`, `EXPECTED`, or unsettled `PAID`). Published assessments are **not** required for reviews.
- **Duplicate review lock**: `uq_review_participant (booking_participant_id)` enforces at most one review per qualifying booking participation (concurrent duplicate submissions resolve `201` x 1, `409` x 1).
- **Anti-manipulation moderation**: Industries (`INDUSTRY_ADMIN` / `INDUSTRY_SUPERVISOR`) may reply (`3..1000` chars) and report (`5..500` chars, setting `moderation_status = 'REPORTED'` once per reporter), **but cannot edit student ratings/text or hide negative reviews** (`REPORTED` reviews remain visible and included in rating averages until moderated by `PLATFORM_ADMIN`). Only `PLATFORM_ADMIN` may execute `PUBLISH` -> `PUBLISHED`, `HIDE` -> `HIDDEN`, or `REMOVE` -> `REMOVED` (`REMOVED` is terminal; `HIDDEN` & `REMOVED` are excluded immediately from visible lists and aggregates and locked against Student editing).
- **Privacy**: Non-owner views (`college`, `industry`, `discovery`, `admin`) return masked `reviewerDisplayName` (`"A*** M***"`) and exclude `studentEmail`, `rollNumber`, `studentUserId`, and private notes; `moderationReason` is hidden from discovery/industry/college views.

---

## Rating Summary Formula

`ReviewRatingSummary` computes aggregates authoritatively on the backend over `moderation_status IN ('PUBLISHED', 'REPORTED')`:
- **`totalReviews`**: Count of non-hidden, non-removed reviews matching scope.
- **`averageRating`**: `AVG(rating)` rounded to 2 decimal places (`RoundingMode.HALF_UP`); **`null` when `totalReviews == 0`** (never fabricated).
- **`completeAggregate`**: Always `true`.
- **`distribution`**: Exact counts keyed by rating `5` down to `1`.

---

## API Endpoints (`12` Review & Discovery Endpoints)

| Portal / Role | Method | Path | Purpose | Success |
|---|---|---|---|---|
| `STUDENT` | `GET` | `/api/v1/student/reviews/eligible` | Completed `VERIFIED` participations eligible for review | `200 OK` |
| `STUDENT` | `GET` | `/api/v1/student/reviews` | Personal review history + summary | `200 OK` |
| `STUDENT` | `POST` | `/api/v1/student/reviews` | Submit verified review (`bookingId`, optional `bookingParticipantId`, `rating`, `comment`) | `201 Created` |
| `STUDENT` | `PUT` | `/api/v1/student/reviews/{reviewId}` | Edit own `PUBLISHED`/`REPORTED` review (`409` if `HIDDEN`/`REMOVED`) | `200 OK` |
| `COLLEGE_ADMIN`, scoped `FACULTY_COORDINATOR` | `GET` | `/api/v1/college/reviews` | Read-only institution/department review monitoring + summary | `200 OK` |
| `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | `GET` | `/api/v1/industry/reviews` | Industry reviews + authoritative rating summary (`HIDDEN`/`REMOVED` excluded) | `200 OK` |
| `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR` | `POST` | `/api/v1/industry/reviews/{reviewId}/response` | Post/update official industry response (`403` for mentor) | `200 OK` |
| `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR` | `POST` | `/api/v1/industry/reviews/{reviewId}/report` | Flag review (`REPORTED`) for Admin moderation (1 report/user; stays counted until moderated) | `200 OK` |
| `PLATFORM_ADMIN` | `GET` | `/api/v1/admin/reviews` | Moderation queue across all statuses (`REPORTED` / `PUBLISHED` / `HIDDEN` / `REMOVED`) | `200 OK` |
| `PLATFORM_ADMIN` | `POST` | `/api/v1/admin/reviews/{reviewId}/moderate` | Apply `PUBLISH` / `HIDE` / `REMOVE` with mandatory audit `reason` & notify Student (`403` non-admin) | `200 OK` |
| `STUDENT`, `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` | `GET` | `/api/v1/opportunities/{opportunityId}/reviews` | Discovery-visible privacy-masked reviews & rating summary | `200 OK` |
| `STUDENT`, `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` | `GET` | `/api/v1/industries/{industryId}/rating-summary` | Authoritative industry rating summary & `1..5` distribution | `200 OK` |

---

## Frontend Integration Notes & Limitations

- **`origin/feature/frontend` (`948600a`)**: Matches `frontend/src/types/review.ts` (`REVIEW_MODERATION_STATUSES`, `ReviewRecord`, `ReviewRatingSummary` with added `distribution`, `EligibleReviewTarget` with `bookingParticipantId`) and `reviewService.ts` (`listEligibleReviewTargets`, `listReviewsByRole`, `submitStudentReview`, `updateStudentReview`, `respondToIndustryReview`, `moderateReportedReview`).
- **Verification**: Clean Maven build (`123` main files, `42` test classes, **269 tests passing**, `0` failures/errors/skipped, `BUILD SUCCESS`, including `ReviewControllerTests` (8) and `ReviewServiceTests` (2)) and isolated MySQL verification ([verify_v14_communication.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v14_communication.py), exit code `0`).
- **Limitations**: Discovery ratings require authentication (`STUDENT` or verified College rep) and live `V8–V14` migrations + frontend wiring remain pending.
