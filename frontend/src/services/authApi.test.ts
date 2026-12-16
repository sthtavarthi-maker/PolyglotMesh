import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  AuthApiError,
  getCurrentUser,
  login,
  logout,
  register,
} from './authApi'

type Call = [RequestInfo | URL, RequestInit | undefined]

function jsonResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as Response
}

function apiError(status: number, error: string, message: string, path: string) {
  return {
    timestamp: '2026-12-15T10:00:00Z',
    status,
    error,
    message,
    path,
  }
}

function stubFetch(response: Response) {
  const fetchMock = vi.fn(async () => response)
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function lastCall(fetchMock: ReturnType<typeof stubFetch>): Call {
  const calls = fetchMock.mock.calls as unknown as Call[]
  return calls[calls.length - 1]
}

describe('authApi', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('registers with JSON credentials and the session cookie enabled', async () => {
    const fetchMock = stubFetch(
      jsonResponse(
        {
          token: 'server-issued-token',
          tokenType: 'Bearer',
          expiresInSeconds: 3600,
          user: { id: 'user-1', email: 'ada@example.com' },
        },
        201,
      ),
    )

    const user = await register({ email: 'ada@example.com', password: 'Correct-Horse-9' })

    expect(user).toEqual({ id: 'user-1', email: 'ada@example.com' })
    // The body token is never kept by the browser client.
    expect(JSON.stringify(user)).not.toContain('server-issued-token')

    const [url, init] = lastCall(fetchMock)
    expect(String(url)).toBe('http://localhost:8080/api/auth/register')
    expect(init?.method).toBe('POST')
    expect(init?.credentials).toBe('include')
    expect(init?.headers).toMatchObject({
      Accept: 'application/json',
      'Content-Type': 'application/json',
    })
    expect(JSON.parse(String(init?.body))).toEqual({
      email: 'ada@example.com',
      password: 'Correct-Horse-9',
    })
  })

  it('reports the backend message for a duplicate registration', async () => {
    stubFetch(
      jsonResponse(
        apiError(409, 'Conflict', 'An account with this email already exists.', '/api/auth/register'),
        409,
      ),
    )

    await expect(
      register({ email: 'ada@example.com', password: 'Correct-Horse-9' }),
    ).rejects.toMatchObject({
      name: 'AuthApiError',
      status: 409,
      message: 'An account with this email already exists.',
    })
  })

  it('logs in with the cookie session and returns the user', async () => {
    const fetchMock = stubFetch(
      jsonResponse(
        {
          token: 'server-issued-token',
          tokenType: 'Bearer',
          expiresInSeconds: 3600,
          user: { id: 'user-1', email: 'ada@example.com' },
        },
        200,
      ),
    )

    await expect(
      login({ email: 'ada@example.com', password: 'Correct-Horse-9' }),
    ).resolves.toEqual({ id: 'user-1', email: 'ada@example.com' })

    const [url, init] = lastCall(fetchMock)
    expect(String(url)).toBe('http://localhost:8080/api/auth/login')
    expect(init?.method).toBe('POST')
    expect(init?.credentials).toBe('include')
  })

  it('surfaces invalid credentials as a 401 AuthApiError', async () => {
    stubFetch(
      jsonResponse(
        apiError(401, 'Unauthorized', 'Invalid email or password.', '/api/auth/login'),
        401,
      ),
    )

    const error = await login({ email: 'ada@example.com', password: 'wrong-password-1' }).catch(
      (caught: unknown) => caught,
    )

    expect(error).toBeInstanceOf(AuthApiError)
    expect((error as AuthApiError).status).toBe(401)
    expect((error as AuthApiError).message).toBe('Invalid email or password.')
  })

  it('falls back to a readable message when an error body is not an ApiError', async () => {
    stubFetch(
      jsonResponse(
        {
          message: 'upstream proxy page',
        },
        502,
      ),
    )

    await expect(
      login({ email: 'ada@example.com', password: 'Correct-Horse-9' }),
    ).rejects.toMatchObject({
      status: 502,
      message: 'Sign in failed. The service returned HTTP 502.',
    })
  })

  it('rejects a response without a usable user object', async () => {
    stubFetch(jsonResponse({ token: 'server-issued-token' }, 200))

    await expect(
      login({ email: 'ada@example.com', password: 'Correct-Horse-9' }),
    ).rejects.toThrow('The authentication service returned an unexpected response.')
  })

  it('rejects an unreadable success response', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        json: async () => {
          throw new SyntaxError('Unexpected token')
        },
      })),
    )

    await expect(
      login({ email: 'ada@example.com', password: 'Correct-Horse-9' }),
    ).rejects.toThrow('The authentication service returned an unreadable response.')
  })

  it('reports an unreachable backend honestly with status 0', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockRejectedValue(new TypeError('Failed to fetch')),
    )

    const error = await login({
      email: 'ada@example.com',
      password: 'Correct-Horse-9',
    }).catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(AuthApiError)
    expect((error as AuthApiError).status).toBe(0)
    expect((error as AuthApiError).message).toBe(
      'Cannot reach the authentication service. Make sure the backend is running.',
    )
  })

  it('logs out with an empty POST and accepts 204', async () => {
    const fetchMock = stubFetch(jsonResponse(undefined, 204))

    await expect(logout()).resolves.toBeUndefined()

    const [url, init] = lastCall(fetchMock)
    expect(String(url)).toBe('http://localhost:8080/api/auth/logout')
    expect(init?.method).toBe('POST')
    expect(init?.credentials).toBe('include')
    expect(init?.body).toBeUndefined()
  })

  it('rejects a failed logout instead of pretending the session ended', async () => {
    stubFetch(
      jsonResponse(
        apiError(500, 'Internal Server Error', 'Unexpected error.', '/api/auth/logout'),
        500,
      ),
    )

    await expect(logout()).rejects.toMatchObject({
      status: 500,
      message: 'Unexpected error.',
    })
  })

  it('reads the current user from the session cookie', async () => {
    const fetchMock = stubFetch(
      jsonResponse({ id: 'user-1', email: 'ada@example.com' }, 200),
    )

    await expect(getCurrentUser()).resolves.toEqual({
      id: 'user-1',
      email: 'ada@example.com',
    })

    const [url, init] = lastCall(fetchMock)
    expect(String(url)).toBe('http://localhost:8080/api/auth/me')
    expect(init?.method).toBe('GET')
    expect(init?.credentials).toBe('include')
    expect(init?.body).toBeUndefined()
  })

  it('rejects getCurrentUser with status 401 when there is no session', async () => {
    stubFetch(
      jsonResponse(
        apiError(401, 'Unauthorized', 'Authentication required.', '/api/auth/me'),
        401,
      ),
    )

    await expect(getCurrentUser()).rejects.toMatchObject({
      status: 401,
      message: 'Authentication required.',
    })
  })
})
