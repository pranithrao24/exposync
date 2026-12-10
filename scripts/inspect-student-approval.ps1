$ErrorActionPreference = 'Stop'

$mysqlPath = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
if (-not (Test-Path -LiteralPath $mysqlPath -PathType Leaf)) {
    throw "MySQL client not found: $mysqlPath"
}

function Read-PrivateText([string]$prompt) {
    $secureText = Read-Host -Prompt $prompt -AsSecureString
    if ($secureText.Length -eq 0) {
        $secureText.Dispose()
        throw 'A value is required.'
    }

    $address = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureText)
    try {
        [Runtime.InteropServices.Marshal]::PtrToStringBSTR($address)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($address)
        $secureText.Dispose()
    }
}

function Normalize-Email([string]$email) {
    $normalized = $email.Trim().ToLowerInvariant()
    if ($normalized.Length -gt 254 -or $normalized -notmatch '^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,63}$') {
        throw 'Enter a standard email address.'
    }
    return $normalized
}

$studentEmail = Normalize-Email (Read-PrivateText 'Student email address')
$collegeAdminEmail = Normalize-Email (Read-PrivateText 'College Admin email address')

$sql = @"
START TRANSACTION READ ONLY;

SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, IS_NULLABLE
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name IN ('users', 'roles', 'user_roles', 'organizations',
                     'account_registrations', 'flyway_schema_history')
ORDER BY TABLE_NAME, ORDINAL_POSITION;

SET @exposync_history_sql = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'
    ),
    'SELECT version, description, success FROM flyway_schema_history WHERE version IN (''1'', ''2'', ''3'') ORDER BY installed_rank',
    'SELECT ''MISSING'' AS version, ''flyway_schema_history table not found'' AS description, 0 AS success'
);
PREPARE exposync_history_statement FROM @exposync_history_sql;
EXECUTE exposync_history_statement;
DEALLOCATE PREPARE exposync_history_statement;

WITH student AS (
    SELECT u.id, u.status, u.email_verified_at,
           a.organization_id, a.verified_at AS registration_verified_at,
           MAX(r.code = 'STUDENT') AS has_student_role
    FROM users u
    LEFT JOIN account_registrations a ON a.user_id = u.id
    LEFT JOIN user_roles ur ON ur.user_id = u.id
    LEFT JOIN roles r ON r.id = ur.role_id
    WHERE u.email_normalized = '$studentEmail'
    GROUP BY u.id, u.status, u.email_verified_at, a.organization_id, a.verified_at
),
reviewer AS (
    SELECT u.id, u.status, a.organization_id, a.verified_at AS registration_verified_at,
           MAX(r.code = 'COLLEGE_ADMIN') AS has_college_admin_role
    FROM users u
    LEFT JOIN account_registrations a ON a.user_id = u.id
    LEFT JOIN user_roles ur ON ur.user_id = u.id
    LEFT JOIN roles r ON r.id = ur.role_id
    WHERE u.email_normalized = '$collegeAdminEmail'
    GROUP BY u.id, u.status, a.organization_id, a.verified_at
),
first_hundred AS (
    SELECT DISTINCT a.user_id
    FROM account_registrations a
    JOIN users u ON u.id = a.user_id
    JOIN user_roles ur ON ur.user_id = u.id
    JOIN roles r ON r.id = ur.role_id
    WHERE a.organization_id = (SELECT organization_id FROM reviewer)
      AND a.verified_at IS NULL
      AND u.status = 'PENDING_VERIFICATION'
      AND u.email_verified_at IS NOT NULL
      AND r.code = 'STUDENT'
    ORDER BY a.user_id
    LIMIT 100
)
SELECT s.id AS student_user_id,
       s.status AS student_account_status,
       IF(s.email_verified_at IS NULL, 'NO', 'YES') AS student_email_verified,
       IF(COALESCE(s.has_student_role, 0) = 1, 'YES', 'NO') AS student_role_present,
       s.organization_id AS student_college_id,
       IF(s.registration_verified_at IS NULL, 'NO', 'YES') AS student_registration_approved,
       so.kind AS student_organization_kind,
       IF(so.verified_at IS NULL, 'NO', 'YES') AS student_organization_approved,
       c.id AS college_admin_user_id,
       c.status AS college_admin_account_status,
       IF(COALESCE(c.has_college_admin_role, 0) = 1, 'YES', 'NO') AS college_admin_role_present,
       c.organization_id AS college_admin_college_id,
       IF(c.registration_verified_at IS NULL, 'NO', 'YES') AS college_admin_registration_approved,
       co.kind AS college_admin_organization_kind,
       IF(co.verified_at IS NULL, 'NO', 'YES') AS college_admin_organization_approved,
       IF(s.organization_id IS NOT NULL AND s.organization_id = c.organization_id, 'YES', 'NO') AS college_ids_match,
       IF(s.id IS NOT NULL
          AND s.organization_id = c.organization_id
          AND s.registration_verified_at IS NULL
          AND s.status = 'PENDING_VERIFICATION'
          AND s.email_verified_at IS NOT NULL
          AND COALESCE(s.has_student_role, 0) = 1,
          'YES', 'NO') AS student_matches_queue_predicates,
       IF(c.id IS NOT NULL
          AND c.status = 'ACTIVE'
          AND COALESCE(c.has_college_admin_role, 0) = 1
          AND c.registration_verified_at IS NOT NULL
          AND co.kind = 'COLLEGE'
          AND co.verified_at IS NOT NULL,
          'YES', 'NO') AS reviewer_is_verified_college_admin,
       IF(q.user_id IS NOT NULL, 'YES', 'NO') AS student_in_first_100_queue_rows
FROM (SELECT 1 AS seed) seed
LEFT JOIN student s ON TRUE
LEFT JOIN reviewer c ON TRUE
LEFT JOIN organizations so ON so.id = s.organization_id
LEFT JOIN organizations co ON co.id = c.organization_id
LEFT JOIN first_hundred q ON q.user_id = s.id;

COMMIT;
"@

$mysqlArguments = @(
    '--no-defaults',
    '--host=localhost',
    '--port=3306',
    '--user=exposync_app',
    '--password',
    '--database=exposync_db',
    '--batch',
    '--raw',
    '--connect-timeout=5',
    "--execute=$sql"
)

Write-Output 'MySQL will prompt for the password. The password is not part of this script or its command arguments.'
Write-Output 'Query output omits email addresses, password hashes, and verification tokens.'
& $mysqlPath @mysqlArguments
if ($LASTEXITCODE -ne 0) {
    throw "Read-only diagnostics failed with MySQL exit code $LASTEXITCODE."
}
