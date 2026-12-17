# PolyglotMesh

A multi-language online compiler platform for writing, running and sharing code directly in the browser.

PolyglotMesh is built on **Java 21 + GraalVM** and uses the **GraalVM Polyglot API** to execute multiple
languages inside a single JVM process — no external execution service, container runtime or third-party
judge is involved.

> **Project status:** Final integration complete; Day 31 adds CORS fixes, production-profile hardening, final integration tests and deployment preparation. Week 4 completed on Day 28; Day 30 adds account-scoped saved-program management.
> The REST backend executes Java, Python, JavaScript, C, C++, Rust, Go and R for real when their
> runtime or toolchain is installed, reports available
> languages, enforces rate/concurrency limits, validates and size-limits requests, bounds setup,
> execution, compilation and run time separately, returns separate stdout/stderr with a status
> classification and compiler diagnostics, and exposes request correlation ids, execution metrics
> and structured outcome logs. Day 19 expands execution-engine reliability coverage across
> language constructs, standard input, request isolation, controlled concurrency and quota
> enforcement. Day 20 publishes an OpenAPI 3.1 document and Swagger UI and verifies the documented
> contract with integration tests. Day 21 connects the workspace Run button to `POST /api/execute`,
> so supported languages can now be run from the UI with stdout, stderr, diagnostics, status and
> timing shown. Day 22 verifies the browser-to-backend integration end to end, including CORS,
> STDIN, timeouts, stale results and request-level errors, and fixes CORS on the early `413`
> response. Day 23 labels outcomes, separates and de-duplicates output, explains empty and failed
> results, formats execution time, adds a Clear action and prevents duplicate Run submissions.
> Day 24 adds a browser-local execution history: completed runs are listed newest first, can be
> reopened in the editor or run again, handle empty, corrupt and unavailable storage honestly, and
> are capped at 20 entries. Day 25 adds real C and C++ execution through a discovered and verified
> native compiler, with separate compile/run budgets, stdin/stdout/stderr, compiler-vs-runtime
> errors and a frontend Run button enabled only when the backend confirms the language is
> available. Day 26 extends the same native layer to Rust and Go (compiled with `rustc` and `go`)
> and R (interpreted by `Rscript`), each gated by a real toolchain probe. Day 27 verifies every
> registered language against the live API: a host-independent availability-contract test proves
> that a language reported `available: true` returns a normal execution result while an unavailable
> language returns `501`, the real-execution matrix covers Java, Python, JavaScript, C and C++
> (Hello World, arithmetic, loops, functions, stdin, compile/syntax errors, runtime errors and
> timeouts), and the missing Rust, Go, R and Ruby toolchains are documented with installation
> steps. Day 28 runs the final full-system pass: a real 11-check execution matrix for every
> runnable language (55/55 checks on Java, Python, JavaScript, C and C++), request-contract and
> security probes against the live API, browser verification of Run gating and error handling,
> and the complete regression suites (237 backend tests, 18 frontend tests). It also publishes the
> [`security model`](docs/SECURITY.md) and the
> [`Day 28 verification report`](docs/DAY28_FINAL_VERIFICATION.md).
> Day 29 adds essential authentication and security hardening: Spring Security with stateless JWT
> (HS256 via jjwt), registration, login, logout and session lookup endpoints, BCrypt password
> hashing, an HttpOnly `SameSite=Lax` session cookie (also accepted as `Authorization: Bearer` for
> non-browser clients), and protection for `POST /api/execute` and `GET /api/auth/me`. The frontend
> adds sign-in and registration pages, a protected workspace route, sign-out, expired-session
> handling and never stores credentials in web storage. Execution cleanup now kills the captured
> process tree on a best-effort basis. Accounts are held in memory for v1.0, the signing key must be
> supplied through `POLYGLOTMESH_JWT_SECRET`, and no server-side execution history exists. Results
> and limitations are in the
> [`Day 29 report`](docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md).
> Day 30 adds account-scoped program management: authenticated `POST`, `GET`, `PUT`, `DELETE`
> and duplicate endpoints under `/api/programs`, validated program fields, parameterized JDBC
> storage in a file-backed embedded H2 database created from `schema.sql`, and strict per-owner
> isolation. The workspace now enables Save and Save Changes, shows a Saved Programs panel with
> Open / Edit / Delete / Duplicate actions, and confirms deletion by program title without
> executing code or discarding unsaved editor content. Accounts still live in memory; saved
> programs are durable rows keyed by account UUID, so account persistence is required for them
> to remain reachable after a restart. Results and limitations are in the
> [`Day 30 report`](docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md).
> Day 31 completes final integration, testing and deployment preparation: browser CORS now
> permits `PUT` and `DELETE` preflight for program updates/deletes, allowed origins are
> configurable with `POLYGLOTMESH_CORS_ALLOWED_ORIGINS`, a production profile disables
> OpenAPI/Swagger and metrics and enables trusted-proxy HTTPS handling for `Secure` cookies,
> and same-origin Docker/nginx deployment assets plus a runbook are supplied. A final
> cookie-based integration journey and production-profile tests were added. Docker and nginx
> were unavailable on the development machine, so the container/proxy files were statically
> reviewed but not built or run there. See [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) and the
> [`Day 31 report`](docs/DAY_31_FINAL_INTEGRATION_REPORT.md).
> Ruby remains editor-only because neither a Ruby runtime nor an adapter is present; Rust, Go and R
> are editor-only only on hosts where their toolchains are missing.

---

## Planned Features

- Multi-language code editor (Java, Python, JavaScript, Ruby, C, C++, Rust, Go, R)
- Language-aware starter code and syntax highlighting
- Program input (stdin) and output panels
- Account-scoped program saving and management (implemented Day 30); sharing is still planned
- Light and dark editor themes
- Execution powered by the GraalVM Polyglot API (Java, Python and JavaScript) plus verified
  host toolchains for C, C++, Rust, Go and R (Ruby is the remaining editor mode without an
  execution integration)

## Technology Stack

| Layer | Technology |
|---|---|
| Primary language | Java 21 |
| Multi-language runtime | GraalVM for JDK 21 |
| Polyglot integration | GraalVM Polyglot API |
| Build tool | Maven |
| Backend framework | Spring Boot |
| Authentication | Spring Security + JWT (jjwt 0.12.6), implemented Day 29 |
| Database | Spring JDBC + embedded file-backed H2 (Day 30 saved programs); accounts remain in memory |
| Frontend | React.js + TypeScript |
| Frontend build tool | Vite |
| UI styling | Tailwind CSS |
| Code editor | Monaco Editor |
| API style | REST |
| API testing | Postman |

Authentication and JWT are **implemented** (Day 29) with Spring Security and jjwt. Saved programs
are **implemented** (Day 30) and persisted in a local embedded H2 database through Spring JDBC;
accounts are still held in memory, and sharing and server-side execution history are still planned
and **not implemented yet**.

## Repository Structure

```
PolyglotMesh/
├── frontend/       React + TypeScript + Vite client (Dockerfile, nginx.conf)
├── backend/        Spring Boot + Java 21 service (Dockerfile, prod profile)
├── docs/           Project, security, deployment and verification documentation
├── screenshots/    Reference screenshots of the running application
├── docker-compose.yml
├── .env.example    Compose secret/database template (copy to gitignored .env)
├── README.md
└── .gitignore
```

## Getting Started

```bash
git clone https://github.com/sthtavarthi-maker/PolyglotMesh.git
cd PolyglotMesh
```

### Backend

Requires Java 21 and Maven 3.9+. C, C++, Rust, Go and R execution additionally need their
toolchains (`gcc`/`g++`, `rustc`, `go`, `Rscript`); the backend finds them on `PATH` or in common
install locations and verifies each with a real compile or script check. Languages without a
working toolchain are reported unavailable rather than simulated. On the current development
machine only GCC/G++ are installed, so C and C++ execute while Rust, Go and R report `501`. Ruby
has neither an installed runtime nor an adapter, so it also reports `501` and stays editor-only.
Installation steps for the missing toolchains are in
[`docs/DEVELOPMENT_SETUP.md`](docs/DEVELOPMENT_SETUP.md#11-installing-a-missing-toolchain).

Authentication requires a JWT signing secret with no default. Set an environment variable of at
least 32 bytes before starting the backend; the application refuses to start without it:

```powershell
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"  # e.g. output of: openssl rand -base64 48
cd backend
mvn spring-boot:run      # http://localhost:8080
```

A file-backed H2 database is created automatically at `backend/data/polyglotmesh` (ignored by Git)
the first time the backend starts; the `programs` table is created idempotently from
`schema.sql`. Override `POLYGLOTMESH_DB_URL`, `POLYGLOTMESH_DB_USERNAME` or
`POLYGLOTMESH_DB_PASSWORD` if needed (the configured driver is H2). Accounts remain in memory, so
re-registering after a restart creates a new account id and old programs are not reachable.

The automated backend tests supply a test-only key and an in-memory H2 datasource through Maven
Surefire, so `mvn test` needs no environment setup or database service. `mvn clean verify` runs
the full test suite and builds the executable jar. See
[`backend/README.md`](backend/README.md) for the endpoints, configuration,
supported languages and known limitations.

### Frontend

Requires Node.js 20.19+ (verified with 25.7.0).

```bash
cd frontend
npm install
npm run dev      # http://localhost:5173
```

Start the backend first: register or sign in at `/register` or `/login`, then open `/workspace`.
The workspace Run button calls `http://localhost:8080/api/execute` with the session cookie
(override the base URL with `VITE_API_BASE_URL`). Save stores the current editor content in your
account, the Saved Programs panel can Open, Edit, Delete or Duplicate saved programs, and opening
or duplicating code never runs it. Run `npm test` in `frontend/` for the Vitest suite, including
the authentication and saved-program tests. See [`frontend/README.md`](frontend/README.md) for all
frontend scripts and the `src/` layout.

The verified local development environment (tool versions, known PATH issues, and how to re-check
everything) is documented in [`docs/DEVELOPMENT_SETUP.md`](docs/DEVELOPMENT_SETUP.md).

### Production-like deployment

Day 31 supplies a same-origin deployment setup in [`docker-compose.yml`](docker-compose.yml):
nginx serves the production frontend build (with `VITE_API_BASE_URL=/`) and proxies `/api/` to a
private backend container running the `prod` profile with a persistent H2 volume. Copy
[`.env.example`](.env.example) to `.env`, set `POLYGLOTMESH_JWT_SECRET`, build the backend jar,
then follow [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md). The deployment guide also documents TLS
termination, health checks, backup, security checks and limitations. Docker and nginx are not
installed on the development machine, so those container/proxy artifacts are prepared and
statically reviewed only and remain to be executed on a Docker-capable host.

## Screenshots

| Landing page | Compiler workspace, Monaco (dark) | Compiler workspace, Monaco (light) |
|---|---|---|
| ![Landing page](screenshots/day5-landing-page.png) | ![Workspace with Monaco, dark theme](screenshots/day7-workspace-monaco-dark.png) | ![Workspace with Monaco, light theme](screenshots/day7-workspace-monaco-light.png) |

## Development Roadmap

| Day | Scope |
|---|---|
| 1 | Project initialization and repository structure |
| 2 | Development environment verification |
| 3 | React + TypeScript application initialization |
| 4 | Tailwind CSS styling and routing |
| 5 | Landing page |
| 6 | Compiler workspace UI |
| 7 | Monaco Editor integration |
| 8 | Nine-language editor support (Java, Python, JavaScript, Ruby, C, C++, Rust, Go, R; editor-only for the six new modes) |
| 9 | Backend architecture and the unified execution API (still `501` until adapters land) |
| 10 | GraalVM integration and real JavaScript execution on GraalJS |
| 11 | Real Python execution on GraalPy |
| 12 | Real Java execution with the JDK compiler and an isolated child JVM |
| 13 | Language discovery (`GET /api/languages`), admission control, compile timeout and cleanup |
| 14 | Operational finalization: graceful shutdown, build metadata, final verification and documentation |
| 15 | Backend security hardening: body-size guard, strict JSON, sandbox assertions and security tests |
| 16 | Execution resource management: separate setup/execution/compile budgets, bounded sandbox pool and cleanup |
| 17 | Execution diagnostics: separate stdout/stderr, status classification, compiler diagnostics and safe errors |
| 18 | Observability: request correlation ids, execution counters/timers by language and outcome, structured logs |
| 19 | Execution engine reliability: language constructs, stdin, isolation, controlled concurrency and quota-enforcement tests |
| 20 | API documentation: OpenAPI 3.1 document, Swagger UI and contract tests for execution, languages and errors |
| 21 | Frontend integration: workspace Run calls `POST /api/execute` and renders status, stdout, stderr, diagnostics and timing |
| 22 | Integration verification: browser-to-backend execution, CORS, STDIN, timeout, stale-result and request-error coverage; early `413` CORS fix |
| 23 | Execution UI: friendly status labels, separated and de-duplicated output, empty/error states, spinner, duplicate-Run prevention, Clear action and formatted timing |
| 24 | Execution history: browser-local storage of completed runs, newest-first list, open in editor, run again, clear, empty/corrupt/unavailable-storage handling and tests |
| 25 | C and C++ execution: native compiler discovery and verification, compile/run isolation with separate timeouts, stdin/stdout/stderr, compiler-vs-runtime errors, language-status API and backend-confirmed frontend Run gating |
| 26 | Rust, Go and R execution: per-language toolchain discovery and verification, compiled Rust/Go plus interpreted R, shared native timeouts and limits, honest availability and skip-aware tests |
| 27 | Toolchain verification: live availability audit for GCC/G++, Ruby, Rust, Go and R; real-execution matrix for every available language; host-independent availability-contract test; installation instructions and Day 27 report |
| 28 | Full-system testing and stabilization: 55/55 live execution checks, request-contract and security probes, browser Run-gating verification, full regression suites, security model and Day 28 report |
| 29 | Essential authentication and security hardening: Spring Security + JWT, register/login/logout/me, BCrypt hashing, HttpOnly cookie sessions, protected execution API, frontend auth pages and route guard, process-tree cleanup hardening and Day 29 report |
| 30 | Program management: saved programs persisted through Spring JDBC/H2, authenticated CRUD/list/duplicate API with ownership isolation, Save/Save Changes modal, Saved Programs panel with Open/Edit/Delete/Duplicate, tests and Day 30 report |
| 31 | Final integration, testing and deployment preparation: CORS `PUT`/`DELETE` fix and preflight tests, cookie-based end-to-end journey test, production profile disabling docs/metrics with trusted-proxy `Secure` cookie handling, Docker/nginx/compose assets, deployment runbook, full regressions and Day 31 report |

Week 4 is complete. Java, Python, JavaScript, C and C++ execute from both the REST API and the
workspace on the current host; Rust, Go and R execute on hosts where their toolchains are
installed. Ruby remains editor-only and every unavailable language returns an honest `501`.
Day 28 confirms the full system against the live API, documents the isolation limits in
[`docs/SECURITY.md`](docs/SECURITY.md), and records the results in
[`docs/DAY28_FINAL_VERIFICATION.md`](docs/DAY28_FINAL_VERIFICATION.md).

Day 29 adds account authentication and hardens the execution boundary: `/api/execute` now requires
a valid JWT, the frontend gates `/workspace` behind sign-in, and timeouts attempt to terminate the
child process tree rather than only the direct child. Accounts are in memory for v1.0 and the
signing key must be provided through `POLYGLOTMESH_JWT_SECRET`. The design, verification results,
residual risks and pre-exposure recommendations are recorded in
[`docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md`](docs/DAY_29_SECURITY_AUTHENTICATION_REPORT.md)
and [`docs/SECURITY.md`](docs/SECURITY.md).

Day 30 adds saved-program management: authenticated CRUD, listing and duplication endpoints store
validated programs through parameterized JDBC in a file-backed H2 database, each owned by the
signed-in account, and the workspace enables Save/Save Changes plus a Saved Programs panel with
Open, Edit, Delete confirmation and Duplicate actions. Opening or duplicating code never executes
it, and the existing Monaco editor, themes, Run gating and execution history are preserved.
Accounts remain in memory, so durable programs keyed by account UUID are not reachable after a
restart until account persistence is added. The implementation, verification and limitations are
recorded in
[`docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md`](docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md).

Day 31 closes the integration gaps found in the final audit: real browser preflights for program
`PUT` and `DELETE` now succeed for allowed origins, origins are configurable for deployment, the
production profile removes Swagger/OpenAPI and metrics while handling `X-Forwarded-Proto` only
behind the documented private proxy, and deployment assets/documentation are provided. The
container/proxy artifacts were not runtime-verified on the development machine because Docker and
nginx are absent. Results, test counts and residual deployment limitations are in
[`docs/DAY_31_FINAL_INTEGRATION_REPORT.md`](docs/DAY_31_FINAL_INTEGRATION_REPORT.md) and the
runbook is [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).
Further weekly plans are added as the project progresses.

## License

No license has been chosen yet. All rights reserved until a license is added.
