# Day 31 – Final Integration, Testing and Deployment Preparation

Date: 17 December 2026
Branch: `main`
Scope: final integration audit and fixes, production-profile hardening, same-origin
deployment assets, full regression testing, a live packaged-jar smoke run and
documentation.

Day 31 closes the integration gaps found after Day 30. It does **not** add new
product features, redesign the workspace, add sharing or collaboration, or claim
that the supplied container/proxy files were runtime-verified on this machine.

## 1. Executive Summary

- **A real integration defect was fixed.** The API's CORS policy allowed only
  `GET`, `POST` and `OPTIONS`, so a real browser's `PUT` and `DELETE` calls to
  `/api/programs/{id}` failed preflight even though the frontend and its mocked
  tests were correct. `WebConfig` now allows `GET`, `POST`, `PUT`, `DELETE` and
  `OPTIONS`.
- **Allowed origins are deployment-configurable.** The development defaults
  remain `http://localhost:5173` and `http://127.0.0.1:5173`, now overridable
  with `POLYGLOTMESH_CORS_ALLOWED_ORIGINS`. Exact origins only; credentials are
  never combined with a wildcard.
- **A `prod` profile removes development surfaces.** `application-prod.properties`
  disables the OpenAPI document and Swagger UI, exposes only `health` and `info`
  from Actuator, and enables trusted forwarded-header handling for the documented
  private reverse proxy so HTTPS deployments receive a `Secure` session cookie.
- **Same-origin deployment assets were prepared.** Dockerfiles for the backend
  and frontend, an nginx same-origin reverse proxy, `docker-compose.yml`,
  environment templates and [`DEPLOYMENT.md`](DEPLOYMENT.md) describe a
  production-like topology. Docker and nginx are **not installed on the
  development machine**, so these files were statically reviewed only and were
  not built or run here.
- **Verification is complete for the code and jar that were tested.** The full
  backend suite passed **293 tests, 0 failures, 0 errors, 15 skipped** in
  12 min 14 s. A live packaged-jar run with the `prod` profile passed **46/46**
  checks. The frontend passed **91/91 tests**, lint, the default build and a
  same-origin `VITE_API_BASE_URL=/` build.

## 2. Scope and Constraints

- Day 31 builds directly on Day 30 (`27d357ff8df4de5013e87257c1d87ff883462f13`)
  and preserves Day 29 authentication and Day 30 saved-program behavior.
- Accounts remain in the in-memory `UserStore`; program rows persist in H2. The
  deployment documentation states the resulting account-continuity limitation
  rather than presenting saved programs as durable for users across restarts.
- Docker, nginx, Podman and Compose validation tooling are absent from this
  machine. The deployment artifacts are therefore prepared and statically
  reviewed, but **not runtime-built, started, health-checked or proxied here**.
- No real-browser E2E suite was added. CORS preflights were exercised against
  the live jar at the HTTP level, and the frontend's existing jsdom/Vitest suites
  continue to use mocked `fetch`.

## 3. Pre-Change Audit Findings

1. `WebConfig` allowed only `GET`, `POST` and `OPTIONS`. Program updates and
   deletes use `PUT` and `DELETE`, so real browser preflights would fail even
   though jsdom tests with mocked `fetch` passed.
2. CORS origins were configurable in Spring but were not clearly externalized
   for a deployment environment.
3. Swagger UI, the OpenAPI document and aggregate metrics were exposed in every
   profile; production needed a smaller operational surface.
4. The frontend default API base is `http://localhost:8080`. A same-origin
   deployment needs `VITE_API_BASE_URL=/` so requests become `/api/...` on the
   page's own origin.
5. Deployment assets did not exist, and Docker/nginx are unavailable here, so a
   container/proxy run could not be claimed honestly.

## 4. Implementation

### 4.1 CORS integration fix

`backend/src/main/java/com/polyglotmesh/config/WebConfig.java` now declares:

```java
.allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
```

The policy still applies only to `/api/**`, still allows credentials for the
exact configured origins, and still rejects unconfigured origins. `PATCH` is not
allowed.

### 4.2 Configurable origins

`backend/src/main/resources/application.properties` now uses:

```properties
polyglotmesh.cors.allowed-origins=${POLYGLOTMESH_CORS_ALLOWED_ORIGINS:http://localhost:5173,http://127.0.0.1:5173}
```

The comma-separated value is trimmed and empty entries are ignored by the
existing `WebConfig` constructor. The comment explains that a deployed frontend
origin must be supplied explicitly and that same-origin deployments behind a
reverse proxy need no cross-origin entry.

### 4.3 Production profile and trusted proxy

New `backend/src/main/resources/application-prod.properties`, activated with
`SPRING_PROFILES_ACTIVE=prod`:

```properties
springdoc.api-docs.enabled=false
springdoc.swagger-ui.enabled=false
management.endpoints.web.exposure.include=health,info
server.forward-headers-strategy=native
```

- OpenAPI and Swagger UI are removed from the production surface.
- Only `health` and `info` are exposed from Actuator; metrics are not.
- Forwarded headers are trusted only in the documented deployment arrangement:
  the backend stays on a private network behind a trusted TLS-terminating proxy,
  and its port must not be published directly. `X-Forwarded-Proto: https` then
  makes `request.isSecure()` true, so `AuthCookies` marks the session cookie
  `Secure`.

The `AuthCookies` class comment was updated to describe this behavior; cookie
attributes and token handling were not otherwise changed.

### 4.4 Deployment artifacts

| File | Purpose |
|---|---|
| `backend/Dockerfile` | Runtime image for the prebuilt executable jar, non-root `polyglotmesh` user, `/app/data` data directory, `SPRING_PROFILES_ACTIVE=prod` |
| `backend/.dockerignore` | Includes only the packaged jar from `backend/target/` in the image build context |
| `frontend/Dockerfile` | Multi-stage Node 22 build (`npm ci`, `npm run build`, `VITE_API_BASE_URL=/`) served by nginx |
| `frontend/.dockerignore` | Excludes local `node_modules`, `dist` and `.env*` files |
| `frontend/nginx.conf` | SPA fallback, `/api/` reverse proxy, health-only Actuator exposure, blocked docs/metrics paths, security headers and edge `X-Forwarded-Proto` preservation |
| `docker-compose.yml` | Private backend, public nginx web service, named H2 volume, required JWT secret interpolation |
| `.env.example` | Compose secret/database/port/CORS template; copied to a gitignored `.env` |
| `frontend/.env.example` | Local frontend API-base template, including the same-origin `/` option |

No real secret, database file, generated jar, `dist/` output or `.env` file is
committed. The deployment runbook, TLS guidance, backup notes and limitations
are in [`DEPLOYMENT.md`](DEPLOYMENT.md).

### 4.5 Frontend

No frontend application source changed. The existing `apiBaseUrl.ts` already
strips trailing slashes, so `VITE_API_BASE_URL=/` resolves to an empty base and
all requests become relative `/api/...` calls. The frontend README now documents
this same-origin build and the Day 31 verification. The supplied nginx config
preserves an edge proxy's exact `X-Forwarded-Proto: https` value and otherwise
forwards its own `http` scheme.

## 5. Test Coverage and Verification Results

### 5.1 New and expanded backend tests

| Test class | Count | Coverage |
|---|---:|---|
| `CorsConfigurationTest` | 7/7 | Allowed origin, `POST` preflight, real program `PUT`/`DELETE` preflights, allowed methods/headers/credentials, exposed `X-Request-Id`, rejected `PATCH` preflight and unknown-origin preflight |
| `FinalIntegrationJourneyTest` | 1/1 | Cookie/CORS registration → `/api/auth/me` → save → list → update → execute saved code → duplicate → delete original → list → logout → anonymous `401` |
| `ProductionProfileIntegrationTest` | 2/2 | `prod` health/info public; metrics/OpenAPI/Swagger UI `404`; `X-Forwarded-Proto: https` marks the cookie `Secure` |

The new total is six tests above Day 30's suite: three added CORS tests, the final
integration journey and two production-profile tests.

### 5.2 Full backend regression

From `backend/`, with the local Java 21 and Maven 3.9.16 toolchain:

```text
mvn -o test
Tests run: 293, Failures: 0, Errors: 0, Skipped: 15
BUILD SUCCESS
Total time: 12 min 14 s
```

The 15 skips are the same deliberate Rust/Go/R/native-locator probes that skip
when their toolchains are absent. No Day 31 test is skipped.

### 5.3 Live packaged-jar smoke run

The executable jar was built with `mvn -o -DskipTests package`, then started on
port `18080` with:

- `SPRING_PROFILES_ACTIVE=prod`;
- a temporary signing secret of more than 32 bytes;
- a temporary file-backed H2 database outside the repository;
- `POLYGLOTMESH_CORS_ALLOWED_ORIGINS` set to the two development origins plus
  `https://app.example.test`;
- a clean process environment and no container or nginx proxy.

**46/46 live checks passed**:

- **Production surface:** `/actuator/health` and `/actuator/info` returned `200`;
  `/actuator/metrics`, `/v3/api-docs`, `/swagger-ui.html` and
  `/swagger-ui/index.html` returned `404`.
- **CORS:** `PUT` and `DELETE` preflights from the allowed development origin
  returned `200`, echoed the exact origin, allowed credentials, listed
  `GET`/`POST`/`PUT`/`DELETE`/`OPTIONS` and allowed `content-type`; the
  env-configured custom origin was echoed; an unknown origin and a `PATCH`
  preflight returned `403` without `Access-Control-Allow-Origin`.
- **Session:** registration with `X-Forwarded-Proto: https` returned `201` and a
  cookie with `HttpOnly`, `SameSite=Lax`, `Path=/`, `Max-Age=3600` and `Secure`;
  `/api/auth/me` restored the same account.
- **Program journey:** save `201`, list, update `200` with preserved
  `id`/`createdAt` and refreshed `updatedAt`, execute the updated saved code with
  `SUCCESS` and the expected output, duplicate `201` with an independent copy,
  delete `204`, and the refreshed list contained only the copy.
- **Logout and authorization:** logout `204` cleared the cookie with
  `Max-Age=0`; anonymous `/api/auth/me` and `/api/programs` returned `401`.
- **Body limit:** an oversized execute body returned `413` while preserving
  allowed-origin and credentials CORS headers.
- **Hygiene:** the log contained no signing secret, account password, access
  token or `ERROR`/`WARN` lines; the backend process stopped, port `18080` was
  released, no backend jar process remained, and the temporary database and logs
  were removed.

### 5.4 Frontend verification

From `frontend/`:

```text
npm test        91 passed (91), 8 files, 22.82 s
npm run lint    exit 0 (oxlint, 5.7 s)
npm run build   BUILD SUCCESS (default API base)
VITE_API_BASE_URL=/ npm run build   BUILD SUCCESS (same-origin)
```

The same-origin bundle resolves the API base to `"/".replace(/\/+$/, "")`, which
is an empty string, so requests are relative `/api/...` URLs. The default build
keeps the local-development API base. Large Monaco chunks still produce Vite's
existing size advisory; this is unchanged and is not a build failure.

### 5.5 Deployment verification boundary

Docker and nginx were not available on the development machine. Consequently:

- the Dockerfiles, compose file and nginx configuration were **not built or
  started**;
- no container health check, volume permission, nginx proxy route or TLS edge
  behavior was runtime-verified here;
- the `prod` profile itself **was** verified by automated tests and the live jar,
  including its health/docs/metrics surface and forwarded-HTTPS cookie behavior.

A Docker-capable host must run `docker compose build`, `docker compose up -d`,
the post-start checks and a browser save/update/delete flow before treating the
container deployment as validated.

## 6. Files Created/Modified

### Backend

- `backend/src/main/java/com/polyglotmesh/config/WebConfig.java` — allow
  `PUT`/`DELETE` CORS methods.
- `backend/src/main/resources/application.properties` — externalize CORS
  origins.
- `backend/src/main/resources/application-prod.properties` — new production
  profile.
- `backend/src/main/java/com/polyglotmesh/security/AuthCookies.java` — comment
  updated for the trusted-proxy behavior.
- `backend/src/test/java/com/polyglotmesh/config/CorsConfigurationTest.java` —
  expanded preflight and rejection coverage.
- `backend/src/test/java/com/polyglotmesh/FinalIntegrationJourneyTest.java` —
  new end-to-end cookie journey.
- `backend/src/test/java/com/polyglotmesh/config/ProductionProfileIntegrationTest.java`
  — new production-profile checks.

### Deployment

- `backend/Dockerfile`, `backend/.dockerignore`
- `frontend/Dockerfile`, `frontend/.dockerignore`, `frontend/nginx.conf`
- `docker-compose.yml`, `.env.example`, `frontend/.env.example`

### Documentation

- `docs/DEPLOYMENT.md` — new deployment runbook and limitations.
- `docs/SECURITY.md` — CORS methods/origins, production profile, trusted proxy,
  saved-program storage and updated residual risks.
- `README.md`, `backend/README.md`, `frontend/README.md` — Day 31 status,
  configuration, tests, verification and links.
- `docs/DAY_31_FINAL_INTEGRATION_REPORT.md` — this report.

No frontend application source or generated artifact was committed. No secret,
database file, `.env` file or build output is part of the change.

## 7. Known Limitations and Residual Risks

1. **Accounts remain in memory.** Program rows persist in H2, but after a
   backend restart old rows are unreachable because their account UUID is gone.
   Container restarts have the same limitation. Account persistence/migration is
   required before saved programs are durable for end users across restarts.
2. **Container/proxy assets are statically reviewed only.** Docker and nginx
   are absent from this machine. Validate image builds, volume permissions,
   health checks, SPA fallback, proxy headers and TLS behavior on a
   Docker-capable host.
3. **The supplied nginx container is plain HTTP.** TLS must terminate at a
   trusted edge or be added to nginx. The backend `prod` port must not be
   published directly, because the profile trusts forwarded headers.
4. **No real-browser E2E run was added.** CORS preflights and the full API
   journey were exercised with an HTTP client against the live jar; frontend
   tests remain jsdom/Vitest with mocked `fetch`. A browser smoke test of
   Save Changes and Delete remains a sensible final acceptance step.
5. **Single-instance H2 and in-memory admission control.** Embedded file H2 is
   not a shared clustered database; rate/concurrency limits reset on restart and
   are not shared across replicas. There is no schema-migration tool.
6. **Execution isolation is still process isolation.** Java and native programs
   can read/write files, use the network and spawn processes as the backend
   user. The supplied base image does not add native compilers/interpreters, so
   C, C++, Rust, Go and R report unavailable there unless a derived image adds
   them. Ruby remains unimplemented.
7. **No server-side logout revocation.** Logout clears the browser cookie;
   copied stateless JWTs remain valid until expiry. Login throttling, account
   lockout and account persistence are not implemented.

## 8. Conclusion and Readiness

Day 31 found and fixed a genuine browser integration defect, reduced the
production operational surface, supplied a coherent same-origin deployment
preparation, and verified the tested code with a full regression suite, a live
packaged-jar journey and frontend tests/builds. The remaining work is explicit
rather than hidden: account persistence, real container/nginx validation, TLS
edge configuration and a final browser acceptance pass on the deployment host.

The implementation, verification commands and limitations above are the
authoritative Day 31 record. See [`DEPLOYMENT.md`](DEPLOYMENT.md) for the
runbook, [`SECURITY.md`](SECURITY.md) for the security model and
[`DAY_30_PROGRAM_MANAGEMENT_REPORT.md`](DAY_30_PROGRAM_MANAGEMENT_REPORT.md) for
the saved-program baseline.
