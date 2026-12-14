# Day 28 - Full-System Testing and Final Stabilization

Date: 14 December 2026
Branch: `main`
Scope: comprehensive testing, security verification, regression testing and
documentation for the whole PolyglotMesh stack.

This was a stabilization day. **No production or frontend source code changed.**
The only additions are documentation: this report, [`SECURITY.md`](SECURITY.md),
and the Day 28 status updates in `README.md`, `backend/README.md` and
`frontend/README.md`.

## 1. Objectives

- Inspect the repository, execution architecture, adapters and frontend-backend
  integration.
- Exercise all nine registered languages against a live backend, using real
  programs only.
- Verify backend behaviour: status codes, structured responses, diagnostics,
  stdout/stderr separation, timeouts, output limits, cleanup, process
  termination and invalid-language handling.
- Inspect the actual isolation mechanisms and document security limitations.
- Verify the React frontend, including availability gating and request-level
  error handling.
- Run the full backend and frontend regression suites and report skips.
- Update documentation honestly and record the Week 4 completion.

Nothing below was simulated. Every `SUCCESS` is a real program executed by the
backend on this host. A language that could not run was recorded as `501`, not
as invented output.

## 2. Environment

| Item | Value |
|---|---|
| Host | Windows 11, Java 21.0.12 (GraalVM for JDK 21), Maven 3.9.16, Node 25.7.0 |
| Backend | `target/polyglotmesh-backend-0.0.1-SNAPSHOT.jar`, port 8080 |
| Frontend | Vite dev server, port 5173 |
| C / C++ toolchain | GCC / G++ 6.3.0 at `C:\MinGW\bin` (not on `PATH`; found by the locator) |
| Ruby, Rust, Go, R | Not installed on this host |

## 3. Live availability map

`GET /api/languages` matched the Day 27 host audit exactly:

| Language | `available` | Verified by real execution |
|---|---|---|
| java | `true` | Yes |
| python | `true` | Yes |
| javascript | `true` | Yes |
| ruby | `false` | No - no runtime, no adapter (`501`) |
| c | `true` | Yes |
| cpp | `true` | Yes |
| rust | `false` | No - toolchain missing (`501`) |
| go | `false` | No - toolchain missing (`501`) |
| r | `false` | No - toolchain missing (`501`) |

Python's first GraalPy context took **16.9 s** on a cold backend; warm runs were
fast. This is a known cold-start cost, not a failure.

## 4. Multi-language execution matrix

Eleven checks per available language, all through `POST /api/execute` with a
real request body. **55/55 passed.**

| Check | Java | Python | JavaScript | C | C++ |
|---|---|---|---|---|---|
| Hello World (`SUCCESS`) | pass | pass | pass | pass | pass |
| Arithmetic | pass | pass | pass | pass | pass |
| Conditional | pass | pass | pass | pass | pass |
| Loops | pass | pass | pass | pass | pass |
| Functions | pass | pass | pass | pass | pass |
| Arrays / collections | pass | pass | pass | pass | pass |
| Standard input (two integers, sum `42`) | pass | pass | pass | pass | pass |
| Multi-line standard output | pass | pass | pass | pass | pass |
| Syntax / compile error | `COMPILE_ERROR` | `SYNTAX_ERROR` | `SYNTAX_ERROR` | `COMPILE_ERROR` | `COMPILE_ERROR` |
| Runtime error | `RUNTIME_ERROR` | `RUNTIME_ERROR` | `RUNTIME_ERROR` | `RUNTIME_ERROR` | `RUNTIME_ERROR` |
| Timeout (infinite loop) | `TIMEOUT` | `TIMEOUT` | `TIMEOUT` | `TIMEOUT` | `TIMEOUT` |

Sample outputs confirmed the programs really ran: `hello`, `42`, `odd`, `15`,
`49`, `10`, and `one\ntwo\nthree`.

### Unavailable languages

| Language | HTTP | Body |
|---|---|---|
| ruby | `501` | `ApiError` naming the language; **no** `success` or `output` field |
| rust | `501` | same |
| go | `501` | same |
| r | `501` | same |

The adapters exist and are unit-tested for Rust, Go and R, but this host has no
toolchain. Ruby has no executor. Nothing is faked.

## 5. Backend verification

### Request-level contract

| Check | Result |
|---|---|
| Unknown language (`cobol`) | HTTP `400`, `ApiError` listing the nine known ids |
| `GET /api/execute` | HTTP `405` Method Not Allowed |
| Wrong content type (`text/plain`) | HTTP `415` Unsupported Media Type |
| Oversized body (1.1 MB) | HTTP `413`, correct `ApiError` with the 1,048,576-byte limit (body confirmed with `curl`; PowerShell/.NET drops the body on the early response) |
| Output cap | 200,000 characters requested; response truncated to 100,019 characters ending in `[output truncated]` |
| Rate limit | Requests 1-60 succeeded; request 61 returned `429` with `Retry-After: 60` |
| Concurrency (4 slots) | 8 simultaneous infinite loops: 4 returned `200/TIMEOUT`, 4 returned `429` "The execution service is busy. Try again shortly." |

The concurrency probe used eight simultaneous `curl` processes after PowerShell
jobs proved to be timing-skewed.

### Cleanup and process termination

After the matrix and probes:

- No `polyglotmesh-*` temporary directories remained under `%TEMP%`.
- No stray compiler or child processes remained; only the backend JVM was
  running while it was up.
- The backend log contained only the expected `NativeCompilerLocator` warnings
  for missing Rust, Go and R toolchains.

## 6. Security verification

The live checks confirmed the enforced controls and the real limitations. The
full threat model is in [`SECURITY.md`](SECURITY.md).

| Probe | Result |
|---|---|
| Python `len(os.environ)` | `0` (environment cleared for the guest) |
| Python `open("C:/Windows/win.ini")` | `PermissionError` - IO access denied by the context |
| Java child `System.getenv().size()` | `3` (no backend secrets; the JDK injects one) |
| Java child `new FileInputStream("C:/Windows/win.ini")` | **readable** |
| C `getenv("USERNAME")` | `absent` (environment cleared) |
| C `fopen("C:\\Windows\\win.ini")` | **readable** |

Enforced controls verified: request-size guard, strict JSON contract, field
length limits, unknown-language rejection, per-client rate limit, bounded
concurrency, output caps, timeout enforcement, per-request private directories,
environment clearing and error-disclosure hygiene.

**Key finding:** the GraalVM context (JavaScript, Python) is the only path with
meaningful in-process restrictions. Java runs in a child JVM and native
languages run as ordinary child processes. These are **process isolation, not
security sandboxes**: they can read host files (confirmed above), write files,
open sockets and spawn further processes as the backend user. Killing the direct
child does not guarantee that grandchildren die, native memory is not capped, and
the API has no authentication. A public deployment must add an OS/container
boundary, authentication and process-tree limits. See `SECURITY.md` sections 4
and 5.

## 7. Frontend verification

### Live browser checks

The workspace was opened at `http://localhost:5173/workspace` with the backend
running. For all nine languages the Run button state and note were correct:

| Language | Run | Note |
|---|---|---|
| java | enabled | normal Run note |
| python | enabled | normal Run note |
| javascript | enabled | normal Run note |
| c | enabled | normal Run note |
| cpp | enabled | normal Run note |
| ruby | disabled | "Ruby is not available on this backend. Run stays disabled." |
| rust | disabled | "Rust is not available..." |
| go | disabled | "Go is not available..." |
| r | disabled | "R is not available..." |

A real JavaScript Run from the browser produced `Hello PolyglotMesh!`,
`SUCCESS`, `85 ms` and a new history entry, proving end-to-end API
communication, stdout rendering, status labelling, timing and browser-local
history.

### Request-level error handling

`OutputPanel` maps request failures to explicit hints instead of mixing them
into program output:

| Backend response | UI behaviour |
|---|---|
| `400` | Invalid-request hint; no fake output |
| `405` | Method/contract hint |
| `413` | Payload-too-large hint |
| `415` | Content-type hint |
| `429` | Busy/rate-limit hint, points at retrying later |
| `500` | Server-error hint, details stay server-side |
| `501` | Language-unavailable hint |
| `status === 0` | Unreachable backend / request timeout |

Monaco, language selection, per-language starter code, the stdin panel, the
running state, separate stdout/stderr/diagnostic blocks, execution time and the
responsive pane layout were all exercised in the browser.

### Frontend regression results

| Command | Result |
|---|---|
| `npm test` | 2 files, **18/18 tests passed** |
| `npm run lint` | exit `0`, no findings |
| `npm run build` | exit `0`, `✓ built in 10.19s` |

## 8. Backend regression results

`mvn test` on the full suite, single run:

| Metric | Result |
|---|---|
| Tests run | **237** |
| Failures | **0** |
| Errors | **0** |
| Skipped | **15** |
| Test classes | 36 |
| Build | `BUILD SUCCESS` |

The 15 skips are the deliberate skip-aware suites: Rust, Go and R end-to-end
tests (their toolchains are absent) and native-locator cases for missing
toolchains. No test was removed or weakened. No genuine regression was found.

## 9. Final system verification

| Check | Result |
|---|---|
| Backend starts | Yes, `/api/health` = `UP` |
| Frontend starts | Yes, `http://localhost:5173` returns HTTP 200 with `<title>PolyglotMesh</title>` |
| API communication | Verified from the browser and from scripted requests |
| Supported languages execute | Java, Python, JavaScript, C, C++ all pass |
| Availability accurate | Live map matches the host audit |
| Error responses consistent | One `ApiError` shape; statuses as documented |
| Git tree | Only intended documentation changes |

Both servers were stopped after verification; ports 8080 and 5173 are free.

## 10. Files changed on Day 28

| File | Change |
|---|---|
| `docs/SECURITY.md` | New security model, live findings, residual risks and pre-exposure recommendations |
| `docs/DAY28_FINAL_VERIFICATION.md` | This report |
| `README.md` | Day 28 status, roadmap row and Week 4 completion summary |
| `backend/README.md` | Day 28 verification entry and links to the security model |
| `frontend/README.md` | Day 28 live UI verification |

No Java, TypeScript, configuration, test or build files were modified.

## 11. Remaining limitations

1. Ruby, Rust, Go and R cannot run on this host. They return `501`; installing a
   toolchain makes the language available after the next backend start with no
   code change.
2. Java and native execution are process-isolated, not sandboxed (file, network
   and child-process access remain).
3. Only the direct child process is forcibly killed; grandchildren may survive.
4. Native memory use is not capped; only wall-clock time is bounded.
5. The first GraalPy run after a cold start can take tens of seconds.
6. Rate limiting and concurrency are in-memory, per instance, and reset on
   restart; there is no authentication.
7. CORS and actuator/Swagger exposure are configured for development, not for
   public production use.
8. Save and Share remain unimplemented and are shown as disabled.

## 12. Remaining improvements

- Run executions in a disposable container or micro-VM with a read-only
  filesystem, no network and cgroup CPU/memory/PID limits.
- Kill process trees (Windows Job Objects or Linux cgroups/PID namespaces).
- Add authentication and per-user quotas.
- Warm GraalPy at startup or isolate it in a memory-capped worker.
- Restrict Swagger UI and actuator endpoints in production.
- Add the missing toolchains to CI so Rust, Go and R are exercised there.

## 13. Week 4 completion summary (Days 22-28)

Week 4 turned the workspace from "the backend exists" into a verified
browser-to-backend product.

| Day | Outcome |
|---|---|
| 22 | Verified browser-to-backend execution end to end: CORS, STDIN, timeouts, stale results and request-level errors; fixed CORS on the early `413` response. |
| 23 | Execution UI polish: friendly status labels, separated and de-duplicated output, empty/error states, spinner, duplicate-Run prevention, Clear action and formatted timing. |
| 24 | Browser-local execution history: newest-first list, open in editor, run again, clear, empty/corrupt/unavailable-storage handling, 20-entry cap and tests. |
| 25 | Real C and C++ execution through a discovered and verified native compiler, separate compile/run budgets, stdin/stdout/stderr, compiler-vs-runtime errors and backend-confirmed Run gating. |
| 26 | Rust, Go and R support: per-language toolchain discovery and verification, compiled Rust/Go plus interpreted R, shared native timeouts and skip-aware tests. |
| 27 | Toolchain verification: live availability audit, real-execution matrix for every available language, a host-independent availability-contract test and installation instructions. |
| 28 | Full-system testing and stabilization: 55/55 execution checks, request-contract and security probes, browser UI verification, 237 backend and 18 frontend tests green, security model documented and the working tree finalized. |

**Week 4 result:** five of nine languages (Java, Python, JavaScript, C, C++)
execute on this host from both the REST API and the workspace; Ruby, Rust, Go
and R return an honest `501` and are visibly disabled. The frontend never
offers a language the backend cannot run. The backend enforces request limits,
quota and timeouts and reports diagnostics without leaking internals. All
regression suites pass. The main outstanding risk is isolation: the current
design is safe for trusted or local use but needs a real OS/container boundary
and authentication before public exposure, as documented in
[`SECURITY.md`](SECURITY.md).

## 14. Reproduce

```powershell
# Backend
cd E:\PolyglotMesh\workspace\backend
& 'C:\Users\Keerthana\.maven\apache-maven-3.9.16\bin\mvn.cmd' -DskipTests package
& 'E:\Program Files\Java\bin\java.exe' -jar target\polyglotmesh-backend-0.0.1-SNAPSHOT.jar

# Availability
Invoke-RestMethod http://localhost:8080/api/languages

# One real execution
$body = @{ language='javascript'; code='console.log("hello");'; input='' } | ConvertTo-Json
Invoke-RestMethod http://localhost:8080/api/execute -Method Post -ContentType 'application/json' -Body $body

# Regressions
& 'C:\Users\Keerthana\.maven\apache-maven-3.9.16\bin\mvn.cmd' test
cd ..\frontend; npm test; npm run lint; npm run build
```
