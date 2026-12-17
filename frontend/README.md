# PolyglotMesh Frontend

React + TypeScript + Vite client for [PolyglotMesh](../README.md).

## Requirements

- Node.js 20.19+ (verified with 25.7.0)
- npm 10+ (verified with 11.10.1)

## Commands

```bash
npm install      # install dependencies
npm run dev      # start the Vite dev server on http://localhost:5173
npm run build    # type-check (tsc -b) and bundle into dist/
npm run preview  # serve the production build locally
npm run lint     # run oxlint
npm test         # run the Vitest suite once
```

## Landing Page

`pages/HomePage.tsx` composes self-contained sections from `components/landing/`:

| Component | Section |
|---|---|
| `HeroSection` | Headline, description, Start coding button, supporting facts |
| `EditorPreview` | Static CSS-only illustration of the editor (marked as an illustration) |
| `LanguagesSection` | All nine language cards, generated from `data/languages.ts` |
| `FeaturesSection` | Six platform capabilities with inline SVG icons |
| `HowItWorksSection` | Choose → write → run, save, share |
| `CtaSection` | Closing call to action |

Language metadata and starter programs live in `src/data/languages.ts` (typed by
`src/types/language.ts`) so the landing page and the workspace use one source of truth.

## Languages

Nine languages are available in the editor. `src/data/languages.ts` is the only place that
defines them:

| Language | Monaco language id | File | Indentation | Starter program | Execution backend |
|---|---|---|---|---|---|
| Java | `java` | `Main.java` | 4 spaces | `public class Main` with `System.out.println` | GraalVM JDK 21 (integrated) |
| Python | `python` | `main.py` | 4 spaces | `print("Hello PolyglotMesh!")` | GraalVM Polyglot / GraalPy (integrated) |
| JavaScript | `javascript` | `main.js` | 2 spaces | `console.log("Hello PolyglotMesh!")` | GraalVM Polyglot / GraalJS (integrated) |
| Ruby | `ruby` | `main.rb` | 2 spaces | `puts` with string interpolation | Not integrated — editor only |
| C | `c` | `main.c` | 4 spaces | `printf` inside `int main` | Native `gcc` (when the backend reports it available) |
| C++ | `cpp` | `main.cpp` | 4 spaces | `cout` inside `int main` | Native `g++` (when the backend reports it available) |
| Rust | `rust` | `main.rs` | 4 spaces | `println!` inside `fn main` | Native `rustc` (when the backend reports it available) |
| Go | `go` | `main.go` | 4 spaces, tab characters | `fmt.Println` inside `func main` | Native `go` (when the backend reports it available) |
| R | `r` | `main.r` | 2 spaces | `print` of a string variable | Native `Rscript` (when the backend reports it available) |

**Editor support is not execution support.** Every entry has a Monaco mode, file extension,
starter program and syntax highlighting. Java, Python, JavaScript, C, C++, Rust, Go and R have real
backend runtimes, but the frontend does not assume that: on load it reads `GET /api/languages` and
enables Run only for a language the backend reports as `available: true`. While the check is
loading or if it fails, Run stays disabled with an explanation. C, C++, Rust, Go and R are
therefore runnable only on a backend with the matching toolchain; Ruby stays editor-only, and the
native languages are visibly disabled when their toolchain is missing. Do not describe a language
as runnable until the backend confirms it.

The execution target is configured with `VITE_API_BASE_URL` and defaults to
`http://localhost:8080`. Start the backend before pressing Run. For the Day 31
same-origin deployment behind the supplied nginx proxy, build with
`VITE_API_BASE_URL=/` so requests go to `/api/...` on the page's own origin
(see [`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md) and
[`Program management`](#program-management)).

Monaco 0.57 registers `c` and `cpp` from the same C/C++ grammar (`cpp/register.js`), so C and C++
share a tokenizer chunk while keeping distinct modes and file names. All nine ids were checked
against `node_modules/monaco-editor/esm/vs/languages/definitions/`.

## Source Layout

```
src/
├── components/   Reusable presentational components
├── pages/        Route-level page components
├── lib/          Formatting/presentation helpers, local history and third-party setup
├── services/     API clients and backend communication
├── hooks/        Custom React hooks
├── context/      React context providers
├── types/        Shared TypeScript types
├── App.tsx       Root application component
├── main.tsx      Application entry point
└── index.css     Global base styles
```

Folders are created as their first real content arrives during Week 1. Empty folders are
tracked with a `.gitkeep` file.

## Routes

| Path | Component | Purpose |
|---|---|---|
| `/` | `pages/HomePage.tsx` | Landing page |
| `/login` | `pages/LoginPage.tsx` | Sign in with email and password |
| `/register` | `pages/RegisterPage.tsx` | Create an account; signs in on success |
| `/workspace` | `pages/WorkspacePage.tsx` | Compiler workspace with the Monaco editor; **requires sign-in** |
| `*` | `pages/NotFoundPage.tsx` | 404 fallback |

Routing uses `react-router-dom` with `BrowserRouter` mounted in `main.tsx`. Routes are declared
in `App.tsx` as children of `components/layout/AppLayout.tsx`, so every page automatically gets
the shared header, footer and skip link. `/workspace` sits behind `components/auth/RequireAuth.tsx`;
anonymous visitors are redirected to `/login` and returned to their original destination after
signing in. Each page sets its own tab title through the `hooks/useDocumentTitle.ts` hook.

## Authentication

Day 29 adds browser authentication backed by the Spring Security JWT API in the backend.

- **Pages and guard.** `pages/LoginPage.tsx` and `pages/RegisterPage.tsx` share
  `components/auth/AuthCard.tsx` and `AuthField.tsx`, matching the dark surface tokens. The
  header shows the signed-in email and **Sign out**, or **Sign in** when anonymous. The register
  form asks for email, password and confirmation.
- **Client-side validation** lives in `lib/authValidation.ts` and mirrors the backend policy:
  valid email up to 254 characters; password 8–72 characters, at most 72 UTF-8 bytes, with at
  least one letter and one digit; confirmation must match. Errors are shown per field with
  `aria-invalid` and `aria-describedby`; the backend still re-validates everything.
- **API service.** `services/authApi.ts` calls `POST /api/auth/register`, `POST /api/auth/login`,
  `POST /api/auth/logout` and `GET /api/auth/me` with `credentials: 'include'` so the browser
  sends and stores the `HttpOnly`, `SameSite=Lax` session cookie. The service parses the uniform
  `ApiError` body for readable messages and times out after 15 seconds. It deliberately discards
  the `token` field from the login/register response: the browser relies only on the cookie, and
  nothing is written to `localStorage` or `sessionStorage`.
- **Session state.** `context/AuthProvider.tsx` asks `GET /api/auth/me` once on load, keeping
  `loading`, `authenticated` or `anonymous` state. Login/register update it on success; sign-out
  calls the logout endpoint and clears it, showing an error and keeping the session if logout
  fails.
- **Expired or rejected tokens.** When `POST /api/execute` or a saved-program request returns
  `401`, `WorkspacePage` calls `expireSession()`, `RequireAuth` redirects to `/login`, and the
  sign-in page shows "Your session expired. Sign in again to continue." The output panel also has
  a `401`/`403` hint for request failures. After signing in again the user returns to `/workspace`.
- **Safe redirects.** `lib/authRedirect.ts` accepts only internal paths for the post-login
  destination (rejecting protocol-relative URLs such as `//evil.example`).
- **Tests.** `lib/authValidation.test.ts`, `lib/authRedirect.test.ts`,
  `services/authApi.test.ts` (mocked `fetch`) and `pages/AuthPages.test.tsx` (jsdom +
  Testing Library, with `fetch` stubbed and web storage checked to stay empty) cover validation,
  API requests, cookie credentials, error messages, route guarding, redirect-back, sign-out,
  logout failure and session expiry. The Vitest config includes `.tsx` tests; `jsdom`,
  `@testing-library/react` and `@testing-library/dom` are dev dependencies.

## Styling

Tailwind CSS **v4** is configured through the `@tailwindcss/vite` plugin — there is no
`tailwind.config.js` and no `@tailwind base/components/utilities` directive. Design tokens are
declared in the `@theme` block of `src/index.css` and become utilities automatically:

| Token | Utility | Use |
|---|---|---|
| `--color-base` | `bg-base` | Page background |
| `--color-surface` | `bg-surface` | Panels and cards |
| `--color-raised` | `bg-raised` | Hover and active surfaces |
| `--color-line` | `border-line` | Borders and dividers |
| `--color-ink` / `--color-muted` / `--color-faint` | `text-ink` etc. | Text hierarchy |
| `--color-brand` / `--color-brand-strong` / `--color-brand-deep` | `text-brand`, `bg-brand-strong` | Links, accents, buttons |
| `--color-accent` | `text-accent` | Secondary accent |
| `--color-success` / `--color-danger` / `--color-warning` | `text-success`, `text-danger`, `text-warning` | Success, error/diagnostic and timeout states |
| `--radius-panel` | `rounded-panel` | Panel corners |

The palette is dark-only for now; a theme switcher belongs to the workspace (Day 6). Every
colour combination used for text meets WCAG AA (4.5:1), verified with Lighthouse.

## Workspace

`pages/WorkspacePage.tsx` owns the workspace state and composes `components/workspace/`:

| Component | Role |
|---|---|
| `WorkspaceToolbar` | Compiler navigation bar: language, theme, Save / Save Changes / Share (disabled) / Run |
| `LanguageSelect` / `ThemeSelect` | Native selects, styled to match the tokens |
| `EditorPane` | Editor panel: file name, Monaco surface, line count |
| `CodeEditor` | Monaco wrapper (loaded lazily, see below) |
| `SavedProgramsPanel` | Account's saved programs with Open / Edit / Delete / Duplicate, loading/error/empty states |
| `SaveProgramDialog` | Modal for saving a new program or editing a saved program's title/description |
| `DeleteProgramDialog` | Confirmation dialog naming the program before deletion |
| `InputPanel` | Program input (stdin), sent with each Run |
| `OutputPanel` | Run state, status badge, stdout, stderr, diagnostics and timing |
| `HistoryPanel` | Recent completed runs with Open, Run again and Clear actions |
| `PaneHeader` | Shared pane header |

Behaviour implemented today:

- **Language switching** loads that language's starter program. Drafts are kept per language for
  all nine languages, so switching back does not discard typed code. The file name, Monaco mode,
  tab size and indentation style follow the selection.
- **Theme switching** retints the editor, input and output surfaces through the
  `.code-surface[data-theme]` custom-property overrides in `src/index.css`; the rest of the site
  stays dark.
- **Run requires backend-confirmed support.** The workspace fetches `GET /api/languages` on mount
  and enables Run only for the selected language the backend marked available. Loading, verification
  failure and unavailable languages each show an honest note instead of a working button. For a
  confirmed language, Run sends the current draft plus the stdin panel to `POST /api/execute`,
  shows a running state, and renders stdout, stderr, compiler/runtime diagnostics, the execution
  status and the elapsed time.
- **Outcomes are labelled, not shouted.** `ExecutionStatus` values are mapped to friendly labels
  and tones in `src/lib/executionPresentation.ts` (`Success`, `Compile error`, `Syntax error`,
  `Runtime error`, `Timed out`, `Cancelled`, `Server error`). Failure banners explain what
  happened; `SUCCESS` is never shown for a backend result with `success: false`.
- **Output sections are separated and readable.** Standard output, standard error and the backend
  diagnostic each get their own labelled block. Identical stderr and diagnostic text is shown
  once, so Java runtime stack traces do not appear twice.
- **Request failures are reported honestly.** Network failures, timeouts, `4xx`/`5xx` responses
  and unreadable bodies appear as an error state with a status-specific hint instead of being
  mixed into program output.
- **Every run can be cleared.** A Clear action appears once a run has finished or failed and
  returns the panel to the empty state; it is hidden while a program is running.
- **Empty output is explained.** A successful program that printed nothing, and a failure with no
  diagnostic, each get a specific empty-result message rather than a blank panel.
- **Loading is explicit and Run is single-flight.** The toolbar, status badge and output panel
  show a spinner while running, and Run is disabled until the result returns, so a double click
  cannot submit the same program twice.
- **Timing is formatted for reading.** Results show the backend's `executionTimeMs` in the footer,
  as milliseconds below one second and seconds above it.
- **Stale results cannot leak across languages.** Switching language invalidates any in-flight
  request, so a slow response cannot render under a newly selected language.
- **Completed runs are kept in this browser.** Every finished program run — success or failure —
  is stored with its language, code, stdin, status, output, stderr, diagnostic and timing. The
  History panel shows the newest first and can reopen a run in the editor, load and execute it
  again, or clear the list. See [Execution history](#execution-history).
- **Saved programs are managed in the workspace (Day 30).** Save opens a modal for the current
  editor content and selected language; Save Changes updates the open saved program in place;
  the Saved Programs panel supports Open, metadata Edit, Delete with confirmation and Duplicate.
  None of these actions executes code or reloads the page. Share remains disabled with its own
  note; see [Program management](#program-management).
- **Run stays disabled for languages the backend reports unavailable**, including Ruby and any
  native language whose toolchain is missing (C, C++, Rust, Go or R). The note names the language
  and says Run stays disabled rather than implying it is broken.

### Execution API

`src/services/executionApi.ts` posts to `/api/execute` through `fetch` with
`credentials: 'include'` (the session cookie) and a 90-second `AbortController` timeout.
The contract types live in `src/types/execution.ts`. The base URL is
`import.meta.env.VITE_API_BASE_URL` or `http://localhost:8080` when it is unset; it is shared
through `src/services/apiBaseUrl.ts`. A `401` response is treated as an expired/rejected session
and sends the user back to sign-in as described under [Authentication](#authentication).

`src/services/languageApi.ts` reads `GET /api/languages` with a 10-second timeout and validates the
shape before use. The workspace treats that list as authoritative: a language is runnable only
when the backend says `available: true`. Malformed payloads, non-2xx responses, timeouts and an
unreachable backend are reported as verification failures, and Run stays disabled.

The backend returns HTTP `200` for program-level outcomes (success, compile/syntax error, runtime
error and timeout) with `success: false`, so those render as a normal result. Only request-level
failures throw `ExecutionApiError`; `status === 0` means the backend was unreachable or the
request timed out.

### Program management

Day 30 adds account-scoped saved programs backed by the authenticated `/api/programs` endpoints and
a file-backed H2 database on the backend. Accounts themselves remain in the backend's in-memory
store for now.

- **API service.** `src/services/programApi.ts` exports `listPrograms`, `getProgram`,
  `createProgram`, `updateProgram`, `deleteProgram`, `duplicateProgram` and `ProgramApiError`.
  It uses the shared `API_BASE_URL`, `credentials: 'include'` (session cookie only; no tokens or
  program data in web storage), a 15-second timeout and response-shape validation. Backend
  `ApiError` messages are shown for `400`, `401`, `403`, `404`, `413`, `500` and other statuses,
  with readable fallbacks for non-ApiError bodies, unreadable payloads, timeouts and unreachable
  backends (`status: 0`). Request/response types live in `src/types/program.ts`.
- **Save and Save Changes.** Toolbar Save is enabled and opens `SaveProgramDialog` with title
  (required, max 120), optional description (max 1,000), the selected language and a current
  editor line/character summary. Submitting calls `POST /api/programs`, marks the created program
  as active ("In editor"), adds it to the top of the list and shows a success notification. While
  a saved program is active the button becomes **Save Changes**, which calls
  `PUT /api/programs/{id}` with the current title, description, language and editor content,
  updates the same record/refreshes `updatedAt` without creating a duplicate and reports
  failures/loading inline or in a notification. Blank code is rejected before saving. Cancel,
  Escape and overlay click close the dialog without touching editor content.
- **Saved Programs panel.** Lists the account's programs newest-first with title, language,
  last-updated date, short description (clamped to two lines, or "No description") and Open /
  Edit / Delete / Duplicate buttons. It shows a loading spinner/message while fetching, a
  "Try again" error state on failure and the exact empty state `You haven't saved any programs
  yet. Start coding and save your first program.`. An "In editor" badge marks the active program.
- **Open.** Loads the program's language and source code into the editor/Monaco selection,
  replaces that language's draft, clears stale execution state, marks it active and shows a
  notification. It never calls `/api/execute` and preserves drafts in other languages. Changing
  language or opening/rerunning browser history clears the active program so Save Changes cannot
  overwrite a saved program with a different draft.
- **Edit details.** Opens the same dialog in edit mode prefilled with the stored title and
  description. Saving calls `PUT` without loading the program or changing editor content/active
  selection; when the edited program is active, the current editor content is saved with it.
- **Delete.** Opens `DeleteProgramDialog` naming the program (`Delete "<title>"? This action
  cannot be undone.`). Cancel does nothing; confirming calls `DELETE`, clears the active selection
  if needed, reloads the list from the server, preserves editor content and reports success or a
  failure (including a refresh failure).
- **Duplicate.** Calls `POST /api/programs/{id}/duplicate`, adds the independent copy (title
  suffixed ` (copy)`) to the list and notifies the user, leaving the editor and language
  unchanged.
- **Expired session.** A `401` from list, save, Save Changes, delete, delete-refresh or duplicate
  calls `expireSession()`, redirects to `/login` with the expiry notice and closes any open save
  dialog.
- **Tests.** `src/services/programApi.test.ts` (17 tests) covers requests, cookie credentials,
  id encoding, status/fallback errors, malformed responses and network failure;
  `src/pages/WorkspacePrograms.test.tsx` (18 jsdom integration tests) covers listing, empty,
  loading/retry, save without execution, validation, cancel/editor preservation, open/drafts,
  Save Changes, metadata edit, delete confirmation/refresh, duplicate and API/auth failures with a
  stateful fake backend and mocked editor. Monaco itself is unchanged and covered by the existing
  build/tests; no real-browser E2E run was added for Day 30. Day 31 added backend CORS tests for
  the real `PUT`/`DELETE` preflights the browser sends and a live packaged-jar smoke run through
  the same `/api` contract the built frontend uses; this Vitest suite still uses mocked `fetch` and
  jsdom, not a real browser.

### Execution history

Execution history is still browser-local, not an account feature: the backend stores saved
programs (Day 30) but has no server-side execution history to query. The workspace keeps a small,
clearly scoped history in this browser:

- Storage key `polyglotmesh:execution-history:v1`, newest entry first, capped at **20 runs**.
- Only completed program-level results are saved. Request-level failures (network errors,
  request timeouts, `4xx`/`5xx` responses) stay in the output panel but are not recorded, because
  no execution result exists.
- **Open** restores a saved run's language, source, stdin and result without contacting the
  backend. **Run again** sends the same source and stdin as a new execution, which is then
  recorded as its own entry; it is disabled unless the backend has confirmed that language is
  currently available.
- Invalid individual entries are skipped; corrupt JSON shows a warning and is replaced by the
  next successful run. Unavailable storage shows a notice, and a full quota drops the oldest
  entries until the new run fits.
- The history is per browser profile, not per signed-in account: every account using that
  browser profile sees the same list, it is not synced or encrypted, and clearing site data
  removes it. It stores full source and stdin, so do not paste secrets into the editor.
  Server-side history is still not implemented.

The storage, validation and quota behaviour is covered by
`src/lib/executionHistory.test.ts` (Vitest, no DOM required).

## Editor

The code editor is **Monaco self-hosted through Vite**, not loaded from a CDN.

- `src/lib/monacoSetup.ts` points `@monaco-editor/react`'s loader at the locally installed
  `monaco-editor` package, registers the editor and TypeScript workers with Vite (`?worker`), and
  defines the `polyglotmesh-dark` / `polyglotmesh-light` themes. Those themes reuse the same
  colours as the CSS tokens so editor and panel look like one surface.
- `src/components/workspace/CodeEditor.tsx` holds the editor options: line numbers, per-language
  tab size and indentation (Go inserts tab characters, the other eight insert spaces), full
  auto-indent, no minimap, oversized-widget bounds. The Monaco language id is passed separately
  from the PolyglotMesh language id.
- Monaco is **code-split**: `EditorPane` imports `CodeEditor` with `React.lazy`, so the engine
  (~4 MB of JS with its workers) is fetched only when someone opens `/workspace`. Every language
  definition is its own chunk as well.
- **Layout is driven explicitly.** `@monaco-editor/react` creates the editor inside a wrapper that
  is `display: none` until ready. Monaco measures that container, gets 0×0, clamps it to its 5px
  minimum (`ElementSizeObserver` uses `Math.max(5, size)`) and then keeps rendering a 5px box. The
  wrapper therefore measures the real panel itself and calls `editor.layout({ width, height })` on
  mount, on the next task and on every `ResizeObserver` callback. It does not use
  `requestAnimationFrame`, because rAF never fires in a background tab.
- `monaco-editor@0.57` ships a vulnerable `dompurify`; `package.json` pins the patched
  `dompurify@^3.5.1` through `overrides` so `npm audit` stays clean.

## Status

Day 31 prepares the final integration and deployment without changing workspace UI behavior. The
backend now permits browser `PUT`/`DELETE` preflights for the saved-program actions, and the frontend
can be built same-origin with `VITE_API_BASE_URL=/` so nginx proxies `/api/...` without CORS. The
frontend suite still passes **91 tests across 8 files**, `npm run lint` exits 0, and both the default
build and the `VITE_API_BASE_URL=/` build succeed; the same-origin bundle resolves the API base to a
relative path. Docker and nginx are not installed on the development machine, so the supplied
Dockerfiles, `docker-compose.yml` and nginx configuration were statically reviewed but not built or
run here; see [`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md) and the
[`Day 31 report`](../docs/DAY_31_FINAL_INTEGRATION_REPORT.md).

Day 30 adds account-scoped saved-program management to the workspace: Save opens a modal for the
current editor content and language, Save Changes updates the active program without duplicating
it, and the Saved Programs panel supports Open (loads into Monaco/language selection without
executing), metadata Edit, Delete with a naming confirmation and server refresh, and Duplicate,
with loading, exact empty state, notifications and API/`401` error handling. The test suite has
91 tests across 8 files (new `programApi.test.ts` and `WorkspacePrograms.test.tsx` join the
existing auth/history/language suites); `npm run lint` and `npm run build` pass. Accounts remain
in the backend's in-memory store, so saved programs persist in H2 but are not reachable by a new
registration after a backend restart. Share is still not implemented.

Day 29 adds authentication: `/login` and `/register` pages, a route guard on `/workspace`, header
account controls with sign-out, session restore from the HttpOnly cookie, expired-session
redirect with a clear notice, and validation/error states. No credential or token is stored in
web storage.

Week 4 complete, Day 28 — the compiler workspace runs on Monaco with nine language modes, per-language
starter programs, file extensions, tab sizes and independent drafts, plus dark / light editor
themes. On load the workspace reads the backend's language capabilities and enables Run only for
confirmed languages: Java, Python, JavaScript, C, C++, Rust, Go and R on a backend with the
matching runtime or toolchain. Run sends the current code and stdin, then shows a labelled status
badge, separate stdout/stderr/diagnostic blocks, execution time and a Clear action. Running
programs show a spinner and cannot be submitted twice; empty and failed results have dedicated
states. Completed runs are stored in this browser (newest first, 20 maximum), can be reopened in
the editor or executed again, and can be cleared; the list survives a reload but not clearing site
data. Ruby is editor-only and remains visibly disabled, and any native language is disabled with
an explanation when the backend reports its toolchain missing. Day 27 verified this gating against
the live backend: Ruby, Rust, Go and R were reported unavailable and stayed disabled, while Java,
Python, JavaScript, C and C++ were enabled and executed real programs. Day 28 repeated the check in
a browser against the live backend for all nine languages: the five runnable languages kept Run
enabled, the other four stayed disabled with a language-specific note, and a real JavaScript run
showed `Hello PolyglotMesh!`, `SUCCESS`, an execution time of 85 ms and a new history entry. The
request-level hints for `400`, `401`, `403`, `405`, `413`, `415`, `429`, `500` and `501` were
reviewed alongside the live backend contract. The first Python run after a cold backend start can be slow because
GraalPy initialises on demand; warm runs are fast.

Saving programs is implemented (Day 30); Share is still not implemented. Execution and all
program-management requests require the backend at `http://localhost:8080` (or the configured
`VITE_API_BASE_URL`; use `/` behind the Day 31 same-origin nginx deployment) running with
`POLYGLOTMESH_JWT_SECRET` set and an available H2 database (created automatically under
`backend/data` unless overridden), and signing in or registering before opening `/workspace`.
