# Day 29 – Essential Authentication and Security Hardening

Date: 16 December 2026
Branch: `main`
Scope: essential account authentication (registration, login, JWT, protected
execution API), frontend sign-in/registration flows, process-isolation audit,
process-tree cleanup hardening, tests and documentation.

Day 29 adds the minimum account layer needed before the API can face users. It
does **not** start Day 30 (collaboration, sharing, AI, cloud sync or other IDE
features) and does not introduce a database or an architectural rewrite.

## 1. Executive Summary

- **Authentication implemented.** Spring Security protects the API with
  stateless HS256 JSON Web Tokens (jjwt 0.12.6). `POST /api/auth/register`,
  `POST /api/auth/login`, `POST /api/auth/logout` and `GET /api/auth/me` are
  implemented. Passwords are hashed with BCrypt cost 10.
- **Protected execution.** `POST /api/execute` now requires a valid JWT; without
  one it returns `401` with the uniform `ApiError` body. `GET /api/auth/me` is
  protected as well. Health, language discovery, auth entry points, actuator and
  OpenAPI/Swagger UI keep their previous public behaviour; unknown `/api/...`
  paths still return `404`, not `401`.
- **Browser-safe token transport.** Login and register set an HttpOnly,
  `SameSite=Lax`, `Path=/` cookie (`Secure` on HTTPS requests, `Max-Age=3600`).
  Non-browser clients can use the token returned in the JSON body as
  `Authorization: Bearer <token>`. The frontend ignores the body token and never
  writes credentials or tokens to `localStorage`/`sessionStorage`.
- **No default signing key.** The JWT secret comes from
  `POLYGLOTMESH_JWT_SECRET`; the backend fails fast at startup when it is missing
  or shorter than 32 bytes. Spring Boot's default in-memory user generation and
  its logged generated password are disabled.
- **Frontend authentication.** New `/login` and `/register` pages, shared auth
  components, API service, session context and a `RequireAuth` guard around
  `/workspace`, plus header account controls and sign-out. A `401` during
  execution expires the client session and redirects to sign-in with a clear
  notice.
- **Hardening.** Process timeouts now attempt a best-effort process-tree kill
  instead of only the direct child (still not an OS sandbox). The 1 MiB body cap
  covers the auth POST endpoints as well as execution, CORS allows credentials
  only for configured exact origins, and OpenAPI documents the bearer scheme and
  `401` responses. No database migration was added; accounts live in memory.
- **Verified.** The live backend passed **25/25 functional auth/CORS/413 checks**
  and log-hygiene checks; the final backend suite passed
  **270 tests (0 failures, 0 errors, 15 skipped)**; the frontend passed
  **56 tests across 6 files**, `npm run lint` and `npm run build`. The packaged
  jar fails fast without `POLYGLOTMESH_JWT_SECRET`.

## 2. Scope and Constraints

**In scope**

- Registration, login, logout and current-account endpoints.
- JWT issuance/verification, password hashing, protected execution endpoint.
- Frontend sign-in/registration pages, validation, session management, protected
  routes, logout and expired-token handling.
- Audit of sandbox/process-tree/temp-directory/environment isolation and
  best-effort cleanup improvements.
- Tests, security documentation and README updates.

**Out of scope (not started)**

- Day 30 IDE functionality, collaboration, sharing, AI assistant, multi-file
  execution, cloud sync, analytics or dashboards.
- Database persistence and migrations (no DB/JPA exists in the project; adding
  one would require new infrastructure and would exceed "essential" auth).
- Container/VM sandbox architecture, native memory caps, refresh tokens,
  password reset/email verification, roles beyond `ROLE_USER`, login throttling,
  per-account quotas and server-side execution history.

**Constraints respected**

- No plaintext passwords; no hardcoded production secrets.
- Existing 1 MiB body cap, field limits, 100,000-character output cap, timeouts,
  4 execution slots, `429` responses, `501` for unavailable languages and
  sanitised `500` errors are preserved.
- Existing tests were updated only to authenticate against the now-protected
  execution API; their assertions were not weakened.
- Monaco editor, workspace layout and theme are preserved.

## 3. Pre-Change Security Audit

Before changing code, the backend, execution runtime and frontend were reviewed.

| Area | Finding before Day 29 | Day 29 response |
|---|---|---|
| API access | `POST /api/execute` was public; anyone who could reach the API could run code, limited only by the per-address quota. | Protected by Spring Security JWT filter; public endpoints matched explicitly. |
| Accounts | No accounts, passwords or auth endpoints existed. | In-memory `UserStore`, BCrypt hashes, register/login/logout/me. |
| Secrets | No auth secret existed; no secret management. | Mandatory `POLYGLOTMESH_JWT_SECRET`; startup fails if missing/short; default Spring user disabled. |
| Body size | `RequestSizeLimitFilter` guarded only `POST /api/execute`. | Path-normalised guard now covers execute and the auth POST endpoints. |
| CORS | Exact origins, no credentials. | Exact origins with `allowCredentials(true)`; credentials denied for other origins; early `413` also emits credentials CORS headers. |
| Error contract | Uniform `ApiError`; no `401`/`403`/`409` paths. | Entry point/access-denied handlers return JSON; auth exceptions map to `400`/`401`/`409`; `500` still hides internals. |
| Process cleanup | Timeouts called `destroyForcibly()` on the direct child only. | `ProcessTree` snapshots and kills known descendants best-effort. |
| Sandboxes | GraalVM contexts restricted; Java/native child processes rely on process isolation with cleared env and private temp dirs. | Audit confirmed and documented; no sandbox claim added. |
| Frontend | Workspace and Run button open to anyone; no auth routes or session state. | `/login`, `/register`, `RequireAuth`, `AuthProvider`, auth API, header controls, `401` handling. |
| Docs | Several README/SECURITY lines stated "no authentication". | Stale statements updated; new report and verification sections added. |

## 4. Authentication Architecture and Data Flow

### Components

| Component | Responsibility |
|---|---|
| `AuthController` | HTTP endpoints `/api/auth/register`, `/login`, `/logout`, `/me`; sets/clears cookie via `AuthCookies`. |
| `AuthService` | Email normalisation, BCrypt hashing, duplicate detection, timing-equalised login failure, token issuance. |
| `UserStore` | Process-local `ConcurrentHashMap<String, UserAccount>` keyed by normalised email; atomic `putIfAbsent`. |
| `JwtService` | HS256 issue/verify with jjwt 0.12.6; validates secret length, issuer (`polyglotmesh`), expiry (default 1 h) and `uid` claim. |
| `JwtAuthenticationFilter` | Reads `polyglotmesh_token` cookie or `Authorization: Bearer`; accepts only a valid token whose account still exists with matching `uid`; sets `ROLE_USER`. Never logs tokens. |
| `SecurityConfig` | Stateless filter chain, explicit public/protected matchers, BCrypt encoder, JSON entry point/access-denied handler. |
| `AuthCookies` | Writes/clears the HttpOnly, `SameSite=Lax`, `Path=/` cookie with `Max-Age` = token lifetime; `Secure` when `request.isSecure()`. |
| `RestAuthenticationEntryPoint` / `RestAccessDeniedHandler` | Return `401`/`403` `ApiError` JSON instead of HTML/redirects. |

### Token lifecycle

1. **Register:** `POST /api/auth/register` validates the trimmed email (valid
   address, ≤254 chars) and password (8–72 chars, at least one letter and one
   digit, ≤72 UTF-8 bytes). `AuthService` hashes the password with BCrypt cost 10
   and atomically inserts the account. Duplicate email → `409`. Success →
   `201` with `{token, tokenType: "Bearer", expiresInSeconds, user: {id, email}}`
   and a `Set-Cookie` header. No password/hash fields are returned.
2. **Login:** `POST /api/auth/login` looks up the normalised email. A dummy BCrypt
   hash is compared when the account is unknown, so unknown email and wrong
   password both return the same `401 Invalid email or password.` Success →
   `200` with the same body shape and a fresh cookie.
3. **Authenticated request:** Browser sends the cookie automatically
   (`credentials: 'include'`); API clients send `Authorization: Bearer`. The
   filter verifies signature, issuer, expiry and account/`uid`; invalid tokens
   leave the request anonymous without affecting public endpoints.
4. **Session lookup:** `GET /api/auth/me` returns flat `{id, email}` when
   authenticated, `401` otherwise.
5. **Logout:** `POST /api/auth/logout` returns `204` and an expired cookie
   (`Max-Age=0`). The API is stateless; a copied token remains valid until its
   expiry (documented limitation).
6. **Session restore / expiry:** the React `AuthProvider` calls
   `GET /api/auth/me` on load. If `POST /api/execute` later returns `401`,
   `WorkspacePage` calls `expireSession()`, the guard redirects to `/login`, and
   the page shows "Your session expired. Sign in again to continue."

### Secret handling

- `polyglotmesh.jwt.secret=${POLYGLOTMESH_JWT_SECRET:}` in
  `application.properties`; no fallback value.
- `JwtService` throws `IllegalStateException` at startup if the key is missing or
  shorter than 32 bytes (HS256 needs 256 bits).
- Maven Surefire supplies a clearly labelled test-only key
  (`day29-test-only-signing-key-not-for-production-...`) via
  `systemPropertyVariables`; it is never used by the packaged jar (verified live:
  the jar exits with code 1 and an explanatory error without the env variable).
- `spring.autoconfigure.exclude` removes
  `UserDetailsServiceAutoConfiguration`, so Spring Boot creates no default
  in-memory user and logs no generated password.

## 5. Backend Implementation

### Dependencies and configuration

- `backend/pom.xml`: added `spring-boot-starter-security`, `jjwt-api`
  (`0.12.6`), runtime `jjwt-impl`/`jjwt-jackson`, test-scope
  `spring-security-test`, and the Surefire test-only JWT key.
- `application.properties`: JWT settings, auth comments, the
  `UserDetailsServiceAutoConfiguration` exclusion.
- `JwtProperties` (`polyglotmesh.jwt.*`): secret, expiration default `1h`,
  issuer default `polyglotmesh`; `secretBytes()` reads UTF-8 bytes.
- `PolyglotMeshApplication`: registers `JwtProperties`.
- `WebConfig`: CORS `allowCredentials(true)` with exact configured origins
  (`http://localhost:5173`, `http://127.0.0.1:5173`), methods GET/POST/OPTIONS,
  headers `Content-Type`/`Authorization`, exposed `X-Request-Id`.

### Endpoints

| Method | Path | Auth | Success | Errors |
|---|---|---|---|---|
| POST | `/api/auth/register` | Public | `201` + body/cookie | `400` validation/unknown field/>72-byte password, `409` duplicate, `413` oversized body |
| POST | `/api/auth/login` | Public | `200` + body/cookie | `400` malformed/missing, `401` invalid credentials, `413` oversized body |
| POST | `/api/auth/logout` | Public | `204` + expired cookie | — |
| GET | `/api/auth/me` | Required | `200 {id, email}` | `401` without valid token |
| POST | `/api/execute` | Required | `200` execution response | `401` without valid token; existing `400/405/413/415/429/500/501` preserved |

### Validation and error mapping

- `RegisterRequest`: trims email, `@NotBlank`, `@Email`, `@Size(max=254)`;
  password `@NotBlank`, `@Size(min=8, max=72)`,
  `@Pattern("^(?=.*[A-Za-z])(?=.*\\d).+$")`.
- `LoginRequest`: non-blank email ≤254 chars and password ≤72 chars.
- `AuthService` rejects passwords over 72 UTF-8 bytes on registration and refuses
  to match over-long passwords on login (BCrypt would silently truncate).
- `GlobalExceptionHandler` maps `DuplicateAccountException` → `409`,
  `InvalidCredentialsException`/`AuthenticationRequiredException` → `401`,
  `InvalidAccountDetailsException` → `400`; unknown JSON fields still fail with
  `400` due to `fail-on-unknown-properties`.
- `RestAuthenticationEntryPoint` returns `401`
  `"Authentication required."`; `RestAccessDeniedHandler` returns `403` JSON for
  future role rules.

### OpenAPI

- `OpenApiConfig` declares the HTTP bearer (`bearerAuth`, JWT) security scheme.
- `ExecutionController` documents `@SecurityRequirement(name = "bearerAuth")`
  and a `401` `ApiError` response (plus the existing statuses).
- `AuthController` documents all four auth operations; `/me` carries the security
  requirement and `401`.

## 6. Frontend Implementation

- **Routes (`App.tsx`, `main.tsx`):** `/login` and `/register` are public;
  `/workspace` is nested under `RequireAuth`; `AuthProvider` wraps the app inside
  `BrowserRouter`.
- **Auth pages:** `LoginPage` and `RegisterPage` use shared `AuthCard`/`AuthField`
  components styled with the existing dark surface tokens. Registration asks for
  email, password and confirmation. Errors are shown per field with
  `aria-invalid`/`aria-describedby`; backend errors (duplicate email, wrong
  credentials, unreachable service, timeout) are shown in an alert.
- **Validation (`lib/authValidation.ts`):** mirrors backend rules — valid email
  ≤254 chars; password 8–72 characters and ≤72 UTF-8 bytes with a letter and a
  digit; confirmation match.
- **Auth API (`services/authApi.ts`):** `register`, `login`, `logout`,
  `getCurrentUser`; all calls use `credentials: 'include'`, a 15-second abort
  timeout, uniform `ApiError` parsing and `AuthApiError(status, body)`. The
  login/register parser keeps only `{id, email}` and drops `token` — the browser
  relies on the HttpOnly cookie.
- **Session state (`context/AuthProvider.tsx`, `context/authContext.ts`):**
  status `loading | authenticated | anonymous`, current `user`, `sessionExpired`,
  `login`, `register`, `signOut`, `expireSession`. Restores session from
  `/api/auth/me` with an abort on unmount. Sign-out calls the API first; if it
  fails, the error is shown and the session is kept.
- **Route guard (`components/auth/RequireAuth.tsx`):** shows a status spinner
  while checking; redirects anonymous users to `/login` with the original
  location, returned after sign-in via safe internal-path validation
  (`lib/authRedirect.ts`, which rejects protocol-relative URLs such as
  `//evil.example`).
- **Header (`SiteHeader.tsx`):** shows the signed-in email and **Sign out**, or
  **Sign in** when anonymous; handles signing-out state and failure message;
  keeps narrow-screen layout compact. The Home nav link is hidden below `sm`
  because the brand mark already links home.
- **Workspace (`WorkspacePage.tsx`, `OutputPanel.tsx`, `executionApi.ts`):**
  `executeCode` adds `credentials: 'include'`; a `401` expires the session and
  redirects to sign-in; output hints cover `401` and `403`. Monaco and all
  previous workspace behaviour are unchanged.
- **No web-storage credentials:** neither `localStorage` nor `sessionStorage` is
  used for auth; the jsdom page tests stub real in-memory storages and assert
  they stay empty.
- **Dev dependencies:** added `jsdom`, `@testing-library/react`,
  `@testing-library/dom`; `vitest.config.ts` includes `.test.{ts,tsx}`.

## 7. Authorization Policy and Existing Controls

**Public:** `GET /api/health`, `GET /api/languages`, `POST /api/auth/register`,
`POST /api/auth/login`, `POST /api/auth/logout`, `/actuator/**`,
`/v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`, all `OPTIONS`
preflights, and non-API paths. Any other path is permitted at the security layer
so Spring MVC returns its normal `404` for unknown `/api/...` paths instead of a
misleading `401`.

**Protected:** `POST /api/execute` and `GET /api/auth/me` require a valid JWT.

**Preserved controls**

- 1 MiB body cap before Jackson parsing, now on `POST /api/execute`,
  `/api/auth/register`, `/api/auth/login` and `/api/auth/logout`. Path matching
  ignores context path, matrix parameters (`;...`) and a trailing slash. The
  early `413` response emits the same CORS headers (`Access-Control-Allow-Origin`,
  `Access-Control-Allow-Credentials`) as normal responses.
- Field limits: language ≤32 chars, code ≤100,000 chars, input ≤10,000 chars;
  unknown JSON fields rejected.
- Execution limits: 100,000-character output cap, 5 s guest timeout (60 s setup),
  20 s compile budget, 10 s Java/native run budget, 4 concurrent slots, 60
  requests/minute per remote address, `429` with `Retry-After`, `501` for
  unavailable languages (Ruby, and Rust/Go/R on this host), sanitised `500`.
- Response headers `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`,
  `X-Request-Id` correlation; structured logs omit source/stdin/stdout/stderr and
  now also omit passwords and tokens.
- CSRF is disabled deliberately: the API is stateless and the cookie is
  `SameSite=Lax`, so browsers do not attach it to cross-site POST/PUT requests.
  This assumption and its limits are documented in `docs/SECURITY.md`.

## 8. Process Isolation Audit and Cleanup Hardening

The audit re-checked how each runtime is isolated and did not change the overall
architecture:

| Runtime | Isolation found | Day 29 change |
|---|---|---|
| JavaScript (GraalJS), Python (GraalPy) | Fresh in-process GraalVM context with `allowAllAccess(false)`, `HostAccess.NONE`, no IO/process/thread/native/env access; GraalPy environment maps cleared; 5 s guest budget; contexts closed on timeout. | None (still in-process; reasonably restricted but not a hardened boundary). |
| Java | In-process JDK compile (20 s budget); child JVM with `-Xmx128m`, private `java.io.tmpdir`, cleared env (only `TEMP`/`TMP`), piped stdin/stdout/stderr caps, 10 s run budget. | Timeout/shutdown uses `ProcessTree.destroyForcibly`. |
| Native (C, C++, Rust, Go, R) | Toolchain discovered and verified; compile/run in private temp dirs with cleared env and compiler dir on `PATH`; 20 s compile, 10 s run. | Timeout uses `ProcessTree.destroyForcibly`; locator probes also clean up via `ProcessTree`. |

`ProcessTree` snapshots `Process.descendants()` before killing the parent, then
sweeps survivors; it is integrated into `JavaExecutionSandbox`,
`NativeExecutionSandbox` and `NativeCompilerLocator`. Direct
`destroyForcibly()` calls now live only inside `ProcessTree`.

**Honest limits:** `ProcessBuilder` and child processes are not a sandbox. Java
and native code can still read/write files and open sockets as the backend user;
native memory is not capped; a descendant that detaches or is re-parented during
the snapshot can escape the best-effort tree kill. Authoritative isolation still
requires containers/VMs/gVisor plus Windows Job Objects or Linux cgroups/PID
namespaces. These points are recorded in `docs/SECURITY.md` and the READMEs.

## 9. Test Coverage and Verification Results

### Backend tests

Final `mvn -o test` on the committed source in `backend/`:

- **Result:** `270 tests, 0 failures, 0 errors, 15 skipped`, `BUILD SUCCESS`
  (6 min 38 s).
- **Skipped tests:** environment-dependent Rust, Go, R and native-locator probes
  (4 Go + 4 R + 4 Rust + 3 locator) that skip honestly when a toolchain is
  absent on this host; Ruby is not implemented (`501`).
- **Flake note:** a first full run under heavy external system load hit seven
  timing-sensitive Java/native compile-budget failures. All seven passed on a
  targeted rerun, the one real defect (an over-strict CORS assertion that
  expected the credentials header to be absent rather than `false`) was fixed,
  and the final clean full run passed 270/270.

New/updated Day 29 coverage:

| Test class | Coverage |
|---|---|
| `JwtServiceTest` (8) | Claims (`sub`, `uid`, `iss`, expiry), wrong-key/tampered/malformed tokens, expiry, foreign issuer, fail-fast for missing/short secrets. |
| `AuthServiceTest` (6) | BCrypt hash and no plaintext retention, email normalisation, duplicate rejection, generic wrong-password/unknown-email failure, >72-byte password rejection, token lifetime. |
| `AuthIntegrationTest` (15) | Register `201` + cookie flags + no secrets in body, `409` duplicate, `400` invalid email/weak password/unknown field, oversized auth body `413`, CORS credentials, generic `401` login, `/api/execute` `401`/`200` with cookie and Bearer, `/api/auth/me`, tampered/expired/foreign/unknown-user tokens, logout `204 Max-Age=0`, public endpoints and unknown path `404`, no default `UserDetailsService` bean. |
| `ProcessTreeTest` (2) | Spawned descendant tree is snapshot/killed on Windows; already-exited process tolerated. |
| `AuthenticatedApiTestSupport` | Shared base for 14 existing integration suites: registers/logs in through public endpoints, attaches the bearer token, restores previous interceptors after each test. |
| `RequestSizeLimitFilterTest` (5) | Early `413` with CORS credentials, oversized auth body rejected before parsing, unguarded paths unaffected. |
| `CorsConfigurationTest` (4) | Allowed origin, preflight, and `Access-Control-Allow-Credentials` assertions for allowed/rejected origins. |
| `ApiDocumentationIntegrationTest` (14) | Auth paths, bearer security scheme, `401` on execute, documented auth responses. |

`ExecutionControllerTest` and `HealthControllerTest` `@WebMvcTest` slices exclude
only `SecurityAutoConfiguration`/`SecurityFilterAutoConfiguration` so the body
guard and security headers still run while controller slices stay isolated.

### Live backend verification

The packaged jar was started with a temporary random signing secret; all checks
used `curl.exe` against `http://localhost:8080`.

| Check | Result |
|---|---|
| `POST /api/execute` without auth | `401 Authentication required.` |
| Register with allowed origin | `201`, `Set-Cookie` has `HttpOnly`, `SameSite=Lax`, `Path=/`, `Max-Age=3600`; CORS origin echoed with `Access-Control-Allow-Credentials: true`; no password/hash in body |
| Duplicate registration | `409 An account with this email already exists.` |
| Invalid email / weak password | `400` |
| Wrong password / unknown email | identical generic `401` |
| Login with whitespace/uppercase email | `200`, account normalised |
| `/api/auth/me` with cookie / without auth | `200` / `401` |
| Execute with cookie / with Bearer | `200` with expected output |
| Tampered Bearer token | `401` |
| CORS preflight | `200` with allowed origin/methods and credentials |
| Oversized execute (1.1 MB) | `413` with `1048576-byte limit` and credentials CORS headers |
| Oversized register body | `413` |
| Logout | `204` with expired `HttpOnly` cookie (`Max-Age=0`); browser cookie then gets `401` on `/api/auth/me` |
| Public languages / unknown API path | `200` / `404` |
| Log hygiene | Secret, password, full token and token signature absent; startup succeeded; no generated default security password |
| Fail-fast startup | Without `POLYGLOTMESH_JWT_SECRET`, the jar exits with code 1 and `IllegalStateException: polyglotmesh.jwt.secret is missing or too short...` |

**Total: 25/25 functional checks passed** plus all log-hygiene checks. Server
stopped and no `java` process or listener on port 8080 remained afterwards.

### Frontend tests and build

- `npm test`: **6 test files passed, 56 tests passed** (previously 18 tests).
  New files: `lib/authValidation.test.ts`, `lib/authRedirect.test.ts`,
  `services/authApi.test.ts` (mocked `fetch`) and `pages/AuthPages.test.tsx`
  (jsdom + Testing Library; validation, login/register API calls and cookie
  credentials, route guard redirect-back, sign-out, logout failure, session
  expiry, storage stays empty).
- `npm run lint`: `oxlint` exited 0 with no findings.
- `npm run build`: `tsc -b` + Vite build succeeded (bundle written to `dist/`).

## 10. Files Created/Modified

### Backend production – created

- `config/JwtProperties.java`, `config/SecurityConfig.java`
- `controller/AuthController.java`
- `dto/AuthResponse.java`, `dto/LoginRequest.java`, `dto/RegisterRequest.java`,
  `dto/UserResponse.java`
- `exception/AuthenticationRequiredException.java`,
  `exception/DuplicateAccountException.java`,
  `exception/InvalidAccountDetailsException.java`,
  `exception/InvalidCredentialsException.java`
- `model/UserAccount.java`
- `runtime/ProcessTree.java`
- `security/AuthCookies.java`, `security/JwtAuthenticationFilter.java`,
  `security/RestAccessDeniedHandler.java`,
  `security/RestAuthenticationEntryPoint.java`
- `service/AuthService.java`, `service/JwtService.java`, `service/UserStore.java`

### Backend production – modified

- `pom.xml`, `src/main/resources/application.properties`
- `PolyglotMeshApplication.java`, `config/OpenApiConfig.java`,
  `config/WebConfig.java`, `controller/ExecutionController.java`,
  `exception/GlobalExceptionHandler.java`
- `runtime/JavaExecutionSandbox.java`, `runtime/NativeCompilerLocator.java`,
  `runtime/NativeExecutionSandbox.java`
- `security/RequestSizeLimitFilter.java`

### Backend tests – created

- `security/AuthIntegrationTest.java`, `service/AuthServiceTest.java`,
  `service/JwtServiceTest.java`, `runtime/ProcessTreeTest.java`,
  `support/AuthenticatedApiTestSupport.java`

### Backend tests – modified

- `config/CorsConfigurationTest.java`, `controller/ExecutionControllerTest.java`,
  `controller/HealthControllerTest.java`,
  `documentation/ApiDocumentationIntegrationTest.java`,
  `security/RequestSizeLimitFilterTest.java`
- `execution/ExecutionAdmissionAndConcurrencyIntegrationTest.java`,
  `execution/ExecutionDiagnosticsIntegrationTest.java`,
  `execution/ExecutionEngineBehaviourIntegrationTest.java`,
  `execution/ExecutionTimeoutIntegrationTest.java`,
  `execution/GoExecutionIntegrationTest.java`,
  `execution/JavaExecutionIntegrationTest.java`,
  `execution/JavaScriptExecutionIntegrationTest.java`,
  `execution/LanguageAvailabilityContractIntegrationTest.java`,
  `execution/NativeExecutionIntegrationTest.java`,
  `execution/PythonExecutionIntegrationTest.java`,
  `execution/RExecutionIntegrationTest.java`,
  `execution/RustExecutionIntegrationTest.java`,
  `observability/ObservabilityIntegrationTest.java`

### Frontend – created

- `components/auth/AuthCard.tsx`, `components/auth/AuthField.tsx`,
  `components/auth/RequireAuth.tsx`
- `context/AuthProvider.tsx`, `context/authContext.ts`
- `lib/authRedirect.ts`, `lib/authRedirect.test.ts`,
  `lib/authValidation.ts`, `lib/authValidation.test.ts`
- `pages/LoginPage.tsx`, `pages/RegisterPage.tsx`, `pages/AuthPages.test.tsx`
- `services/authApi.ts`, `services/authApi.test.ts`, `types/auth.ts`

### Frontend – modified

- `package.json`, `package-lock.json`, `vitest.config.ts`
- `App.tsx`, `main.tsx`, `components/layout/SiteHeader.tsx`,
  `components/workspace/OutputPanel.tsx`, `pages/WorkspacePage.tsx`,
  `services/executionApi.ts`

### Documentation – created/modified

- Created: `docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md` (this report).
- Modified: `README.md`, `backend/README.md`, `frontend/README.md`,
  `docs/SECURITY.md`, `docs/DEVELOPMENT_SETUP.md`.

No database migration, generated artifact or secret is included.

## 11. Known Limitations and Residual Risks

1. **In-memory accounts.** `UserStore` is process-local; accounts disappear on
   restart and are not shared across instances. There is no database and no
   migration.
2. **Stateless tokens, no revocation/refresh.** Logout clears the cookie only; a
   copied token stays valid until expiry (default 1 h). No refresh token,
   password reset, email verification or server-side session list. Rotating
   `POLYGLOTMESH_JWT_SECRET` invalidates all tokens.
3. **Account enumeration via registration.** Duplicate registration returns
   `409`, revealing whether an email exists. Login responses are generic and
   timing-equalised, but registration is intentionally explicit.
4. **No dedicated login brute-force throttle.** Registration/login are covered by
   the body-size guard but have no per-account login rate limit; execution quota
   remains per remote address, not per account.
5. **CSRF/cookie deployment assumptions.** CSRF protection is disabled in favour
   of stateless `SameSite=Lax`; accepting cookies cross-site would need CSRF
   tokens. `Secure` is set only when the request is HTTPS, so a TLS-terminating
   proxy must be configured deliberately.
6. **Process isolation is still not a sandbox.** Best-effort process-tree cleanup
   does not stop detach/re-parent races; Java and native code can still access
   files and network as the backend user; native memory is uncapped.
7. **In-process GraalVM contexts.** Reasonably restricted but inside the backend
   JVM; cold GraalPy start can take tens of seconds.
8. **In-memory rate limit/concurrency.** Reset on restart, per process only.
9. **Swagger UI, actuator metrics and public health/languages remain exposed**
   on the development configuration; restrict them at the edge for production.
10. **Browser-local history is not per account.** Execution history stored in the
    browser is shared by accounts using that browser profile and still stores
    full source/stdin.
11. **Frontend verification scope.** Auth UI is verified with Vitest + jsdom and
    Testing Library and against the live API with curl; no automated real-browser
    E2E run was added. Monaco behaviour is unchanged and covered by the existing
    tests/build.

## 12. Documentation and Setup Changes

- `README.md`: updated project status, stack, backend run instructions with
  `POLYGLOTMESH_JWT_SECRET`, frontend register/sign-in note, Day 29 roadmap row,
  and links to this report and `docs/SECURITY.md`.
- `backend/README.md`: updated intro, stack, mandatory secret in Run, endpoint
  table with auth column and status codes, OpenAPI security documentation,
  security controls and auth details, architecture diagram, configuration table,
  tests table and limitations (accounts/token/cookie/process-tree).
- `frontend/README.md`: route table with `/login` and `/register`, protected
  `/workspace`, Authentication section, execution API credentials/401 handling,
  history wording, status and error hints including `401`/`403`.
- `docs/SECURITY.md`: Day 29 status, auth/authorization/password/cookie/CSRF
  controls, process-tree best-effort notes, live verification results, residual
  risks and pre-exposure recommendations, reproduction commands with a secret
  and authenticated execution, and references to this report.
- `docs/DEVELOPMENT_SETUP.md`: issue #7 documenting `POLYGLOTMESH_JWT_SECRET`
  (no default, set per process, never commit) and a non-printing check command.
- Stale "no authentication" statements were searched and updated where they
  described current behaviour.

### How to run

```powershell
# Backend: generate and set a secret (at least 32 bytes) for each process
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"
cd backend
mvn spring-boot:run          # or run target/polyglotmesh-backend-0.0.1-SNAPSHOT.jar

# Frontend
cd frontend
npm install
npm run dev                  # http://localhost:5173 -> /register or /login
```

Automated backend tests need no environment variable: Surefire supplies the
test-only key. `mvn test` must be run with the project's JDK 21/Maven offline
setup as documented in `docs/DEVELOPMENT_SETUP.md`.

## 13. Conclusion and Day 30 Readiness

Day 29 is complete: the execution API and current-account endpoint require a
valid JWT, accounts can register/log in/log out through the backend and the React
UI, passwords are BCrypt-hashed, the signing key has no default, the browser
session uses an HttpOnly `SameSite=Lax` cookie, and timeouts make a best-effort
attempt to terminate the spawned process tree. All backend and frontend test
suites, lint, build and live auth probes passed on the final source.

The remaining gaps are explicit and documented: in-memory accounts, stateless
tokens without revocation, no login throttling, no CSRF tokens under the
SameSite deployment assumption, and no OS-level execution sandbox. These are
listed as limitations and pre-exposure recommendations rather than claimed as
solved.

**Day 30 (Complete IDE Functionality) has not been started.** Work stops here
pending approval.
