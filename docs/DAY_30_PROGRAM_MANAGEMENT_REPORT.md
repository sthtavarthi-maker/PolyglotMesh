# Day 30 – Program Management: Save, Load and Manage Programs

Date: 16 December 2026
Branch: `main`
Scope: account-scoped saved programs with backend persistence, create/list/get/update/delete/duplicate endpoints, a frontend Save flow, Saved Programs panel, metadata editing, delete confirmation, duplication and tests/documentation.

Day 30 builds on the Day 29 authentication layer. It does **not** start Day 31 and does
not add AI assistance, collaboration, sharing, multi-file compilation, cloud sync,
analytics, complex folders, real-time collaboration or an unrelated redesign.

## 1. Executive Summary

- **Backend program management implemented.** Six authenticated endpoints are available
  under `/api/programs`: create (`POST`, `201`), list (`GET`, `200`, current account only,
  newest first), get (`GET /{id}`, `200`), update (`PUT /{id}`, `200`), delete
  (`DELETE /{id}`, `204`) and duplicate (`POST /{id}/duplicate`, `201`). Each response
  carries `id`, `title`, `description`, `sourceCode`, `language`, `owner`, `createdAt`
  and `updatedAt`.
- **Database persistence added.** Programs are stored through Spring JDBC in a
  file-backed embedded H2 database by default (`./data/polyglotmesh`), with the
  `programs` table and owner/recency index created idempotently from
  `backend/src/main/resources/schema.sql`. Tests use a separate in-memory H2 database.
  Accounts themselves remain in the Day 29 in-memory `UserStore` (see limitations).
- **Ownership and validation enforced server-side.** The owner is resolved from the
  authenticated JWT principal on every request; request bodies have no owner or id field
  and unknown JSON fields are rejected. Missing programs, malformed ids and programs
  owned by another account all return the same safe `404 Program not found.`. All SQL
  uses parameterized `JdbcTemplate` statements, timestamps are refreshed on update, and
  a fixed `" (copy)"` suffix (kept within the 120-character title limit) distinguishes
  duplicates.
- **Frontend Save and Saved Programs implemented.** The toolbar Save action is enabled.
  The Save Program modal collects a title and optional description and shows the selected
  language and current editor content summary. The Saved Programs panel lists cards with
  title, language, last-updated date, short description and Open / Edit / Delete /
  Duplicate actions, plus loading, error/retry and the exact empty state. Opening loads
  code and language into Monaco without executing it; Save Changes updates the open
  record in place and refreshes `updatedAt`; Delete asks for confirmation naming the
  program and refreshes from the server; Duplicate creates an independent copy without
  changing the editor.
- **Dedicated API client.** `frontend/src/services/programApi.ts` centralizes all
  `/api/programs` calls with `credentials: 'include'`, shared `API_BASE_URL`, response
  validation, typed errors and readable handling for `400`, `401`, `403`, `404`, `413`,
  `500`, unreadable payloads, timeouts and unreachable backends. A `401` expires the
  session and redirects to sign-in.
- **Verified.** Full backend suite: **287 tests, 0 failures, 0 errors, 15 skipped**
  (`BUILD SUCCESS`, 7 min 12 s). New/updated suites: `ProgramIntegrationTest` 14/14,
  `RequestSizeLimitFilterTest` 7/7, `ApiDocumentationIntegrationTest` 15/15. A live
  packaged-jar smoke run against a temporary file-backed H2 database passed **45/45
  checks**. Frontend: **8 files, 91 tests passed**, `npm run lint` clean and
  `npm run build` succeeded.

## 2. Scope and Constraints

**In scope**

- Program fields, validation and ownership for the authenticated account.
- Backend CRUD, listing, duplication, persistence, authorization isolation and error
  handling.
- Frontend Save dialog, Saved Programs panel, Open/Edit/Delete/Duplicate actions,
  Save Changes, loading/empty/error states, notifications and API error/session handling.
- Tests, OpenAPI updates and documentation.

**Out of scope (not started)**

- Day 31 final integration, testing and deployment preparation.
- Sharing/collaboration, AI assistant, multi-file projects, folders, cloud sync,
  analytics, real-time features or bundling saved programs into execution.
- Account persistence or migration of the Day 29 in-memory `UserStore`.
- Execution sandbox changes. Saved code is ordinary program text and still runs only
  through the existing authenticated `POST /api/execute` pipeline.

**Constraints respected**

- Existing Monaco editor, themes, language selection, drafts, Run gating, execution
  output, browser history and Day 29 authentication are preserved.
- No client-supplied owner is trusted; no SQL is built from request values; no database
  credentials are committed or returned.
- Saving, opening and duplicating never call `/api/execute` and never cause a page reload.
- No unsaved editor content is discarded by Save, Cancel, Edit metadata, Delete or
  Duplicate actions. History remains browser-local.

## 3. Pre-Change Audit and Implementation Plan

The repository was audited before edits. The tree was clean at Day 29 commit `c20eab2`
and matched `origin/main`. Day 29 authentication (JWT cookies, `UserStore`,
`SecurityConfig`, protected `/api/execute`) was present. There was no database
configuration, dependency or schema, and accounts lived only in memory.

| Area before Day 30 | Day 30 response |
|---|---|
| No program entity, repository, service or endpoints | Added `Program`, `ProgramRepository`, `ProgramService`, `ProgramController`, DTOs and exception mapping. |
| No persistence dependencies or datasource | Added Spring JDBC + H2, file-backed default datasource, in-memory test datasource and `schema.sql`. |
| Save button disabled with "Not implemented yet" | Enabled Save; toolbar switches to Save Changes while a saved program is active; Share stays disabled. |
| No saved-program API client | Added `programApi.ts` and shared program types with cookie credentials and typed errors. |
| No saved-program UI | Added Save Program/Edit dialog, delete confirmation dialog and Saved Programs panel in the existing workspace layout. |
| `/api/programs` would be treated as unknown/public path | Added `/api/programs` and `/api/programs/**` to protected paths. |
| Body-size guard covered only execute and auth POSTs | Extended to `/api/programs` POST, `/api/programs/{id}` PUT and `/api/programs/{id}/duplicate` POST. |
| OpenAPI described execution and auth only | Documented program endpoints, schemas, security and error responses; contract tests extended. |

## 4. Architecture and Request Flow

1. The browser sends program requests to `${API_BASE_URL}/api/programs...` with
   `credentials: 'include'`; the HttpOnly session cookie is attached automatically.
2. `RequestSizeLimitFilter` buffers only guarded JSON requests (POST `/api/programs`,
   PUT `/api/programs/{id}`, POST `/api/programs/{id}/duplicate`, plus existing execute
   and auth POSTs) up to `polyglotmesh.security.max-request-bytes` (1 MiB), returning
   early `413` when exceeded.
3. Spring Security's `JwtAuthenticationFilter` verifies the cookie or Bearer token and
   populates the authenticated principal; `/api/programs` and `/api/programs/**` require
   authentication and otherwise return the uniform `401` `ApiError`.
4. `ProgramController` resolves the current `UserAccount` from `UserStore` using the
   authenticated principal name and delegates to `ProgramService`. Request DTOs contain
   no owner/id; unknown JSON fields fail with `400`.
5. `ProgramService` validates the language against the shared `Language` enum, scopes
   every operation to the account's UUID, generates UUIDs, truncates timestamps to
   microseconds for H2 round-trip consistency, advances `updatedAt` on update and builds
   duplicate titles. Missing and foreign programs raise `ProgramNotFoundException`.
6. `ProgramRepository` executes parameterized JDBC statements against the `programs`
   table. `GlobalExceptionHandler` maps `ProgramNotFoundException` to `404`.
7. The frontend updates the Saved Programs list optimistically from create/update/
   duplicate responses (sorted newest first) and reloads the list with `GET /api/programs`
   after deletion.

## 5. Database Persistence and Schema

- **Default store:** embedded H2 in file mode via
  `spring.datasource.url=${POLYGLOTMESH_DB_URL:jdbc:h2:file:./data/polyglotmesh;DB_CLOSE_ON_EXIT=FALSE}`.
  Username and password default to the local H2 `sa` user in `application.properties`,
  with empty password. Local database files (`data/`, `*.mv.db`, `*.trace.db`) are
  gitignored; no database artifact is committed.
- **Configuration:** `POLYGLOTMESH_DB_URL`, `POLYGLOTMESH_DB_USERNAME` and
  `POLYGLOTMESH_DB_PASSWORD` override the defaults at runtime. The driver class is
  configured as `org.h2.Driver` in this build.
- **Schema creation:** `schema.sql` runs on startup (`spring.sql.init.mode=always`) and
  creates the table and index idempotently:

```sql
CREATE TABLE IF NOT EXISTS programs (
    id VARCHAR(36) PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    source_code CLOB NOT NULL,
    language VARCHAR(32) NOT NULL,
    owner_id VARCHAR(36) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_programs_owner_updated
    ON programs (owner_id, updated_at DESC);
```

- **Ownership:** `owner_id` stores the immutable account UUID from `UserAccount.id()`.
  Reads, updates and deletes include `owner_id = ?`; listing is ordered
  `updated_at DESC, created_at DESC, id DESC`.
- **Tests:** Surefire supplies
  `jdbc:h2:mem:polyglotmesh-test;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE`, keeping test
  data out of the packaged app's file database.
- **Persistence proof:** `ProgramIntegrationTest` queries the `programs` row directly with
  `JdbcTemplate` and reads the committed program back through a newly constructed
  `ProgramRepository` instance, independent of in-memory service state. The live smoke
  run used a temporary file-backed H2 URL and verified CRUD/duplicate/list ordering
  through the packaged jar.

## 6. Backend API Implementation

All endpoints are under `/api/programs`, require authentication and use the uniform
`ApiError` shape for failures.

| Method | Path | Success | Purpose / important failures |
|---|---|---|---|
| POST | `/api/programs` | `201` `ProgramResponse` | Create program owned by caller. `400` validation/unknown field/malformed JSON; `401`; `413`; `500`. |
| GET | `/api/programs` | `200` `ProgramResponse[]` | Caller's programs only, newest first. `401`; `500`. |
| GET | `/api/programs/{id}` | `200` `ProgramResponse` | Caller's program. `404` for missing, foreign or malformed id; `401`. |
| PUT | `/api/programs/{id}` | `200` `ProgramResponse` | Replace title, description, language and source code; keeps `id`/`owner`/`createdAt`, refreshes `updatedAt`. `400`; `404`; `401`; `413`. |
| DELETE | `/api/programs/{id}` | `204` no body | Delete caller's program. `404` for missing/foreign/already deleted. |
| POST | `/api/programs/{id}/duplicate` | `201` `ProgramResponse` | Independent copy with new id/timestamps, same description/code/language, title suffixed ` (copy)` within 120 chars. `404`; `401`. |

**Response fields:** `id` (UUID), `title`, `description`, `sourceCode`, `language`,
`owner` (account UUID), `createdAt`, `updatedAt` (ISO-8601 instants).

**Request contract (`ProgramRequest`):**

| Field | Rule |
|---|---|
| `title` | Required, trimmed, non-blank, at most 120 characters. |
| `description` | Optional; `null` becomes empty string; trimmed; at most 1,000 characters. |
| `language` | Required, non-blank, at most 32 characters; must be one of the nine known language ids. |
| `sourceCode` | Required, non-blank, at most 100,000 characters; whitespace is preserved. |

`ProgramRequest` has no `owner` or `id` component. Because
`spring.jackson.deserialization.fail-on-unknown-properties=true` is global, attempting to
send `owner` or `id` produces `400`, not a silent override. `ProgramService.update`
rejects validation errors before modifying the row, preserves the existing `createdAt`
and ensures `updatedAt` is strictly later (falling back to `previous + 1 ms` on a coarse
clock). Duplicate titles longer than 113 characters are truncated before appending
`" (copy)"` so the result still fits `VARCHAR(120)`/`@Size(max=120)`.

## 7. Authorization, Validation and Security

- **Authentication required:** `SecurityConfig` adds `/api/programs` and
  `/api/programs/**` to protected paths. Anonymous or invalid-token requests return
  `401 ApiError` from the existing entry point; missing/invalid tokens remain rejected.
- **Server-derived ownership:** every service method takes the authenticated
  `UserAccount`; the controller obtains it from the JWT principal via `UserStore`.
  Client input cannot choose or change `owner`. Updates and deletes are scoped by both
  id and `owner_id`.
- **Cross-account privacy and safe 404:** a foreign program returns the same
  `404 Program not found.` as a missing id, avoiding existence disclosure. Malformed
  UUIDs return `404` rather than `500`.
- **SQL injection resistance:** all repository SQL uses `?` placeholders through
  `JdbcTemplate`; a dedicated integration test stores SQL-injection-looking title and
  code as literal data and verifies the table remains intact.
- **Input limits:** field annotations enforce title/description/language/source limits,
  language is checked against the enum, and the request-size filter caps guarded bodies
  at 1 MiB before parsing.
- **Execution unchanged:** saving or loading a program does not execute it. Saved code
  runs only when the signed-in user presses Run, which calls the existing authenticated
  `POST /api/execute` endpoint with its rate limits, concurrency gate, sandbox/timeouts
  and output caps. The live smoke check confirmed a saved JavaScript program executed
  through `/api/execute` and printed the expected output.
- **No credential exposure:** no database credentials are returned by any API, program
  JSON contains no account credentials/tokens, and database files are gitignored.
- **Error handling:** validation/unknown fields/malformed JSON return `400`; missing or
  foreign programs `404`; oversized bodies `413`; unauthenticated `401`; unexpected
  failures return the sanitised `500 ApiError` without stack traces.

## 8. Frontend Program Management Implementation

- **Types and API service:** `frontend/src/types/program.ts` defines `Program`,
  `CreateProgramRequest`, `UpdateProgramRequest`, `ProgramResponse` and field length
  constants. `frontend/src/services/programApi.ts` exports `listPrograms`, `getProgram`,
  `createProgram`, `updateProgram`, `deleteProgram`, `duplicateProgram` and
  `ProgramApiError`. Every request uses the shared `API_BASE_URL`, `credentials:
  'include'`, JSON headers only when a body exists, a 15-second timeout and abort
  forwarding. Success payloads are shape-checked (including valid language ids), error
  bodies are parsed as `ApiError` with fallback messages for `400`/`401`/`403`/`404`/
  `413`/`500` and other statuses, unreadable bodies and unreachable backends become
  typed `ProgramApiError`s (status `0` for network/timeout), and `DELETE` expects `204`
  without parsing a body.
- **Workspace state (`WorkspacePage`):** loads the account's programs on mount;
  maintains `programs`, loading/ready/error phase, optional active program, save/edit
  dialog state, delete target, saving/deleting/duplicating flags and a dismissible
  success/error notification. A `401` from list, save, Save Changes, delete, delete
  refresh or duplicate calls `expireSession()` and returns to sign-in with the existing
  expiry notice.
- **Toolbar (`WorkspaceToolbar`):** Save is enabled (unless a save is in progress) and
  opens the Save Program modal when no saved program is active. When a saved program is
  open the button becomes Save Changes and shows a spinner/Saving… state while updating;
  the helper note names the program being edited. Share remains disabled with its own
  reason. Language, theme and Run controls are unchanged.
- **Save/Edit dialog (`SaveProgramDialog`):** modal dialog (`role="dialog"`,
  `aria-modal`, labelled title/description fields, client validation mirroring the
  limits, inline errors, summary showing language and line/character count). Create mode
  sends the selected language and current editor content. Edit mode updates the
  program's metadata; if the edited program is the active editor program, the current
  editor content/language are sent, otherwise the stored program's code/language are
  preserved so editing metadata never loads or overwrites unrelated editor content.
  Escape, overlay click and Cancel close the dialog unless a request is in flight; blank
  code is rejected before opening/updating.
- **Saved Programs panel (`SavedProgramsPanel`):** section in the workspace side column
  with header count, loading spinner/message, error state with Try again, exact empty
  state text, and list rows displaying title, language name, formatted updated date with
  machine-readable `<time dateTime>`, short (two-line clamped) description or
  "No description", an "In editor" badge for the active program and Open / Edit /
  Delete / Duplicate buttons. Duplicate shows a per-row spinner and disables row actions
  while in flight. Layout stays responsive within the existing workspace grid.
- **Delete confirmation (`DeleteProgramDialog`):** `role="alertdialog"` naming the exact
  program (`Delete "<title>"? This action cannot be undone.`), Cancel/Delete program
  buttons, inline error display and disabled busy state. Confirming deletes via the API,
  clears the active program if it was deleted, removes the row, refreshes the list via
  `GET /api/programs` and reports if the refresh itself fails. Editor content is not
  changed by deletion.

## 9. UI/UX Behaviour and Guardrails

- **Save flow:** toolbar Save opens the modal with the current language name and editor
  content summary; submitting calls `POST /api/programs`, closes on success, marks the
  created program as active ("In editor"), adds it to the list and shows
  `Saved "<title>".`. A backend `400` stays in the dialog with the error and preserves
  editor content; other errors show inline similarly; `401` closes and redirects.
- **Open flow:** Open loads the program's language and source into the editor and
  updates that language's draft, cancels stale execution state, marks it active and
  shows `Opened "<title>".`. It never calls `/api/execute` and never calls create/update.
  Other per-language drafts saved in React state are preserved; switching language or
  opening/rerunning browser history clears the active program so Save Changes cannot
  overwrite a saved program with a different draft.
- **Save Changes:** when a saved program is active, Save Changes calls
  `PUT /api/programs/{id}` with the current title, description, language and editor
  content, updates the existing row in the list (no duplicate) and replaces the active
  program so `updatedAt` refreshes. Blank code is refused with an error notification.
  Failures keep editor content and the active program so the user can retry.
- **Edit metadata:** Edit opens the dialog titled "Edit program details" prefilled with
  the stored title/description and summary; saving calls `PUT` and updates the list row
  without touching the editor or active-program selection.
- **Delete flow:** Delete opens the naming confirmation; Cancel performs no request.
  Confirm calls `DELETE`, reports `Deleted "<title>".`, reloads the list from the server
  and preserves editor content.
- **Duplicate flow:** Duplicate calls `POST /api/programs/{id}/duplicate`, adds the new
  copy to the list, shows `Duplicated "<original>" as "<copy>".`, and leaves the editor
  and language unchanged.
- **Loading, empty and errors:** the panel shows "Loading saved programs…" and a spinner
  while fetching, "Saved programs could not be loaded" with its message and Try again on
  failure, and the exact text `You haven't saved any programs yet. Start coding and save
  your first program.` when the account has no programs. All mutations show success or
  error notices; no page reloads are used.

## 10. OpenAPI and Documentation Contract

`OpenApiConfig` and `ApiDocumentationIntegrationTest` were updated. The generated
OpenAPI 3.1 document includes the six `/api/programs` paths, the `bearerAuth` security
requirement, `ProgramRequest`/`ProgramResponse` schemas, documented validation limits
and the `400`/`401`/`404`/`413`/`500` `ApiError` responses. Existing execution, auth,
language, health and Swagger UI documentation remains covered by the contract suite.
Backend and frontend READMEs and the root README now describe the verified Day 30
behaviour, database configuration and limitations.

## 11. Test Coverage and Verification Results

### Backend automated tests

Final `mvn -o test` in `backend/` on the implemented source:

- **Result:** `287 tests, 0 failures, 0 errors, 15 skipped`, `BUILD SUCCESS`
  (7 min 12 s).
- **Skipped tests:** the same environment-dependent Rust/Go/R/native-locator probes as
  Day 29 that skip honestly when a toolchain is absent; no Day 30 test is skipped.

Day 30 test coverage:

| Test class / file | Result | Coverage |
|---|---|---|
| `ProgramIntegrationTest` | 14/14 passed | Anonymous and invalid-token `401`; cross-user get/update/delete/duplicate returning safe `404`; create/get fields and preserved code whitespace; list contains only own programs newest first; update refreshes `updatedAt` without duplicating and preserves `id`/`createdAt`; delete then repeated-delete `404`; missing/malformed ids `404`; duplicate independent copy with suffix and bounded title length; validation of blank/oversized titles, invalid languages, oversized source, unknown fields/owner injection; update validation and owner immutability; SQL-injection payload stored literally; direct JDBC row + fresh `ProgramRepository` persistence check. |
| `RequestSizeLimitFilterTest` | 7/7 passed | Existing body-limit tests plus early `413` for oversized program create, update and duplicate requests. |
| `ApiDocumentationIntegrationTest` | 15/15 passed | Existing contract checks plus program endpoints, schemas, security and documented responses in OpenAPI. |
| Existing backend suites | Passed in full run | All previous execution, auth, observability, sandbox, validation and persistence-adjacent regressions remained green (287 total). |

### Live packaged-jar verification

The packaged jar was started on port `18080` (override) with a temporary random signing
secret and a temporary file-backed H2 URL under the approved temp directory. `curl.exe`
was used with separate cookie jars for two accounts. **45/45 checks passed**:

- anonymous `GET /api/programs` → `401`;
- register users A and B → `201` with session cookie;
- create A (`201`) returning UUID id/owner, title, description, language, sourceCode,
  createdAt and updatedAt;
- client-supplied `owner` field → `400`; invalid language → `400`; blank title → `400`;
- list A → `200` with one program; get A → `200`;
- cross-user get/update/delete/duplicate by B → `404` with `Program not found.`;
  list B → empty;
- update A → `200`, same id and createdAt, new title, refreshed updatedAt, still one list
  row (no duplicate);
- duplicate A → `201`, new id, title `Live Smoke Updated (copy)`, same description/code;
  list A → two programs newest first with the copy first;
- saved JavaScript executed through authenticated `POST /api/execute` → `200` with output
  `day30 updated`;
- delete copy → `204`; repeated delete → `404`; malformed id → `404`; list A back to one
  program.

The server was stopped afterwards, the temporary database/script directory was removed,
and no listener remained on ports `8080` or `18080`.

### Frontend tests, lint and build

- `npm test`: **8 test files passed, 91 tests passed** (previously 6 files / 56 tests).
  New files: `src/services/programApi.test.ts` (17 tests: request URLs/methods/headers/
  cookie credentials/JSON bodies, id encoding, `400`/`401`/`403`/`404`/`413`/`500`
  backend and fallback messages, malformed/unreadable success bodies, network failure,
  `204` delete) and `src/pages/WorkspacePrograms.test.tsx` (18 jsdom integration tests
  using a stateful fake backend and mocked editor: list details/order,
  exact empty state, loading, list error/retry, Save dialog/save without execute,
  validation and blank code, cancel/Escape preserving editor, Open without execute and
  preserving other drafts, Save Changes update without duplicate, Edit metadata without
  disturbing editor, delete confirmation/refresh/content preservation, duplicate
  independence, backend validation error, delete/duplicate/Save Changes failures,
  list/save `401` session expiry redirects).
- `npm run lint`: `oxlint` exited 0 with no findings.
- `npm run build`: `tsc -b` + Vite build succeeded (written to ignored `dist/`); only the
  pre-existing chunk-size warning for Monaco was printed.

## 12. Files Created and Modified

### Backend production – created

- `backend/src/main/java/com/polyglotmesh/controller/ProgramController.java`
- `backend/src/main/java/com/polyglotmesh/dto/ProgramRequest.java`
- `backend/src/main/java/com/polyglotmesh/dto/ProgramResponse.java`
- `backend/src/main/java/com/polyglotmesh/exception/ProgramNotFoundException.java`
- `backend/src/main/java/com/polyglotmesh/model/Program.java`
- `backend/src/main/java/com/polyglotmesh/repository/ProgramRepository.java`
- `backend/src/main/java/com/polyglotmesh/service/ProgramService.java`
- `backend/src/main/resources/schema.sql`

### Backend production – modified

- `backend/pom.xml` (Spring JDBC + H2 dependencies, test in-memory datasource property)
- `backend/src/main/resources/application.properties` (datasource and SQL init)
- `backend/src/main/java/com/polyglotmesh/config/SecurityConfig.java` (protect program paths)
- `backend/src/main/java/com/polyglotmesh/config/OpenApiConfig.java` (program API docs)
- `backend/src/main/java/com/polyglotmesh/exception/GlobalExceptionHandler.java` (`404` mapping)
- `backend/src/main/java/com/polyglotmesh/security/RequestSizeLimitFilter.java` (program POST/PUT limits)

### Backend tests – created/modified

- Created: `backend/src/test/java/com/polyglotmesh/controller/ProgramIntegrationTest.java`
- Modified: `backend/src/test/java/com/polyglotmesh/security/RequestSizeLimitFilterTest.java`,
  `backend/src/test/java/com/polyglotmesh/documentation/ApiDocumentationIntegrationTest.java`

### Frontend – created

- `frontend/src/components/workspace/SaveProgramDialog.tsx`
- `frontend/src/components/workspace/DeleteProgramDialog.tsx`
- `frontend/src/components/workspace/SavedProgramsPanel.tsx`
- `frontend/src/services/programApi.ts`
- `frontend/src/types/program.ts`
- `frontend/src/services/programApi.test.ts`
- `frontend/src/pages/WorkspacePrograms.test.tsx`

### Frontend – modified

- `frontend/src/components/workspace/WorkspaceToolbar.tsx`
- `frontend/src/pages/WorkspacePage.tsx`

### Repository and documentation

- Modified: `.gitignore` (ignore `data/`, `*.mv.db`, `*.trace.db`)
- Created: `docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md` (this report)
- Modified: `README.md`, `backend/README.md`, `frontend/README.md`

No generated database file, build output, secret or credential is staged or tracked.

## 13. Known Limitations and Residual Risks

1. **Accounts remain in memory while programs are durable.** `UserStore` is still the
   Day 29 process-local map. After a backend restart, previously registered accounts no
   longer exist and re-registering an email creates a new account UUID; rows stored under
   the old `owner_id` remain in the database but are unreachable through the API by the
   new account. Persisting accounts (and handling account continuity) is required before
   program survival across restarts is usable end-to-end.
2. **Database backend scope.** The default and tested store is embedded H2 file mode in a
   single backend instance. URL/username/password can be overridden, but this build pins
   `org.h2.Driver` and H2-compatible SQL; switching to MySQL or another server database
   would need its JDBC driver/config and schema verification. No external database
   credentials were present to reuse.
3. **Schema initialization, not versioned migrations.** `schema.sql` is idempotent DDL
   run on startup (`CREATE TABLE/INDEX IF NOT EXISTS`); there is no Flyway/Liquibase
   version history or upgrade/rollback tooling yet.
4. **No program-list pagination or per-account quota.** `GET /api/programs` returns all
   of the account's programs ordered by last update; large libraries are bounded only by
   request size and UI scrolling.
5. **Last-write-wins updates.** There is no version/ETag optimistic locking, so two tabs
   updating the same program overwrite each other; the later update refreshes
   `updatedAt`.
6. **Drafts and history remain local.** Saved programs persist server-side, but unsaved
   editor drafts and execution history are still browser-session/browser-local as before;
   reloading before saving loses unsaved drafts, and history is not account-scoped.
   Delete is permanent with confirmation (no trash/restore or undo).
7. **No new real-browser E2E suite.** Frontend program management is verified with
   Vitest/jsdom and Testing Library using a mocked editor and stateful fake backend, plus
   lint/build; backend behavior is verified by integration tests and live curl checks.
   Monaco itself was not modified and continues to pass the existing build/tests, but no
   automated Playwright/browser run was added on Day 30.
8. **Inherited Day 29 security trade-offs remain.** Stateless JWT logout without
   revocation, no login brute-force throttle, SameSite cookie/CSRF deployment assumptions
   and the best-effort process-tree cleanup are unchanged; program endpoints inherit the
   same JWT cookie/Bearer authentication policy.
9. **Execution isolation unchanged.** Saving code does not change how it runs; Java and
   native programs remain process-isolated rather than OS-sandboxed, as documented in
   `docs/SECURITY.md`.
10. **Share remains unimplemented.** The Share button stays visibly disabled; no sharing
    or collaboration feature was added.

## 14. Documentation and Setup Changes

- `README.md`: updated project status/stack for Day 30 saved programs (Spring JDBC + H2),
  documented `POLYGLOTMESH_DB_*` override and default local database behavior, updated
  frontend usage note and roadmap row for Day 30, and linked this report. Removed stale
  "no database / save not implemented" statements.
- `backend/README.md`: documented Day 30 program endpoints/status codes and
  authorization, `ProgramRequest` limits, JDBC/H2 storage and `schema.sql`, datasource
  configuration, request-size protection for program writes, OpenAPI program schemas,
  architecture notes, new/updated tests, verification results and limitations (including
  in-memory accounts versus durable programs).
- `frontend/README.md`: replaced disabled Save/Share wording with the verified Day 30
  Save/Save Changes flow, Saved Programs panel, dialogs, program API client,
  notifications and tests/status; kept Share and server-side sharing described as not
  implemented.
- `docs/DAY_30_PROGRAM_MANAGEMENT_REPORT.md`: this report.

### How to run

```powershell
# Backend (from backend/): JWT secret is mandatory; local H2 database is created
# automatically under backend/data unless overridden.
$env:POLYGLOTMESH_JWT_SECRET = "replace-with-at-least-32-random-bytes"
# Optional database overrides:
# $env:POLYGLOTMESH_DB_URL = "jdbc:h2:file:C:/path/to/polyglotmesh;DB_CLOSE_ON_EXIT=FALSE"
# $env:POLYGLOTMESH_DB_USERNAME = "sa"
# $env:POLYGLOTMESH_DB_PASSWORD = ""
& "$env:USERPROFILE\.maven\apache-maven-3.9.16\bin\mvn.cmd" spring-boot:run

# Frontend (from frontend/)
npm run dev      # http://localhost:5173 -> /login or /register -> /workspace
```

Automated tests need no database service or environment variables: Surefire supplies the
test JWT key and in-memory H2 datasource. `mvn test` requires the project's JDK 21/Maven
offline setup described in `docs/DEVELOPMENT_SETUP.md`.

## 15. Conclusion and Day 31 Readiness

Day 30 is complete: authenticated accounts can save, list, open, update, delete and
duplicate programs through a documented backend API backed by durable JDBC/H2 storage
with strict ownership isolation and validation, and the workspace exposes the full flow
through an accessible Save modal, Saved Programs panel, confirmation dialog and
notifications without executing code or losing editor content. All backend and frontend
suites, lint, build and the 45/45 live API checks passed on the final source.

The main residual gap is explicit: program rows are durable, but accounts remain
in-memory from Day 29, so account persistence is needed for saved programs to remain
reachable by a user after a backend restart. Schema migration tooling, pagination/quota
and optimistic locking are also future work and are documented rather than claimed as
complete. With these limitations recorded, the workspace is ready for Day 31 final
integration, testing and deployment preparation.
