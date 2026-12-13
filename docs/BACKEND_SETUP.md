# Backend Setup Guide

This guide describes how to configure, build, test, and run the ExpoSync Spring Boot backend locally.

---

## 1. Prerequisites

- **Java:** JDK 21 (`pom.xml` sets `<java.version>21</java.version>`). A helper script is provided at `scripts/use-java21.ps1`.
- **Build Tool:** Apache Maven 3.9+ (`mvn`).
- **Database:** MySQL 8.0+ (using `mysql-connector-j` `9.7.0`).

---

## 2. Backend Directory Structure

```text
backend/
├── pom.xml
├── .env.example
└── src/
    ├── main/
    │   ├── java/com/exposync/...     # Controllers, services, DTOs, security, PDF generation
    │   └── resources/
    │       ├── application.yml
    │       ├── application-dev.yml
    │       ├── application-mysql.yml
    │       └── db/migration/         # Flyway SQL migrations V1__... through V19__...
    └── test/
        └── java/com/exposync/...     # Unit, security, controller, and lifecycle tests
```

---

## 3. Spring Boot Profiles

- **Default (`dev`):** Configured in `application.yml` (`spring.profiles.default: dev`). Excludes JDBC `DataSourceAutoConfiguration` when `mysql` profile is not active (`on-profile: "!mysql"`), binds `127.0.0.1`, and disables `secure` session cookie flag for local HTTP (`application-dev.yml`).
- **`mysql`:** Configured in `application-mysql.yml`. Enables MySQL DataSource (`EXPOSYNC_DB_URL`, `EXPOSYNC_DB_USERNAME`, `EXPOSYNC_DB_PASSWORD`), HikariCP UTC timezone initialization, JPA `ddl-auto: validate`, and Flyway migrations (`EXPOSYNC_FLYWAY_USERNAME`, `EXPOSYNC_FLYWAY_PASSWORD`, `clean-disabled: true`, `create-schemas: false`).

---

## 4. Database & Environment Setup

Refer to `docs/MYSQL_SETUP.md` and `backend/.env.example` for full local MySQL setup.

1. Create `exposync_db` (`utf8mb4` / `utf8mb4_unicode_ci`).
2. Create least-privilege accounts:
   - `exposync_app`: `SELECT, INSERT, UPDATE, DELETE` on `exposync_db.*`.
   - `exposync_migrator`: DDL + Flyway history privileges on `exposync_db.*`.
3. Set environment variables (do not commit real passwords or secrets):
   - `EXPOSYNC_DB_URL=jdbc:mysql://localhost:3306/exposync_db`
   - `EXPOSYNC_DB_USERNAME=<APP_USER>`
   - `EXPOSYNC_DB_PASSWORD=<APP_PASSWORD>`
   - `EXPOSYNC_FLYWAY_USERNAME=<MIGRATOR_USER>`
   - `EXPOSYNC_FLYWAY_PASSWORD=<MIGRATOR_PASSWORD>`
   - `EXPOSYNC_JWT_SECRET=<BASE64_32_BYTE_SECRET>`
   - `EXPOSYNC_EMAIL_MODE=disabled`

---

## 5. Flyway Migration Behavior

- On startup with `-Dspring-boot.run.profiles=mysql`, Flyway automatically runs `V1__identity_foundation.sql` through `V19__passport_sharing.sql` using `EXPOSYNC_FLYWAY_USERNAME`.
- `spring.jpa.hibernate.ddl-auto: validate` verifies entity mappings against the migrated schema without altering tables.
- `clean-disabled: true` prevents accidental schema wipes.

---

## 6. Local Startup, Build, and Test Commands (PowerShell)

```powershell
# Optional: activate Java 21 in the current PowerShell session
.\scripts\use-java21.ps1

# Run backend with MySQL profile
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=mysql"

# Or use the repository helper script
..\scripts\start-backend-mysql.ps1

# Build executable JAR (skipping tests if already verified)
mvn clean package -DskipTests

# Run full automated backend test suite
mvn test
```

---

## 7. Health Endpoints & Authentication Requirements

- `GET /api/v1/health` — Public health check (`{"status":"UP","application":"ExpoSync","version":"0.1.0"}`).
- `GET /api/v1/health/db` — Public database connectivity check (`{"status":"UP"}`).
- Protected endpoints require a valid JWT sent via `X-ExpoSync-Auth` (or `Authorization: Bearer`) and/or the `HttpOnly` refresh cookie at `/api/v1/auth/refresh`.
- Unauthenticated requests to protected routes return `HTTP 401`.

---

## 8. Troubleshooting

- **UnsupportedClassVersionError / Java version mismatch:** Confirm `java -version` reports Java 21 (`.\scripts\use-java21.ps1`).
- **Port 8080 already in use:** Check `netstat -ano | findstr :8080` and stop any stale Java process before starting.
- **Flyway checksum or permission error:** Verify `EXPOSYNC_FLYWAY_USERNAME` has DDL privileges on `exposync_db.*` and `spring.flyway.create-schemas` remains `false`.
- **Health returns HTTP 401:** Indicates an older/unrelated service is listening on port 8080 instead of the current ExpoSync `0.1.0` build.
