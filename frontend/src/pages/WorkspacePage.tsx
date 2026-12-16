import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { Container } from '../components/layout/Container'
import { DeleteProgramDialog } from '../components/workspace/DeleteProgramDialog'
import { EditorPane } from '../components/workspace/EditorPane'
import { HistoryPanel } from '../components/workspace/HistoryPanel'
import { InputPanel } from '../components/workspace/InputPanel'
import { OutputPanel } from '../components/workspace/OutputPanel'
import { SaveProgramDialog } from '../components/workspace/SaveProgramDialog'
import { SavedProgramsPanel } from '../components/workspace/SavedProgramsPanel'
import { WorkspaceToolbar } from '../components/workspace/WorkspaceToolbar'
import { useAuth } from '../context/authContext'
import {
  DEFAULT_LANGUAGE_ID,
  LANGUAGES,
  getLanguage,
  isLanguageId,
} from '../data/languages'
import { useDocumentTitle } from '../hooks/useDocumentTitle'
import {
  clearExecutionHistory,
  historyEntryToResult,
  readExecutionHistory,
  recordExecution,
} from '../lib/executionHistory'
import type {
  ExecutionHistoryEntry,
  HistoryReadResult,
} from '../lib/executionHistory'
import { ExecutionApiError, executeCode } from '../services/executionApi'
import { fetchLanguages } from '../services/languageApi'
import {
  ProgramApiError,
  createProgram,
  deleteProgram,
  duplicateProgram,
  listPrograms,
  updateProgram,
} from '../services/programApi'
import type { ExecutionState } from '../types/execution'
import type { LanguageId } from '../types/language'
import type { Program } from '../types/program'
import type { EditorTheme } from '../types/workspace'

/**
 * Drafts are kept per language so switching the language selector does not
 * throw away work in progress. Each language starts from its starter program.
 */
function createInitialDrafts(): Record<LanguageId, string> {
  return LANGUAGES.reduce(
    (drafts, language) => {
      drafts[language.id] = language.starterCode
      return drafts
    },
    {} as Record<LanguageId, string>,
  )
}

/**
 * Backend-confirmed language support. Run is enabled only in the ready state
 * and only for a language the backend marked available.
 */
type LanguageSupport =
  | { phase: 'loading' }
  | { phase: 'ready'; available: Partial<Record<LanguageId, boolean>> }
  | { phase: 'error'; message: string }

type ProgramsPhase = 'loading' | 'ready' | 'error'

type Notice = {
  tone: 'success' | 'error'
  message: string
}

type SaveDialogState =
  | { mode: 'create' }
  | { mode: 'edit'; program: Program }

function errorMessage(error: unknown, fallback: string): string {
  return error instanceof Error && error.message ? error.message : fallback
}

/** Keeps the list newest-first after a create, update or duplicate. */
function upsertNewestFirst(programs: Program[], program: Program): Program[] {
  const without = programs.filter((candidate) => candidate.id !== program.id)
  return [program, ...without].sort((left, right) => {
    const leftTime = Date.parse(left.updatedAt)
    const rightTime = Date.parse(right.updatedAt)
    if (!Number.isFinite(leftTime) || !Number.isFinite(rightTime)) {
      return 0
    }
    return rightTime - leftTime
  })
}

export function WorkspacePage() {
  useDocumentTitle('Workspace')
  const { expireSession } = useAuth()

  const [languageId, setLanguageId] = useState<LanguageId>(DEFAULT_LANGUAGE_ID)
  const [theme, setTheme] = useState<EditorTheme>('dark')
  const [drafts, setDrafts] = useState(createInitialDrafts)
  const [stdin, setStdin] = useState('')
  const [execution, setExecution] = useState<ExecutionState>({ phase: 'idle' })
  const [history, setHistory] = useState<HistoryReadResult>(() =>
    readExecutionHistory(),
  )
  const [languageSupport, setLanguageSupport] = useState<LanguageSupport>({
    phase: 'loading',
  })
  const [programs, setPrograms] = useState<Program[]>([])
  const [programsPhase, setProgramsPhase] =
    useState<ProgramsPhase>('loading')
  const [programsError, setProgramsError] = useState<string | null>(null)
  const [activeProgram, setActiveProgram] = useState<Program | null>(null)
  const [saveDialog, setSaveDialog] = useState<SaveDialogState | null>(null)
  const [isSaving, setIsSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [deleteTarget, setDeleteTarget] = useState<Program | null>(null)
  const [isDeleting, setIsDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)
  const [duplicatingId, setDuplicatingId] = useState<string | null>(null)
  const [notice, setNotice] = useState<Notice | null>(null)
  const requestIdRef = useRef(0)

  useEffect(() => {
    const controller = new AbortController()

    fetchLanguages(controller.signal)
      .then((languages) => {
        if (controller.signal.aborted) {
          return
        }

        const available: Partial<Record<LanguageId, boolean>> = {}
        for (const item of languages) {
          if (isLanguageId(item.id)) {
            available[item.id] = item.available
          }
        }
        setLanguageSupport({ phase: 'ready', available })
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted) {
          return
        }
        setLanguageSupport({
          phase: 'error',
          message:
            error instanceof Error
              ? error.message
              : 'The language check failed.',
        })
      })

    return () => controller.abort()
  }, [])

  useEffect(() => {
    const controller = new AbortController()

    listPrograms(controller.signal).then(
      (items) => {
        if (controller.signal.aborted) {
          return
        }
        setPrograms(items)
        setProgramsPhase('ready')
        setProgramsError(null)
      },
      (error: unknown) => {
        if (controller.signal.aborted) {
          return
        }
        if (error instanceof ProgramApiError && error.status === 401) {
          expireSession()
          return
        }
        setProgramsPhase('error')
        setProgramsError(
          errorMessage(error, 'Saved programs could not be loaded.'),
        )
      },
    )

    return () => controller.abort()
  }, [expireSession])

  const language = getLanguage(languageId)
  const code = drafts[languageId]
  const languageIsAvailable =
    languageSupport.phase === 'ready' &&
    languageSupport.available[languageId] === true

  const runBlockedReason =
    languageSupport.phase === 'loading'
      ? 'Checking backend language support. Run is disabled until the check finishes.'
      : languageSupport.phase === 'error'
        ? `Backend language support could not be verified. ${languageSupport.message}`
        : languageIsAvailable
          ? null
          : `The backend reports ${language.name} is not available on this server.`

  const runNote =
    languageSupport.phase === 'loading'
      ? 'Checking which languages this backend can run. Run stays disabled until the check finishes.'
      : languageSupport.phase === 'error'
        ? `Backend language support could not be verified: ${languageSupport.message} Run stays disabled.`
        : languageIsAvailable
          ? null
          : `${language.name} is not available on this backend. Run stays disabled.`

  function updateCode(next: string) {
    setDrafts((current) => ({ ...current, [languageId]: next }))
  }

  function changeLanguage(next: LanguageId) {
    // Invalidate any in-flight run so its result cannot appear under the new language.
    requestIdRef.current += 1
    setExecution({ phase: 'idle' })
    // Switching language shows a different draft, so the previously opened
    // saved program is no longer the program in the editor.
    setActiveProgram(null)
    setLanguageId(next)
  }

  function clearExecution() {
    // A clear during a run also discards that run's result when it arrives.
    requestIdRef.current += 1
    setExecution({ phase: 'idle' })
  }

  async function runCode(overrides?: {
    languageId: LanguageId
    code: string
    input: string
  }) {
    const targetId = overrides?.languageId ?? languageId
    const targetIsAvailable =
      languageSupport.phase === 'ready' &&
      languageSupport.available[targetId] === true
    if (!targetIsAvailable) {
      return
    }

    const codeToRun = overrides?.code ?? drafts[targetId]
    const inputToRun = overrides?.input ?? stdin
    const requestId = ++requestIdRef.current
    setExecution({ phase: 'running' })

    try {
      const result = await executeCode({
        language: targetId,
        code: codeToRun,
        input: inputToRun,
      })

      /*
       * Record every completed response, including one that arrived after the
       * user switched language. The run did happen, so the history is honest;
       * only the visible output is protected from stale results.
       */
      const recorded = recordExecution({
        language: targetId,
        code: codeToRun,
        input: inputToRun,
        result,
      })
      setHistory((current) =>
        recorded.entries
          ? { entries: recorded.entries, error: null }
          : { ...current, error: recorded.error },
      )

      if (requestId === requestIdRef.current) {
        setExecution({ phase: 'done', result })
      }
    } catch (error) {
      if (requestId !== requestIdRef.current) {
        return
      }

      if (error instanceof ExecutionApiError && error.status === 401) {
        // The cookie expired or was rejected: clear the client session and let
        // RequireAuth send the user to sign in with an expiry notice.
        expireSession()
        return
      }

      setExecution({
        phase: 'error',
        message:
          error instanceof Error
            ? error.message
            : 'Something went wrong while running the program.',
        httpStatus:
          error instanceof ExecutionApiError ? error.status : undefined,
      })
    }
  }

  /** Loads a stored run into the editor without executing it. */
  function openHistoryEntry(entry: ExecutionHistoryEntry) {
    const target = LANGUAGES.find((candidate) => candidate.id === entry.language)
    if (!target) {
      return
    }

    requestIdRef.current += 1
    setActiveProgram(null)
    setLanguageId(target.id)
    setDrafts((current) => ({ ...current, [target.id]: entry.code }))
    setStdin(entry.input)
    setExecution({ phase: 'done', result: historyEntryToResult(entry) })
  }

  /** Loads a stored run and executes the same code and stdin again. */
  function rerunHistoryEntry(entry: ExecutionHistoryEntry) {
    const target = LANGUAGES.find((candidate) => candidate.id === entry.language)
    if (!target) {
      return
    }
    const targetIsAvailable =
      languageSupport.phase === 'ready' &&
      languageSupport.available[target.id] === true
    if (!targetIsAvailable) {
      return
    }

    setActiveProgram(null)
    setLanguageId(target.id)
    setDrafts((current) => ({ ...current, [target.id]: entry.code }))
    setStdin(entry.input)
    void runCode({
      languageId: target.id,
      code: entry.code,
      input: entry.input,
    })
  }

  function clearHistory() {
    const cleared = clearExecutionHistory()
    setHistory((current) =>
      cleared.ok
        ? { entries: [], error: null }
        : { ...current, error: cleared.error },
    )
  }

  function reloadPrograms() {
    setProgramsPhase('loading')
    setProgramsError(null)
    void listPrograms().then(
      (items) => {
        setPrograms(items)
        setProgramsPhase('ready')
      },
      (error: unknown) => {
        if (error instanceof ProgramApiError && error.status === 401) {
          expireSession()
          return
        }
        setProgramsPhase('error')
        setProgramsError(
          errorMessage(error, 'Saved programs could not be loaded.'),
        )
      },
    )
  }

  function openSaveDialog() {
    if (drafts[languageId].trim() === '') {
      setNotice({
        tone: 'error',
        message: 'Add some code before saving a program.',
      })
      return
    }
    setSaveError(null)
    setSaveDialog({ mode: 'create' })
  }

  function openEditDialog(program: Program) {
    setSaveError(null)
    setSaveDialog({ mode: 'edit', program })
  }

  async function submitSaveDialog(values: {
    title: string
    description: string
  }) {
    if (!saveDialog || isSaving) {
      return
    }

    const editingActive =
      saveDialog.mode === 'edit' &&
      activeProgram?.id === saveDialog.program.id
    const targetLanguage =
      saveDialog.mode === 'edit'
        ? editingActive
          ? languageId
          : saveDialog.program.language
        : languageId
    const targetSourceCode =
      saveDialog.mode === 'edit'
        ? editingActive
          ? drafts[languageId]
          : saveDialog.program.sourceCode
        : drafts[languageId]

    if (targetSourceCode.trim() === '') {
      setSaveError('Add some code before saving a program.')
      return
    }

    setIsSaving(true)
    setSaveError(null)
    try {
      if (saveDialog.mode === 'create') {
        const created = await createProgram({
          title: values.title,
          description: values.description,
          language: targetLanguage,
          sourceCode: targetSourceCode,
        })
        setPrograms((current) => upsertNewestFirst(current, created))
        setProgramsPhase('ready')
        setProgramsError(null)
        setActiveProgram(created)
        setSaveDialog(null)
        setNotice({
          tone: 'success',
          message: `Saved "${created.title}".`,
        })
      } else {
        const updated = await updateProgram(saveDialog.program.id, {
          title: values.title,
          description: values.description,
          language: targetLanguage,
          sourceCode: targetSourceCode,
        })
        setPrograms((current) => upsertNewestFirst(current, updated))
        setProgramsPhase('ready')
        setProgramsError(null)
        if (activeProgram?.id === updated.id) {
          setActiveProgram(updated)
        }
        setSaveDialog(null)
        setNotice({
          tone: 'success',
          message: `Updated "${updated.title}".`,
        })
      }
    } catch (error) {
      if (error instanceof ProgramApiError && error.status === 401) {
        setSaveDialog(null)
        expireSession()
        return
      }
      setSaveError(errorMessage(error, 'The program could not be saved.'))
    } finally {
      setIsSaving(false)
    }
  }

  /** Updates the open saved program in place, keeping its id and createdAt. */
  async function saveActiveProgramChanges() {
    if (!activeProgram || isSaving) {
      return
    }
    const currentCode = drafts[languageId]
    if (currentCode.trim() === '') {
      setNotice({
        tone: 'error',
        message: 'Add some code before saving changes.',
      })
      return
    }

    setIsSaving(true)
    try {
      const updated = await updateProgram(activeProgram.id, {
        title: activeProgram.title,
        description: activeProgram.description,
        language: languageId,
        sourceCode: currentCode,
      })
      setPrograms((current) => upsertNewestFirst(current, updated))
      setProgramsPhase('ready')
      setProgramsError(null)
      setActiveProgram(updated)
      setNotice({
        tone: 'success',
        message: `Updated "${updated.title}".`,
      })
    } catch (error) {
      if (error instanceof ProgramApiError && error.status === 401) {
        expireSession()
        return
      }
      setNotice({
        tone: 'error',
        message: errorMessage(error, 'The changes could not be saved.'),
      })
    } finally {
      setIsSaving(false)
    }
  }

  /** Loads a saved program into the editor without running it. */
  function openProgram(program: Program) {
    const target = LANGUAGES.find((candidate) => candidate.id === program.language)
    if (!target) {
      setNotice({
        tone: 'error',
        message: 'This program uses a language this editor does not recognise.',
      })
      return
    }

    requestIdRef.current += 1
    setLanguageId(target.id)
    setDrafts((current) => ({ ...current, [target.id]: program.sourceCode }))
    setActiveProgram(program)
    setExecution({ phase: 'idle' })
    setNotice({ tone: 'success', message: `Opened "${program.title}".` })
  }

  async function duplicateSavedProgram(program: Program) {
    if (duplicatingId) {
      return
    }
    setDuplicatingId(program.id)
    try {
      const copy = await duplicateProgram(program.id)
      setPrograms((current) => upsertNewestFirst(current, copy))
      setProgramsPhase('ready')
      setProgramsError(null)
      setNotice({
        tone: 'success',
        message: `Duplicated "${program.title}" as "${copy.title}".`,
      })
    } catch (error) {
      if (error instanceof ProgramApiError && error.status === 401) {
        expireSession()
        return
      }
      setNotice({
        tone: 'error',
        message: errorMessage(error, 'The program could not be duplicated.'),
      })
    } finally {
      setDuplicatingId(null)
    }
  }

  function requestDeleteProgram(program: Program) {
    setDeleteError(null)
    setDeleteTarget(program)
  }

  async function confirmDeleteProgram() {
    if (!deleteTarget || isDeleting) {
      return
    }
    const target = deleteTarget
    setIsDeleting(true)
    setDeleteError(null)
    try {
      await deleteProgram(target.id)
      if (activeProgram?.id === target.id) {
        setActiveProgram(null)
      }
      setPrograms((current) =>
        current.filter((program) => program.id !== target.id),
      )
      setDeleteTarget(null)
      setNotice({ tone: 'success', message: `Deleted "${target.title}".` })

      // Refresh the list from the server after deletion.
      try {
        const refreshed = await listPrograms()
        setPrograms(refreshed)
        setProgramsPhase('ready')
        setProgramsError(null)
      } catch (refreshError) {
        if (refreshError instanceof ProgramApiError && refreshError.status === 401) {
          expireSession()
          return
        }
        setNotice({
          tone: 'error',
          message: `Deleted "${target.title}", but the saved-program list could not be refreshed.`,
        })
      }
    } catch (error) {
      if (error instanceof ProgramApiError && error.status === 401) {
        setDeleteTarget(null)
        expireSession()
        return
      }
      setDeleteError(errorMessage(error, 'The program could not be deleted.'))
    } finally {
      setIsDeleting(false)
    }
  }

  const editingActiveInDialog =
    saveDialog?.mode === 'edit' &&
    activeProgram?.id === saveDialog.program.id
  const dialogLanguageId: LanguageId =
    saveDialog?.mode === 'edit'
      ? editingActiveInDialog
        ? languageId
        : saveDialog.program.language
      : languageId
  const dialogSourceCode =
    saveDialog?.mode === 'edit'
      ? editingActiveInDialog
        ? drafts[languageId]
        : saveDialog.program.sourceCode
      : code

  const noticeClasses =
    notice?.tone === 'error'
      ? 'border-danger/40 bg-danger/10 text-danger'
      : 'border-success/40 bg-success/10 text-success'

  return (
    <>
      <Container className="py-6 sm:py-8">
        <header className="mb-4 flex flex-wrap items-end justify-between gap-3">
          <div>
            <nav aria-label="Breadcrumb" className="text-faint mb-1 text-xs">
              <Link to="/" className="hover:text-ink">
                Home
              </Link>
              <span className="mx-1.5">/</span>
              <span className="text-muted">Workspace</span>
            </nav>
            <h1 className="text-2xl font-semibold tracking-tight">
              Compiler workspace
            </h1>
          </div>
          <p className="text-faint text-xs">
            {LANGUAGES.length} languages · one editor
          </p>
        </header>

        <WorkspaceToolbar
          languageId={languageId}
          onLanguageChange={changeLanguage}
          theme={theme}
          onThemeChange={setTheme}
          onRun={() => void runCode()}
          canRun={languageIsAvailable}
          runBlockedReason={runBlockedReason}
          runNote={runNote}
          isRunning={execution.phase === 'running'}
          onSave={openSaveDialog}
          onSaveChanges={() => void saveActiveProgramChanges()}
          activeProgramTitle={activeProgram?.title ?? null}
          isSaving={isSaving}
        />

        {notice && (
          <div
            role={notice.tone === 'error' ? 'alert' : 'status'}
            className={`mt-3 flex items-start justify-between gap-3 rounded-lg border px-3 py-2 text-sm ${noticeClasses}`}
          >
            <span className="leading-relaxed break-words">{notice.message}</span>
            <button
              type="button"
              onClick={() => setNotice(null)}
              aria-label="Dismiss notification"
              title="Dismiss"
              className="hover:text-ink shrink-0 rounded px-1 text-base leading-none"
            >
              ×
            </button>
          </div>
        )}

        <div
          data-theme={theme}
          className="code-surface mt-4 grid min-w-0 gap-4 lg:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]"
        >
          <EditorPane
            language={language}
            code={code}
            theme={theme}
            onChange={updateCode}
          />

          <div className="flex min-w-0 flex-col gap-4">
            <SavedProgramsPanel
              programs={programs}
              phase={programsPhase}
              error={programsError}
              activeProgramId={activeProgram?.id ?? null}
              duplicatingId={duplicatingId}
              onRetry={reloadPrograms}
              onOpen={openProgram}
              onEdit={openEditDialog}
              onDelete={requestDeleteProgram}
              onDuplicate={(program) => void duplicateSavedProgram(program)}
            />
            <InputPanel value={stdin} onChange={setStdin} />
            <OutputPanel execution={execution} onClear={clearExecution} />
            <HistoryPanel
              entries={history.entries}
              error={history.error}
              availableLanguages={
                languageSupport.phase === 'ready'
                  ? languageSupport.available
                  : null
              }
              isRunning={execution.phase === 'running'}
              onOpen={openHistoryEntry}
              onRerun={rerunHistoryEntry}
              onClear={clearHistory}
            />
          </div>
        </div>
      </Container>

      {saveDialog && (
        <SaveProgramDialog
          key={
            saveDialog.mode === 'edit'
              ? `edit-${saveDialog.program.id}`
              : 'create'
          }
          mode={saveDialog.mode}
          initialTitle={
            saveDialog.mode === 'edit' ? saveDialog.program.title : ''
          }
          initialDescription={
            saveDialog.mode === 'edit' ? saveDialog.program.description : ''
          }
          languageName={getLanguage(dialogLanguageId).name}
          sourceCode={dialogSourceCode}
          isSubmitting={isSaving}
          error={saveError}
          onCancel={() => {
            if (!isSaving) {
              setSaveDialog(null)
              setSaveError(null)
            }
          }}
          onSubmit={(values) => void submitSaveDialog(values)}
        />
      )}

      {deleteTarget && (
        <DeleteProgramDialog
          programTitle={deleteTarget.title}
          isDeleting={isDeleting}
          error={deleteError}
          onCancel={() => {
            if (!isDeleting) {
              setDeleteTarget(null)
              setDeleteError(null)
            }
          }}
          onConfirm={() => void confirmDeleteProgram()}
        />
      )}
    </>
  )
}
