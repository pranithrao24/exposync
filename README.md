# ExpoSync

**A Digital Platform for Industry–Academia Collaboration and Practical Industrial Exposure.**

ExpoSync connects students, colleges and industries in Telangana through verified industrial visits, practical training, professional shadowing, live industry projects and supervised equipment usage.

## Technology stack

The foundation uses React, TypeScript, Vite, Tailwind CSS, React Router, Axios and Lucide React. The backend uses Java 21, Spring Boot Web MVC, Bean Validation, REST and Maven Wrapper. Git tracks the workspace. The MySQL profile uses MySQL 8.0, Spring Data JPA and Flyway. Spring Security and BCrypt protect authentication, with JWT access tokens and rotating refresh tokens.

| Directory | Purpose |
| --- | --- |
| frontend/ | Vite app and browser API client |
| backend/ | Spring Boot API, tests and Maven Wrapper |
| docs/ | Roadmap and stage status |
| scripts/ | PowerShell development setup |
| storage/ | Local storage reserved for later stages |

## Local setup

Open two PowerShell terminals. The Java script sets JAVA_HOME and PATH for its current process. Dot-source it before running Maven Wrapper. Pass -JdkPath if your Java 21 JDK is installed elsewhere.

### Backend

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
. .\scripts\use-java21.ps1
$env:MAVEN_USER_HOME = Join-Path (Get-Location).Path '.cache\maven'
$mavenRepo = Join-Path $env:MAVEN_USER_HOME 'repository'
Set-Location backend
.\mvnw.cmd "-Dmaven.repo.local=$mavenRepo" spring-boot:run
```

GET http://localhost:8080/api/v1/health returns HTTP 200 with:

```json
{"status":"UP","application":"ExpoSync","version":"0.1.0"}
```

The default development profile allows the health request from http://localhost:5173 and runs without a database. Use the [MySQL setup guide](docs/MYSQL_SETUP.md) to provision the dedicated schema and start the MySQL profile with private password prompts. The database readiness endpoint is GET http://localhost:8080/api/v1/health/db.

### Frontend

```powershell
Set-Location 'C:\Users\sajeed\OneDrive\Documents\expo'
$env:npm_config_cache = Join-Path (Get-Location).Path '.cache\npm'
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

Open http://localhost:5173. The landing page shows the result of a real health request. The default API base path is `/api/v1`, which Vite proxies to `http://127.0.0.1:8080`. To override it, copy .env.example to .env.local and edit VITE_API_URL. Use only public values in Vite environment variables.

## Current implementation

ExpoSync has four protected portals and supports password sign-in, email verification and Google Sign-In. The [Platform Admin dashboard](docs/PLATFORM_ADMIN.md) manages organization verification, users and administrative audit history. The [College dashboard](docs/COLLEGE_DASHBOARD.md) supports college profile, department, coordinator and student verification workflows. See the [authentication guide](docs/AUTHENTICATION.md) for local administrator provisioning, the [database architecture](docs/DATABASE_ARCHITECTURE.md) for the entity model, and [project status](docs/PROJECT_STATUS.md) for verified checkpoints.
