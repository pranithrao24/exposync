# Local MySQL setup and verification

Use a dedicated `exposync_db` database on the existing local MySQL 8.0 server. Provision it through an authorized administrator session. Run these statements only for a new ExpoSync schema and new local accounts. MySQL returns generated passwords to that private session. Save them privately and close the output without copying it into a terminal command, log, project file or chat.

```sql
CREATE DATABASE exposync_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'exposync_app'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
CREATE USER 'exposync_migrator'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT ON exposync_db.* TO 'exposync_app'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON exposync_db.* TO 'exposync_migrator'@'localhost';
```

For Stage 1.6, the existing runtime account was verified with SELECT, INSERT, UPDATE and DELETE on exposync_db only. The Stage 1.4 provisioning example above records the initial read-only foundation. The migration account owns schema changes and role seed writes. See the [authentication guide](AUTHENTICATION.md) for Stage 1.6 startup and acceptance.

| Variable | Local value |
|---|---|
| EXPOSYNC_DB_URL | jdbc:mysql://localhost:3306/exposync_db |
| EXPOSYNC_DB_USERNAME | exposync_app |
| EXPOSYNC_DB_PASSWORD | Enter privately when prompted |
| EXPOSYNC_FLYWAY_USERNAME | exposync_migrator |
| EXPOSYNC_FLYWAY_PASSWORD | Enter privately when prompted |

The backend example is a reference for environment variable names. The startup script passes secrets only through the current process environment to the backend and restores the prior values at exit. The local profile configures UTC in the application and MySQL connections. Flyway runs before Hibernate validates the schema. A migration or validation failure stops startup; after successful startup, a failed readiness probe returns HTTP 503.

## Start the MySQL-backed application

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
.\scripts\start-backend-mysql.ps1
```

Leave that terminal running. In a second PowerShell terminal:

```powershell
Invoke-RestMethod 'http://localhost:8080/api/v1/health'
Invoke-RestMethod 'http://localhost:8080/api/v1/health/db'
```

Expect the existing application payload and database readiness `{"status":"UP"}`, both with HTTP 200. Without the MySQL profile, application health remains HTTP 200 and database readiness returns HTTP 503 with `{"status":"DOWN"}`. If MySQL is unavailable during full startup, inspect the backend startup failure locally. If it becomes unavailable after startup, readiness returns HTTP 503.

Verify the migration using `mysql.exe` from the MySQL 8.0 installation or PATH. The argument `--password` with no value triggers MySQL's private prompt.

```powershell
$mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue
$mysql = if ($mysqlCommand) { $mysqlCommand.Source } else {
    'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
}
& $mysql --host=localhost --port=3306 --user=exposync_app --password --database=exposync_db --execute='SELECT VERSION(); SHOW TABLES; SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank; SELECT code FROM roles ORDER BY code; SELECT COUNT(*) AS users FROM users;'
```

Expect migration version 1 with success 1, Flyway history plus the three domain tables, exactly seven role rows, and zero users on a newly initialized schema. Restart with the same script to verify Flyway reuses the applied migration and Hibernate still validates. Stop the backend with Ctrl+C.
