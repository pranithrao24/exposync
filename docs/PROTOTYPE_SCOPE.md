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

## Deferred or excluded

Advanced PDF inspection, complex evidence versioning, enterprise analytics, new authentication systems and production deployment infrastructure are outside the Platform Admin acceptance scope. Future exposure and booking modules are separate stages. Basic evidence file validation is not a substitute for human verification of an organization's claims.

The College dashboard does not implement industrial opportunities, participation requests, bookings, attendance, certificates or other exposure workflows. These remain deferred integrations for later stages. No AI functionality is included.

The repository may contain in-progress changes outside the accepted stages. Inspect Git status before changes, preserve unrelated work, and do not infer that unverified changes are complete or live.

## Release discipline

Complete and verify one stage at a time. Preserve existing database records and applied Flyway migrations. Back up and verify restoration before a live migration. Do not stop a running backend or apply pending migrations without explicit operator approval. The Stage 2.2 live acceptance is complete; create its local checkpoint without staging unrelated work and do not push it. The Industry Dashboard is the next planned stage but has not started.
