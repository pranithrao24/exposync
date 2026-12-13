# Backup and Recovery Guide

This document defines the manual backup, integrity verification, isolated restoration, and rollback procedures for ExpoSync's Railway MySQL database.

---

## 1. Prerequisites

- **Railway CLI** authenticated with access to the ExpoSync project.
- **MySQL client tools** (`mysqldump`, `mysql`) matching MySQL 8.x/9.x.
- **PowerShell / shell checksum utility** (`Get-FileHash -Algorithm SHA256` on Windows or `sha256sum`).
- Never store database passwords, connection strings, or backup archives inside the Git repository.

---

## 2. Manual MySQL Backup Procedure

1. Retrieve database connection parameters securely via Railway CLI environment inspection (never print or commit credentials).
2. Export the database cleanly with consistent transaction boundaries and routines/triggers:
   ```powershell
   mysqldump --single-transaction --routines --triggers --databases exposync_db -h <HOST> -P <PORT> -u <USER> -p > exposync_backup_YYYYMMDD_HHMM.sql
   ```
3. Compress the SQL dump with gzip (`.sql.gz`) and generate a SHA-256 checksum:
   ```powershell
   gzip -k exposync_backup_YYYYMMDD_HHMM.sql
   Get-FileHash exposync_backup_YYYYMMDD_HHMM.sql.gz -Algorithm SHA256
   ```

---

## 3. Isolated Restoration & Integrity Verification

Never test a restore directly against the live production database. Always restore into an isolated local or temporary MySQL instance:

1. Verify the archive SHA-256 hash matches the recorded backup hash.
2. Decompress and load into an isolated MySQL instance:
   ```powershell
   mysql -h 127.0.0.1 -P 3306 -u root -p < exposync_backup_YYYYMMDD_HHMM.sql
   ```
3. Verify schema and Flyway integrity:
   - Confirm **table count** (`SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'exposync_db';` → `71` tables for V19).
   - Confirm **Flyway history** (`SELECT version, description, success FROM exposync_db.flyway_schema_history ORDER BY installed_rank;` → `19` successful migrations `V1`–`V19`, `0` failed).
   - Spot-check core record counts (`users`, `colleges`, `industries`, `bookings`, `certificates`, `industry_projects`, `custom_exposure_requests`).
4. Drop temporary restore schemas/containers once verification completes.

---

## 4. Previously Verified V19 Backup & Restoration Checkpoint

- **Database Engine:** Railway MySQL `9.7.4` (`71` tables)
- **Backup Format:** Compressed `.sql.gz` archive with SHA-256 checksum verification
- **Flyway State:** `19/19` migrations (`V1`–`V19`) validated, `0` failed migrations
- **Status:** Production backup and isolated restoration were previously verified prior to Phase 15.8/15.9 sign-off. No additional backup or restore was executed during Phase 15.9.

---

## 5. Rollback vs. Forward-Fix Strategy

- **Application-only defects (no schema change):** Safe to roll back to the previous Vercel deployment or previous backend commit.
- **Post-migration defects (schema changed):** Do **not** blindly roll back the backend binary against a newer MySQL schema, as `hibernate.ddl-auto: validate` and Flyway version checks will fail. Either deploy a **forward-fix** migration/patch or restore the database from the pre-migration backup alongside the matching application version.
