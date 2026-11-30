import type {
  ApiError,
  ExecutionRequest,
  ExecutionResponse,
} from '../types/execution'

const DEFAULT_API_BASE_URL = 'http://localhost:8080'
const REQUEST_TIMEOUT_MS = 90_000

const API_BASE_URL = (
  import.meta.env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL
).replace(/\/+$/, '')

/**
 * Request-level failure from the execution API.
 *
 * `status` is the HTTP status, or 0 when the backend could not be reached or
 * the request timed out.
 */
export class ExecutionApiError extends Error {
  readonly status: number
  readonly body: ApiError | null

  constructor(message: string, status: number, body: ApiError | null) {
    super(message)
    this.name = 'ExecutionApiError'
    this.status = status
    this.body = body
  }
}

/**
 * Sends one program to `POST /api/execute`.
 *
 * The backend deliberately returns HTTP 200 for compile, syntax, runtime and
 * timeout outcomes; those come back as a normal {@link ExecutionResponse} with
 * `success: false`. Only request-level failures throw {@link ExecutionApiError}.
 */
export async function executeCode(
  request: ExecutionRequest,
): Promise<ExecutionResponse> {
  const controller = new AbortController()
  const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)

  let response: Response
  try {
    response = await fetch(`${API_BASE_URL}/api/execute`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(request),
      signal: controller.signal,
    })
  } catch {
    if (controller.signal.aborted) {
      throw new ExecutionApiError(
        `The execution request timed out after ${REQUEST_TIMEOUT_MS / 1000} seconds.`,
        0,
        null,
      )
    }

    throw new ExecutionApiError(
      'Cannot reach the execution service. Make sure the backend is running.',
      0,
      null,
    )
  } finally {
    clearTimeout(timeout)
  }

  if (!response.ok) {
    const body = await readApiError(response)
    throw new ExecutionApiError(
      body?.message ?? `The execution service returned HTTP ${response.status}.`,
      response.status,
      body,
    )
  }

  try {
    return (await response.json()) as ExecutionResponse
  } catch {
    throw new ExecutionApiError(
      'The execution service returned an unreadable response.',
      response.status,
      null,
    )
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
