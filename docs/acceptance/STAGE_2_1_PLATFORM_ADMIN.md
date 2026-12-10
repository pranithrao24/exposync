# Stage 2.1 — Platform Admin acceptance

## Purpose and status

This document is the saved acceptance checklist for the functional college expo prototype. It is the Platform Admin stage only; College dashboard development must wait until this stage is accepted.

**Current result: Platform Admin prototype complete.** Automated and disposable-environment checks passed, and the operator confirmed live migration and browser acceptance on 10 December 2026. Local checkpoint `4c6029e` was created after acceptance from the already-staged Platform Admin implementation; other pre-existing staged/unstaged/untracked work was preserved and is not included.

## Required functionality

### Dashboard

- Show actual database counts for colleges, industries, students and users, including verified organizations, pending verification and restricted accounts.
- Show recent registrations and persisted administrative activity.
- Provide functional, protected navigation, accessible loading/empty/error states, and a working sign-out that revokes the session and protects deep links.

### Organization directories and verification

- List registered colleges and industries with search, status filtering, pagination, organization details and associated representative details.
- Review supported uploaded verification evidence and record an outcome and reason for each review.
- Approve only a pending organization with all required evidence accepted and an email-verified pending representative. Approval verifies the organization and activates its representative in the existing flow.
- Reject a pending organization with a recorded reason; preserve its account and organization data.
- Suspend and reactivate eligible organizations without erasing their prior approval. Suspension revokes member sessions and prevents new access.
- Do not silently change existing approved organizations or fabricate historical evidence/audit records.

### Student and user management

- List students and all users with search, role/status filters, pagination, associated institution, account status, email verification and Google connection state.
- Support eligible account suspension/reactivation, revoke suspended users' sessions, prevent self-suspension, and preserve at least one active Platform Admin.
- Keep student approval under the student's own college. Platform Admin must not approve or reassign a student.

### Audit and account settings

- Display actual stored audit events with actor, action, target, time, outcome and reason. Record important organization, evidence and account actions.
- Retain password authentication and password-confirmed Google account linking. Display the account's actual `googleLinked` state and retain Google-only account behavior.

### Existing flow regression

- College registration → Platform Admin approval → College portal access.
- Industry registration → Platform Admin approval → Industry portal access.
- Student registration → approval by the associated college → Student portal access.
- Existing password sign-in, Google sign-in, email verification, protected portal authorization and sign-out remain functional.

## Verification completed

Verified against the current working tree on Java 21 and disposable fixture data:

- Backend: `mvnw package` passed all **76 tests**, with zero failures, errors or skips; the executable JAR packaged successfully.
- Frontend: Oxlint and TypeScript/Vite production build passed. Oxlint reports three warnings in auth pages (one effect/state warning and two fast-refresh warnings); there were no lint errors.
- Disposable migration and API suite: the isolated MySQL 8 instance applied V1–V5, exercised the protected API and existing auth/approval flows, and confirmed organization/user directory operations, approval/rejection, evidence review/download, suspension/reactivation, audit history, session revocation, unauthorized access rejection and concurrent administrator protection.
- Backup restore: the fixture took a V4 snapshot containing legacy organization data and recorded evidence/audit rows, restored it into a separate disposable schema, and verified those rows and the V4 Flyway history before continuing the fixture through V5.
- Browser: Chrome used the production frontend and isolated API/database to exercise admin sign-in, dashboard load, organization search, evidence download/review, approval, user suspend/reactivate, audit display, account settings/Google status, responsive navigation, sign-out and rejected protected deep-link access.
- Existing local frontend/API/database processes remained running; no live data or migration was touched. No external email or live Google authentication was exercised.

The test fixtures are synthetic and do not establish live operator acceptance. The current backend suite count is 76; older status entries reporting 73 describe earlier checkpoints.

## Database and migration boundary

- V1–V3 are existing identity/authentication migrations and must remain unchanged.
- V4 is the Platform Admin schema migration: organization rejection/suspension timestamps and index, private evidence storage, and administrative audit events. The disposable V3→V4 upgrade preserved prior organization and role rows, left new statuses unset, and created no historical evidence or audit entries.
- **V5 was already present in the dirty working tree.** It adds application revisions and evidence media type. Current Platform Admin repository queries depend on these V5 columns. Although the V5 application-resubmission workflow is outside this stage's required scope, deploying the current working tree to a V4-only schema will cause admin queries to fail. The operator's post-activation read-only query confirmed V1–V5 succeeded in the live schema.
- Do not edit or recreate applied migrations. The operator confirmed V4 and V5 were applied only after the backup restore check and explicit approval.
- MySQL DDL is not a single atomic migration transaction. If a live migration fails, stop and inspect schema/history using an authorized operator before retrying. Do not use a binary-only rollback after admin suspension controls have changed live records.

### Backup and restore procedure and result

The operator confirmed that a protected backup of the live database was restored into a separate disposable schema and that Flyway history plus users, organizations and roles counts matched. No credentials, backup contents or personal record data were shared. The procedure below is retained for repeat deployments.

1. Select an authorized MySQL backup account and a protected backup destination outside the repository. Use encrypted storage with access/retention controls appropriate for the database. Do not put credentials or the backup in source control.
2. For a repeat deployment, use the MySQL 8.0 client installed at the path below and an authorized account; `--password` prompts privately. The Stage 2.1 live backup was created after explicit approval in a protected directory outside the repository. Credentials and the backup path are intentionally not recorded here:

   ```powershell
   $mysqlDump = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe'
   $backupDirectory = 'C:\ExpoSyncBackups'
   New-Item -ItemType Directory -Force -Path $backupDirectory | Out-Null
   $backupFile = Join-Path $backupDirectory ('exposync-before-stage-2-1-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.sql')
   $backupUser = Read-Host 'Authorized MySQL backup account'
   & $mysqlDump --no-defaults --host=localhost --port=3306 "--user=$backupUser" --password `
       --single-transaction --quick --hex-blob --routines --triggers --events `
       "--result-file=$backupFile" exposync_db
   if ($LASTEXITCODE -ne 0) { throw 'MySQL backup failed; do not migrate.' }
   ```

3. Before migration, restore this dump into a **separate disposable MySQL instance/schema**, not over `exposync_db`. Verify the restored database opens, `flyway_schema_history` matches the source, and representative row counts/content (including existing organizations, users, roles and any evidence/audit rows) match. For Stage 2.1, the protected live backup was restored and its migration history and representative counts matched the source; isolated synthetic backup/restore checks were also performed separately.
4. With operator approval only, arrange the required service window, stop the existing backend by its owning terminal, then use the existing private startup script to apply the approved migration chain. Preserve Gmail/Google configuration; never put secrets in command history:

   ```powershell
   Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
   .\scripts\start-backend-mysql.ps1 -Gmail -Google -AuthorizeLiveEmailVerification
   ```

   Use the existing guarded options only when Gmail/Google are authorized for the live run. If that authorization is not given, retain the established startup configuration without enabling external delivery or changing OAuth credentials.

5. After startup, use the live acceptance checklist below. Record the observed Flyway versions and operator results. Create the local Git checkpoint only after successful live acceptance; do not push.

## Live acceptance — passed on 10 December 2026

The operator confirmed the following checks after activation:

- The protected backup restored successfully to a separate disposable schema; source and restored Flyway history and users/organizations/roles counts matched.
- Live Flyway history reports V1 identity foundation, V2 authentication foundation, V3 email verification, V4 platform administration and V5 verification resubmissions, all with `success = 1`.
- Backend health, MySQL readiness and Google OAuth status returned HTTP 200; Google OAuth was enabled. An unauthenticated admin overview request returned HTTP 401.
- Existing Platform Admin login succeeded. Dashboard statistics matched the college, industry, student and user directories. Previously approved organizations remained approved.
- Organization verification and audit checks passed using designated test records only. The operator reported no changes to legitimate records.
- Navigation and sign-out passed. The signed-out protected route was rejected.
- Gmail and Google OAuth configuration were enabled at startup. This records configuration availability, not a separate real Google sign-in test or a claim that an email was sent.

## Deferred enhancements

Advanced PDF inspection, complex evidence versioning, rejected-application resubmission workflows, enterprise analytics, production deployment infrastructure and future College/Student/Industry workflow modules are not required for Stage 2.1 acceptance. The V5 schema is applied live as part of the verified migration chain; the separate application-revision workflow remains outside the accepted Platform Admin scope.
