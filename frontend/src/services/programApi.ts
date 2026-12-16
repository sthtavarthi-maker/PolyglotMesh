import { isLanguageId } from '../data/languages'
import type { ApiError } from '../types/execution'
import type {
  CreateProgramRequest,
  Program,
  ProgramResponse,
  UpdateProgramRequest,
} from '../types/program'
import { API_BASE_URL } from './apiBaseUrl'

const REQUEST_TIMEOUT_MS = 15_000

/**
 * Failure from a program-management endpoint.
 *
 * `status` is the HTTP status, or 0 when the backend could not be reached or
 * the request timed out. `body` is the backend's uniform ApiError when present.
 */
export class ProgramApiError extends Error {
  readonly status: number
  readonly body: ApiError | null

  constructor(message: string, status: number, body: ApiError | null) {
    super(message)
    this.name = 'ProgramApiError'
    this.status = status
    this.body = body
  }
}

type RequestOptions = {
  method: 'GET' | 'POST' | 'PUT' | 'DELETE'
  body?: unknown
  signal?: AbortSignal
}

/**
 * Sends a request to the program API.
 *
 * Every call uses `credentials: 'include'` so the browser attaches the
 * HttpOnly session cookie. No token or program data is written to web storage.
 */
async function request(path: string, options: RequestOptions): Promise<Response> {
  const controller = new AbortController()
  const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
  const forwardAbort = () => controller.abort()
  options.signal?.addEventListener('abort', forwardAbort, { once: true })

  try {
    const headers: Record<string, string> = { Accept: 'application/json' }
    if (options.body !== undefined) {
      headers['Content-Type'] = 'application/json'
    }
    return await fetch(`${API_BASE_URL}${path}`, {
      method: options.method,
      headers,
      body:
        options.body === undefined ? undefined : JSON.stringify(options.body),
      credentials: 'include',
      signal: controller.signal,
    })
  } catch {
    if (options.signal?.aborted) {
      throw new DOMException('The program request was cancelled.', 'AbortError')
    }
    if (controller.signal.aborted) {
      throw new ProgramApiError(
        `The program request timed out after ${REQUEST_TIMEOUT_MS / 1000} seconds.`,
        0,
        null,
      )
    }
    throw new ProgramApiError(
      'Cannot reach the program service. Make sure the backend is running.',
      0,
      null,
    )
  } finally {
    clearTimeout(timeout)
    options.signal?.removeEventListener('abort', forwardAbort)
  }
}

/** Returns only the current account's saved programs, newest first. */
export async function listPrograms(signal?: AbortSignal): Promise<Program[]> {
  const response = await request('/api/programs', { method: 'GET', signal })
  if (response.status !== 200) {
    throw await toProgramError(response)
  }
  const payload = await readJson(response)
  if (!Array.isArray(payload)) {
    throw unexpectedResponse(response.status)
  }
  const programs: Program[] = []
  for (const item of payload) {
    const program = toProgram(item)
    if (!program) {
      throw unexpectedResponse(response.status)
    }
    programs.push(program)
  }
  return programs
}

/** Returns one program if it belongs to the current account. */
export async function getProgram(
  id: string,
  signal?: AbortSignal,
): Promise<ProgramResponse> {
  const response = await request(`/api/programs/${encodeURIComponent(id)}`, {
    method: 'GET',
    signal,
  })
  if (response.status !== 200) {
    throw await toProgramError(response)
  }
  const program = toProgram(await readJson(response))
  if (!program) {
    throw unexpectedResponse(response.status)
  }
  return program
}

/** Creates a new program owned by the authenticated account. */
export async function createProgram(
  body: CreateProgramRequest,
  signal?: AbortSignal,
): Promise<ProgramResponse> {
  const response = await request('/api/programs', {
    method: 'POST',
    body,
    signal,
  })
  if (response.status !== 201) {
    throw await toProgramError(response)
  }
  const program = toProgram(await readJson(response))
  if (!program) {
    throw unexpectedResponse(response.status)
  }
  return program
}

/** Replaces an existing program owned by the authenticated account. */
export async function updateProgram(
  id: string,
  body: UpdateProgramRequest,
  signal?: AbortSignal,
): Promise<ProgramResponse> {
  const response = await request(`/api/programs/${encodeURIComponent(id)}`, {
    method: 'PUT',
    body,
    signal,
  })
  if (response.status !== 200) {
    throw await toProgramError(response)
  }
  const program = toProgram(await readJson(response))
  if (!program) {
    throw unexpectedResponse(response.status)
  }
  return program
}

/** Deletes an existing program owned by the authenticated account. */
export async function deleteProgram(
  id: string,
  signal?: AbortSignal,
): Promise<void> {
  const response = await request(`/api/programs/${encodeURIComponent(id)}`, {
    method: 'DELETE',
    signal,
  })
  if (response.status !== 204) {
    throw await toProgramError(response)
  }
}

/** Creates an independent copy of an owned program. */
export async function duplicateProgram(
  id: string,
  signal?: AbortSignal,
): Promise<ProgramResponse> {
  const response = await request(
    `/api/programs/${encodeURIComponent(id)}/duplicate`,
    { method: 'POST', signal },
  )
  if (response.status !== 201) {
    throw await toProgramError(response)
  }
  const program = toProgram(await readJson(response))
  if (!program) {
    throw unexpectedResponse(response.status)
  }
  return program
}

async function toProgramError(response: Response): Promise<ProgramApiError> {
  const body = await readApiError(response)
  const message = body?.message ?? fallbackMessage(response.status)
  return new ProgramApiError(message, response.status, body)
}

function fallbackMessage(status: number): string {
  switch (status) {
    case 400:
      return 'The program request was invalid. Check the title, description, language and source code.'
    case 401:
      return 'Your session has expired. Sign in again to continue.'
    case 403:
      return 'You do not have permission to access this program.'
    case 404:
      return 'This program could not be found.'
    case 413:
      return 'The program is too large to save.'
    case 500:
      return 'The program service encountered an error. Please try again.'
    default:
      return `The program service returned HTTP ${status}.`
  }
}

function unexpectedResponse(status: number): ProgramApiError {
  return new ProgramApiError(
    'The program service returned an unexpected response.',
    status,
    null,
  )
}

async function readJson(response: Response): Promise<unknown> {
  try {
    return await response.json()
  } catch {
    throw new ProgramApiError(
      'The program service returned an unreadable response.',
      response.status,
      null,
    )
  }
}

function toProgram(value: unknown): Program | null {
  if (typeof value !== 'object' || value === null) {
    return null
  }
  const candidate = value as Partial<Program>
  if (
    typeof candidate.id !== 'string' ||
    typeof candidate.title !== 'string' ||
    typeof candidate.description !== 'string' ||
    typeof candidate.sourceCode !== 'string' ||
    typeof candidate.language !== 'string' ||
    !isLanguageId(candidate.language) ||
    typeof candidate.owner !== 'string' ||
    typeof candidate.createdAt !== 'string' ||
    typeof candidate.updatedAt !== 'string'
  ) {
    return null
  }
  return {
    id: candidate.id,
    title: candidate.title,
    description: candidate.description,
    sourceCode: candidate.sourceCode,
    language: candidate.language,
    owner: candidate.owner,
    createdAt: candidate.createdAt,
    updatedAt: candidate.updatedAt,
  }
}

async function readApiError(response: Response): Promise<ApiError | null> {
  try {
    const payload: unknown = await response.json()
    if (typeof payload !== 'object' || payload === null) {
      return null
    }

    const candidate = payload as Partial<ApiError>
    if (
      typeof candidate.timestamp !== 'string' ||
      typeof candidate.status !== 'number' ||
      typeof candidate.error !== 'string' ||
      typeof candidate.message !== 'string' ||
      typeof candidate.path !== 'string'
    ) {
      return null
    }

    return candidate as ApiError
  } catch {
    return null
  }
}
