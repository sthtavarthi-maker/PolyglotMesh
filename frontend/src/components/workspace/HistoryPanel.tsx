import { LANGUAGES } from '../../data/languages'
import {
  EXECUTION_TONE_CLASSES,
  formatExecutionTime,
  formatHistoryTimestamp,
  getExecutionStatusMeta,
} from '../../lib/executionPresentation'
import type {
  ExecutionHistoryEntry,
  HistoryStorageError,
} from '../../lib/executionHistory'
import { HISTORY_LIMIT } from '../../lib/executionHistory'
import type { LanguageId } from '../../types/language'
import { PaneHeader } from './PaneHeader'

type HistoryPanelProps = {
  entries: ExecutionHistoryEntry[]
  error: HistoryStorageError | null
  /**
   * Backend-confirmed availability, or null while the check is loading or has
   * failed. A rerun is enabled only for a language confirmed available.
   */
  availableLanguages: Partial<Record<LanguageId, boolean>> | null
  isRunning: boolean
  onOpen: (entry: ExecutionHistoryEntry) => void
  onRerun: (entry: ExecutionHistoryEntry) => void
  onClear: () => void
}

const smallButton =
  'inline-flex items-center gap-1 rounded-md border border-line bg-raised px-2 py-0.5 text-[11px] font-medium text-muted transition-colors hover:bg-surface hover:text-ink focus-visible:outline-brand disabled:cursor-not-allowed disabled:opacity-55'

const headerButton =
  'inline-flex items-center gap-1 rounded-md border border-line bg-raised px-2 py-0.5 text-[11px] font-medium text-muted transition-colors hover:bg-surface hover:text-ink focus-visible:outline-brand'

/**
 * Execution history for this browser.
 *
 * Every completed run is stored locally with its source, stdin and result, so
 * it can be reopened in the editor or rerun. The list is intentionally kept
 * small and can be cleared by the user.
 */
export function HistoryPanel({
  entries,
  error,
  availableLanguages,
  isRunning,
  onOpen,
  onRerun,
  onClear,
}: HistoryPanelProps) {
  return (
    <section className="border-line bg-surface rounded-panel flex h-64 min-w-0 shrink-0 flex-col overflow-hidden border">
      <PaneHeader
        title="History"
        aside={
          <div className="flex items-center gap-2">
            <span className="text-faint text-[11px]">
              {entries.length} saved
            </span>
            {entries.length > 0 && (
              <button
                type="button"
                onClick={onClear}
                title="Remove all saved runs from this browser"
                className={headerButton}
              >
                Clear
              </button>
            )}
          </div>
        }
      />

      <div className="min-h-0 flex-1 overflow-auto">
        {error === 'unavailable' ? (
          <StorageNotice
            message="Browser storage is unavailable, so runs cannot be saved."
            tone="warning"
          />
        ) : (
          <>
            {error === 'corrupt' && (
              <StorageNotice
                message="Some saved runs could not be read. New runs will replace them."
                tone="warning"
              />
            )}
            {error === 'write' && (
              <StorageNotice
                message="The last run could not be saved. Browser storage may be full."
                tone="warning"
              />
            )}
            {entries.length === 0 ? (
              <EmptyHistory />
            ) : (
              <ul className="divide-line/70 divide-y">
                {entries.map((entry) => (
                  <HistoryRow
                    key={entry.id}
                    entry={entry}
                    isAvailable={Boolean(
                      availableLanguages?.[entry.language as LanguageId],
                    )}
                    isRunning={isRunning}
                    onOpen={onOpen}
                    onRerun={onRerun}
                  />
                ))}
              </ul>
            )}
          </>
        )}
      </div>

      <p className="border-line/70 text-faint border-t px-3 py-1.5 text-[10px]">
        Stored only in this browser · up to {HISTORY_LIMIT} runs
      </p>
    </section>
  )
}

function HistoryRow({
  entry,
  isAvailable,
  isRunning,
  onOpen,
  onRerun,
}: {
  entry: ExecutionHistoryEntry
  isAvailable: boolean
  isRunning: boolean
  onOpen: (entry: ExecutionHistoryEntry) => void
  onRerun: (entry: ExecutionHistoryEntry) => void
}) {
  const meta = getExecutionStatusMeta(entry.status)
  const tone = EXECUTION_TONE_CLASSES[meta.tone]
  const language = LANGUAGES.find((candidate) => candidate.id === entry.language)
  const languageName = language?.name ?? entry.language
  const canUse = Boolean(language)

  return (
    <li className="px-3 py-2.5">
      <div className="flex items-center justify-between gap-2">
        <span className="text-faint flex min-w-0 items-center gap-1.5 text-[11px]">
          <span className={`size-1.5 shrink-0 rounded-full ${tone.dot}`} />
          <span className={`shrink-0 font-medium ${tone.text}`}>
            {meta.label}
          </span>
          <span aria-hidden="true">·</span>
          <span className="text-muted truncate">{languageName}</span>
          <span aria-hidden="true">·</span>
          <span className="shrink-0">{formatHistoryTimestamp(entry.createdAt)}</span>
        </span>
        <span
          className="text-faint shrink-0 font-mono text-[10px]"
          title={`Execution time: ${entry.executionTimeMs} ms`}
        >
          {formatExecutionTime(entry.executionTimeMs)}
        </span>
      </div>

      <button
        type="button"
        onClick={() => onOpen(entry)}
        disabled={!canUse}
        title={
          canUse
            ? 'Open this run in the editor'
            : 'This run used a language this client does not know'
        }
        className="group mt-1 block w-full min-w-0 text-left"
      >
        <span className="text-ink group-hover:text-brand block truncate font-mono text-xs transition-colors">
          {previewCode(entry.code)}
        </span>
      </button>

      <div className="mt-1.5 flex items-center gap-1.5">
        <button
          type="button"
          onClick={() => onOpen(entry)}
          disabled={!canUse}
          className={smallButton}
        >
          Open
        </button>
        <button
          type="button"
          onClick={() => onRerun(entry)}
          disabled={!canUse || !isAvailable || isRunning}
          title={
            isRunning
              ? 'A program is already running'
              : !isAvailable
                ? 'The backend has not confirmed this language is available'
                : 'Load this run and execute it again'
          }
          className={smallButton}
        >
          Run again
        </button>
        {!entry.success && (
          <span className="text-faint ml-auto truncate text-[10px]">
            {entry.status}
          </span>
        )}
      </div>
    </li>
  )
}

function EmptyHistory() {
  return (
    <div className="flex h-full min-h-[9rem] flex-col items-center justify-center gap-2 px-6 py-6 text-center">
      <span className="border-line bg-raised text-faint flex size-9 items-center justify-center rounded-full border">
        <svg
          viewBox="0 0 24 24"
          className="size-4"
          fill="none"
          aria-hidden="true"
        >
          <circle
            cx="12"
            cy="12"
            r="8"
            stroke="currentColor"
            strokeWidth="1.6"
          />
          <path
            d="M12 7.5V12l3 2"
            stroke="currentColor"
            strokeWidth="1.6"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
        </svg>
      </span>
      <p className="text-ink text-sm font-medium">No runs yet</p>
      <p className="text-faint max-w-xs text-xs leading-relaxed">
        Completed runs appear here and stay in this browser.
      </p>
    </div>
  )
}

function StorageNotice({
  message,
  tone,
}: {
  message: string
  tone: 'warning'
}) {
  const classes = EXECUTION_TONE_CLASSES[tone]

  return (
    <div
      className={`flex items-start gap-2 border-b px-3 py-2 text-[11px] ${classes.banner}`}
    >
      <svg
        viewBox="0 0 24 24"
        className={`mt-0.5 size-3.5 shrink-0 ${classes.text}`}
        fill="none"
        aria-hidden="true"
      >
        <path
          d="M12 4 2.8 20h18.4L12 4Z"
          stroke="currentColor"
          strokeWidth="1.6"
          strokeLinejoin="round"
        />
        <path
          d="M12 9v5M12 17h.01"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
        />
      </svg>
      <span className="text-muted leading-relaxed">{message}</span>
    </div>
  )
}

/** First non-blank line, so each row stays a single readable line. */
function previewCode(code: string): string {
  const line = code.split(/\r?\n/).find((candidate) => candidate.trim() !== '')
  return line?.trim() || '(empty program)'
}
