# Platform Admin dashboard

Open `/portals/admin` as an active Platform Admin. The sidebar links to Overview, Colleges, Industries, Students, User management, Verification requests, Audit logs and Account settings. The overview reads its counts, recent applicant registrations and recent audit events from MySQL. The directories provide search, status filters, pagination and details. The Students view fixes the role filter to STUDENT. Account settings retains password-confirmed Google linking and the connected status.

## Authorization and account controls

Every dashboard endpoint and the existing organization verification endpoints require PLATFORM_ADMIN on the server. The backend derives the actor from the access token and rechecks saved session, account and institution state. Students continue to require approval from their own college. The dashboard provides no role-assignment or staff appointment operations.

An organization suspension preserves its approval date and member account statuses, removes it from new student selection and revokes member sessions. Reactivation restores eligibility for members whose individual accounts and registrations remain approved. Revoked sessions stay revoked. An individual suspension revokes that account's sessions. Reactivation requires a verified email and applicable institution approval. A Platform Admin cannot target their own account, and serialized account changes protect the last eligible active Platform Admin.

## Organization verification

1. A college applicant provides recognition, affiliation and representative authorization. An industry applicant provides business registration and representative authorization. Both password and Google registration accept these files. Password applicants still verify their email. Google registrants enter the pending queue with a Google-verified email.
2. The Verification requests screen lists pending organizations, including applications awaiting email confirmation. Open a request to inspect the associated representative and review the documents. Administrators can attach evidence received through an authorized channel for a pending application with no stored documents.
3. Download the evidence and verify it against the applicable official records. Record a reason for each acceptance or rejection. Approval requires acceptance of every required document and an email-verified pending representative. The decision activates the representative and verifies their organization and registration in one transaction. Rejection requires a reason and leaves the original account and submission available for review.
4. Audit logs record the actor ID, action, target, UTC timestamp, outcome and reason for recorded reviews and decisions. Successful downloads are also recorded. Audit rows have no update or delete API. Preexisting organizations keep their approval state and have evidence and audit history only when actually recorded.

Evidence accepts PNG or JPEG images up to 2 MB per file and 12 megapixels, and readable PDFs up to 2 MB. The server identifies and decodes image content and saves normalized PNG bytes. The normalized copy must also fit within 2 MB. PDF handling performs basic structural checks and rejects encrypted, interactive, embedded-file and oversized-page-count documents; it does not inspect the truth of claims or provide advanced document analysis. A download is scoped to its parent organization and returns a private, no-store attachment for an authenticated administrator. The application does not publish file paths, original file names or permanent download URLs. Google uploads remain in the bounded-duration OAuth intent until registration completes.

## API

All paths below start with `/api/v1`. Directory and audit pagination accepts zero-based `page` and `size` from 1 to 100. Responses contain `items`, `total`, `page` and `size`.

| Method and path | Use |
| --- | --- |
| GET `/admin/overview` | Live statistics, recent registrations and recent administrative activity |
| GET `/admin/organizations` | Directory with optional `kind`, `status` and `search` |
| GET `/admin/organizations/{id}` | Organization, representative and evidence review metadata |
| POST `/admin/organizations/{id}/decision` | `APPROVE`, `REJECT`, `SUSPEND` or `REACTIVATE` with a reason |
| POST `/admin/organizations/{id}/documents` | Attach multipart evidence to a pending application with no attached evidence |
| GET `/admin/organizations/{id}/documents/{documentId}` | Download the private normalized PNG or accepted PDF |
| POST `/admin/organizations/{id}/documents/{documentId}/review` | Record `accepted` and review `reason` |
| GET `/admin/users` | Directory with optional `role`, `status` and `search` |
| GET `/admin/users/{id}` | Account status, roles, institution and email/Google verification flags |
| POST `/admin/users/{id}/status` | `SUSPEND` or `REACTIVATE` with a reason |
| GET `/admin/audit` | Paginated administrative events |
| GET `/verification/organizations` | Existing email-confirmed organization queue |
| POST `/verification/organizations/{id}/approve` | Existing confirmation endpoint using the same approval checks and audit transaction |

Multipart password and Google organization registrations use their existing endpoints and a JSON `registration` part alongside `institution`, `representative`, and `affiliation` for colleges. The legacy JSON endpoints can still create a pending application. Approval still requires reviewed evidence. Organization search matches names, and account search matches name, email or institution.

## Database

Flyway V4 adds organization rejection and suspension timestamps and a directory index. It adds the private `organization_verification_documents` and `admin_audit_events` tables. V5 adds application revision and evidence media-type columns to support the current working-tree evidence representation. Both migrations leave earlier identity migrations intact and add no fabricated historical documents or audit events. The current admin repository expects the V5 columns; a V4-only schema is not sufficient for this working tree.

## Test and manual acceptance

The backend test suite runs through Maven on Java 21. The disposable acceptance suite requires the packaged backend, built frontend, Python, Chrome and MySQL 8.0 binaries. It starts a separate loopback MySQL instance and API on free ports, with external email disabled. Set `EXPOSYNC_TEST_MYSQL_BIN` if the test MySQL binaries are installed outside the default Windows location.

```powershell
. .\scripts\use-java21.ps1
npm.cmd install --prefix .cache/browser playwright-core
python scripts/test-platform-admin.py
node --test scripts/test-google-linking.cjs
```

The separate Google linking fixture uses a running Vite server. The disposable test serves the production build through its own preview server and exercises the same-origin API through it.

For live acceptance, verify the existing Flyway history and backup/restore first. The current working tree contains V4 and V5, and both are required by the current admin repository; do not assume the live database has either migration. Obtain explicit approval for the migration and backend service window. After the prior backend has been stopped with approval, run the existing private startup command if Gmail and Google are authorized.

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
.\scripts\start-backend-mysql.ps1 -Gmail -Google -AuthorizeLiveEmailVerification
```

1. Sign in at `http://localhost:5173/portals/admin`. Compare the overview with the real directories, and check that an already approved organization stays verified with its actual evidence history.
2. Use authorized test representative identities and non-sensitive evidence for one college and one industry. Confirm password email verification or Google email verification, then download and review each file. Approve one request and reject the other with a reason. Confirm only the approved representative can open its portal.
3. Suspend and reactivate an authorized test institution and account. Confirm open sessions lose access and a fresh sign-in succeeds after valid reactivation. Inspect the audit trail for the decisions, downloads and reasons.
4. Open Account settings and confirm the connected state or password-confirmed linking for an eligible administrator. Sign out and confirm direct access to the dashboard returns to sign-in.

## Limitations

Automated validation of official records, advanced PDF inspection, complex evidence versioning, rejected-application resubmission workflows, file replacement and configurable retention are outside the required scope of this stage. Enforce deployment-appropriate access controls and retention for database backups. Evidence review requires a human decision. No opportunity, booking, or College dashboard features are part of this stage.
