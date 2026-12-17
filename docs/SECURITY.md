# Security Model and Limitations

Date: 17 December 2026 (Day 31 deployment and integration notes added; authentication
updated Day 29, saved programs added Day 30); execution model verified for Day 28
against the running backend on Windows 11.
Applies to: `POST /api/execute`, the authentication and saved-program endpoints,
the GraalVM sandboxes, the Java child JVM and the native execution sandbox.

## 1. Summary

PolyglotMesh is an online compiler. Since Day 29 the execution endpoint requires an
authenticated account, but any registered account can submit source code and standard
input that runs on the backend host. The code is untrusted.

The application has **two different levels of isolation**:

| Runtime | Isolation | Suitable for untrusted public input? |
|---|---|---|
| JavaScript (GraalJS), Python (GraalPy) | In-process GraalVM context with host, IO, process, thread, native and environment access denied | Reasonably restricted, but still inside the backend JVM |
| Java | Compiled in-process, executed in a separate child JVM with a heap cap, private directory and cleared environment | **No** - process isolation only |
| C, C++, Rust, Go, R | Separate child process (compiler, then executable; `Rscript` for R) with a private directory and cleared environment | **No** - process isolation only |

The native and child-JVM paths are **not security sandboxes**. They can read and
write files and open network connections as the backend user. This is stated in
the backend README and confirmed by live probes below. The application limits
protect availability and the API contract; they do not create an operating-system
boundary.

## 2. What is enforced

### API boundary

| Control | Behaviour |
|---|---|
| Authentication | `POST /api/execute`, `GET /api/auth/me` and every `/api/programs` endpoint require a valid JWT (HttpOnly session cookie or `Authorization: Bearer`). Registration, login, logout, health and language discovery stay public. API docs are public in the development configuration and disabled by the `prod` profile. Missing/invalid/expired tokens return `401` with the uniform `ApiError` body; invalid tokens do not affect public endpoints. |
| Authorization | The JWT filter accepts a token only when its HS256 signature, `iss=polyglotmesh` and expiry verify **and** the account named by `sub` still exists in `UserStore` with the matching `uid` claim. There are no roles beyond `ROLE_USER`; a `403` JSON handler is ready for future role rules. Saved programs are scoped to the authenticated account's UUID; foreign, missing and malformed ids return the same `404 Program not found.` (see Day 30 report). |
| Passwords | BCrypt cost 10 hashes only; plaintext is never stored or logged. Unknown emails still run a dummy BCrypt comparison and wrong-password/unknown-email responses are identical (`401 Invalid email or password.`). Passwords must be 8–72 characters with a letter and a digit; >72 UTF-8 bytes are rejected rather than truncated. |
| Signing key | `POLYGLOTMESH_JWT_SECRET` is mandatory and must be at least 32 bytes; startup fails otherwise. There is no fallback or committed production key (the test-only key lives in Maven Surefire configuration). |
| Session cookie | `polyglotmesh_token` is `HttpOnly`, `SameSite=Lax`, `Path=/`, `Max-Age=3600` and `Secure` when the request is HTTPS (including through the trusted proxy in the `prod` profile). CORS allows credentials only for the configured exact origins. CSRF is disabled in favour of stateless `SameSite=Lax` (see residual risks). |
| Request body size | `RequestSizeLimitFilter` reads at most `max-request-bytes + 1` (default 1 MiB) and returns `413` before Jackson parses the body for `POST /api/execute`, the auth POST endpoints and program create/update/duplicate writes. The early `413` echoes CORS headers, including `Access-Control-Allow-Credentials`, only for allowed origins. |
| Saved-program storage | Authenticated `/api/programs` CRUD/list/duplicate requests validate title, description, language and source code, reject unknown JSON fields and store rows through parameterized Spring JDBC in file-backed H2 keyed by the authenticated account UUID. Source code is persisted and is not encrypted by the application; protect the database/volume. |
| JSON contract | Unknown fields, malformed JSON and a missing content type are rejected with `400`/`415`. Only `language`, `code` and `input` are accepted. |
| Field limits | `language` up to 32 characters, `code` up to 100,000, `input` up to 10,000. Blank `language`/`code` is rejected. |
| Language validation | Unknown ids return `400`; a registered language without a working runtime returns `501` and never a fabricated result. |
| Rate limit | 60 requests per client per fixed one-minute window (in-memory). Excess requests return `429` with `Retry-After: 60`. |
| Concurrency | Four execution slots. A request that cannot acquire a slot within 2 s returns `429` ("service is busy") with `Retry-After: 1`. |
| Error disclosure | One `ApiError` shape for request-level failures. `500` hides stack traces and exception internals; log output stays server-side. |
| CORS | Only configured exact origins (`polyglotmesh.cors.allowed-origins`, default Vite dev origins, override with `POLYGLOTMESH_CORS_ALLOWED_ORIGINS`) are echoed. Allowed methods are `GET`, `POST`, `PUT`, `DELETE` and `OPTIONS` so browser program management works; `PATCH` and unknown origins are rejected. The early `413` path applies the same allowlist. |
| Response headers | `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`, and a request correlation id. |

Rate limiting and concurrency are per process. Behind a proxy or with multiple
instances they must be enforced at the edge or in a shared store, and the client
key should come from a verified identity rather than the remote address.

### GraalVM context (JavaScript and Python)

Each request gets a fresh `Context` built with:

- `allowAllAccess(false)`
- `HostAccess.NONE`, host class lookup and host class loading disabled
- `IOAccess.NONE`
- thread, process and native access disabled
- `EnvironmentAccess.NONE`
- a per-request output/error stream with character caps

For GraalPy the Python-visible `os.environ`, `os.environb`, `posix.environ` and
`nt.environ` copies are cleared before guest code runs, because the posix backend
can read the host environment independently of `EnvironmentAccess.NONE`.

Guest execution has a 5 s wall-clock budget; setup (first context creation) has a
60 s budget and does not count against the program. Timed-out contexts are closed
with cancellation. Contexts are isolated from each other, so globals do not leak
between requests.

Live checks:

| Probe | Result |
|---|---|
| Python `len(os.environ)` | `0` |
| Python `open("C:/Windows/win.ini")` | `PermissionError` (blocked) |

### Java child JVM

Compilation uses the in-process JDK compiler on a bounded daemon pool with a 20 s
compile budget. Execution starts a child JVM with:

- `-Xmx128m` and Serial GC
- a private working directory as `java.io.tmpdir`
- a cleared environment containing only `TEMP` and `TMP`
- stdin piped from the request and stdout/stderr captured with caps
- a 10 s execution budget and forced termination on timeout

Live checks:

| Probe | Result |
|---|---|
| `System.getenv().size()` inside the child | `3` (no backend secrets; the JDK adds one variable) |
| `new FileInputStream("C:/Windows/win.ini")` | **readable** |

The child can also write files, open sockets and start its own child processes.
On timeout and shutdown, `ProcessTree.destroyForcibly` snapshots the child's known
descendants before killing the parent and then sweeps survivors. This is best-effort:
a descendant that detaches or is re-parented during the snapshot can still escape,
and the tree is still not an OS boundary.

### Native execution (C, C++, Rust, Go, R)

Each request gets a private temporary directory. Compilation uses the verified
toolchain with a cleared environment, `TEMP`/`TMP`/`HOME` pointed at the private
directory, the compiler directory first on `PATH` (needed for MinGW `cc1.exe`
DLLs), and a 20 s compile budget. The resulting program runs with a 10 s budget,
captured stdout/stderr and a cleared environment. Timeouts terminate the process
tree via `ProcessTree.destroyForcibly` (best-effort snapshot and sweep, as above).

Live checks:

| Probe | Result |
|---|---|
| C `getenv("USERNAME")` | `absent` (environment cleared) |
| C `fopen("C:\\Windows\\win.ini")` | **readable** |

Native programs can read and write any file the backend account can access, open
network connections and start processes. Memory use is not capped, and process-tree
termination is best-effort rather than guaranteed. Compilation itself runs
as the backend user, so a hostile or compromised toolchain on `PATH` is outside the
trust boundary.

### Cleanup and logging

- Per-request directories are deleted after the response. A timed-out compile
  defers deletion by 30 s so the compiler is not left writing into a removed
  directory.
- Directories older than one hour are swept at startup.
- Day 28 checks after the execution matrix found no `polyglotmesh-*` temporary
  directories and no compiler/child processes left behind.
- Execution telemetry records language, status and duration. Source code,
  standard input, stdout and stderr are not written to the application log.
- JWTs and passwords are never logged; invalid tokens produce only a debug-level
  message without the token value. Accounts are held in memory only.
- Saved programs (title, description, language, source code, owner UUID and
  timestamps) are stored server-side in H2 for the authenticated account.
  Execution results, standard input and stdout/stderr are not stored server-side;
  the execution history lives only in the browser's local storage and is not
  isolated per account.

## 3. Live verification results

| Check | Result |
|---|---|
| Oversized body (1.1 MB) | HTTP `413` with `ApiError`, confirmed with `curl` (PowerShell/.NET loses the body on the early response) |
| Output cap | 200,000 characters requested, response truncated to 100,019 including `[output truncated]` |
| Rate limit | Requests 1-60 succeeded; request 61 returned `429` with `Retry-After: 60` |
| Concurrency | 8 simultaneous infinite loops: 4 returned `200/TIMEOUT`, 4 returned `429` "service is busy" |
| Invalid language | HTTP `400`, no executor reached |
| Unavailable languages | Ruby, Rust, Go and R each returned `501`, no `success`/`output` |
| Temporary directories | None left behind |
| Stray processes | None (only the backend JVM while it was running) |

### Day 29 authentication live checks

Run on 16 December 2026 against the packaged jar with a temporary signing secret
via `curl.exe`; **25/25 functional checks passed** plus log-hygiene checks.

| Check | Result |
|---|---|
| `POST /api/execute` without authentication | `401 Authentication required.` |
| `POST /api/auth/register` from the allowed Vite origin | `201`; `Set-Cookie` contains `HttpOnly`, `SameSite=Lax`, `Path=/`, `Max-Age=3600`; exact origin + `Access-Control-Allow-Credentials: true`; no password/hash fields in body |
| Duplicate registration | `409 An account with this email already exists.` |
| Invalid email / weak password | `400` |
| Wrong password / unknown email | identical generic `401 Invalid email or password.` |
| Login with whitespace/uppercase email | `200`, normalised email in response |
| `GET /api/auth/me` with cookie / without auth | `200` / `401` |
| `POST /api/execute` with cookie / with Bearer | `200` with expected output |
| Tampered Bearer token | `401` |
| CORS preflight | `200` with allowed origin/methods and credentials |
| Oversized execute / register bodies (1.1 MB) | `413`; execute response keeps credentials CORS headers |
| `POST /api/auth/logout` | `204` with `HttpOnly`, `Max-Age=0`; cleared browser cookie then gets `401` on `/api/auth/me` |
| Public languages / unknown API path | `200` / `404` |
| Application logs | Startup succeeded; signing secret, password, full token and token signature absent; no generated default security password |
| Startup without `POLYGLOTMESH_JWT_SECRET` | exits with code 1: `polyglotmesh.jwt.secret is missing or too short...` |

No `java` process or listener on port 8080 remained after the run.

### Day 31 production-profile and integration live checks

Run on 17 December 2026 against the packaged jar with `SPRING_PROFILES_ACTIVE=prod`,
a temporary signing secret, a temporary file-backed H2 database, port 18080 and an
env-supplied CORS origin list; **46/46 checks passed**.

| Check | Result |
|---|---|
| Production surface | `/actuator/health` and `/actuator/info` `200`; `/actuator/metrics`, `/v3/api-docs`, `/swagger-ui.html` and `/swagger-ui/index.html` `404` |
| CORS methods | `PUT`/`DELETE` program preflights `200` with exact origin, credentials, `GET`/`POST`/`PUT`/`DELETE`/`OPTIONS` and `content-type`; `PATCH` and unknown origins `403` without `Access-Control-Allow-Origin` |
| CORS origin configuration | A custom origin supplied through `POLYGLOTMESH_CORS_ALLOWED_ORIGINS` was echoed |
| Forwarded HTTPS | Registration with `X-Forwarded-Proto: https` issued an `HttpOnly; SameSite=Lax; Path=/; Max-Age=3600; Secure` cookie |
| Full journey | Cookie session restore, save, list, update with refreshed `updatedAt`, execution of the saved code, duplicate, delete, refreshed list, logout cookie clearing, anonymous `401` |
| Early size limit | Oversized execute body `413` with allowed-origin and credentials CORS headers |
| Log and cleanup | No secret/password/token or `ERROR`/`WARN` lines; port released, no leftover backend process and temporary database/logs removed |

The test-only authentication flows and the broader execution/security checks remain
covered by the full backend suite (293 tests, 15 deliberate skips).

## 4. Residual risks

1. **No OS/container boundary.** A determined native or child-JVM program can
   read files, exfiltrate data over the network, mine cryptocurrency or spawn
   processes as the backend user. The host account is the effective boundary.
2. **Process-tree termination is best-effort.** `ProcessTree` snapshots and kills
   known descendants, but a guest that detaches a child, races the snapshot or
   is re-parented can still leave processes running. Job Objects / cgroups remain
   the authoritative fix.
3. **No memory/CPU quota for native code.** A native program can allocate memory
   until the host or container limit is reached; only wall-clock time is bounded.
   GraalVM work also runs in the backend JVM; a memory-hungry guest affects the
   whole process.
4. **Cold-start resource spike.** The first GraalPy context can take tens of
   seconds and is not charged to the program budget.
5. **Stateless auth, in-memory accounts.** Accounts live in a process-local map:
   they disappear on restart and are not shared across instances. Saved-program
   rows persist in H2, but after a restart old rows are not reachable once their
   account UUID is gone. There is no refresh token, revocation list or
   password-reset flow; logout clears the cookie but a copied token stays valid
   until it expires (default 1 h). Registration returns `409` for an existing
   email, which reveals account existence, and login has no dedicated
   brute-force throttle. The execution quota is keyed by remote address, not
   account identity; forwarded headers are not used for quota.
6. **In-memory admission control.** Quotas reset on restart and are not shared
   between instances.
7. **Toolchain trust.** The locator verifies that a configured toolchain can
   compile and run a trivial program, not that the toolchain itself is
   trustworthy. Controlling `PATH` or the configured path means controlling
   execution.
8. **GraalVM is not a hardened security boundary.** The context restrictions are
   strong for the supported languages but remain in-process and depend on the
   engine implementation.
9. **Development exposes docs and metrics.** Swagger UI, OpenAPI and aggregate
   metrics are exposed on the development configuration. The `prod` profile
   disables OpenAPI/Swagger UI and limits actuator exposure to `health,info`; the
   supplied nginx config exposes only `/actuator/health` publicly. Secure those
   paths at the edge too if using a different proxy.
10. **Cookie and CSRF assumptions.** CSRF protection is disabled because the API is
    stateless and the cookie is `SameSite=Lax`; accepting cookies cross-site would
    require CSRF tokens. `Secure` is set when the request is HTTPS. The `prod`
    profile trusts `X-Forwarded-Proto` because it must run behind a private,
    trusted reverse proxy; never publish that profile's backend port directly.
    No `Secure` flag is forced over plain HTTP (needed for localhost development).

## 5. Recommendations before public exposure

1. Run executions inside a disposable container, VM, gVisor or similar boundary
   with a read-only filesystem, no network, a non-root user, seccomp/AppArmor and
   cgroup limits for CPU, memory and process count.
2. Move accounts to a durable store, add per-account execution quotas, login
   throttling, token revocation/rotation and password-reset/verification flows;
   do not trust `remoteAddr` behind a proxy without a verified forwarding policy.
3. Kill process trees authoritatively (Windows Job Objects, Linux cgroups/PID
   namespaces) rather than relying on the best-effort `ProcessTree` sweep.
4. Keep the execution account unprivileged and never mount credentials or the
   repository into its filesystem.
5. Warm GraalPy at startup or run it in a worker with a memory ceiling.
6. Use the `prod` profile (or an equivalent edge policy) to disable Swagger UI,
   OpenAPI and metadata/metrics actuator paths; expose only a health probe and
   run the backend behind a trusted reverse proxy as described in
   [`DEPLOYMENT.md`](DEPLOYMENT.md).
7. Treat the application-level limits as defence in depth, not as the primary
   isolation mechanism.
8. Set `POLYGLOTMESH_JWT_SECRET` from a secret manager (at least 32 random bytes,
   never committed), rotate it to invalidate tokens, and keep it per deployment.

## 6. How to reproduce the security checks

```powershell
# Start the backend with a signing secret (at least 32 bytes; use a real random value)
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"
cd E:\PolyglotMesh\workspace\backend
& 'E:\Program Files\Java\bin\java.exe' -jar target\polyglotmesh-backend-0.0.1-SNAPSHOT.jar

# Register or log in; non-browser clients can send the returned token as a Bearer header
$session = Invoke-RestMethod 'http://localhost:8080/api/auth/login' -Method Post `
  -ContentType 'application/json' `
  -Body (@{ email='ada@example.com'; password='Correct-Horse-9' } | ConvertTo-Json)
$headers = @{ Authorization = "Bearer $($session.token)" }

# Python environment and file access (authenticated)
$body = @{ language='python'; code='import os`nprint(len(os.environ))`ntry:`n    open("C:/Windows/win.ini")`n    print("readable")`nexcept Exception as e:`n    print(type(e).__name__)'; input='' } | ConvertTo-Json
Invoke-RestMethod 'http://localhost:8080/api/execute' -Method Post -ContentType 'application/json' -Headers $headers -Body $body

# Rate limit and concurrency are covered by execution tests and manual probes
```

The authoritative automated coverage lives in
`backend/src/test/java/com/polyglotmesh/security/AuthIntegrationTest.java`,
`JwtServiceTest`, `AuthServiceTest`, `RequestSizeLimitFilterTest`, `ExecutionGateTest`,
the sandbox tests and the integration suites. See
[`DAY28_FINAL_VERIFICATION.md`](DAY28_FINAL_VERIFICATION.md) for the Day 28 execution
results, [`DAY_29_SECURITY_AUTHENTICATION_REPORT.md`](DAY_29_SECURITY_AUTHENTICATION_REPORT.md)
for authentication, [`DAY_30_PROGRAM_MANAGEMENT_REPORT.md`](DAY_30_PROGRAM_MANAGEMENT_REPORT.md)
for saved programs and [`DAY_31_FINAL_INTEGRATION_REPORT.md`](DAY_31_FINAL_INTEGRATION_REPORT.md)
for the final integration and deployment preparation results.
