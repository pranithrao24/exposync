# Project status

**Day 1, Stage 1.3 — SUCCESS** · Verified on 8 December 2026.

The foundation includes a root Git repository, a React and TypeScript landing page, a Java 21 Spring Boot health endpoint, development CORS, and a process-local Java 21 setup script. The five-day plan is tracked in [DEVELOPMENT_PLAN.md](DEVELOPMENT_PLAN.md).

| Check | Result |
| --- | --- |
| Java runtime and compiler | Eclipse Temurin 21.0.13.1 |
| Maven Wrapper | Wrapper 3.3.4 launched Apache Maven 3.10.2 under Java 21 |
| Backend tests | 3 passed, including the health payload, allowed origin, and rejected origin |
| Backend package | Built the executable backend/target/exposync-0.1.0.jar |
| Frontend lint | Passed with Oxlint 1.97.0 |
| Frontend production build | Passed with TypeScript 7.0.2 and Vite 8.4.1 |
| HTTP checks | Frontend and health endpoint both returned HTTP 200 |
| Browser integration | Chrome displayed Backend unavailable with the API stopped and Backend connected after the real cross-origin health request returned HTTP 200 |
| Server cleanup | Both temporary processes stopped. Ports 5173 and 8080 had no IPv4 or IPv6 listeners afterward. |
| Git | One repository at the workspace root on main. Project files are untracked and no commits were made. |

Health response from http://localhost:8080/api/v1/health:

```json
{"status":"UP","application":"ExpoSync","version":"0.1.0"}
```

Frontend dependencies include React and React DOM 19.3.1, React Router 8.5.3, Axios 1.22.0, Tailwind CSS and its Vite plugin 4.3.5, and Lucide React 1.89.0. The backend uses Spring Boot 4.2.0 with Web MVC and Validation. The published Maven Central version replaced the unresolved 4.2.0.RELEASE identifier emitted by Initializr.

Mockito emitted a non-blocking warning about dynamically attaching a Java agent. MySQL setup, database migrations, authentication, and portal features are planned for later stages.
