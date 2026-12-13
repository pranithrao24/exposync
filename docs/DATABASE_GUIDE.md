# Database Documentation

ExpoSync uses **MySQL** (**MySQL `9.7.4`** in Railway production; compatible with local MySQL 8.0+ via `mysql-connector-j` `9.7.0`) managed by **Flyway** (`V1` through `V19`), producing **71 tables** in the verified production database with `hibernate.ddl-auto: validate` and UTC session/JDBC timezones (`application-mysql.yml`).

---

## 1. Flyway Migration History (`backend/src/main/resources/db/migration/`)

| Version | Migration File | Domain Scope |
|---|---|---|
| **V1** | `V1__identity_foundation.sql` | Core users, roles, organizations, identity foundation |
| **V2** | `V2__authentication_foundation.sql` | Refresh tokens, auth sessions, login/security state |
| **V3** | `V3__email_verification.sql` | Email verification tokens and verification tracking |
| **V4** | `V4__platform_administration.sql` | Admin audit logs and verification review workflows |
| **V5** | `V5__verification_resubmissions.sql` | Organization verification resubmissions and documents |
| **V6** | `V6__college_dashboard.sql` | College profiles, departments, faculty coordinators, student profiles |
| **V7** | `V7__industry_dashboard.sql` | Industry profiles, supervisors, mentors, staff invitations |
| **V8** | `V8__opportunities_and_sessions.sql` | Opportunities, scheduled sessions, seat capacities |
| **V9** | `V9__booking_and_approval_management.sql` | Participation requests, nominations, bookings, status history |
| **V10** | `V10__payment_management.sql` | Payment orders, transactions, webhooks, free/paid statuses |
| **V11** | `V11__attendance_and_qr_verification.sql` | Session QR challenges, participant QR passes, attendance records |
| **V12** | `V12__assessment_and_feedback.sql` | Assessments, rubric scores, skill ratings, audit trails |
| **V13** | `V13__exposure_passports_and_certificates.sql` | Certificates, verification references, revocations, passport foundations |
| **V14** | `V14__messaging_notifications_and_reviews.sql` | Context-scoped conversations/messages, notifications, reviews |
| **V15** | `V15__subscription_management.sql` | Subscription plans, organization subscriptions, usage limits |
| **V16** | `V16__industry_projects.sql` | Live industry projects, applications, milestones, submissions, reviews |
| **V17** | `V17__custom_exposure_requests.sql` | Custom exposure requests, status history, linked opportunity/session |
| **V18** | `V18__student_emergency_contact_and_safety_consent.sql` | Student emergency contact fields and versioned safety consent |
| **V19** | `V19__passport_sharing.sql` | Public passport share tokens, visibility modes, expirations, revocations |

---

## 2. Main Table Groups & Relationships

- **Identity & Organizations (`V1`–`V7`):** `users`, role assignments (`PLATFORM_ADMIN`, `COLLEGE_ADMIN`, `FACULTY_COORDINATOR`, `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR`, `STUDENT`), `colleges`, `departments`, `industries`, verification documents, and `refresh_tokens`.
- **Exposure Lifecycle (`V8`–`V13`):** `opportunities` → `opportunity_sessions` → `participation_requests` (student request + faculty nomination + industry approval) → `bookings` (with `booking_reference`, `booking_status`, `payment_status`) → `attendance_records` & QR tokens → `assessments` & skill ratings → `certificates`.
- **Projects & Custom Requests (`V16`–`V17`):** `industry_projects` with applications, milestones, participant assignments, submissions, and attachments; `custom_exposure_requests` linking colleges and industries and storing `resulting_opportunity_id` / `resulting_session_id` when scheduled.
- **Safety, Communication & Governance (`V14`–`V15`, `V18`–`V19`):** Student emergency contacts and safety consent (`V18`); `passport_shares` (`V19`); `conversations` / `messages`, `notifications`, `reviews`, `subscriptions`, and admin audit logs.

---

## 3. Core Entity Relationship Diagram

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : owns
    COLLEGES ||--o{ DEPARTMENTS : contains
    COLLEGES ||--o{ USERS : affiliates
    INDUSTRIES ||--o{ USERS : employs
    INDUSTRIES ||--o{ OPPORTUNITIES : publishes
    OPPORTUNITIES ||--o{ SESSIONS : schedules
    USERS ||--o{ PARTICIPATION_REQUESTS : submits
    OPPORTUNITIES ||--o{ PARTICIPATION_REQUESTS : targets
    COLLEGES ||--o{ BOOKINGS : creates
    SESSIONS ||--o{ BOOKINGS : reserves
    BOOKINGS ||--o{ ATTENDANCE_RECORDS : tracks
    BOOKINGS ||--o{ ASSESSMENTS : evaluates
    ASSESSMENTS ||--o{ CERTIFICATES : qualifies
    INDUSTRIES ||--o{ INDUSTRY_PROJECTS : hosts
    COLLEGES ||--o{ CUSTOM_EXPOSURE_REQUESTS : requests
    USERS ||--o{ PASSPORT_SHARES : shares
```

---

## 4. Dynamically Assembled Digital Exposure Passport

Rather than storing a redundant static copy of every student achievement, ExpoSync **dynamically assembles** the Digital Exposure Passport from verified source records—finalized attendance, published & college-approved assessments, verified skills, issued/valid certificates, and completed industry projects. Public share links (`V19`) store hashed/scoped share metadata, expiration timestamps, revocation state, and visibility mode (`MINIMAL_VERIFIED` or `STANDARD`) so private details (email, roll number, emergency contact, safety consent, and numeric grades in minimal mode) remain masked on unauthenticated endpoints.
