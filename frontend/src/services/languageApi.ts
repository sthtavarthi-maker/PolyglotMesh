import type {
  LanguageStatus,
  LanguagesResponse,
} from '../types/language'
import { API_BASE_URL } from './apiBaseUrl'

const REQUEST_TIMEOUT_MS = 10_000

/**
 * Reads the backend's live capability list from `GET /api/languages`.
 *
 * The list is authoritative: an entry is executable only when the backend says
 * `available: true`. The workspace uses it to decide whether Run is enabled, so
 * this function rejects malformed payloads instead of trusting them.
 */
export async function fetchLanguages(
  signal?: AbortSignal,
): Promise<LanguageStatus[]> {
  const timeoutController = new AbortController()
  const timeout = setTimeout(() => timeoutController.abort(), REQUEST_TIMEOUT_MS)
  const forwardAbort = () => timeoutController.abort()
  signal?.addEventListener('abort', forwardAbort, { once: true })

  let response: Response
  try {
    response = await fetch(`${API_BASE_URL}/api/languages`, {
      headers: { Accept: 'application/json' },
      signal: timeoutController.signal,
    })
  } catch {
    if (signal?.aborted) {
      throw new DOMException('The language check was cancelled.', 'AbortError')
    }
    if (timeoutController.signal.aborted) {
      throw new Error(
        `The language check timed out after ${REQUEST_TIMEOUT_MS / 1000} seconds.`,
      )
    }
    throw new Error(
      'Cannot reach the execution service. Make sure the backend is running.',
    )
  } finally {
    clearTimeout(timeout)
    signal?.removeEventListener('abort', forwardAbort)
  }

  if (!response.ok) {
    throw new Error(`The language check returned HTTP ${response.status}.`)
  }

  let payload: unknown
  try {
    payload = await response.json()
  } catch {
    throw new Error(
      'The execution service returned an unreadable language list.',
    )
  }

  if (!isLanguagesResponse(payload)) {
    throw new Error(
      'The execution service returned an invalid language list.',
    )
  }

  return payload.languages
}

function isLanguagesResponse(value: unknown): value is LanguagesResponse {
  if (typeof value !== 'object' || value === null) {
    return false
  }

  const languages = (value as { languages?: unknown }).languages
  return Array.isArray(languages) && languages.every(isLanguageStatus)
}

function isLanguageStatus(value: unknown): value is LanguageStatus {
  if (typeof value !== 'object' || value === null) {
    return false
  }

  const candidate = value as Partial<LanguageStatus>
  return (
    typeof candidate.id === 'string' &&
    typeof candidate.displayName === 'string' &&
    typeof candidate.available === 'boolean'
  )
}
