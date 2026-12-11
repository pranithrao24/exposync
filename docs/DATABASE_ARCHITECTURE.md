# ExpoSync relational database architecture

V1 implements **users**, **roles** and **user_roles**. V2 adds **organizations**, **account_registrations**, **auth_sessions** and **auth_refresh_tokens**. V3 adds **email_verification_tokens**. V4 adds Platform Admin organization status, evidence and audit records. V5 adds application revisions and evidence media types. V6 adds the College dashboard's profiles, departments, student metadata, faculty coordinator invitations/assignments, student review history and college audit events. V7 adds Industry profiles, supervisor/mentor memberships and invitations, and Industry audit events. Operator-supplied live Flyway history confirms V1–V7 succeeded. The protected pre-V7 backup was restored into a separate disposable instance; all 36 live post-migration aggregate values matched the restored source values. V7 reports one Industry profile for one Industry organization with no missing profile; the new Industry staff, invitation and audit tables currently contain zero rows. Industry UI acceptance remains unverified: the operator reports a foreground Spring/Maven process, but the latest terminal listener/health output shows no 8080 listener and unavailable health; agent/browser probes also show connection refusal/HTTP 502 and the shared browser at login. The backend bind address and Vite proxy target both use `127.0.0.1`; no address mismatch is evidenced. See [Authentication](AUTHENTICATION.md), [Platform Admin](PLATFORM_ADMIN.md), [College dashboard](COLLEGE_DASHBOARD.md) and [Industry dashboard](INDUSTRY_DASHBOARD.md) for implemented workflows and migration boundaries.

## Conventions and ownership

Use MySQL 8.0 with InnoDB and utf8mb4. Internal entity IDs are signed BIGINTs. Unless specified, each named entity has an `id` primary key, references are mandatory foreign keys, and each foreign key has a supporting index or a composite index starting with it. Use DATETIME(6) in UTC for business timestamps, and decimal amounts plus a three-letter currency code for payments. Persist files in private object storage and record opaque keys and integrity hashes in MySQL. Use restrictive foreign keys and append-only history for verified records. User-facing identifiers and verification tokens must be unguessable.

Scope authorization by the institution that owns each record. Planned organization memberships bind a user and an approved role to a specific organization. Composite foreign keys and explicit transaction checks protect institution boundaries. The global role table labels capabilities and cannot establish institution membership by itself. Resolve both sides of a cross-institution workflow from persisted relationships. Record the actor, scope and reason for privileged decisions in the audit log.

## Implemented identity foundation

| Entity | Keys and relationships | Indexes and constraints |
|---|---|---|
| users | PK id. Normalized email, optional password hash, optional Google subject, status, email verification time, creation and modification times. | Unique binary-collated normalized email and Google subject. Checks enforce lowercase trimmed email and approved statuses. Index (status, created_at). |
| roles | PK id. Seven canonical role codes seeded by V1. | Unique role code. Migration owns changes to the catalog. |
| user_roles | Composite PK (user_id, role_id), with FKs to users and roles. Each row records assigned_at. | One assignment per pair. Index (role_id, user_id) supports reverse lookup. |

Account statuses are PENDING_VERIFICATION, ACTIVE, SUSPENDED and DISABLED. Email ownership and college verification are separate decisions. A future Google link must use Google's verified immutable subject, with explicit ownership checks before linking to an existing account. OAuth-only accounts can have a null password hash. Future input validation must normalize the email consistently before lookup and write, and enforce email format. Identity entities remain internal. API response DTOs must expose only permitted fields.

Self-registration may assign STUDENT only. College and industry administrators require platform verification of their organization and an authorized appointment. An authorized college administrator appoints faculty coordinators in that college. An authorized industry administrator appoints supervisors and mentors in that industry. Platform administrator assignment requires a privileged, audited process outside public registration. Every appointment must check scope and record the grantor. The identity migration provides no assignment endpoints or default users.

~~~mermaid
erDiagram
    USERS ||--o{ USER_ROLES : receives
    ROLES ||--o{ USER_ROLES : grants
    USERS {
        bigint id PK
        string email_normalized UK
        string google_subject UK
        string status
        datetime email_verified_at
    }
    ROLES {
        bigint id PK
        string code UK
    }
    USER_ROLES {
        bigint user_id PK,FK
        bigint role_id PK,FK
        datetime assigned_at
    }
~~~

## Implemented platform administration

| Entity | Stage 2.1 additions |
|---|---|
| organizations | Nullable rejection and suspension timestamps and a kind/verification/status directory index (V4); application revision (V5). Existing approved rows retain their original approval. |
| organization_verification_documents | Private evidence records with media type and application revision (V5). Images are normalized to PNG; supported PDFs are retained after basic structural checks. Records uploader, creation time, reviewer, review timestamp, acceptance and reason. Organization and user references use foreign keys. |
| admin_audit_events | An application-level append-only log with actor foreign key, target type and ID, event time, outcome, and optional reason. A target index supports history lookup. Application write paths insert events in the same transaction as sensitive actions. |

Platform Admin approval continues to require a pending representative with a verified email. The transaction also requires accepted evidence, verifies the institution and activates the representative. Institution and account suspension revoke affected sessions. The same institution lock serializes review, decisions and sign-in against suspension. V4 creates no historical audit rows or evidence. The current admin repository queries V5 columns; a V4-only schema is not sufficient for this working tree.

## Implemented College operations

V6 adds the following college-scoped data:

| Entity | Stage 2.2 additions |
|---|---|
| `college_profiles` | One profile per college organization with permitted contact/address/website fields. Organization identity and verification remain Platform Admin-controlled. |
| `college_departments` | Departments owned by a college, unique by normalized name within that college, with active status and tenant-safe composite key. |
| `college_student_profiles` | Student roll number and optional department; composite foreign keys bind the profile to the student's registration and a department in that same college. Existing student registrations are backfilled. |
| `college_faculty_coordinators` | Active coordinator and department assignment, tied to the same college registration and department. |
| `college_faculty_invitations` | Expiring, single-use invitation token digests, inviter and department. Invitees select their own password; no default credential is stored. |
| `college_student_verification_reviews` | Append-only approval/rejection outcomes with reviewer, time and required rejection reason. Composite registration keys preserve college scope. |
| `college_audit_events` | College-scoped events for profile, department, student, coordinator and verification changes. |

V6 adds a unique `(organization_id, user_id)` key to `account_registrations` to support the tenant-safe composite references. It backfills profile rows without changing existing organization identity, verification status, student identity or account registration decisions. College Admin management operations are authorized server-side; Faculty Coordinator access is limited to the active assigned department. The migration and data-preservation behavior passed isolated and live MySQL acceptance after protected backup restoration; V1–V6 are successful in live Flyway history.

## Implemented Industry operations

V7 adds the following Industry-scoped data:

| Entity | Stage 2.3 additions |
|---|---|
| `industry_profiles` | One profile per Industry organization with editable type, description, address and contact fields. Organization identity and verification remain Platform Admin-controlled. Existing Industry organizations are backfilled. |
| `industry_staff` | Industry-scoped active status for supervisor and mentor memberships, tied to the same-Industry account registration and existing role catalog. Existing supervisor/mentor role assignments are backfilled. |
| `industry_staff_invitations` | Single-use invitation token digests, expiry, acceptance/revocation state, invitee and Industry Admin actor. Invitees establish their own password; no default credential is stored. |
| `industry_audit_events` | Industry-scoped history of profile, staff and invitation administration. |

Backend authorization derives Industry scope from persisted registration and organization records. Industry Admins manage staff; active supervisors/mentors receive only their permitted Industry portal access. V7 passed disposable MySQL migration/restore and API/browser acceptance and is applied live with Flyway success. The live backfill yielded one Industry profile and no missing Industry profiles; no pre-existing staff memberships required backfill in the current data. On 11 December 2026, application health, database readiness, Google OAuth status and the Vite health proxy returned HTTP 200; protected auth, Industry, Platform Admin and College API requests returned HTTP 401 without a session. The integrated browser remains at login despite the operator confirming sign-in, so authenticated live dashboard acceptance remains pending.

## Planned institutions and onboarding

| Planned entity/workflow | Foreign keys and cardinality | Additional uniqueness, checks or indexes |
|---|---|---|
| auth_tokens | Many tokens per user. | Unique token digest. Index (user_id, purpose, expires_at). Purpose, expiry and consumption timestamp control single-use verification and reset. Revoked refresh tokens use explicit revocation time. |
| organizations | One parent per college or industry subtype. | Kind and verification status checks. Index (kind, verification_status). |
| colleges, industries | Shared PK organization_id referencing organizations. One subtype row per institution of its kind. | Unique appropriate registration identifiers. Enforce subtype and kind consistency at write time. |
| departments | Implemented as `college_departments` in V6. | V6 uses a unique normalized name and `(college_id, id)` tenant-safe key; a separate human-readable code is not currently implemented. |
| industry_categories, industry_category_assignments | Categories have a unique code. Join table PK (industry_id, category_id). | Reverse index (category_id, industry_id). An industry can belong to several categories. |
| organization_memberships | FK user_id, organization_id, role_id and granted_by_user_id. Many roles across institutions per user. | Unique (organization_id, user_id, role_id), index (user_id, state), and expiry/revocation checks. Scoped roles must match institution kind. |
| students | Student profile metadata is implemented in `college_student_profiles`, keyed by user_id and bound to the registration and optional department. | V6 supports a unique college roll number. The separate student-verification history design below remains planned; the prototype uses `college_student_verification_reviews`. |
| student_verifications | Prototype decisions are implemented in `college_student_verification_reviews`; registration state remains on `account_registrations` and `users`. | V6 review rows are append-only and college-scoped with rejection reason. Future membership-based workflow states remain planned. |
| faculty_coordinators, industry_supervisors, industry_mentors | College coordinator assignment is implemented in `college_faculty_coordinators`; Industry supervisor/mentor membership is implemented in `industry_staff` by V7. | Coordinator user, college and department consistency is enforced with foreign keys. |
| Organization evidence revisions | Future extension of organization_verification_documents for multiple revisions. | A private storage key, checksum and retention controls may be added for managed object storage. |
| college_onboarding_requests | FK college_id, requested_by_user_id and optional reviewed_by_user_id. Many requests over time. | Index (college_id, state, submitted_at). A unique generated nullable key limits each college to one open request. |

~~~mermaid
erDiagram
    USERS ||--o{ AUTH_TOKENS : owns
    USERS ||--o{ ORGANIZATION_MEMBERSHIPS : holds
    ORGANIZATIONS ||--o{ ORGANIZATION_MEMBERSHIPS : scopes
    ORGANIZATIONS ||--o| COLLEGES : specializes
    ORGANIZATIONS ||--o| INDUSTRIES : specializes
    ORGANIZATIONS ||--o{ ORGANIZATION_VERIFICATION_DOCUMENTS : provides
    COLLEGES ||--o{ DEPARTMENTS : contains
    COLLEGES ||--o{ STUDENTS : enrolls
    COLLEGES ||--o{ COLLEGE_ONBOARDING_REQUESTS : submits
    STUDENTS ||--o{ STUDENT_VERIFICATIONS : requests
    INDUSTRIES ||--o{ INDUSTRY_CATEGORY_ASSIGNMENTS : classifies
    INDUSTRY_CATEGORIES ||--o{ INDUSTRY_CATEGORY_ASSIGNMENTS : groups
    ORGANIZATION_MEMBERSHIPS ||--o| FACULTY_COORDINATORS : designates
    ORGANIZATION_MEMBERSHIPS ||--o| INDUSTRY_SUPERVISORS : designates
    ORGANIZATION_MEMBERSHIPS ||--o| INDUSTRY_MENTORS : designates
~~~

## Planned opportunities, booking, safety and attendance

| Entity | Foreign keys and cardinality | Additional uniqueness, checks or indexes |
|---|---|---|
| opportunities | FK industry_id and created_by_membership_id. Many per industry. | Exposure type covers industrial visit, practical training, professional shadowing, live industry project and supervised equipment usage. Index (industry_id, state, published_at) and (exposure_type, state). |
| opportunity_sessions | FK opportunity_id. Many dated sessions per opportunity. | Check end > start and capacity > 0. Index (opportunity_id, state, start_at). Session price is nonnegative with currency. |
| eligibility_rules | FK opportunity_id, optional session scoped to same opportunity. Typed criteria for allowed departments, programs, year ranges or prerequisites. | Index (opportunity_id, session_id). Typed rule checks. Eligibility is reevaluated before capacity allocation. |
| custom_requests | FK college_id, industry_id, requested_by_membership_id, optional opportunity_id and resulting session. | Indexes (college_id, state, created_at) and (industry_id, state, created_at). Industry approval may produce a session. |
| participation_requests | FK session_id and student_user_id. | Unique (session_id, student_user_id). Index (student_user_id, state). A request does not reserve a place. |
| nominations | FK session_id, student_user_id, college_id, nominated_by_membership_id and optional participation_request_id. | Unique (session_id, student_user_id), index (college_id, state). Verify enrollment before nomination. |
| bookings | FK session_id, college_id, created_by_membership_id and optional custom_request_id. | Index (session_id, state) and (college_id, state, created_at). Unique college-scoped idempotency key. Check quantity, nonnegative price and legal states. |
| booking_participants | FK booking_id, session_id, student_user_id and optional nomination_id. | Unique (booking_id, student_user_id). Generated nullable key makes (session_id, student_user_id) unique across active allocations. Composite session FK matches the booking. |
| booking_changes | FK booking_id, requested_by_user_id and optional previous/new session_id plus decision actor. | Index (booking_id, created_at). Check event type and state, require a proposed session for rescheduling and preserve the old allocation until accepted. |
| simulated_payments | FK booking_id and authorized college payer membership. Multiple attempts per booking. | Unique idempotency reference, index (booking_id, state). Store amount, currency and settlement state. Avoid collecting real card data. |
| booking_safety_consents | FK booking_participant_id, optionally an authorized recorded-by user. | Unique (booking_participant_id, policy_version). Record consent, time and revocation. |
| emergency_contacts | FK student_user_id. Multiple contacts per student. | Index student_user_id. Protect contact details with restricted field access and retention controls. |
| attendance_qr_challenges | FK session_id, issued_by_membership_id and optional booking_participant_id for participant-specific codes. | Unique token digest; index (session_id, expires_at). Store mode, expiry, rotation and revocation. |
| attendance_scan_events | FK challenge_id, booking_participant_id and recorded_by_user_id. | Unique event/idempotency key. Index (booking_participant_id, occurred_at). Record check-in/out, accepted or rejected outcome and reason. Verify event time and mode. |
| attendance_records | FK booking_participant_id and session_id. | Unique (booking_participant_id, session_id) and index (session_id, status); composite FK keeps the participant and session aligned. |
| attendance_corrections | FK attendance_record_id, requesting actor and optional decision actor. | Index (attendance_record_id, requested_at). Store before/after, reason and decision timestamps. Enforce scoped authority and retain original evidence. |

Only a verified college submits bookings. Lock the session capacity row in each allocation transaction and include held and confirmed seats. Changes that switch sessions lock both sessions in ID order. Enforce unique active participation and idempotency inside the same transaction as seat changes.

Booking lifecycle **DRAFT → REQUESTED → APPROVED → CONFIRMED → COMPLETED**. REJECTED, EXPIRED and CANCELLED are terminal alternatives reached from eligible states. Approved paid bookings confirm only after simulated settlement. Reschedules have their own REQUESTED, APPROVED, REJECTED and WITHDRAWN states. Accepted reschedules update capacity and preserve booking history atomically.

Attendance lifecycle **EXPECTED → CHECKED_IN → CHECKED_OUT → VERIFIED**. Allow **EXPECTED → ABSENT** after the session and authorized reconciliation where evidence supports a correction. Students can scan a rotating session QR, or authorized staff can scan a participant QR. Corrections move **REQUESTED → APPROVED or REJECTED**; approval records the state change and reasons in one transaction. Enforce participant eligibility, time windows and replay checks.

~~~mermaid
erDiagram
    INDUSTRIES ||--o{ OPPORTUNITIES : publishes
    OPPORTUNITIES ||--o{ OPPORTUNITY_SESSIONS : schedules
    OPPORTUNITIES ||--o{ ELIGIBILITY_RULES : limits
    COLLEGES ||--o{ CUSTOM_REQUESTS : requests
    OPPORTUNITY_SESSIONS ||--o{ PARTICIPATION_REQUESTS : receives
    OPPORTUNITY_SESSIONS ||--o{ NOMINATIONS : receives
    COLLEGES ||--o{ BOOKINGS : creates
    OPPORTUNITY_SESSIONS ||--o{ BOOKINGS : allocates
    BOOKINGS ||--o{ BOOKING_PARTICIPANTS : includes
    BOOKINGS ||--o{ BOOKING_CHANGES : tracks
    BOOKINGS ||--o{ SIMULATED_PAYMENTS : settles
    BOOKING_PARTICIPANTS ||--o{ BOOKING_SAFETY_CONSENTS : signs
    STUDENTS ||--o{ EMERGENCY_CONTACTS : lists
    OPPORTUNITY_SESSIONS ||--o{ ATTENDANCE_QR_CHALLENGES : issues
    ATTENDANCE_QR_CHALLENGES ||--o{ ATTENDANCE_SCAN_EVENTS : records
    BOOKING_PARTICIPANTS ||--o| ATTENDANCE_RECORDS : accrues
    ATTENDANCE_RECORDS ||--o{ ATTENDANCE_CORRECTIONS : revises
~~~

## Planned work, assessment and credentials

| Entity | Foreign keys and cardinality | Additional uniqueness, checks or indexes |
|---|---|---|
| projects | FK opportunity_id and assigned industry mentor membership. | Index (opportunity_id, state). Mode is INDIVIDUAL or TEAM, with positive capacity. |
| project_teams, project_team_members | Team FK project_id. Membership PK (team_id, student_user_id), FK student and authorized participant. | Unique team name within a project and unique (project_id, student_user_id) on membership with composite team FK. Enforce one member for individual projects. |
| project_milestones | FK project_id. | Unique (project_id, sequence_no). Due date index. |
| project_submissions | FK team_id, milestone_id and submitted_by_user_id. | Unique (team_id, milestone_id, revision) and index (milestone_id, state); milestone and team must belong to same project. |
| skills, assessment_rubric_items | Unique skill code. Rubric item FKs opportunity_id and skill_id. | Unique (opportunity_id, skill_id, rubric_version). Positive maximum score and version. |
| assessments | FK booking_participant_id, assessor membership and optional project submission. | Unique (booking_participant_id, version), index (review_state, submitted_at). Version prior assessments rather than overwriting them. |
| assessment_scores | PK (assessment_id, rubric_item_id); FKs to assessment and rubric item. | Score check >= 0. At write time check rubric version, matching opportunity and upper bound. |
| assessment_reviews | FK assessment_id and college reviewer membership. | One final review per assessment version. Reviewer must belong to the participant's college. Record rationale and time. |
| certificates | FK booking_participant_id, optional approved assessment and issuer. | Unique public serial, index (booking_participant_id, type, state). Track uploaded or generated source, private object key, content hash and revocation. |
| exposure_passports | PK student_user_id. | Per-student publication preferences and revision. |
| passport_records | FK passport, booking_participant, and qualifying verification evidence such as attendance, approved assessment or certificate. | Unique (student_user_id, booking_participant_id, record_type). Require verified evidence and matching student before publishing. |
| public_verification_links | Optional FK certificate_id or passport owner, with exactly one required. FK issued_by_user_id. | Unique token digest; index on target and revocation. Support optional expiry and revocation. Passport links require student authorization and minimal disclosure. |

Assessment lifecycle **DRAFT → SUBMITTED → COLLEGE_REVIEW → APPROVED or RETURNED or REJECTED**. An industry assessor submits evidence and the participant's college approves it or records reasons. Returned assessments produce a new draft version. Only approved evidence can support an assessed skill in the passport.

~~~mermaid
erDiagram
    OPPORTUNITIES ||--o{ PROJECTS : offers
    PROJECTS ||--o{ PROJECT_TEAMS : forms
    PROJECT_TEAMS ||--o{ PROJECT_TEAM_MEMBERS : includes
    PROJECTS ||--o{ PROJECT_MILESTONES : defines
    PROJECT_MILESTONES ||--o{ PROJECT_SUBMISSIONS : receives
    PROJECT_TEAMS ||--o{ PROJECT_SUBMISSIONS : submits
    BOOKING_PARTICIPANTS ||--o{ ASSESSMENTS : receives
    ASSESSMENTS ||--o{ ASSESSMENT_SCORES : contains
    ASSESSMENT_RUBRIC_ITEMS ||--o{ ASSESSMENT_SCORES : measures
    ASSESSMENTS ||--o| ASSESSMENT_REVIEWS : receives
    BOOKING_PARTICIPANTS ||--o{ CERTIFICATES : earns
    STUDENTS ||--o| EXPOSURE_PASSPORTS : owns
    EXPOSURE_PASSPORTS ||--o{ PASSPORT_RECORDS : contains
    BOOKING_PARTICIPANTS ||--o{ PASSPORT_RECORDS : substantiates
    EXPOSURE_PASSPORTS o|--o{ PUBLIC_VERIFICATION_LINKS : shares
    CERTIFICATES o|--o{ PUBLIC_VERIFICATION_LINKS : verifies
~~~

## Planned communication, subscriptions and audit

| Entity | Foreign keys and cardinality | Additional uniqueness, checks or indexes |
|---|---|---|
| conversations, conversation_members | Conversation optionally references a booking or custom request. Membership PK (conversation_id, user_id). | Check scope and authorized membership when sending or reading. Reverse index (user_id, conversation_id). |
| messages | FK (conversation_id, sender_user_id) to conversation membership. | Index (conversation_id, created_at, id). Use a sender-scoped idempotency key where clients retry. |
| notifications, notification_deliveries | Notification FK recipient user. Delivery FK notification. | Index (user_id, read_at, created_at), unique (notification_id, channel) for IN_APP, EMAIL and SMS. Index delivery state and retry time. |
| reviews | FK booking_id, writer user, and reviewed organization. | Unique (booking_id, writer_user_id, reviewed_organization_id). Rating 1–5 and participation eligibility checks. Index (reviewed_organization_id, moderation_state, created_at). |
| subscription_plans, subscriptions | Subscription FK organization_id and plan_id. Covers colleges and industries. | Unique plan code and version, nonnegative prices, free initial tier, valid time intervals and at most one active subscription per organization. |
| audit_logs | Optional FK actor_user_id and organization_id, plus action, target type/id, timestamp and correlation ID. | Index (organization_id, occurred_at, id) and (target_type, target_id, occurred_at). Append-only, with protected retention and redacted metadata. |

~~~mermaid
erDiagram
    CONVERSATIONS ||--o{ CONVERSATION_MEMBERS : includes
    CONVERSATION_MEMBERS ||--o{ MESSAGES : sends
    USERS ||--o{ NOTIFICATIONS : receives
    NOTIFICATIONS ||--o{ NOTIFICATION_DELIVERIES : dispatches
    BOOKINGS ||--o{ REVIEWS : supports
    ORGANIZATIONS ||--o{ SUBSCRIPTIONS : holds
    SUBSCRIPTION_PLANS ||--o{ SUBSCRIPTIONS : defines
    ORGANIZATIONS o|--o{ AUDIT_LOGS : scopes
    USERS o|--o{ AUDIT_LOGS : acts
~~~
