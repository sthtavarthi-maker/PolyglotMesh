# PolyglotMesh Backend

Spring Boot service for PolyglotMesh, the GraalVM multi-language runtime sandbox.
Week 2 built the service incrementally; Week 3 hardens it. Day 15 added
defence-in-depth request validation: a byte-level body limit for `/api/execute`,
strict JSON that rejects unknown fields, explicit `allowAllAccess(false)` on
GraalVM contexts, and regression tests for the security boundary. Day 16 adds
bounded resource management: separate setup/execution/compile budgets, a fixed
sandbox worker pool, tracked-context shutdown and long-running-program tests.
Day 17 standardises execution diagnostics: stdout and stderr are separate, every
result carries a `status` classification, compiler diagnostics are preserved and
internal stack traces are never returned. Day 18 adds observability: every
request gets a correlation id, every completed execution is counted and timed by
language and outcome, and one structured log line records the outcome without
logging source code or standard input. Day 19 expands execution-engine
reliability coverage: ordinary language constructs, empty and multi-value
standard input, the complete unsupported-language matrix, API-level isolation,
controlled concurrency and end-to-end quota enforcement. JavaScript (GraalJS),
Python (GraalPy) and Java (JDK toolchain) execute for real, `GET /api/languages`
reports capabilities, the execution endpoint is protected by per-client rate
limits and bounded concurrency, and shutdown is graceful. Every other language
answers `501` until its adapter exists. Day 20 publishes an OpenAPI 3.1 document
and Swagger UI for the public API and adds a contract suite that checks the
document against the live responses. Day 25 adds real C and C++ execution: a
native compiler is discovered on `PATH` or in common install locations, verified
by compiling and linking a trivial program, and then used to compile each request
in a private directory and run the executable under an independent timeout.
Day 26 extends the same native layer to Rust and Go (compiled with `rustc` and
`go`) and R (interpreted by `Rscript`). Each language is available only when its
own toolchain passes a real compile or script check on the host. Day 27 verifies
the whole availability contract against the live API: a host-independent test
checks that every language reported available returns a normal execution result
and every unavailable language returns `501`, while the real-execution matrix and
toolchain audit document exactly which runtimes are installed. Day 28 is a
stabilization pass: the full execution matrix (55/55 real checks), request-contract
and security probes, cleanup and process-termination checks, and the complete
regression suite (237 tests, 15 deliberate skips) are recorded in
[`docs/DAY28_FINAL_VERIFICATION.md`](../docs/DAY28_FINAL_VERIFICATION.md). The
isolation model and its limits are documented in
[`docs/SECURITY.md`](../docs/SECURITY.md). No production code changed on Day 28.

Day 29 adds essential authentication and security hardening. Spring Security now protects the API
with stateless JWTs (HS256, jjwt 0.12.6) issued by `POST /api/auth/register` and
`POST /api/auth/login`. Passwords are hashed with BCrypt; the token is delivered as an HttpOnly,
`SameSite=Lax` cookie for browsers and also accepted as `Authorization: Bearer` for non-browser
clients. `POST /api/execute` and `GET /api/auth/me` require a valid token; health, language
discovery, auth entry points and API documentation stay public. Accounts live in an in-memory
store (Day 29 added no database; Day 30 adds durable program storage below). The signing key has
no default and must be supplied via
`POLYGLOTMESH_JWT_SECRET`. The timeout cleanup path now terminates the captured process tree on a
best-effort basis instead of only the direct child. The full results are in
[`docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md`](../docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md).

Day 30 adds account-scoped saved-program management. `POST /api/programs`,
`GET /api/programs`, `GET /api/programs/{id}`, `PUT /api/programs/{id}`,
`DELETE /api/programs/{id}` and `POST /api/programs/{id}/duplicate` require a valid JWT and
operate only on programs owned by the authenticated account (foreign, missing and malformed ids
all return `404 Program not found.`). Programs are validated (title 120, description 1,000,
language id, source code 100,000 characters) and persisted through Spring JDBC with parameterized
statements in a file-backed embedded H2 database (`schema.sql` creates the table and owner index
idempotently). Tests use a separate in-memory H2 database. Accounts remain in the Day 29 in-memory
store, so programs keyed by account UUID are not reachable after a restart once accounts are
re-registered. The full results and limitations are in
[`docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md`](../docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md).

Day 31 finalizes integration and deployment preparation. Browser CORS now permits
`PUT` and `DELETE` as well as `GET`, `POST` and `OPTIONS` for configured exact
origins, so program Save Changes and Delete work in a real browser; the allowed
origin list is overridden with `POLYGLOTMESH_CORS_ALLOWED_ORIGINS`. A `prod`
profile disables OpenAPI/Swagger UI and metrics, exposes only `health,info` and
trusts `X-Forwarded-Proto` behind the private reverse proxy so HTTPS cookies carry
`Secure`. Docker/nginx/compose files and [`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md)
prepare a same-origin deployment (not runtime-verified here because Docker and
nginx are absent from the development machine). New tests cover CORS preflights,
the production profile and a cookie-based end-to-end user journey. Results are in
[`../docs/DAY_31_FINAL_INTEGRATION_REPORT.md`](../docs/DAY_31_FINAL_INTEGRATION_REPORT.md).

## Stack

| Item | Version |
|---|---|
| Java | 21.0.12 |
| Spring Boot | 3.5.16 |
| Build tool | Maven 3.9.16 |
| Modules | Spring Web, Validation, Actuator, Security, JDBC |
| Authentication | Spring Security 6 + jjwt 0.12.6 (HS256), BCrypt password hashing |
| Accounts (v1.0) | In-memory concurrent store (not durable) |
| Program storage | Spring JDBC + embedded file-backed H2 (Day 30), schema in `schema.sql` |
| GraalVM Polyglot API | 23.1.12 (`org.graalvm.polyglot:polyglot`) |
| Embedded languages | GraalJS 23.1.12 (`js-community`), GraalPy 23.1.12 (`python-community`) |
| Java execution | JDK `javax.tools.JavaCompiler` + the JDK's own `java` launcher (no extra dependency) |
| C / C++ execution | Host native compiler (`gcc` / `g++`, or Clang via configuration), verified at startup |
| Rust / Go execution | Host toolchain (`rustc` / `go`), verified by a real build |
| R execution | Host interpreter (`Rscript`), verified by a real script run |
| API documentation | springdoc-openapi 2.8.17 (OpenAPI 3.1 document + Swagger UI) |
| Tests | JUnit 5, Mockito (via `spring-boot-starter-test`), Spring Security Test |

GraalJS, GraalPy and Java are always available. C, C++, Rust, Go and R execute
when their own toolchain is present; the backend scans `PATH` and common install
locations, then performs a real compile or script check before reporting a
language as available. TruffleRuby is deliberately **not** a dependency: its
23.1 runtime refuses to start on Windows (see
[Current limitations](#current-limitations)), so Ruby answers `501` rather than
pretending to run.

## Local tool paths

Neither Maven nor JDK 21 is first on `PATH` on the development machine, so use
absolute paths (documented in [`../docs/DEVELOPMENT_SETUP.md`](../docs/DEVELOPMENT_SETUP.md)):

```powershell
# Maven (uses JAVA_HOME = E:\Program Files\Java, which is JDK 21)
& "$env:USERPROFILE\.maven\apache-maven-3.9.16\bin\mvn.cmd" -v

# Java 21 explicitly, for running the packaged jar
& "$env:JAVA_HOME\bin\java.exe" -version
```

Do not run the backend with the `java` on `PATH`: that is JDK 17.

## Build and test

Run from this directory:

```powershell
& "$env:USERPROFILE\.maven\apache-maven-3.9.16\bin\mvn.cmd" clean verify
```

`verify` compiles, runs the JUnit 5 suite and packages the executable jar in
`target/`.

## Run

Authentication has no default signing key. Set `POLYGLOTMESH_JWT_SECRET` to at least 32 bytes
(256 bits, required by HS256) before starting; the application fails fast with an explanatory
error if it is missing or shorter. Generate a secret with `openssl rand -base64 48` or any
cryptographically random source. Never commit the value.

```powershell
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"
& "$env:USERPROFILE\.maven\apache-maven-3.9.16\bin\mvn.cmd" spring-boot:run
```

or use the packaged jar:

```powershell
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"
& "$env:JAVA_HOME\bin\java.exe" -jar target/polyglotmesh-backend-0.0.1-SNAPSHOT.jar
```

On first start the backend creates a local H2 database file at `backend/data/polyglotmesh` and
runs `schema.sql` (`CREATE TABLE/INDEX IF NOT EXISTS`); `data/` and `*.mv.db` are gitignored. Set
`POLYGLOTMESH_DB_URL`, `POLYGLOTMESH_DB_USERNAME` or `POLYGLOTMESH_DB_PASSWORD` to override the
default `jdbc:h2:file:./data/polyglotmesh;DB_CLOSE_ON_EXIT=FALSE` / `sa` / empty password. No
database credentials are committed.

The service listens on **http://localhost:8080**. The test suite does not need this variable:
Maven Surefire supplies a test-only key and an in-memory H2 URL
(`jdbc:h2:mem:polyglotmesh-test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE`) in `backend/pom.xml`,
neither of which is used by the packaged application.

## Endpoints

| Method | Path | Auth | Purpose | Response |
|---|---|---|---|---|
| GET | `/api/health` | Public | Application health for the frontend and smoke tests | `{"status":"UP","application":"PolyglotMesh"}` |
| GET | `/api/languages` | Public | Read-only capability list | every language with `available` true/false |
| POST | `/api/auth/register` | Public | Create an account and sign in | `201` with `{token, tokenType, expiresInSeconds, user}` and the session cookie; `400` invalid email/password or unknown field; `409` duplicate email; `413` oversized body |
| POST | `/api/auth/login` | Public | Verify credentials and sign in | `200` with the same body and cookie; `400` malformed request; `401` invalid email or password; `413` oversized body |
| POST | `/api/auth/logout` | Public | Clear the session cookie | `204 No Content` with an expired `Set-Cookie` |
| GET | `/api/auth/me` | **Required** | Return the signed-in account | `200` with `{id, email}`; `401` when no valid token is presented |
| POST | `/api/execute` | **Required** | Unified execution endpoint | `200` with the execution result; `401` without a valid token; `501` for a known language without an engine; `429` when over quota/busy; `413` for an oversized body; `400` for invalid input |
| POST | `/api/programs` | **Required** | Create a saved program owned by the caller | `201` with the program; `400` invalid fields/unknown field/malformed JSON; `401`; `413` oversized body |
| GET | `/api/programs` | **Required** | List the caller's saved programs newest first | `200` with an array of programs; `401` |
| GET | `/api/programs/{id}` | **Required** | Read one program owned by the caller | `200` with the program; `401`; `404` missing, foreign or malformed id |
| PUT | `/api/programs/{id}` | **Required** | Update title, description, language and source code; refreshes `updatedAt` | `200` with the updated program; `400`; `401`; `404`; `413` |
| DELETE | `/api/programs/{id}` | **Required** | Delete one program owned by the caller | `204 No Content`; `401`; `404` missing, foreign or already deleted |
| POST | `/api/programs/{id}/duplicate` | **Required** | Create an independent copy (title suffixed ` (copy)`) | `201` with the copy; `401`; `404` missing or foreign |
| GET | `/v3/api-docs` | Public | OpenAPI 3.1 document for the public `/api` contract | JSON specification |
| GET | `/swagger-ui.html` | Public | Interactive Swagger UI (redirects to `/swagger-ui/index.html`) | HTML documentation |
| GET | `/actuator/health` | Public | Actuator liveness/readiness | `{"status":"UP"}` |
| GET | `/actuator/info` | Public | Application and build metadata | app name/description plus `build` version and artifact |
| GET | `/actuator/metrics` | Public | Read-only Micrometer metrics | aggregate counters and timers |

Only `health`, `info` and `metrics` actuator endpoints are exposed in the default development configuration;
the `prod` profile exposes only `health` and `info` (see
[Deployment and production profile](#deployment-and-production-profile)). Health details are hidden.
Actuator endpoints are deliberately absent from the OpenAPI document. Unknown `/api/...` paths still
return `404` rather than a misleading `401`, because the authorization rules match the protected
endpoints explicitly.

## API documentation (OpenAPI / Swagger UI)

The public API is documented with springdoc-openapi 2.8.17, which is built against
Spring Boot 3.5.x and supports Java 21. The generated document follows OpenAPI 3.1.

| Surface | Path | Notes |
|---|---|---|
| OpenAPI JSON | `/v3/api-docs` | Machine-readable contract used by the contract tests |
| Swagger UI | `/swagger-ui.html` | Redirects to `/swagger-ui/index.html` |

The document covers `POST /api/execute`, `GET /api/languages`, `GET /api/health`,
the four `/api/auth/*` endpoints and the six `/api/programs` endpoints: request fields
and validation limits, required fields, the `ExecutionStatus` values, every response
field, the program fields (`id`, `title`, `description`, `sourceCode`, `language`,
`owner`, `createdAt`, `updatedAt`), and the `400`, `401`, `404`, `405`, `413`, `415`,
`429`, `500` and `501` `ApiError` responses. The `429` response documents the
`Retry-After` header. It states that Java, Python, JavaScript, C, C++, Rust, Go and R
execute when their runtime or toolchain is present, and that Ruby returns `501`. It
also records the default 5 s guest timeout and the separate Java/native compile and
run budgets. Actuator endpoints are excluded with `springdoc.show-actuator=false`.

Authentication is documented with an HTTP bearer (`bearerAuth`, JWT) security scheme
declared in `components.securitySchemes`. `POST /api/execute`, `GET /api/auth/me` and
all `/api/programs` operations carry the security requirement and document `401`;
registration, login and logout are public and document their own status codes. Browser clients can use the HttpOnly
session cookie instead of clicking **Authorize** in Swagger UI. Swagger UI and the
OpenAPI document are documentation surfaces: the `prod` profile disables both, and
they should also be blocked at the reverse proxy/edge in any public deployment
(see [`docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md)).

## Execution API

`POST /api/execute` accepts:

```json
{
  "language": "javascript",
  "code": "console.log('Hello PolyglotMesh')",
  "input": ""
}
```

A successful execution returns:

```json
{
  "success": true,
  "language": "javascript",
  "output": "Hello PolyglotMesh\n",
  "error": null,
  "stderr": "",
  "status": "SUCCESS",
  "executionTimeMs": 15
}
```

`output` is standard output only and `stderr` is standard error only; both keep
the program's own newlines. `error` is `null` on success and carries the
diagnostic otherwise (compiler output, exception message or timeout notice).
`status` classifies the outcome and is always present. Output produced before a
failure is still returned.

A failed program still returns HTTP `200` with `success: false`: the request was
valid and the response is a real execution result, not an API error. For example:

```json
{
  "success": false,
  "language": "python",
  "output": "",
  "error": "Traceback (most recent call last): ... ZeroDivisionError: division by zero",
  "stderr": "",
  "status": "RUNTIME_ERROR",
  "executionTimeMs": 42
}
```

| `status` | Meaning |
|---|---|
| `SUCCESS` | The program compiled (when applicable) and exited successfully |
| `COMPILE_ERROR` | The compiler rejected the source; `error` carries its diagnostics |
| `SYNTAX_ERROR` | The interpreter rejected the source before running it |
| `RUNTIME_ERROR` | The program started but raised an exception or exited non-zero |
| `TIMEOUT` | A setup, compilation or execution budget was exceeded |
| `CANCELLED` | The request was interrupted or the service is shutting down |
| `INTERNAL_ERROR` | The server failed for a reason that is not the program's fault; the message is generic |

API-level failures keep HTTP status and the uniform `ApiError` shape:
missing/invalid/expired authentication `401`, unknown language `400`, malformed JSON
or validation failures `400`, unsupported method `405`, oversized body `413`,
unsupported content type `415`, known language without a runtime `501`,
quota/concurrency `429` (with `Retry-After`), and unexpected server failures `500`.
None of those responses include a `success`, `output`, `stderr` or execution `status`
field; they use the error shape instead. `403` is returned as a JSON `ApiError` by
the access-denied handler if a future endpoint ever requires a role.

### Language discovery

`GET /api/languages` lists all nine editor languages and whether this deployment
can execute them. Availability comes from the bundled language provider classes,
the JDK toolchain and a real native-toolchain probe, not from a hard-coded
promise. Checking it does not start the GraalVM engine or a child JVM; a native
probe compiles a trivial program (or runs a trivial R script) once per process and
caches the result, including a negative one.

```json
{
  "languages": [
    {"id":"java","displayName":"Java","available":true},
    {"id":"javascript","displayName":"JavaScript","available":true},
    {"id":"python","displayName":"Python","available":true},
    {"id":"c","displayName":"C","available":true},
    {"id":"cpp","displayName":"C++","available":true},
    {"id":"rust","displayName":"Rust","available":false},
    {"id":"go","displayName":"Go","available":false},
    {"id":"r","displayName":"R","available":false},
    {"id":"ruby","displayName":"Ruby","available":false}
  ]
}
```

The example reflects the development machine, where Rust, Go and R are not
installed. The real response always contains all nine languages in editor order.
Unavailable languages can still be sent to `/api/execute`; they answer `501`
rather than silently substituting another runtime. On a host without a working
toolchain, the corresponding entry is `false` and the API returns `501` — it never
reports a language as executable just because an adapter exists.

### JavaScript (executable)

JavaScript runs on GraalJS inside the backend. The program has `console.log` and
`console.error`, plus two helpers for standard input:

| Helper | Behaviour |
|---|---|
| `readLine()` | Returns the next input line, or `null` when input is exhausted |
| `readAll()` | Returns the remaining input lines joined with `\n` |

```javascript
const name = readLine();
console.log(`Hello, ${name}!`);
```

Each request gets a fresh `Context`, so globals never leak between runs. The
sandbox denies host access (`Java.type`, `Polyglot`), file and network IO, process
creation, native access, thread creation and environment variables. `console.log`
writes to `output` and `console.error` writes to `stderr`. A wall-clock timeout
(default 5 s) cancels infinite loops, and output/error text is capped.

`executionTimeMs` covers context creation and evaluation. The first request after
startup also pays the one-off GraalVM engine start (a few seconds here), so the
first measurement is larger than subsequent ones.

### Python (executable)

Python runs on GraalPy. Standard input is a real `sys.stdin`, so the built-in
`input()` behaves as expected:

```python
name = input()
count = int(input())
print(f"Hello, {name}! " * count)
```

The same sandbox rules apply: a fresh context per request, no host access, no
file or network IO, no process or thread creation, the wall-clock timeout and
capped output. `print()` writes to `output` and `sys.stderr` writes to `stderr`.
GraalPy starts more slowly than GraalJS in interpreter mode, so the first Python
request after startup can take several seconds.

### Java (executable)

Java is compiled with the JDK's own `javax.tools.JavaCompiler` and then run in a
**separate child JVM**, not inside the backend process. The entry point is the
first public top-level type in the source (or the first type when none is
public); its simple name is used as the file name and an optional `package`
declaration is honoured. It must declare
`public static void main(String[] args)`.

```java
import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        String name = scanner.nextLine();
        System.out.println("Hello, " + name + "!");
    }
}
```

Standard input is the child's real `System.in`, so `Scanner`, `BufferedReader`
and `System.in.read()` work normally. `System.out` is `output` and `System.err`
is `stderr`. A non-zero exit status or a runtime exception makes `success` false,
classifies the result `RUNTIME_ERROR` and puts the diagnostic in `error`, while
output printed before the failure is still returned. Compiler diagnostics keep
their line numbers and are classified `COMPILE_ERROR`. Output line endings are
normalised to `\n` so the API behaves the same on every host.

The child JVM gets `-Xmx128m`, a private working directory, its own temporary
directory and a cleared environment; it is killed when the execution timeout
expires. Compilation runs on a bounded daemon pool with its own timeout
(default 20 s), so a pathological source cannot hold the request thread or spawn
unbounded compile threads. That isolates crashes and `System.exit(...)` from the
backend, but it is
**process isolation, not a security sandbox**: guest Java code can still read and
write files and open network connections as the backend user. See
[Current limitations](#current-limitations).

### C and C++ (executable when a compiler is present)

C and C++ use a host native compiler. By default the backend looks for `gcc` and
`g++` on `PATH`, then checks `C:\MinGW\bin`, MSYS2, LLVM and the usual Unix
directories. Configure an absolute path with
`polyglotmesh.native.c-compiler` / `polyglotmesh.native.cpp-compiler` when the
toolchain lives elsewhere. A configured path is used as-is: a typo reports the
language unavailable instead of silently selecting a different compiler.

Discovery is not just `--version`. The backend compiles and links a trivial
program once per process, so an incomplete MinGW installation that launches
`gcc.exe` but cannot run `cc1.exe` is rejected. The verified compiler is cached.

Each request is compiled in a private temporary directory with
`-fdiagnostics-color=never`, `-O2`, `-lm` and `-std=gnu11` (C) or `-std=gnu++14`
(C++). On Windows the executable is linked with `-static`, so it does not need
MinGW DLLs at run time. The compiler gets the shared 20 s compile budget; the
resulting executable gets its own 10 s run budget. Standard input, stdout and
stderr behave as normal process streams, and output line endings are normalised
to `\n`.

```c
#include <stdio.h>

int main(void) {
    int first;
    int second;
    if (scanf("%d %d", &first, &second) != 2) {
        return 1;
    }
    printf("%d\n", first + second);
    return 0;
}
```

A compiler rejection returns `COMPILE_ERROR` with the diagnostics in `error`; a
non-zero exit returns `RUNTIME_ERROR` with stderr preserved. Compilation and
execution timeout independently. Compiled programs run as child processes with a
cleared environment and a private working directory, but this is **process
isolation, not a security sandbox**: native code can read and write files and open
network connections as the backend user.

### Rust and Go (executable when their toolchains are present)

Rust is compiled with `rustc` and Go with the `go` command. The defaults are
`polyglotmesh.native.rust-compiler=rustc` and
`polyglotmesh.native.go-compiler=go`; set an absolute path for a non-standard
installation. Besides `PATH`, the locator checks `%USERPROFILE%\.cargo\bin` for
Rust and `C:\Program Files\Go\bin`, `C:\Go\bin` and `/usr/local/go/bin` for Go.

Availability is a real build, not just `--version`. A Rust installation without a
working linker, or a Go installation whose build cache is unusable, fails the
probe and is reported unavailable. The verified toolchain is cached.

Each Rust request runs `rustc -O` on `main.rs` and executes the result. Each Go
request runs `go build -o program main.go` in a private directory with its own
`GOCACHE`, `GOPATH` and `GOTMPDIR`; `GO111MODULE=off` and `CGO_ENABLED=0` keep the
build independent of the host's module configuration and C compiler. Both use the
shared 20 s compile budget and the independent 10 s run budget. Compiler
rejections are `COMPILE_ERROR`; non-zero program exits are `RUNTIME_ERROR`.

```go
package main

import (
    "bufio"
    "fmt"
    "os"
    "strconv"
    "strings"
)

func main() {
    line, _ := bufio.NewReader(os.Stdin).ReadString('\n')
    fields := strings.Fields(line)
    first, _ := strconv.Atoi(fields[0])
    second, _ := strconv.Atoi(fields[1])
    fmt.Println(first + second)
}
```

### R (executable when Rscript is present)

R is interpreted by `Rscript`; configure it with
`polyglotmesh.native.r-interpreter` (default `Rscript`). On Windows the locator
also checks each installed `R-*` directory under `C:\Program Files\R`. The probe
executes a trivial script, so a broken installation is reported unavailable.

A request runs `Rscript --vanilla main.R` in a private directory, with standard
input, stdout and stderr connected to the normal process streams. Because there is
no separate compile step, source and syntax problems surface as `RUNTIME_ERROR`
with the interpreter's diagnostics, while a non-zero exit is also
`RUNTIME_ERROR`. The 10 s run budget includes interpreter startup.

```r
line <- readLines("stdin", n = 1, warn = FALSE)
values <- as.integer(strsplit(trimws(line), "\\s+")[[1]])
cat(values[1] + values[2], "\n", sep = "")
```

### Native toolchain availability on this machine

The Day 27 audit checked every toolchain on 13 December 2026:

| Toolchain | Result on this machine | Effect |
|---|---|---|
| GCC / G++ 6.3.0 | Present at `C:\MinGW\bin` (not on `PATH`; the locator finds it) | C and C++ execute |
| Ruby / JRuby | Not installed; no Ruby executor and no TruffleRuby dependency | Ruby reports `501` and stays editor-only |
| Rust (`rustc`, `cargo`) | Not installed; `%USERPROFILE%\.cargo\bin` is absent | Rust reports `501` |
| Go | Not installed; `C:\Program Files\Go\bin` and `C:\Go\bin` are absent | Go reports `501` |
| R (`Rscript`) | Not installed; `C:\Program Files\R` is absent | R reports `501` |

`GET /api/languages` therefore reports `available: true` for Java, Python,
JavaScript, C and C++; Ruby, Rust, Go and R are `false`. The adapters, discovery
rules and command construction are covered by unit tests, and the end-to-end
suites are skip-aware: they run when `/api/languages` says a toolchain is present
and skip honestly when it is not. Installing a toolchain makes its language
available after the next backend start, with no code change. Step-by-step
installation and verification commands are in
[`docs/DEVELOPMENT_SETUP.md`](../docs/DEVELOPMENT_SETUP.md#11-installing-a-missing-toolchain).

Validation limits (enforced before any executor is reached):

| Field | Rule |
|---|---|
| `language` | required, at most 32 characters; one of the nine known ids, case-insensitive |
| `code` | required, at most 100,000 characters |
| `input` | optional, at most 10,000 characters; null is treated as empty |

Current behaviour and status codes:

| Situation | Status | Body |
|---|---|---|
| JavaScript, Python, Java, C or C++ request within quota | `200 OK` | `ExecutionResponse` with `status`; `success` is false for compile/runtime/timeout outcomes |
| Valid request, known language without an engine | `501 Not Implemented` | `ApiError` explaining that no engine is available yet |
| Client over its rate limit, or no execution slot free in time | `429 Too Many Requests` | `ApiError` plus a `Retry-After` header |
| Unknown language id | `400 Bad Request` | `ApiError` listing the known ids |
| Blank/missing/oversized field | `400 Bad Request` | `ApiError` with the failing field(s) |
| Unknown JSON field | `400 Bad Request` | `ApiError` (strict JSON contract) |
| Malformed or missing JSON | `400 Bad Request` | `ApiError` |
| Body over the byte limit | `413 Payload Too Large` | `ApiError` from the request-size guard |
| Unexpected server failure | `500 Internal Server Error` | generic `ApiError`, details only in logs |

As of Day 26 **JavaScript, Python, Java, C, C++, Rust, Go and R** execute when
their runtime or toolchain is present. Ruby returns an honest `501` — no output is
simulated for it. Ruby is blocked by TruffleRuby's lack of Windows support on this
machine. Each native language is available only when its own compile or script
probe succeeds, and `GET /api/languages` reports that real result; on this host
Rust, Go and R are not installed and therefore report `false`.

## Security controls

The execution API is hardened in layers. None of these layers is a substitute
for operating-system or container isolation.

| Layer | Control |
|---|---|
| Authentication | Spring Security requires a valid JWT for `POST /api/execute`, `GET /api/auth/me` and every `/api/programs` endpoint. Registration, login, logout, health, language discovery and the development API docs remain public; `prod` removes docs and metrics. Unknown API paths still return `404`. |
| Password storage | Passwords are hashed with BCrypt (cost 10) and never stored or logged in plaintext. A dummy hash is compared for unknown emails and wrong-password/unknown-email responses are identical `401 Invalid email or password.` (see `AuthService`). |
| JWT verification | HS256 tokens are signed with `POLYGLOTMESH_JWT_SECRET` (mandatory, at least 32 bytes, no fallback). Signature, issuer (`polyglotmesh`), expiry (default 1 h) and account existence plus `uid` claim are checked on every request; tokens are never logged. |
| Browser session | The JWT is set as an HttpOnly, `SameSite=Lax`, `Path=/` cookie (`Secure` on HTTPS, including `X-Forwarded-Proto: https` through the trusted prod proxy); login/register also return it in the JSON body for Bearer clients. CORS allows credentials and `PUT`/`DELETE` only for the configured exact origins. |
| CSRF trade-off | CSRF protection is disabled because the API is stateless and the cookie is `SameSite=Lax`, so browsers do not attach it to cross-site POST/PUT requests. A deployment that accepts cookies cross-site must add CSRF tokens. See [`docs/SECURITY.md`](../docs/SECURITY.md). |
| Request size | `RequestSizeLimitFilter` rejects a body larger than `polyglotmesh.security.max-request-bytes` (default 1 MiB) on `POST /api/execute`, the auth POST endpoints, `POST /api/programs`, `PUT /api/programs/{id}` and `POST /api/programs/{id}/duplicate` with `413` **before** Jackson parses it. It reads at most limit + 1 bytes, so an attacker cannot make the backend buffer an unbounded payload. The early `413` keeps CORS headers (including credentials) for allowed origins. |
| JSON contract | `spring.jackson.deserialization.fail-on-unknown-properties=true` rejects any field other than `language`, `code` and `input` with `400`. Malformed or missing JSON also returns `400`. |
| Field validation | `@NotBlank` rejects null/blank `code` and `language`; `@Size` caps `language` at 32, `code` at 100,000 and `input` at 10,000 characters. Unknown language ids are rejected with `400` before any executor runs. |
| Error disclosure | `GlobalExceptionHandler` returns one `ApiError` shape and hides stack traces, exception class names and internal messages on `500`. |
| GraalVM context | A fresh `Context` per request with explicit `allowAllAccess(false)`, `HostAccess.NONE`, host class lookup and loading disabled, `IOAccess.NONE`, and thread, process, native and environment access denied. GraalPy's Python-visible `os.environ`/`posix.environ` copies are cleared before guest code runs, because GraalPy's posix backend reads the host environment independently of `EnvironmentAccess.NONE`. Guest code cannot reach `Java.type`, `Polyglot`, files, sockets or process environment variables. |
| Response headers | Execution responses carry `X-Content-Type-Options: nosniff` and `Cache-Control: no-store`. |
| Java execution | Compiled in-process and run in a child JVM with a 128 MB heap, a cleared environment, a private working directory and a kill-on-timeout policy. This is **process isolation, not a security sandbox**: guest Java code can still read and write files and open network connections as the backend user. |
| Native execution | C, C++, Rust and Go are compiled and linked by a verified local toolchain, then run as a child process; R is run by the verified `Rscript` interpreter. Every case uses a cleared environment, a private working directory and a kill-on-timeout policy. Compilation (when present) and execution have separate budgets. This is **process isolation, not a security sandbox**: native and interpreted code can still access files and the network as the backend user. |
| Process-tree cleanup | `ProcessTree` snapshots `Process.descendants()` before killing the direct child, terminates parents and descendants, then sweeps survivors. This is a best-effort reliability improvement, still not an OS sandbox or a guarantee: descendants can detach or be re-parented during the snapshot. |

Application-level validation protects the API contract and the backend process;
it does **not** provide operating-system-level sandboxing. The GraalVM context
restrictions and the Java child JVM reduce accidental damage, but a determined
guest program is still constrained mainly by the host account and the absence of
a container boundary. The full threat model, residual risks and pre-exposure
recommendations are in [`docs/SECURITY.md`](../docs/SECURITY.md); Day 29's
authentication design, verification results and remaining gaps are in
[`docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md`](../docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md).
Day 31 adds the `prod` profile, deployment assets and the final integration report
([`docs/DAY_31_FINAL_INTEGRATION_REPORT.md`](../docs/DAY_31_FINAL_INTEGRATION_REPORT.md)).

### Authentication and authorization (Day 29)

- **Accounts** live in `UserStore`, an in-memory `ConcurrentHashMap`; registration uses
  `putIfAbsent` so concurrent registrations cannot create duplicates. Accounts do not
  survive a restart and are not shared between instances. No account table or migration
  was added (Day 30's `schema.sql` stores programs only).
- **Email** is trimmed and lower-cased before storage/lookup. Registration requires a
  valid address of at most 254 characters and a password of 8–72 characters with at least
  one letter and one digit; passwords longer than 72 UTF-8 bytes are rejected rather than
  truncated by BCrypt. Unknown JSON fields are rejected (`400`).
- **Tokens** carry `sub` (normalised email), `uid` (account UUID), `iss=polyglotmesh`,
  `iat` and `exp`; lifetime is `polyglotmesh.jwt.expiration` (default `1h`). A token is
  accepted only if its signature, issuer and expiry verify **and** the account still
  exists with the matching `uid`. Invalid tokens leave the request anonymous; protected
  endpoints answer `401` with `ApiError`; public endpoints are unaffected.
- **Login** returns the same `401` message for an unknown address and a wrong password
  and always performs a BCrypt comparison (using a dummy hash when needed). Duplicate
  registration returns `409 An account with this email already exists.` (an intentional
  account-existence signal).
- **Logout** clears the cookie with `Max-Age=0`; the service is stateless, so it does not
  keep a revocation list. A copied token remains valid until it expires.
- **Cookies** are `HttpOnly`, `SameSite=Lax`, `Path=/`, and `Secure` when the request
  itself is HTTPS. Forwarded headers are not trusted in the default development
  configuration. The `prod` profile enables
  `server.forward-headers-strategy=native` so a trusted TLS-terminating reverse proxy's
  `X-Forwarded-Proto: https` sets `Secure`; never publish the prod backend port directly
  (see [`docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md)).
- **Errors** keep the single `ApiError` contract: `400` for validation/bad account
  details, `401` for invalid credentials or missing/invalid token, `409` for duplicate
  email, `403` JSON for future role denials, and `500` never exposes stack traces or
  exception internals.

### Saved programs (Day 30)

- **Authorization:** all six program endpoints are protected by `SecurityConfig`
  (`/api/programs`, `/api/programs/**`). `ProgramController` resolves the current
  account from the authenticated principal via `UserStore`; the request body
  (`ProgramRequest`) contains only `title`, `description`, `language` and `sourceCode`.
  Unknown fields such as `owner` or `id` are rejected with `400`.
- **Ownership isolation:** `ProgramRepository` scopes every select, update and delete
  by `owner_id` using `?` placeholders. Missing programs, malformed UUIDs and programs
  owned by another account all return `404 Program not found.`; listing returns only
  the caller's rows, newest first (`updated_at DESC, created_at DESC, id DESC`).
- **Validation and timestamps:** title is trimmed, non-blank and at most 120 characters;
  description is optional, trimmed and at most 1,000 characters; language must be one
  of the nine known ids; source code is non-blank and at most 100,000 characters with
  whitespace preserved. Update keeps `id`, `owner` and `createdAt` and always advances
  `updatedAt`; timestamps are truncated to microseconds for consistent JDBC round trips.
- **Duplicates:** `POST /api/programs/{id}/duplicate` creates a new id, new timestamps,
  copies description, code and language, and appends ` (copy)` to the title, trimming
  the base title so the result stays within 120 characters.
- **Persistence:** `schema.sql` defines the `programs` table (`id`, `title`,
  `description`, `source_code`, `language`, `owner_id`, `created_at`, `updated_at`)
  and `idx_programs_owner_updated`. H2 is the embedded default driver; tests use an
  in-memory H2 database. Saved programs are not executed by these endpoints — execution
  still goes through the authenticated `/api/execute` pipeline.

## Architecture

```
HTTP -> RequestIdFilter          (correlation id, MDC, X-Request-Id)
          |
          v
        RequestSizeLimitFilter   (body cap on POST /api/execute, /api/auth/* and guarded program writes; 413 before parsing)
          |
          v
        Spring Security          (CORS, JwtAuthenticationFilter -> SecurityContext;
          |                       /api/execute, /api/auth/me and /api/programs/** require authentication; 401 ApiError)
          v
        Controller               (AuthController, ExecutionController or ProgramController; validation, status codes)
          |
          +--> ProgramService --> ProgramRepository --> programs table (owner-scoped JDBC/H2)
          |
          v
        ExecutionGate            (per-client quota + bounded concurrency; 429)
          |
          v
        ExecutionService         (language resolution, executor routing)
          |
          +--> ExecutionTelemetry (counter + timer by language/status; structured log)
          |
          v
        CodeExecutor             (one bean per language: JavaScriptExecutor,
          |                       PythonExecutor, JavaExecutor, CExecutor, CppExecutor,
          |                       RustExecutor, GoExecutor, RExecutor)
          |
          +--> GraalVmSandbox  (fresh locked-down Context per request)
          |         |
          |         v
          |       GraalVmEngine (one shared, lazily created polyglot Engine)
          |
          +--> JavaExecutionSandbox (javac on a bounded pool, program in a child JVM)
          |
          +--> NativeExecutionSandbox (verified gcc/g++/rustc/go/Rscript,
                    |                  compiled program or interpreted script)
                    v
        ExecutionResult       (internal) -> ExecutionResponse (API)

HTTP -> LanguageController -> ExecutionService.languageStatuses()
```

- `ExecutionRequest` / `ExecutionResponse` / `ApiError` are the API contract.
- `RequestIdFilter` assigns a safe correlation id (or keeps a well-formed
  caller-supplied one), publishes it as `X-Request-Id`, and puts it in the MDC so
  every log line from that request can be correlated.
- `RequestSizeLimitFilter` runs before Spring MVC on `POST /api/execute`, the auth
  POST endpoints, `POST /api/programs`, `PUT /api/programs/{id}` and
  `POST /api/programs/{id}/duplicate`, reads at most the configured limit + 1 bytes,
  and returns `413` before Jackson parses an oversized body. It also sets
  `X-Content-Type-Options: nosniff` and `Cache-Control: no-store` on those responses.
- `SecurityConfig` defines the stateless filter chain (`SessionCreationPolicy.STATELESS`,
  CSRF/basic/formLogin/logout disabled), permits the public endpoints explicitly, requires
  authentication for `POST /api/execute` and `GET /api/auth/me`, and wires
  `JwtAuthenticationFilter` before `UsernamePasswordAuthenticationFilter`.
  `JwtAuthenticationFilter` resolves the token from the `polyglotmesh_token` cookie or
  the `Authorization: Bearer` header, verifies it via `JwtService`, checks the account in
  `UserStore` and sets a `ROLE_USER` authentication. `RestAuthenticationEntryPoint` and
  `RestAccessDeniedHandler` return `401`/`403` `ApiError` JSON instead of HTML.
- `AuthController` exposes `POST /api/auth/register`, `POST /api/auth/login`,
  `POST /api/auth/logout` and `GET /api/auth/me`. `AuthService` handles hashing,
  duplicate detection, timing-equalised login failure and token issuance; `AuthCookies`
  writes/clears the HttpOnly cookie. `JwtService` refuses to start without a valid
  `POLYGLOTMESH_JWT_SECRET`.
- `ExecutionTelemetry` records one counter and one timer per completed execution,
  tagged by language and outcome, and writes one structured log line. It never
  receives source code, stdin or program output.
- `ExecutionResult` stays internal so adapters can evolve without breaking clients.
- `ExecutionGate` runs before any language is resolved. It enforces a
  fixed-window per-client request quota and a bounded number of concurrent
  executions, failing fast with `429` and `Retry-After` instead of queueing
  without bound. Its permit is closed in a `try`-with-resources block, so a
  failed execution cannot leak a slot.
- `GraalVmEngine` owns the single thread-safe `Engine`, creates it lazily and
  decides availability from the bundled provider classes, so discovery does not
  start the engine or a child JVM.
- `GraalVmSandbox` creates a new `Context` per execution, captures stdout/stderr,
  applies the setup and execution budgets separately and caps output. Context
  creation and stdin installation run on the worker pool under `setup-timeout`;
  guest evaluation runs under `execution-timeout`. A fixed pool (sized by
  `max-concurrent-executions`) bounds threads, active contexts are tracked and
  closed on shutdown, and no guest context is ever reused.
- `JavaExecutionSandbox` compiles with `javax.tools` on a bounded daemon pool,
  then launches the program in a child JVM with a 128 MB heap, a cleared
  environment and a private temporary directory. Compilation and child execution
  have independent budgets, running children and temp directories are tracked,
  timed-out compile directories are removed after a delay, and stale directories
  from a previous crash are swept at startup.
- `NativeExecutionSandbox` resolves and verifies a native toolchain
  (`NativeCompilerLocator` plus the per-language `NativeToolchain` profiles),
  compiles C/C++/Rust/Go in a private directory on a bounded pool, and runs
  interpreted R with `Rscript`. Compiled programs then run with an independent
  timeout. Windows C/C++ builds are statically linked, output/error text is capped,
  and temporary directories and child processes are tracked for shutdown and
  stale-directory cleanup.
- `LanguageController` exposes `GET /api/languages`; `ExecutionService` reports
  every product language with its real availability.
- `JavaScriptExecutor` and `PythonExecutor` delegate to the GraalVM engine;
  `JavaExecutor` delegates to the JDK toolchain, and `CExecutor`, `CppExecutor`,
  `RustExecutor`, `GoExecutor` / `RExecutor` delegate to the native sandbox.
  Availability is checked at runtime, so a missing artifact, a JRE without
  `javax.tools`, or a missing/incomplete native toolchain means an honest `501`,
  never fake output.
- Executors are injected as a list and indexed by `Language`; adding a language
  is a new bean, not a change to the controller or service.
- `ProgramController` exposes the six `/api/programs` operations, resolves the current
  account from the JWT principal and delegates to `ProgramService`, which validates the
  language and scopes every operation by `owner_id`. `ProgramRepository` uses
  parameterized `JdbcTemplate` statements against the H2 `programs` table created by
  `schema.sql`.
- `GlobalExceptionHandler` gives every error one JSON shape, maps
  `ProgramNotFoundException` to `404`, adds `Retry-After` to `429`, and hides stack
  traces and internal messages on `500`.

## Configuration

`src/main/resources/application.properties`:

| Property | Value |
|---|---|
| `server.port` | `8080` (checked free on the development machine) |
| `spring.application.name` | `PolyglotMesh` |
| `server.shutdown` | `graceful`; stop accepting new work and let in-flight executions finish |
| `spring.lifecycle.timeout-per-shutdown-phase` | `45s`; upper bound for the graceful phase (covers a Java compile plus child run) |
| `management.endpoints.web.exposure.include` | `health,info,metrics`; metrics is read-only aggregate data |
| `springdoc.api-docs.path` | `/v3/api-docs`; OpenAPI document path |
| `springdoc.swagger-ui.path` | `/swagger-ui.html`; Swagger UI shortcut (serves `/swagger-ui/index.html`) |
| `springdoc.show-actuator` | `false`; actuator endpoints stay out of the public API document |
| `spring.jackson.deserialization.fail-on-unknown-properties` | `true`; unknown JSON fields are rejected instead of ignored |
| `polyglotmesh.jwt.secret` | `${POLYGLOTMESH_JWT_SECRET:}`; no default, must be at least 32 bytes or startup fails |
| `polyglotmesh.jwt.expiration` | `1h`; issued JWT lifetime (also the session cookie `Max-Age`) |
| `polyglotmesh.jwt.issuer` | `polyglotmesh`; required `iss` claim on verification |
| `spring.datasource.url` | `${POLYGLOTMESH_DB_URL:jdbc:h2:file:./data/polyglotmesh;DB_CLOSE_ON_EXIT=FALSE}`; file-backed H2 default, tests use in-memory H2 |
| `spring.datasource.driver-class-name` | `org.h2.Driver`; H2 is the configured driver in this build |
| `spring.datasource.username` / `password` | `${POLYGLOTMESH_DB_USERNAME:sa}` / `${POLYGLOTMESH_DB_PASSWORD:}`; local H2 defaults, no committed credentials |
| `spring.sql.init.mode` / `schema-locations` | `always` / `classpath:schema.sql`; creates the `programs` table and index idempotently |
| `polyglotmesh.security.max-request-bytes` | `1048576` (1 MiB); byte limit for `POST /api/execute`, auth POST bodies and guarded program POST/PUT bodies, enforced before JSON parsing |
| `polyglotmesh.cors.allowed-origins` | `${POLYGLOTMESH_CORS_ALLOWED_ORIGINS:http://localhost:5173,http://127.0.0.1:5173}`; exact origins only, with credentials and `GET`/`POST`/`PUT`/`DELETE`/`OPTIONS` allowed |
| `polyglotmesh.graalvm.enabled` | `true`; master switch for the GraalVM engine (JavaScript/Python). Java uses the JDK toolchain independently. |
| `polyglotmesh.graalvm.setup-timeout` | `60s`; context creation plus stdin installation, separate from guest execution |
| `polyglotmesh.graalvm.execution-timeout` | `5s`; guest-code evaluation only (not context setup, not Java) |
| `polyglotmesh.graalvm.max-output-chars` | `100000`; stdout/stderr cap |
| `polyglotmesh.graalvm.max-error-chars` | `20000`; error text cap |
| `polyglotmesh.execution.rate-limit-enabled` | `true`; per-client request throttling |
| `polyglotmesh.execution.rate-limit-requests` | `60`; valid execution requests per client per window |
| `polyglotmesh.execution.rate-limit-window` | `1m`; fixed-window length |
| `polyglotmesh.execution.max-concurrent-executions` | `4`; execution slots and sandbox worker threads |
| `polyglotmesh.execution.acquire-timeout` | `2s`; how long a request waits for a slot before `429` |
| `polyglotmesh.execution.compile-timeout` | `20s`; upper bound for compiling one Java, C, C++, Rust or Go program |
| `polyglotmesh.execution.java-execution-timeout` | `10s`; upper bound for running the compiled Java child JVM |
| `polyglotmesh.execution.stale-work-dir-age` | `1h`; abandoned Java/native temp directories older than this are swept at startup |
| `polyglotmesh.native.c-compiler` | `gcc`; C compiler command or absolute path |
| `polyglotmesh.native.cpp-compiler` | `g++`; C++ compiler command or absolute path |
| `polyglotmesh.native.rust-compiler` | `rustc`; Rust compiler command or absolute path |
| `polyglotmesh.native.go-compiler` | `go`; Go command or absolute path |
| `polyglotmesh.native.r-interpreter` | `Rscript`; R interpreter command or absolute path |
| `polyglotmesh.native.execution-timeout` | `10s`; upper bound for running a compiled or interpreted native program |
| `polyglotmesh.native.max-output-chars` | `100000`; stdout/stderr cap for native programs |
| `polyglotmesh.native.max-error-chars` | `20000`; compiler diagnostic/runtime error cap |

The timeouts are deliberately separate because they cover different work:

| Budget | Default | Measured on this host |
|---|---|---|
| GraalVM context setup | `60s` | 5.8 s (first JavaScript), 21.6 s (first Python) |
| GraalVM guest execution | `5s` | ~32 ms warm (JavaScript), ~1.0 s warm (Python) |
| Java compilation | `20s` | ~3 s for a trivial program; Week 2 saw 8–13 s under load |
| Java child-JVM execution | `10s` | ~0.8 s warm |
| Native compilation (C/C++/Rust/Go) | `20s` | ~0.5–5 s for a small program on this host |
| Native program execution | `10s` | milliseconds for the test programs |

The setup budget is large because the first GraalPy context is expensive; it is
not charged to the program, and guest code still gets only 5 s. Do not lower the
compile budget to the execution budget: `javac` cold-start and slow disks need
the larger allowance. Lower a value only after measuring the host.

CORS applies to `/api/**` only, allows credentials and the methods `GET`, `POST`,
`PUT`, `DELETE` and `OPTIONS` for `WebConfig`, and deliberately does not use `*`,
so the API is not opened to arbitrary browser origins. `PATCH` and unknown origins
are rejected. Override the comma-separated exact origin list with
`POLYGLOTMESH_CORS_ALLOWED_ORIGINS` when the browser frontend is hosted elsewhere;
same-origin deployments behind a reverse proxy need no cross-origin entry.

### Deployment and production profile

`application-prod.properties` (activate with `SPRING_PROFILES_ACTIVE=prod`)
removes the development documentation and metrics surface:

- `springdoc.api-docs.enabled=false` and `springdoc.swagger-ui.enabled=false`;
- actuator exposure is `health,info` only (no `metrics`);
- `server.forward-headers-strategy=native` lets `request.isSecure()` honour
  `X-Forwarded-Proto` from the trusted TLS-terminating reverse proxy, so the
  session cookie receives `Secure`. The backend must stay on a private network
  behind that proxy; do not publish its port directly. See
  [`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md).

In production set `POLYGLOTMESH_JWT_SECRET` from a secret manager at least 32 bytes
long; rotating it invalidates all existing tokens immediately. The supplied
[`backend/Dockerfile`](Dockerfile), [`../frontend/nginx.conf`](../frontend/nginx.conf) and
[`../docker-compose.yml`](../docker-compose.yml) prepare a same-origin deployment
(nginx serves the built frontend and proxies `/api/` to the private backend).
Docker and nginx were absent on the development machine on Day 31, so those
container/proxy files were statically reviewed only; see
[`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md).

## Operations

- `/actuator/info` exposes the application name/description and, because the
  Maven build runs Spring Boot's `build-info` goal, the project version and
  artifact name. It is a safe way to confirm which build is running.
- Shutdown is graceful: Spring stops accepting new requests, waits up to 45 s
  for in-flight executions, then tears down the context. `@PreDestroy` closes
  tracked GraalVM contexts, kills any tracked child JVM or native process and
  deletes tracked temporary directories.
- The GraalVM sandbox uses a fixed worker pool sized by
  `max-concurrent-executions`. It cannot create unbounded threads, and after
  shutdown new requests fail fast with "execution service is shutting down"
  instead of hanging.
- A forced kill (for example `Stop-Process -Force` on Windows) bypasses graceful
  shutdown; the next startup sweeps stale Java work directories.

## Observability

Every request gets a correlation id. A caller may send `X-Request-Id`; the value
is echoed only when it matches `[A-Za-z0-9._:-]{8,128}`, otherwise a UUID is
generated. The id is returned in the same header, placed in the logging MDC for
the duration of the request, and exposed to allowed CORS origins so browser
clients can read it. Rejecting unsafe values prevents log injection and response
splitting.

Each completed execution writes one line at `INFO`:

```text
execution requestId=3f1c9e2a-... language=javascript status=SUCCESS success=true durationMs=32
```

The line never contains source code, standard input, program output or error
text; those stay in the API response. Program failures are normal outcomes and
are logged at `INFO` with their `status`, not as warnings.

Micrometer metrics (in-memory, one instance):

| Metric | Type | Tags | Meaning |
|---|---|---|---|
| `polyglotmesh.executions` | counter | `language`, `status` | Completed executions |
| `polyglotmesh.execution.duration` | timer | `language`, `status` | Execution time reported by the sandbox |
| `http.server.requests` | timer | Spring Boot defaults | End-to-end HTTP latency and status |

`GET /actuator/metrics` and `GET /actuator/metrics/{name}` are exposed read-only in
the development configuration; for example
`/actuator/metrics/polyglotmesh.executions?tag=language:javascript`.
Metrics are aggregate operational data and never include program text. The
endpoint is not covered by CORS, so a browser page from another origin cannot
read it. The production profile removes metrics and keeps only `health,info`
exposed (the supplied nginx config publishes only `/actuator/health`). The
registry is in memory and resets on restart; a multi-instance or long-lived
deployment should add a registry such as Prometheus. Micrometer is already
provided by Spring Boot Actuator, so this adds no dependency.

## Tests

| Test class | Covers |
|---|---|
| `PolyglotMeshApplicationTests` | Context startup, `/api/health`, `/actuator/health`, `/actuator/info` build metadata, exposed `/actuator/metrics`, `/api/languages` availability on a real random port |
| `HealthControllerTest` | Web slice: JSON body, content type, unknown API path |
| `CorsConfigurationTest` | Allowed origin, `POST` and program `PUT`/`DELETE` preflights with allowed methods/headers and credentials, exposed `X-Request-Id`, rejected origin, unsupported `PATCH` preflight and unknown-origin preflight on the running app |
| `ExecutionRequestValidationTest` | Required fields, null/blank values, size limits, boundary values, optional input |
| `ExecutionServiceTest` | Executor routing, case-insensitive ids, unknown language, unavailable engine, duplicate executors, result mapping (stdout, stderr, diagnostic, status), availability filtering and statuses |
| `ExecutionResultTest` | Internal result invariants: separate streams, explicit status, default classification, rejection of inconsistent results |
| `ExecutionResponseTest` | Public DTO mapping of language, stdout, stderr, diagnostic, status and timing |
| `ExecutionGateTest` | Per-client quota, window reset, client isolation, disabled limiting, concurrency rejection, idempotent permit release |
| `ExecutionPropertiesTest` | Safe defaults, and independent compile versus Java run budgets |
| `GraalVmPropertiesTest` | Setup timeout defaults separately from guest execution |
| `ExecutionControllerTest` | Real gate in the web slice: 501 without executor beans, 400 for invalid/null/blank/unknown/malformed requests and unknown JSON fields, 400 for oversized stdin, 413 for an oversized body (including a trailing-slash path), security headers, 405 |
| `GlobalExceptionHandlerTest` | Generic 500 that does not leak exception details, 429 with `Retry-After` |
| `GraalVmEngineTest` | Engine availability, installed-language detection (`js`, `python`), provider detection without engine start, disabled mode |
| `GraalVmSandboxTest` | Real GraalJS runs: separate stdout/stderr, status classification (success, syntax, runtime, timeout, cancelled), runtime/syntax errors, host-access denial, timeout cancellation, output cap, stdin helpers, context isolation, rejection after shutdown |
| `GraalVmPythonSandboxTest` | Real GraalPy runs: separate stdout/stderr, status classification, `input()`, runtime/syntax errors, host, file and environment denial, timeout cancellation, output cap, context isolation |
| `JavaExecutionSandboxTest` | Real JDK compile/run: separate stdout/stderr, status classification (success, compile, runtime, timeout), `Scanner` stdin, custom/packaged entry class, compile diagnostics, runtime exception, non-zero exit, `System.exit` isolation, independent execution and compile timeouts, output cap, stale-directory sweep |
| `NativeCompilerLocatorTest` | Unknown command, nonexistent absolute path and blank command fail closed for every native language; a present gcc/rustc/go/Rscript is verified by a real compile or script check |
| `NativeToolchainTest` | Per-language command construction: C/C++ flags, Rust output, Go's flag order, R's interpreted `--vanilla` command and source names |
| `NativeExecutionSandboxTest` | Missing toolchains never fake a result; real C runs cover execution timeout, compile timeout, output truncation and temporary-directory cleanup |
| `NativeExecutionIntegrationTest` | End-to-end C and C++ through `/api/execute`: Hello World, arithmetic, factorial, arrays, loops, stdin, `COMPILE_ERROR`, `RUNTIME_ERROR`; skipped honestly when `/api/languages` reports the compiler unavailable |
| `RustExecutionIntegrationTest` | End-to-end Rust: Hello World, arithmetic, factorial, arrays, loops, stdin, `COMPILE_ERROR`, `RUNTIME_ERROR`, and an honest `501` when unavailable; real runs skip when `rustc` is missing |
| `GoExecutionIntegrationTest` | End-to-end Go: Hello World, arithmetic, factorial, arrays, loops, stdin, `COMPILE_ERROR`, `RUNTIME_ERROR`, and an honest `501` when unavailable; real runs skip when `go` is missing |
| `RExecutionIntegrationTest` | End-to-end R: Hello World, arithmetic, factorial, arrays, loops, stdin, syntax/runtime errors as `RUNTIME_ERROR` (no compile step), and an honest `501` when unavailable; real runs skip when `Rscript` is missing |
| `JavaScriptExecutionIntegrationTest` | End-to-end `/api/execute`: JavaScript success/failure with `status`, separate stderr, stdin, and 501 for Ruby |
| `PythonExecutionIntegrationTest` | End-to-end `/api/execute`: Python success, separate stderr, stdin, runtime errors with `status` |
| `JavaExecutionIntegrationTest` | End-to-end `/api/execute`: Java success, separate stderr, stdin, compile failure with `COMPILE_ERROR`, and 501 for Ruby |
| `ExecutionTimeoutIntegrationTest` | End-to-end runaway programs for JavaScript, Python and Java: the configured budget stops them with `TIMEOUT`, a later execution still succeeds, and every response matches the seven documented `ExecutionResponse` fields |
| `ExecutionDiagnosticsIntegrationTest` | End-to-end classification of JavaScript/Python syntax errors, Java compile and runtime errors, compiler line numbers, absence of backend stack traces, and the 400/501 `ApiError` contract |
| `ExecutionEngineBehaviourIntegrationTest` | End-to-end language constructs (variables, arithmetic, conditionals, loops, functions) for JavaScript, Python and Java; empty and multi-value stdin; multi-line output formatting; case-insensitive/trimmed language ids; the 501 matrix for Ruby, the only language still without an adapter; malformed language ids; and isolation of JavaScript globals, Python globals and Java static state between requests |
| `LanguageAvailabilityContractIntegrationTest` | Host-independent contract between discovery and execution: every language reported `available: true` returns a normal HTTP 200 execution result, every unavailable language returns `501` with the uniform `ApiError` body, and all nine registered languages have exactly one availability entry |
| `ExecutionAdmissionAndConcurrencyIntegrationTest` | Controlled concurrency with two execution slots: four simultaneous JavaScript requests keep their own outputs, slots are released for later requests, and the ninth request over an eight-request quota gets `429` with `Retry-After` and the five-field `ApiError` body |
| `ProgramIntegrationTest` | Authenticated program CRUD/list/duplicate: `401` for anonymous/invalid tokens, safe `404` for cross-user and malformed ids, create/get field round-trip, newest-first owner-scoped listing, update refreshing `updatedAt` without duplication, delete and repeat-delete, duplicate independence/title bound, validation and owner-injection rejection, literal storage of SQL-injection text, and direct JDBC + fresh-repository persistence |
| `ApiDocumentationIntegrationTest` | OpenAPI document availability and validity, public paths only, request/response/error schemas, required fields, documented status codes and `Retry-After`, Swagger UI, live success/stdin response shape, `400`/`405`/`415`/`501` error shapes, language availability, health and program endpoint/schema documentation |
| `RequestIdFilterTest` | Correlation id generation, echo of well-formed ids, rejection of unsafe values, and MDC lifecycle/restoration |
| `ExecutionTelemetryTest` | Counter and timer tags/durations; the log line carries metadata and request id but never program text |
| `ObservabilityIntegrationTest` | End-to-end `X-Request-Id` generation/echo/replacement, execution counters and timers, and the exposed metrics endpoint |
| `JwtServiceTest` | Issued claims (subject, `uid`, issuer, expiry), rejection of tokens signed with another key, expired tokens, foreign issuers, malformed/tampered tokens, and fail-fast startup for missing or short secrets |
| `AuthServiceTest` | Registration hashes with BCrypt and never stores plaintext, case/space-insensitive duplicate rejection, login with correct/wrong password and unknown email (identical error), >72-byte UTF-8 password rejection, token lifetime |
| `AuthIntegrationTest` | End-to-end register (201, cookie flags, no secrets in body), duplicate (409), invalid email/weak password/unknown field (400), oversized auth body (413), CORS credentials for allowed origin, login success and generic 401, `/api/execute` 401/200 with Bearer and cookie, `/api/auth/me` 401/200, malformed/tampered/expired/foreign/unknown-user tokens (401), logout (204 `Max-Age=0`), public endpoints and unknown paths (`404`) |
| `ProcessTreeTest` | On Windows: snapshots and terminates a spawned descendant tree and tolerates an already-exited process |
| `AuthenticatedApiTestSupport` | Shared base for the existing integration suites: registers/logs in through the public endpoints before each test and restores the shared `TestRestTemplate` interceptor afterwards so anonymous tests stay anonymous |
| `FinalIntegrationJourneyTest` | Day 31 cookie-based end-to-end journey: CORS-origin registration, `/api/auth/me`, create/list/update program, execute updated saved code, duplicate, delete original, verify list and logout cookie clearing, then anonymous `401` |
| `ProductionProfileIntegrationTest` | `prod` profile keeps health/info public, returns `404` for metrics/OpenAPI/Swagger UI, and marks the session cookie `Secure` when the trusted proxy sends `X-Forwarded-Proto: https` |

The Day 29 test suites also cover the modified `RequestSizeLimitFilterTest` (auth POST
limit, credential CORS header, unguarded paths), `CorsConfigurationTest` (allowed origin,
preflight and `Access-Control-Allow-Credentials`, rejected origin) and
`ApiDocumentationIntegrationTest` (auth paths, bearer scheme, `401` on execute).

Day 30 adds `ProgramIntegrationTest` (14 tests) and extends `RequestSizeLimitFilterTest`
(7 tests, including oversized program create/update/duplicate) and
`ApiDocumentationIntegrationTest` (15 tests, including program paths, schemas and
security). `ProgramIntegrationTest` uses the in-memory H2 test datasource and verifies a
program row directly through `JdbcTemplate` and a newly constructed `ProgramRepository`.

## Verification

Recorded on the development machine; timings vary, functional results matter.

- Day 31 (17 December 2026), `mvn -o test`: **293 tests, 0 failures, 0 errors,
  15 skipped**; `BUILD SUCCESS` in 12 min 14 s. The six new tests are
  `CorsConfigurationTest` 7/7 (real `PUT`/`DELETE` program preflights, allowed
  methods/headers/credentials, rejected `PATCH` and unknown origin),
  `FinalIntegrationJourneyTest` 1/1 (cookie-based register → me → save → list →
  update → execute → duplicate → delete → list → logout → anonymous `401`) and
  `ProductionProfileIntegrationTest` 2/2 (health/info public; metrics/OpenAPI/
  Swagger UI `404`; forwarded HTTPS marks the cookie `Secure`). The skipped
  tests remain the honest Rust/Go/R/native-locator probes that need absent
  toolchains; no Day 31 test is skipped. The packaged jar was started with
  `SPRING_PROFILES_ACTIVE=prod`, a temporary signing secret, a temporary
  file-backed H2 database, port 18080 and an env-supplied CORS origin list;
  **46/46 live checks passed**. They covered public health/info, `404` for
  metrics/OpenAPI/Swagger UI, `PUT`/`DELETE`/custom-origin preflights with
  credentials, rejection of `PATCH`/unknown origins, registration with
  `X-Forwarded-Proto: https` issuing an `HttpOnly; SameSite=Lax; Path=/;
  Max-Age=3600; Secure` cookie, `/api/auth/me`, save/list/update, executing the
  updated saved code, duplicate, delete, refreshed list, logout cookie clearing,
  anonymous `401`, early `413` with CORS headers, no secret/password/token or
  `ERROR`/`WARN` in the log, and a released port with no leftover process or
  temporary database. Frontend passed `npm test` (91 tests, 8 files),
  `npm run lint` (exit 0), the default `npm run build` and a
  `VITE_API_BASE_URL=/` build whose bundle resolves the API base to a relative
  path. Docker and nginx are absent on this machine, so the Dockerfiles, compose
  file and nginx configuration were statically reviewed but not built or run
  here. Full details are in
  [`docs/DAY_31_FINAL_INTEGRATION_REPORT.md`](../docs/DAY_31_FINAL_INTEGRATION_REPORT.md).
- Day 30 (16 December 2026), `mvn -o test`: **287 tests, 0 failures, 0 errors,
  15 skipped**; `BUILD SUCCESS` in 7 min 12 s. New `ProgramIntegrationTest` passed
  14/14; `RequestSizeLimitFilterTest` passed 7/7 (program POST/PUT/duplicate `413`
  coverage added) and `ApiDocumentationIntegrationTest` passed 15/15 (program paths,
  schemas, security and responses). The skipped tests are the same honest
  Rust/Go/R/native-locator probes that skip when a toolchain is absent; no Day 30 test
  is skipped. The packaged jar was started with a temporary signing secret and a
  temporary file-backed H2 database; **45/45 live checks** passed for anonymous `401`,
  two-account registration, create/list/get/update/delete/duplicate, safe cross-user
  `404`, validation `400`, unknown owner field `400`, newest-first listing, refreshed
  `updatedAt`, no duplicate on update, duplicate title/copy independence, executing the
  saved code through `/api/execute`, repeated delete `404`, malformed id `404` and the
  final list count. The server was stopped, the temporary database removed and no
  listener remained. Frontend passed `npm test` (91 tests, 8 files), `npm run lint` and
  `npm run build`. Full details are in
  [`docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md`](../docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md).
- Day 29 (16 December 2026), `mvn -o test`: **270 tests, 0 failures, 0 errors,
  15 skipped**; `BUILD SUCCESS` in 6 min 38 s. The new suites are
  `JwtServiceTest` (8), `AuthServiceTest` (6), `AuthIntegrationTest` (15) and
  `ProcessTreeTest` (2), plus updated `RequestSizeLimitFilterTest` (5),
  `CorsConfigurationTest` (4) and `ApiDocumentationIntegrationTest` (14). The 14
  existing integration suites now extend `AuthenticatedApiTestSupport`, which
  registers and logs in through the public endpoints and attaches the bearer
  token without weakening any assertion. The live jar (with a temporary signing
  secret) passed **25/25** auth/CORS/413 checks: register `201` with
  `HttpOnly`/`SameSite=Lax`/`Path=/`/`Max-Age=3600` cookie and credentials CORS,
  duplicate `409`, validation `400`, generic wrong-password/unknown-email `401`,
  normalised login `200`, `/api/auth/me` and `/api/execute` `401`/`200` with
  cookie and Bearer, tampered token `401`, preflight, oversized execute/auth
  `413`, logout `204 Max-Age=0`, public languages `200`, unknown API path `404`;
  logs contained no secret, password or token, and startup without
  `POLYGLOTMESH_JWT_SECRET` exited with code 1 and an explanatory error. The
  frontend passed `npm test` (56 tests, 6 files), `npm run lint` and
  `npm run build`.
- Day 27 (13 December 2026), `mvn test`: **237 tests, 0 failures, 0 errors,
  15 skipped**; `BUILD SUCCESS`. The two new tests in
  `LanguageAvailabilityContractIntegrationTest` read `GET /api/languages` and
  prove that every language advertised as available returns HTTP 200 with an
  execution `status`, while every unavailable language returns `501` with the
  uniform `ApiError` body and no `success`/`output`. The live audit found GCC/G++
  6.3.0 at `C:\MinGW\bin`, and no Ruby, JRuby, `rustc`, `cargo`, `go` or
  `Rscript`, so the live map was java/python/javascript/c/cpp `true` and
  ruby/rust/go/r `false`. The real-execution matrix against the running jar
  covered Hello World, arithmetic, loops, functions, stdin, compile/syntax
  errors, runtime errors and timeouts for Java (8/8), JavaScript (8/8), C (8/8)
  and C++ (16/16 including the cold-start rerun), and Python (8/8 warm; the first
  cold request took ~30 s, and under concurrent load two cold requests hit the
  60 s setup budget before the engine warmed). One `gcc --version` probe failed
  under that same heavy load and was cached as unavailable until the next
  restart; a cold restart re-probed C successfully. See
  [`docs/DAY27_VERIFICATION.md`](../docs/DAY27_VERIFICATION.md) for the full
  matrix, commands and remaining issues. The frontend passed `npm test`
  (18 tests), `npm run lint` and `npm run build`, and its Run gating still follows
  the backend's availability flags.
- Day 26 (12 December 2026), `mvn test`: **235 tests, 0 failures, 0 errors,
  15 skipped**; `BUILD SUCCESS` in 7 min 12 s. The new coverage includes
  `NativeToolchainTest` (per-language command construction), extended
  `NativeCompilerLocatorTest` and `NativeExecutionSandboxTest` cases for all five
  native languages, and skip-aware end-to-end suites for Rust, Go and R covering
  Hello World, arithmetic, factorial, arrays, loops, stdin, `COMPILE_ERROR`,
  `RUNTIME_ERROR` and an honest `501` when unavailable. On this host `rustc`, `go`
  and `Rscript` are **not installed**, so the Rust/Go/R end-to-end runs and the
  three missing-toolchain locator probes were skipped rather than faked; C/C++
  still executed for real through GCC/G++ 6.3.0. `GET /api/languages` reported
  `rust`, `go` and `r` as `false` and those languages returned `501`. The frontend
  passed `npm test` (18 tests), `npm run lint` and `npm run build`; the Run gate
  still follows the backend's availability flags.
- Day 25 (12 December 2026), `mvn test`: **209 tests, 0 failures, 0 errors,
  0 skipped**; `BUILD SUCCESS` in 3 min 16 s. The new tests cover compiler
  discovery (including fail-closed negative cases), real C/C++ compile/run,
  Hello World, arithmetic, factorial, arrays, loops, stdin, `COMPILE_ERROR`,
  `RUNTIME_ERROR`, execution and compile timeouts, output truncation and
  temporary-directory cleanup. GCC/G++ 6.3.0 from `C:\MinGW\bin` were used;
  `GET /api/languages` reported both languages available and the frontend Run
  gate was verified against that response.
- Day 20 (29 November 2026), `mvn -B -ntp clean verify`: **189 tests, 0 failures,
  0 errors, 0 skipped**; `BUILD SUCCESS` in 4 min 00 s; jar written to `target/`.
  The 14 new contract tests verify `/v3/api-docs` (OpenAPI 3.1, correct title and
  version, only the three public paths, no actuator paths), the documented
  request/response/error schemas and required fields, the documented
  `200/400/405/413/415/429/500/501` statuses, the `Retry-After` header, Swagger
  UI availability, a live JavaScript execution with standard input, the
  `400`/`405`/`415`/`501` `ApiError` shapes, language availability and the health
  contract. The `429` and timeout suites now also assert the documented
  error/response shapes. No production defects were found.
- Day 19 (29 November 2026), `mvn -B -ntp clean verify`: **175 tests, 0 failures,
  0 errors, 0 skipped**; `BUILD SUCCESS` in 4 min 15 s; jar written to `target/`.
  The 17 new tests exercise language constructs (variables, arithmetic,
  conditionals, loops and functions) for JavaScript, Python and Java, empty and
  multi-value standard input, exact multi-line output formatting, case-insensitive
  and trimmed language ids, the complete `501` matrix for Ruby, C, C++, Rust, Go
  and R, malformed language ids (`c++`, over-long and blank), and isolation
  between successive requests (JavaScript globals, Python globals and Java static
  state do not leak). A controlled concurrency test runs four simultaneous
  JavaScript requests against two execution slots and verifies each response
  contains only its own output, that slots are released afterwards, and that the
  ninth request over an eight-request quota is rejected with `429` and
  `Retry-After: 600`. No production defects were found and no production code was
  changed.
- Day 18 (28 November 2026), `mvn -B -ntp clean verify`: **158 tests, 0 failures,
  0 errors, 0 skipped**; `BUILD SUCCESS` in 4 min 12 s; jar written to `target/`.
  New coverage exercises correlation-id generation, echo of well-formed ids,
  rejection of unsafe values, MDC lifecycle and restoration, counter/timer tags
  and durations by language and outcome, the guarantee that the execution log
  line carries metadata but never source/stdin/output, and end-to-end
  `X-Request-Id` handling with the exposed metrics endpoint.
  The packaged-jar smoke test passed **19/19 checks** — health, build metadata,
  nine-language discovery, JavaScript success with an echoed request id,
  generated and replaced request ids, JavaScript syntax/runtime classification,
  Python success, Java success/compile error, `GET /actuator/metrics`, the
  execution counter (with and without a tag filter), the execution timer,
  unknown language `400`, malformed JSON `400`, Ruby `501`, and CORS. The run
  produced 8 `execution requestId=...` lines, and after shutdown there were no
  child `java` processes, no `polyglotmesh-java-*` temporary directories, and no
  `ERROR`/`WARN` lines in the application log.
- Day 17 (27 November 2026), `mvn -B -ntp clean verify`: **144 tests, 0 failures,
  0 errors, 0 skipped**; `BUILD SUCCESS` in 12 min 58 s; jar written to `target/`.
  The new coverage exercises the internal result invariants (separate streams,
  explicit status, inconsistent results rejected), public DTO mapping, and
  end-to-end classification: JavaScript/Python syntax errors, Java compile and
  runtime errors, preserved compiler line numbers, separate stdout/stderr,
  absence of backend stack traces, and the unchanged `400`/`501` `ApiError`
  contract. The suite ran under heavy memory pressure on this host, which made
  the child-JVM tests slow but did not change the result.
  The packaged-jar smoke test passed **18/18 checks** — health, build metadata,
  nine-language discovery, JavaScript success with separate stderr, JavaScript
  syntax/runtime classification, Python success/runtime, Java success/compile
  error/runtime error with partial stdout, a JavaScript infinite loop stopped at
  ~5.1 s with `TIMEOUT`, successful recovery immediately afterwards, unknown
  language `400`, malformed JSON `400`, Ruby `501`, and CORS. After shutdown there
  were no child `java` processes, no `polyglotmesh-java-*` temporary directories,
  and no `ERROR`/`WARN` lines in the application log.
- Day 16 (26 November 2026), `mvn -B -ntp clean verify`: **115 tests, 0 failures,
  0 errors, 0 skipped**; `BUILD SUCCESS` in 2 min 52 s; jar written to `target/`.
  New coverage exercises independent setup/execution/compile/Java-run budgets,
  JavaScript, Python and Java runaway programs stopped at their budget with the
  service recovering afterwards, and rejection of work after sandbox shutdown.
  The packaged-jar smoke test passed **10/10 checks** — health, build metadata,
  nine-language discovery, JavaScript, Python, Java, a JavaScript infinite loop
  stopped at 5000 ms, a successful execution immediately afterwards, Ruby `501`,
  and CORS. After shutdown there were no child `java` processes, no
  `polyglotmesh-java-*` temporary directories, and no `ERROR`/`WARN` lines in the
  application log.
- Day 15 (25 November 2026), `mvn -B -ntp clean verify`: **107 tests, 0 failures,
  0 errors, 0 skipped**; `BUILD SUCCESS` in 3 min 24 s; jar written to `target/`.
  The new coverage exercises the `413` body guard (including a trailing-slash
  path), strict unknown-field rejection, null/empty code, oversized stdin,
  security response headers, and GraalPy environment-variable denial.
- Day 14 (24 November 2026), packaged jar: `mvn -B -ntp clean verify` reported
  96 tests, 0 failures. The live smoke test on `http://localhost:8080` passed
  **11/11 checks** — health, `/actuator/info` (app name plus build
  version/artifact), nine-language discovery, JavaScript, Python, Java, Ruby
  `501`, CORS, bounded-concurrency `429` (`Retry-After: 1`), rate-limit `429`
  (`Retry-After: 60`), and a read-only endpoint still answering after throttling.
  After shutdown there were no child `java` processes, no
  `polyglotmesh-java-*` temporary directories, and no `ERROR`/`WARN` lines in the
  application log.

## Current limitations

- **JavaScript, Python, Java, C, C++, Rust, Go and R execute when their runtime
  or toolchain is installed.** Ruby returns `501`; there is no simulated output
  for it.
- **Ruby is blocked on this Windows machine.** TruffleRuby 23.1 is a Linux/macOS
  runtime: language initialisation throws
  `UnsupportedOperationException: Unsupported operating system: Windows 11`
  before any Ruby code runs. No Ruby, JRuby or WSL runtime is installed here, so
  the adapter cannot be verified and Ruby stays `501` rather than shipping code
  that only pretends to work. The `ruby-community` dependency is therefore not in
  `pom.xml`.
- **Rust, Go and R are not installed on this machine.** Their adapters and
  command profiles are implemented and unit-tested, but real execution could not
  be exercised here; the end-to-end tests skip themselves when
  `/api/languages` reports the toolchain unavailable. Install `rustc`, Go or
  `Rscript`, restart the backend, and the capability appears with no code change.
  The tests do not pretend those runs happened.
- Java is compiled with `javax.tools` and run in a **child JVM**, so the backend
  survives `System.exit(...)` and crashed programs. This is process isolation,
  not a security boundary: guest Java code can still access files and the
  network as the backend user. The child is limited to a 128 MB heap and is
  killed on timeout.
- Java's entry point is detected heuristically as the first public top-level
  type (or the first type when none is public); its simple name must match the
  program's public class name, as normal `javac` requires. A source file without
  a class/record/enum/interface declaration is rejected before compilation.
- Generated class files live in a per-request temporary directory that is
  deleted after the run. A timed-out compile keeps its directory for 30 s before
  cleanup, and directories older than `stale-work-dir-age` are swept at startup.
- C and C++ depend on the host toolchain. On the development machine GCC/G++
  6.3.0 are installed at `C:\MinGW\bin` but are **not on `PATH`**; the locator
  finds them there and puts that directory first on the compiler's `PATH` so
  `cc1.exe` can load its DLLs. A missing or incomplete compiler produces a
  truthful `available: false` and a `501`, not a fake result. Rust and Go use the
  same fail-closed rule; R runs under `Rscript` with the same availability and
  timeout rules. Native and interpreted code is process-isolated only; it can
  access files and the network as the backend user.
- Admission control is **in-memory and per instance**. The rate-limit key is the
  caller's remote address; forwarded headers are deliberately not trusted, so a
  deployment behind a proxy needs enforcement at the proxy or a verified client
  identity. The fixed window can allow a burst at a window boundary, and a
  multi-instance deployment shares no quota.
- The `429` path protects capacity, not fairness: a client that stays under its
  quota can still occupy all execution slots, and waiting requests give up after
  `acquire-timeout` rather than queueing.
- Request limits remain at the API boundary; output caps, the setup/execution
  timeouts and the compile/run timeouts are the executor-level limits available
  today.
- Cold GraalPy setup is bounded by `polyglotmesh.graalvm.setup-timeout` (60 s)
  but still takes ~22–30 s on this host and is not charged to the program's 5 s
  execution budget. There is no startup warm-up yet, so the first Python request
  after a restart is slow; under concurrent load the Day 27 audit saw two cold
  requests hit the 60 s setup budget before the engine warmed. The integration
  suites raise the setup budget to 180 s, but the browser client aborts at 90 s,
  so a heavily loaded cold start can still surface as a timeout in the UI.
- A native toolchain probe result is cached for the lifetime of the process,
  including a negative result. On the Day 27 audit a single `gcc --version` probe
  failed under heavy Python cold-start load and C stayed unavailable until the
  backend was restarted, while a cold restart verified GCC immediately. The
  behaviour is fail-closed (never a fake result), but a transient probe failure
  should be retried rather than cached; that is recorded as follow-up work.
- The `413` guard caps the whole JSON body, not each field: a request can fit
  under 1 MiB and still be rejected with `400` for oversized `code` or `input`.
  The filter buffers the accepted body in memory, so lower
  `polyglotmesh.security.max-request-bytes` on a memory-constrained host.
- These are application-level controls. They do not create an operating-system
  sandbox, a container boundary or a network policy; run the service in a
  restricted account or container for real isolation.
- **Process-tree termination is best-effort, not a guarantee.** Timeouts now call
  `ProcessTree.destroyForcibly`, which snapshots descendants and terminates the
  parent and captured descendants. A guest that detaches or re-parents a child
  during the snapshot, or spawns faster than the sweep, can still leave processes
  running. Windows Job Objects or Linux cgroups/PID namespaces are still required
  for an authoritative kill.
- **Native program memory is not capped.** The Java child has `-Xmx128m`, but
  compiled and interpreted native programs have no equivalent limit. Only
  wall-clock time is bounded, so a native program can consume host memory until
  the OS or container stops it.
- **Accounts and tokens are in-memory/stateless.** `POST /api/execute` and
  `GET /api/auth/me` require a valid JWT (Day 29), but `UserStore` is an
  in-memory map: accounts disappear on restart and are not shared between
  instances. There is no refresh token, password reset, email verification or
  server-side revocation list; logout only clears the cookie, so a copied token
  stays valid until it expires (default 1 h). Registration deliberately reveals
  whether an email is already registered (`409`), and login has no dedicated
  brute-force throttle beyond the general per-address execution quota. The
  execution quota is keyed by remote address, not by account identity.
- **Cookie/CSRF deployment assumptions.** The session cookie is HttpOnly,
  `SameSite=Lax` and `Secure` when the request is HTTPS. The `prod` profile trusts
  `X-Forwarded-Proto` for HTTPS behind the supplied private reverse proxy (never
  publish that backend directly); otherwise configure forwarded/secure handling
  deliberately. CSRF protection is disabled in favour of stateless `SameSite=Lax`;
  accepting cookies cross-site would require CSRF tokens. Rotating
  `POLYGLOTMESH_JWT_SECRET` invalidates all tokens.
- **Deployment artifacts need a Docker-capable host for runtime validation.** The
  Day 31 Dockerfiles, compose file and nginx configuration were statically reviewed
  only; Docker and nginx are not installed on the development machine. The `prod`
  profile was verified by integration tests and a live packaged-jar smoke run, not
  through a container or live nginx proxy.
- On the stock JDK 21 used here, GraalJS and GraalPy run in Truffle's fallback
  interpreter mode (no runtime compilation). Starting the jar on the installed
  GraalVM JDK enables compiled execution, but that is not required for
  correctness. GraalPy is noticeably slower to start in interpreter mode.
- JavaScript and Python execute in-process. Their `Context` sandbox denies
  host/IO/process access and enforces a timeout, but it does **not** impose a hard
  per-request CPU or memory quota, and it is not a container boundary. Do not
  describe it as production isolation.
- GraalPy's Python-visible environment is cleared before guest code runs. This
  closes `os.environ`, `os.getenv`, `posix.environ` and `nt.environ`, but it is a
  Python-level mitigation, not an OS boundary; native access is separately
  disabled, so a guest cannot re-read the process environment through a native
  extension.
- **Durable programs, in-memory accounts.** Saved programs are persisted in a
  file-backed H2 database (or the overridden H2 URL), but `UserStore` accounts still
  live in memory. After a restart, accounts disappear and re-registering creates a new
  account UUID, so rows keyed by the old `owner_id` are no longer reachable through the
  API. Persisting accounts is required for saved programs to survive a restart
  end-to-end. Execution history remains browser-local.
- **Single-instance embedded database and schema initialization.** The default H2 file
  database is intended for one backend process; this build pins `org.h2.Driver`, and
  `schema.sql` is idempotent startup DDL rather than a versioned migration tool
  (Flyway/Liquibase). Pointing at another database would require its driver and schema
  verification.
- **No pagination, quota or optimistic locking for programs.** `GET /api/programs`
  returns every program owned by the account, and concurrent updates use last-write-wins
  without an ETag/version field. Deletion is permanent after confirmation.
- Standard input is language-idiomatic: `readLine()`/`readAll()` for JavaScript,
  real `sys.stdin`/`input()` for Python, the child's real `System.in` for Java,
  and the process's real stdin for C, C++, Rust, Go and R (`scanf`, `std::cin`,
  `std::io::stdin`, `os.Stdin`, `readLines("stdin")`, ...). Ruby will get its own
  bridge with its adapter.
