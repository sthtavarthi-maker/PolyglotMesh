# PolyglotMesh – Day 23 Work Report

## Execution Status and Error Presentation in the Workspace

**Date:** 7 December 2026  
**Branch:** main  
**Commit:** `b8059f7` (`b8059f79e0926b38ef18b3bfbf2b0f2330cb27a3`)

### Work Completed

Day 23 improved how the workspace explains an execution result. The backend
contract did not change: the frontend now maps the backend's `ExecutionStatus`
to human-readable labels and tones, separates standard output, standard error
and diagnostics into distinct blocks, removes repeated error text, explains
empty results, formats execution time, adds a Clear action, and makes the
running state explicit so the Run button cannot submit the same program twice.

### Status Labels and Tones

`frontend/src/lib/executionPresentation.ts` centralises the presentation of
every backend status. The backend `status` remains the source of truth; the UI
only decides how it is labelled and coloured.

| Backend status | Label | Tone | Diagnostic heading |
|---|---|---|---|
| `SUCCESS` | Success | success | Diagnostic |
| `COMPILE_ERROR` | Compile error | danger | Compiler diagnostic |
| `SYNTAX_ERROR` | Syntax error | danger | Syntax error |
| `RUNTIME_ERROR` | Runtime error | danger | Runtime error |
| `TIMEOUT` | Timed out | warning | Timeout detail |
| `CANCELLED` | Cancelled | warning | Detail |
| `INTERNAL_ERROR` | Server error | danger | Server detail |

- The status badge shows the friendly label with a coloured dot; its `title`
  attribute exposes the raw backend status.
- A failed result (`success: false`) also gets a banner with the label and a
  one-line explanation of what happened.
- `ExecutionStatus` is typed in `frontend/src/types/execution.ts`. The metadata
  map is exhaustive, so a new backend status must be added there before the
  frontend will compile.

### Separated and De-duplicated Output

- `output` is rendered under **Standard output**.
- `stderr` is rendered under **Standard error**.
- `error` is rendered under a status-specific diagnostic heading, such as
  **Compiler diagnostic**, **Runtime error** or **Timeout detail**.
- `stderr` and `error` are trimmed before comparison. When both contain the same
  text, it is shown once, so a Java runtime stack trace is not repeated in two
  blocks.
- Output produced before a failure is still displayed.
- A non-empty `stderr` does not by itself change the outcome; `success` and
  `status` still determine the badge and banner.

### Empty, Failed and Request-Level States

- A successful program that wrote nothing shows **Finished with no output** and
  explains that it completed without writing to standard output.
- A failed program with no output or diagnostic shows **No output produced** and
  points back to the status banner.
- Request-level failures stay separate from program output. They show a
  `HTTP <status>` or **Request failed** badge, an **Execution request failed**
  banner, the request message, and a status-specific hint where one exists:
  network failure `0`, `400`, `405`, `413`, `415`, `429`, `501` and `500`.
- The idle state shows **No output yet** with a short instruction to press Run.

### Loading, Clear and Timing

- A shared `Spinner` component is used in the toolbar, the status badge and the
  output panel while a request is in flight.
- The Run button is disabled while `execution.phase === 'running'` and switches
  to a spinner with **Running…**. The toolbar explains that Run stays disabled
  until the result returns, so a double click cannot submit again.
- The output panel exposes the running state through `role="status"`.
- **Clear** appears once a run has finished or failed and is hidden while a
  program is running. It invalidates the current request id and returns the
  panel to idle, so a late response cannot repopulate a cleared panel.
- Execution time uses the backend's `executionTimeMs`: below one second it is
  shown as rounded milliseconds; at one second or above it is shown in seconds
  with two decimals below ten seconds and one decimal above. Invalid or negative
  values render as an em dash.
- The footer shows the raw status, the language and the formatted execution
  time; the raw millisecond value remains available in the time tooltip.

### Theming and Accessibility

- A `--color-warning` token was added for both themes: `#fbbf24` in the dark
  palette and `#b45309` in the light palette. Timeout and cancelled outcomes use
  the warning tone.
- The output container uses `aria-live="polite"`, so a result is announced when
  it arrives.
- Running indicators use `role="status"`, and decorative icons are marked
  `aria-hidden`.
- The Clear button keeps a visible keyboard focus style through
  `focus-visible:outline-brand`.

### Files Updated

1. `README.md`
2. `frontend/README.md`
3. `frontend/src/components/workspace/OutputPanel.tsx`
4. `frontend/src/components/workspace/Spinner.tsx` (new)
5. `frontend/src/components/workspace/WorkspaceToolbar.tsx`
6. `frontend/src/index.css`
7. `frontend/src/lib/executionPresentation.ts` (new)
8. `frontend/src/pages/WorkspacePage.tsx`

### Documentation

- The root `README.md` moves the project status to Week 4, Day 23, adds Days 22
  and 23 to the roadmap, and summarises the new workspace behaviour.
- `frontend/README.md` documents the status labels, separated output,
  de-duplication, empty and error states, Clear action, single-flight Run
  behaviour, formatted timing and the warning colour token.
- No backend source, API contract or backend test files were changed.

### Verification

- The Day 23 commit changes frontend source files and documentation only. It
  contains no backend changes and no test files.
- `frontend/package.json` provides `dev`, `build`, `lint` and `preview` scripts;
  it does not define an automated frontend test script, so this report does not
  claim an automated UI test count.
- The descriptions and file list in this report were checked against commit
  `b8059f7`, and `git diff --check` passes for this documentation update.

### Known Limitations

- This is a frontend presentation change; the backend response contract is
  unchanged.
- There is no automated frontend test suite, so the new visual states are not
  covered by unit or integration tests in this commit.
- The status metadata map is static. A future backend status needs an explicit
  frontend label, tone and diagnostic heading.
- Clear discards the current result; it is not a history and does not persist
  output across reloads.
- Duplicate-Run prevention is a UI guard: the button is disabled while a request
  is in flight. There is no request idempotency key on the API.
- Only Java, Python and JavaScript execute. Ruby, C, C++, Rust, Go and R remain
  editor-only and keep Run disabled.
- Save and Share remain disabled.
- Diagnostics are still rendered as plain text; there is no structured list of
  individual compiler messages.
- Execution time is reported by the backend and formatted for display; it is
  not measured independently by the browser.

### Git Information

**Original commit:** `b8059f79e0926b38ef18b3bfbf2b0f2330cb27a3`  
**Original commit message:** `feat(ui): improve execution status and error presentation`

The Day 23 implementation was committed and pushed to the GitHub `main` branch.
The working tree was clean after that commit.

This report documents the completed Day 23 work. The `leelavardhini-dev` branch
carries this documentation update; the implementation remains on `main`.
