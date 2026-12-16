import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { Container } from '../components/layout/Container'
import { EditorPane } from '../components/workspace/EditorPane'
import { HistoryPanel } from '../components/workspace/HistoryPanel'
import { InputPanel } from '../components/workspace/InputPanel'
import { OutputPanel } from '../components/workspace/OutputPanel'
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
import type { ExecutionState } from '../types/execution'
import type { LanguageId } from '../types/language'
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

  return (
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
      />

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
  )
}
