# Day 27 - Toolchain Verification and Real Execution Testing

Date: 13 December 2026
Branch: `main`
Scope: verify the toolchain availability contract and real execution for every
registered language, document missing dependencies, and run the full regression
suite. No production code was changed on this day; the only code addition is one
host-independent integration test.

## 1. What was verified

- `GET /api/languages` and `POST /api/execute` against a running backend jar.
- GCC/G++, Ruby/JRuby, Rust (`rustc`, `cargo`), Go and R (`Rscript`) on the host.
- Real execution for every language the host can run: Hello World, arithmetic,
  loops, functions, standard input, compilation/syntax error, runtime error and
  timeout.
- The `501` path for every language the host cannot run.
- Frontend Run-button gating against the live availability map.
- The full backend and frontend regression suites.

Nothing was simulated. Every "SUCCESS" below came from a real program executed by
the backend; every unavailable language was recorded as `501`, not as output.

## 2. Toolchain audit

Checked with `Get-Command`, `where.exe`, direct executable probes and the vendor
install directories. A discoverable executable was not assumed to work: each
language is gated by the backend's real compile/script probe.

| Toolchain | Finding | Consequence |
|---|---|---|
| GCC 6.3.0 | Present at `C:\MinGW\bin\gcc.exe`; **not on `PATH`**; version probe returned `MinGW.org GCC-6.3.0-1` | C executes (locator finds the common location) |
| G++ 6.3.0 | Present at `C:\MinGW\bin\g++.exe`; **not on `PATH`** | C++ executes |
| Ruby | `ruby` and `jruby` not on `PATH`; no `C:\Ruby*`, `C:\Program Files\Ruby*`; no Ruby executor and no TruffleRuby dependency in `pom.xml` | Ruby reports unavailable and returns `501` |
| Rust | `rustc` and `cargo` not on `PATH`; `%USERPROFILE%\.cargo\bin` absent | Rust reports unavailable and returns `501` |
| Go | `go` not on `PATH`; `C:\Program Files\Go` and `C:\Go` absent | Go reports unavailable and returns `501` |
| R | `Rscript` not on `PATH`; `C:\Program Files\R` absent. The `R` command resolves only to a PowerShell alias (`Invoke-History`), which is not an R install | R reports unavailable and returns `501` |

No software was installed and no `PATH` was modified. Installation steps for the
missing toolchains are in
[`DEVELOPMENT_SETUP.md`](DEVELOPMENT_SETUP.md#11-installing-a-missing-toolchain).

## 3. Live availability map

`GET http://localhost:8080/api/languages` on the Day 27 backend:

| Language | `available` | Executes here |
|---|---|---|
| java | `true` | Yes |
| python | `true` | Yes |
| javascript | `true` | Yes |
| ruby | `false` | No - no runtime, no adapter |
| c | `true` | Yes |
| cpp | `true` | Yes |
| rust | `false` | No - no toolchain |
| go | `false` | No - no toolchain |
| r | `false` | No - no toolchain |

The map matched the disk audit exactly.

## 4. Real execution matrix

Each row is one `POST /api/execute` against the running jar. `input` was empty
unless noted. Standard output is shown without the trailing newline.

### Java - 8/8

| Test | Result | Output / diagnostic |
|---|---|---|
| Hello World | SUCCESS | `hello` |
| Arithmetic (`7 * 6`) | SUCCESS | `42` |
| Loop sum 1..5 | SUCCESS | `15` |
| Function `square(7)` | SUCCESS | `49` |
| Stdin `19 23` | SUCCESS | `42` |
| Syntax error | COMPILE_ERROR | compiler diagnostic, no stdout |
| Runtime error | RUNTIME_ERROR | `Exception in thread "main" java.lang.RuntimeException: boom` |
| Infinite loop | TIMEOUT | stopped by the execution timeout |

### Python - 8/8 warm

| Test | Result | Output / timing |
|---|---|---|
| Hello World | SUCCESS | `hello`; cold 30.36 s, warm 6.68 s, 2.42 s, 1.55 s |
| Arithmetic | SUCCESS | `42`; warm 1.84 s |
| Loop sum 1..5 | SUCCESS | `15` |
| Function `square(7)` | SUCCESS | `49` |
| Stdin `19 23` | SUCCESS | `42` |
| Syntax error | SYNTAX_ERROR | diagnostic, no stdout |
| Runtime error | RUNTIME_ERROR | diagnostic, no stdout |
| Infinite loop | TIMEOUT | stopped by the execution timeout |

Cold-start anomaly, recorded honestly: the first matrix run sent Python Hello
World and arithmetic while the GraalPy engine was still cold and another workload
was running; both hit the 60 s setup budget and returned `TIMEOUT`, while the next
six cases passed. A clean backend restart then served a cold Hello World in
30.36 s, followed by 2.42 s and 1.55 s. This is a cold-start cost, not a
functional failure.

### JavaScript - 8/8

| Test | Result | Output |
|---|---|---|
| Hello World | SUCCESS | `hello` |
| Arithmetic | SUCCESS | `42` |
| Loop sum 1..5 | SUCCESS | `15` |
| Function `square(7)` | SUCCESS | `49` |
| Stdin `19 23` | SUCCESS | `42` |
| Syntax error | SYNTAX_ERROR | diagnostic |
| Runtime error | RUNTIME_ERROR | `Error: boom` |
| Infinite loop | TIMEOUT | stopped by the timeout |

### C - 8/8

| Test | Result | Output / diagnostic |
|---|---|---|
| Hello World | SUCCESS | `hello` |
| Arithmetic | SUCCESS | `42` |
| Loop sum 1..5 | SUCCESS | `15` |
| Function `square(7)` | SUCCESS | `49` |
| Stdin `19 23` | SUCCESS | `42` |
| Compile error | COMPILE_ERROR | GCC diagnostic |
| Runtime error (stderr + exit 3) | RUNTIME_ERROR | `boom` |
| Infinite loop | TIMEOUT | killed by the run timeout |

Observed server-side execution times on the cold JVM: 14.4 s, 10.0 s, 15.5 s,
16.8 s, 13.5 s for the passing cases and 4.3 s for the compile error. GCC
compile cost dominates; the run itself is fast.

### C++ - 8/8

Same eight cases as C, all real `g++` builds: Hello World `hello`, arithmetic
`42`, loop `15`, function `49`, stdin `42`, `COMPILE_ERROR`, `RUNTIME_ERROR`
(`boom`, exit 3) and `TIMEOUT`. Combined C/C++ matrix: 16/16.

### Ruby, Rust, Go, R - 0 executed, all rejected correctly

`POST /api/execute` for each returned HTTP `501` with the uniform `ApiError` body
and **no** `success` or `output` field. They are not represented as executable.
Ruby fails for two independent reasons: no runtime and no adapter.

## 5. Backend and frontend integration

- `GET /api/languages` returns HTTP 200 and exactly the nine ids with a boolean
  `available`, matching the live toolchain state.
- `POST /api/execute` returns HTTP 200 with `success`, `status`, `output`,
  `stderr`, `error` and `executionTimeMs` for available languages; program-level
  failures (compile/syntax/runtime/timeout) keep HTTP 200 and are classified by
  `status`.
- Unavailable languages return HTTP 501 and are never given an execution result.
- Frontend: `WorkspacePage` enables Run only when the selected language's
  `available` flag is `true`; otherwise it shows the disabled reason. The
  availability fetch is covered by `frontend/src/services/languageApi.test.ts`
  (part of the 18 frontend tests). No frontend change was needed for Day 27.
- Standard input is delivered to every available language; stdout and stderr stay
  separate, and compiler diagnostics appear in `error`.

### New contract test

`backend/src/test/java/com/polyglotmesh/execution/LanguageAvailabilityContractIntegrationTest.java`
adds a host-independent check instead of hard-coding this machine's toolchain
state:

1. `executionAgreesWithTheAdvertisedAvailabilityOfEveryLanguage` - for every entry
   in `GET /api/languages`, an available language must return HTTP 200 with a
   boolean `success`, a non-blank `status` and `output`/`stderr`; an unavailable
   language must return HTTP 501 with the `ApiError` body and no `success` or
   `output`.
2. `everyRegisteredLanguageHasOneAvailabilityEntry` - all nine ids are present
   exactly once.

The suite raises the GraalVM setup budget to 180 s and disables rate limiting for
the nine sequential requests. It passed 2/2 (about 55 s standalone).

## 6. Regression results

| Check | Command | Result |
|---|---|---|
| Backend unit + integration | `mvn test` (all 36 test classes; run as class batches) | **237 tests, 0 failures, 0 errors, 15 skipped**, `BUILD SUCCESS` |
| Frontend tests | `npm test` | 2 files, **18 tests passed**, exit 0 |
| Frontend lint | `npm run lint` | oxlint, exit 0 |
| Frontend build | `npm run build` | built in 17.6 s, exit 0 (pre-existing large-chunk warning only) |

The backend suite was executed as three class batches plus
`PolyglotMeshApplicationTests` because repeated environment restarts cancelled
long single invocations. Every test class in `src/test/java` ran exactly once
across those invocations, and the per-class reports sum to the same suite total:
118 + 44 + 69 + 6 = 237. The 15 skips are the honest toolchain skips (Rust, Go and
R end-to-end suites plus the native locator's missing-toolchain cases), not
failures.

## 7. Remaining issues

1. **Cold GraalPy start.** The first Python request after a restart took ~30 s
   here and can exceed the 60 s setup budget under concurrent load. There is no
   startup warm-up, and the browser client aborts at 90 s. Recorded, not "fixed"
   on Day 27 because it is a runtime warm-up design decision rather than a
   verification defect.
2. **Negative probe caching.** A single `gcc --version` probe failed under heavy
   cold-start load and C stayed unavailable (501) until the next restart, while a
   cold restart verified GCC immediately. The behaviour is fail-closed and never
   fakes a result, but a transient probe failure should ideally be retried instead
   of cached for the process lifetime.
3. **Rust, Go and R are not installed**, so their real execution could not be
   verified on this host. Their adapters and discovery are covered by unit tests
   and their integration suites are skip-aware. Install steps are documented.
4. **Ruby cannot execute.** No runtime is installed and, independently, no Ruby
   adapter exists in the backend. Installing Ruby alone would not make it
   executable; a `RubyExecutor` is a separate feature.
5. **GCC 6.3.0 is old** and is not on `PATH`. It satisfies the current C and C++
   profiles, but newer language standards and library features may not be
   available with this compiler.
6. **No CI toolchain matrix.** This verification reflects one Windows host. The
   new contract test is host-independent, but a CI matrix with each toolchain
   installed would be needed to prove Rust, Go, R and Ruby end to end.

## 8. Reproduce

```powershell
# Build and start the backend
cd E:\PolyglotMesh\workspace\backend
$env:JAVA_HOME = 'E:\Program Files\Java'
& 'C:\Users\Keerthana\.maven\apache-maven-3.9.16\bin\mvn.cmd' -DskipTests package
& 'E:\Program Files\Java\bin\java.exe' -jar target\polyglotmesh-backend-0.0.1-SNAPSHOT.jar

# Availability
(Invoke-RestMethod 'http://localhost:8080/api/languages').languages |
    Select-Object id, available | Format-Table -AutoSize

# One real execution
$body = @{ language = 'java'; code = 'public class Main { public static void main(String[] a) { System.out.println(7 * 6); } }'; input = '' } | ConvertTo-Json
Invoke-RestMethod 'http://localhost:8080/api/execute' -Method Post -ContentType 'application/json' -Body $body

# Regressions
cd ..\backend; & 'C:\Users\Keerthana\.maven\apache-maven-3.9.16\bin\mvn.cmd' test
cd ..\frontend; npm test; npm run lint; npm run build
```
