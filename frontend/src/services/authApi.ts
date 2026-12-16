import type {
  AuthCredentials,
  AuthResponse,
  AuthUser,
} from '../types/auth'
import type { ApiError } from '../types/execution'
import { API_BASE_URL } from './apiBaseUrl'

const REQUEST_TIMEOUT_MS = 15_000

/**
 * Failure from an authentication endpoint.
 *
 * `status` is the HTTP status, or 0 when the backend could not be reached or
 * the request timed out. `body` is the backend's uniform ApiError when present.
 */
export class AuthApiError extends Error {
  readonly status: number
  readonly body: ApiError | null

  constructor(message: string, status: number, body: ApiError | null) {
    super(message)
    this.name = 'AuthApiError'
    this.status = status
    this.body = body
  }
}

type RequestOptions = {
  method: 'GET' | 'POST'
  body?: AuthCredentials
  signal?: AbortSignal
}

/**
 * Sends a request to the authentication API.
 *
 * Every call uses `credentials: 'include'` so the browser attaches and stores
 * the HttpOnly session cookie. No token is ever read from JavaScript storage.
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
      throw new DOMException(
        'The authentication request was cancelled.',
        'AbortError',
      )
    }
    if (controller.signal.aborted) {
      throw new AuthApiError(
        `The authentication request timed out after ${REQUEST_TIMEOUT_MS / 1000} seconds.`,
        0,
        null,
      )
    }
    throw new AuthApiError(
      'Cannot reach the authentication service. Make sure the backend is running.',
      0,
      null,
    )
  } finally {
    clearTimeout(timeout)
    options.signal?.removeEventListener('abort', forwardAbort)
  }
}

/** Registers an account and signs it in through the Set-Cookie response. */
export async function register(
  credentials: AuthCredentials,
  signal?: AbortSignal,
): Promise<AuthUser> {
  const response = await request('/api/auth/register', {
    method: 'POST',
    body: credentials,
    signal,
  })
  if (response.status !== 201) {
    throw await toAuthError(response, 'Registration failed.')
  }
  return readAuthUser(response)
}

/** Verifies credentials and starts a cookie-backed session. */
export async function login(
  credentials: AuthCredentials,
  signal?: AbortSignal,
): Promise<AuthUser> {
  const response = await request('/api/auth/login', {
    method: 'POST',
    body: credentials,
    signal,
  })
  if (response.status !== 200) {
    throw await toAuthError(response, 'Sign in failed.')
  }
  return readAuthUser(response)
}

/** Asks the backend to clear the session cookie. */
export async function logout(signal?: AbortSignal): Promise<void> {
  const response = await request('/api/auth/logout', { method: 'POST', signal })
  if (response.status !== 204) {
    throw await toAuthError(response, 'Sign out failed.')
  }
}

/** Reads the account behind the current cookie, or rejects with 401. */
export async function getCurrentUser(signal?: AbortSignal): Promise<AuthUser> {
  const response = await request('/api/auth/me', { method: 'GET', signal })
  if (!response.ok) {
    throw await toAuthError(response, 'The session could not be checked.')
  }

  const payload = await readJson(response)
  const user = toAuthUser(payload)
  if (!user) {
    throw new AuthApiError(
      'The authentication service returned an unexpected response.',
      response.status,
      null,
    )
  }
  return user
}

async function toAuthError(
  response: Response,
  fallbackPrefix: string,
): Promise<AuthApiError> {
  const body = await readApiError(response)
  return new AuthApiError(
    body?.message ?? `${fallbackPrefix} The service returned HTTP ${response.status}.`,
    response.status,
    body,
  )
}

async function readAuthUser(response: Response): Promise<AuthUser> {
  const payload = await readJson(response)
  const candidate = payload as Partial<AuthResponse> | null
  const user = isAuthResponse(payload) ? toAuthUser(candidate?.user) : null
  if (!user) {
    throw new AuthApiError(
      'The authentication service returned an unexpected response.',
      response.status,
      null,
    )
  }

  // Copy only the public account fields. The body token is deliberately dropped:
  // the browser authenticates with the HttpOnly cookie instead.
  return user
}

async function readJson(response: Response): Promise<unknown> {
  try {
    return await response.json()
  } catch {
    throw new AuthApiError(
      'The authentication service returned an unreadable response.',
      response.status,
      null,
    )
  }
}

function toAuthUser(value: unknown): AuthUser | null {
  if (typeof value !== 'object' || value === null) {
    return null
  }
  const candidate = value as Partial<AuthUser>
  if (typeof candidate.id !== 'string' || typeof candidate.email !== 'string') {
    return null
  }
  return { id: candidate.id, email: candidate.email }
}

function isAuthResponse(value: unknown): value is AuthResponse {
  if (typeof value !== 'object' || value === null) {
    return false
  }
  const candidate = value as Partial<AuthResponse>
  return toAuthUser(candidate.user) !== null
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
