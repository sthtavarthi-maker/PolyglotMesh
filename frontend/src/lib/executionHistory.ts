import type { ExecutionResponse, ExecutionStatus } from '../types/execution'

/**
 * Browser-local execution history.
 *
 * The backend is stateless: it has no database, authentication or user
 * identifiers. Storing history there would require unrelated persistence and
 * identity infrastructure, so the workspace keeps a small, clearly scoped
 * history in this browser only. Nothing is sent anywhere except the execution
 * request itself, and the user can clear the list from the workspace.
 */

export const HISTORY_STORAGE_KEY = 'polyglotmesh:execution-history:v1'
export const HISTORY_LIMIT = 20

export type ExecutionHistoryEntry = {
  id: string
  /** ISO-8601 timestamp of when the run finished. */
  createdAt: string
  language: string
  code: string
  input: string
  status: ExecutionStatus
  success: boolean
  output: string
  error: string | null
  stderr: string
  executionTimeMs: number
}

export type HistoryStorageError = 'unavailable' | 'corrupt' | 'write'

export type HistoryReadResult = {
  entries: ExecutionHistoryEntry[]
  error: HistoryStorageError | null
}

export type HistoryWriteResult = {
  /** The new list, or null when nothing could be written. */
  entries: ExecutionHistoryEntry[] | null
  error: HistoryStorageError | null
}

export type HistoryClearResult = {
  ok: boolean
  error: HistoryStorageError | null
}

type HistoryStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

/** The statuses this client understands. Anything else is not history-safe. */
const EXECUTION_STATUSES: readonly ExecutionStatus[] = [
  'SUCCESS',
  'COMPILE_ERROR',
  'SYNTAX_ERROR',
  'RUNTIME_ERROR',
  'TIMEOUT',
  'CANCELLED',
  'INTERNAL_ERROR',
]

/**
 * Resolves the storage to use. Tests pass their own; the app falls back to
 * `localStorage`. A write probe catches browsers that expose the API but reject
 * every write (private mode, disabled site data).
 */
function resolveStorage(
  storage?: HistoryStorage | null,
): HistoryStorage | null {
  if (storage !== undefined) {
    return storage
  }

  try {
    if (typeof window === 'undefined') {
      return null
    }

    const candidate = window.localStorage
    const probeKey = `${HISTORY_STORAGE_KEY}:probe`
    candidate.setItem(probeKey, '1')
    candidate.removeItem(probeKey)
    return candidate
  } catch {
    return null
  }
}

function isExecutionStatus(value: unknown): value is ExecutionStatus {
  return (
    typeof value === 'string' &&
    (EXECUTION_STATUSES as readonly string[]).includes(value)
  )
}

function isHistoryEntry(value: unknown): value is ExecutionHistoryEntry {
  if (typeof value !== 'object' || value === null) {
    return false
  }

  const entry = value as Record<string, unknown>
  return (
    typeof entry.id === 'string' &&
    typeof entry.createdAt === 'string' &&
    typeof entry.language === 'string' &&
    typeof entry.code === 'string' &&
    typeof entry.input === 'string' &&
    isExecutionStatus(entry.status) &&
    typeof entry.success === 'boolean' &&
    typeof entry.output === 'string' &&
    (entry.error === null || typeof entry.error === 'string') &&
    typeof entry.stderr === 'string' &&
    typeof entry.executionTimeMs === 'number' &&
    Number.isFinite(entry.executionTimeMs)
  )
}

/**
 * Reads saved runs, newest first.
 *
 * Corrupt JSON is reported instead of thrown, so a damaged key can never break
 * the workspace. Invalid individual entries are skipped.
 */
export function readExecutionHistory(
  storage?: HistoryStorage | null,
): HistoryReadResult {
  const target = resolveStorage(storage)
  if (!target) {
    return { entries: [], error: 'unavailable' }
  }

  let raw: string | null
  try {
    raw = target.getItem(HISTORY_STORAGE_KEY)
  } catch {
    return { entries: [], error: 'unavailable' }
  }

  if (!raw) {
    return { entries: [], error: null }
  }

  let parsed: unknown
  try {
    parsed = JSON.parse(raw)
  } catch {
    return { entries: [], error: 'corrupt' }
  }

  if (!Array.isArray(parsed)) {
    return { entries: [], error: 'corrupt' }
  }

  const valid = parsed.filter(isHistoryEntry)
  return {
    entries: valid.slice(0, HISTORY_LIMIT),
    error: valid.length === parsed.length ? null : 'corrupt',
  }
}

function createHistoryId(): string {
  try {
    if (
      typeof crypto !== 'undefined' &&
      typeof crypto.randomUUID === 'function'
    ) {
      return crypto.randomUUID()
    }
  } catch {
    // Fall through to the timestamp-based id.
  }

  return `run-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/**
 * Prepends one completed run to the history and persists it.
 *
 * If browser storage is full, the oldest entries are dropped until the write
 * succeeds. If even a single entry cannot be stored, nothing is reported as
 * saved and the caller keeps its current list.
 */
export function recordExecution(
  value: {
    language: string
    code: string
    input: string
    result: ExecutionResponse
  },
  storage?: HistoryStorage | null,
): HistoryWriteResult {
  const target = resolveStorage(storage)
  if (!target) {
    return { entries: null, error: 'unavailable' }
  }

  const entry: ExecutionHistoryEntry = {
    id: createHistoryId(),
    createdAt: new Date().toISOString(),
    language: value.language,
    code: value.code,
    input: value.input,
    status: value.result.status,
    success: value.result.success,
    output: value.result.output,
    error: value.result.error,
    stderr: value.result.stderr,
    executionTimeMs: value.result.executionTimeMs,
  }

  const existing = readExecutionHistory(target)
  let entries = [entry, ...existing.entries].slice(0, HISTORY_LIMIT)

  while (entries.length > 0) {
    try {
      target.setItem(HISTORY_STORAGE_KEY, JSON.stringify(entries))
      return { entries, error: null }
    } catch {
      if (entries.length === 1) {
        return { entries: null, error: 'write' }
      }

      // Browser storage is full: keep the newest runs that still fit.
      entries = entries.slice(0, -1)
    }
  }

  return { entries: null, error: 'write' }
}

/** Removes every saved run from this browser. */
export function clearExecutionHistory(
  storage?: HistoryStorage | null,
): HistoryClearResult {
  const target = resolveStorage(storage)
  if (!target) {
    return { ok: false, error: 'unavailable' }
  }

  try {
    target.removeItem(HISTORY_STORAGE_KEY)
    return { ok: true, error: null }
  } catch {
    return { ok: false, error: 'unavailable' }
  }
}

/** Rebuilds the API response shape for a stored run. */
export function historyEntryToResult(
  entry: ExecutionHistoryEntry,
): ExecutionResponse {
  return {
    success: entry.success,
    language: entry.language,
    output: entry.output,
    error: entry.error,
    stderr: entry.stderr,
    status: entry.status,
    executionTimeMs: entry.executionTimeMs,
  }
}
