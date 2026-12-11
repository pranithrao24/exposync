# ExpoSync prototype scope

ExpoSync is being developed as a functional college expo prototype, not as a production-ready commercial platform. The aim is to demonstrate connected industrial-exposure workflows with working UI, real database operations, essential authorization and stable existing features.

## Product boundaries

- The four portals are Student, College, Industry and Platform Admin. The seven established internal roles and existing portal routes remain unchanged.
- Students self-register and require approval by their own college. College and industry organizations require Platform Admin verification before their representatives receive portal access.
- Password authentication, email verification, Google sign-in and existing account linking remain part of the prototype.
- College booking, five exposure types, scheduled and custom opportunities, payments, attendance, assessments, verified exposure passports, certificates, messaging, reviews, notifications and subscriptions remain product requirements for their respective future stages.
- Authorization and institution-level data isolation are enforced by the backend. No AI functionality is included in ExpoSync.
- Tests and fixture data must remain isolated from live user and institution records. Never report simulated, unimplemented or untested work as complete.

## Stage 2.1 scope

Stage 2.1 covers the Platform Admin overview, organization and account directories, organization verification decisions, evidence review, suspension/reactivation, stored audit history, account settings, navigation and sign-out. It preserves the existing authentication and student-college approval flows. This stage does not start College dashboard development.

## Stage 2.2 scope

Stage 2.2 implements the functional College dashboard: database-backed overview and activity, permitted college profile updates, department management, faculty coordinator invitations and department assignments, college-scoped student management, and the existing college-controlled student verification flow. College-wide operations require College Admin authority; faculty coordinators are limited to their assigned department. The implementation, isolated acceptance and live acceptance are complete. V6 is applied to the live database and verified; project completion is 31%, with 69% remaining.

## Stage 2.3 scope

Stage 2.3 implements the Industry dashboard with database-backed overview and audit activity, permitted industry profile updates, and Industry Admin management of supervisor/mentor invitations and active status. Industry data access is tenant-scoped, and supervisor/mentor access requires active membership. Invitation acceptance supports existing-account authentication and new-account password setup without default credentials. Isolated migration/API/Chrome acceptance passed. Live V7 migration is applied and confirmed in Flyway history; all 36 database aggregate values match the verified pre-migration backup restore, and the Industry profile backfill is complete. On 11 December 2026, after an operator-approved backend restart loaded commit `929ef95` (adding `PUT` and `PATCH` to development CORS), backend health, MySQL readiness, Vite proxy health, Google OAuth status, and live `GET`/`POST`/`PUT`/`PATCH` CORS preflight checks all returned HTTP 200. Operator-confirmed manual browser checks verified Industry Admin login (`edunet private limited` / `edunet`), `Verified` status, overview counts (`0` supervisors, `0` mentors, `0` pending invitations, no activity), loading of Industry Profile, Supervisors & Mentors, and Account Settings, Admin/College portal redirects back to Industry Dashboard, and sign-out / post-logout redirect to `/login`. Stage 2.3 is complete and verified project completion is 36%, with 64% remaining.

## Deferred or excluded

Advanced PDF inspection, complex evidence versioning, enterprise analytics, new authentication systems and production deployment infrastructure are outside the Platform Admin acceptance scope. Future exposure and booking modules are separate stages. Basic evidence file validation is not a substitute for human verification of an organization's claims.

The College dashboard does not implement industrial opportunities, participation requests, bookings, attendance, certificates or other exposure workflows. These remain deferred integrations for later stages. No AI functionality is included.

The Industry dashboard does not implement opportunities, bookings, participation requests, attendance, assessments, exposure passports, certificates, payments or commercial subscriptions. These remain deferred integrations; the Industry portal currently covers organization profile and supervisor/mentor administration only.

The repository may contain in-progress changes outside the accepted stages. Inspect Git status before changes, preserve unrelated work, and do not infer that unverified changes are complete or live.

## Release discipline

Complete and verify one stage at a time. Preserve existing database records and applied Flyway migrations. Back up and verify restoration before a live migration. Do not stop a running backend or apply pending migrations without explicit operator approval. Stage 2.2 and Stage 2.3 live acceptance are complete (36% verified completion). A selective local implementation checkpoint does not count as live acceptance. Student dashboard development can proceed on `feature/backend` with stage-by-stage verification.
