// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  cleanup,
  fireEvent,
  render,
  screen,
} from '@testing-library/react'
import { MemoryRouter, Outlet, Route, Routes } from 'react-router-dom'
import { RequireAuth } from '../components/auth/RequireAuth'
import { SiteHeader } from '../components/layout/SiteHeader'
import { AuthProvider } from '../context/AuthProvider'
import { useAuth } from '../context/authContext'
import type { AuthUser } from '../types/auth'
import { LoginPage } from './LoginPage'
import { RegisterPage } from './RegisterPage'

type Handler = (init?: RequestInit) => Response
type RouteMap = Record<string, Handler>

const USER: AuthUser = { id: 'user-1', email: 'ada@example.com' }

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

function anonymousMe(): Response {
  return jsonResponse(
    apiError(401, 'Unauthorized', 'Authentication required.', '/api/auth/me'),
    401,
  )
}

function authBody(user: AuthUser) {
  return {
    token: 'jwt-from-test-server',
    tokenType: 'Bearer',
    expiresInSeconds: 3600,
    user,
  }
}

function authSuccess(user: AuthUser): Response {
  return jsonResponse(authBody(user), 200)
}

/**
 * Stubs fetch for the auth endpoints used by a test and records every call.
 * Only the paths listed in `routes` are allowed.
 */
function givenApi(routes: RouteMap) {
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(String(input)).pathname
    const handler = routes[path]
    if (!handler) {
      throw new Error(`Unexpected request to ${path}`)
    }
    return handler(init)
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

/**
 * Node 25 exposes experimental global localStorage/sessionStorage objects that
 * shadow jsdom's. Replace them with a real in-memory Storage so assertions
 * prove the app never writes credentials to web storage.
 */
function createMemoryStorage(): Storage {
  const entries = new Map<string, string>()
  return {
    get length() {
      return entries.size
    },
    clear: () => entries.clear(),
    getItem: (key) => entries.get(key) ?? null,
    key: (index) => Array.from(entries.keys())[index] ?? null,
    removeItem: (key) => {
      entries.delete(key)
    },
    setItem: (key, value) => {
      entries.set(key, String(value))
    },
  }
}

function TestLayout() {
  return (
    <div>
      <SiteHeader />
      <main>
        <Outlet />
      </main>
    </div>
  )
}

function WorkspaceProbe() {
  const { expireSession } = useAuth()
  return (
    <div>
      <p>Workspace content</p>
      <button type="button" onClick={expireSession}>
        Simulate expired session
      </button>
    </div>
  )
}

function renderAt(
  entry: string | { pathname: string; search?: string; state?: unknown },
) {
  return render(
    <MemoryRouter initialEntries={[entry]}>
      <AuthProvider>
        <Routes>
          <Route element={<TestLayout />}>
            <Route path="/" element={<p>Home content</p>} />
            <Route path="/login" element={<LoginPage />} />
            <Route path="/register" element={<RegisterPage />} />
            <Route element={<RequireAuth />}>
              <Route path="/workspace" element={<WorkspaceProbe />} />
            </Route>
          </Route>
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  )
}

function callsTo(fetchMock: ReturnType<typeof givenApi>, path: string) {
  return fetchMock.mock.calls.filter(([input]) =>
    String(input).endsWith(path),
  )
}

async function fillLogin(email: string, password: string) {
  fireEvent.change(screen.getByLabelText('Email'), {
    target: { value: email },
  })
  fireEvent.change(screen.getByLabelText('Password'), {
    target: { value: password },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

async function fillRegistration(
  email: string,
  password: string,
  confirmPassword: string,
) {
  fireEvent.change(screen.getByLabelText('Email'), {
    target: { value: email },
  })
  fireEvent.change(screen.getByLabelText('Password'), {
    target: { value: password },
  })
  fireEvent.change(screen.getByLabelText('Confirm password'), {
    target: { value: confirmPassword },
  })
  fireEvent.click(screen.getByRole('button', { name: 'Create account' }))
}

describe('authentication pages', () => {
  let localStore: Storage
  let sessionStore: Storage

  beforeEach(() => {
    localStore = createMemoryStorage()
    sessionStore = createMemoryStorage()
    vi.stubGlobal('localStorage', localStore)
    vi.stubGlobal('sessionStorage', sessionStore)
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('renders the sign-in form for an anonymous visitor', async () => {
    const fetchMock = givenApi({ '/api/auth/me': anonymousMe })
    renderAt('/login')

    expect(
      await screen.findByRole('heading', { name: 'Welcome back' }),
    ).toBeTruthy()
    expect(screen.getByLabelText('Email')).toBeTruthy()
    expect(screen.getByLabelText('Password')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeTruthy()
    expect(
      screen.getByRole('link', { name: 'Create an account' }),
    ).toBeTruthy()

    const meCall = callsTo(fetchMock, '/api/auth/me')[0]
    expect(meCall?.[1]?.credentials).toBe('include')
  })

  it('validates the sign-in form before calling the API', async () => {
    const fetchMock = givenApi({ '/api/auth/me': anonymousMe })
    renderAt('/login')
    await screen.findByRole('heading', { name: 'Welcome back' })

    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText('Enter your email address.')).toBeTruthy()
    expect(screen.getByText('Enter your password.')).toBeTruthy()

    fireEvent.change(screen.getByLabelText('Email'), {
      target: { value: 'not-an-email' },
    })
    fireEvent.change(screen.getByLabelText('Password'), {
      target: { value: 'x' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

    expect(await screen.findByText('Enter a valid email address.')).toBeTruthy()
    expect(callsTo(fetchMock, '/api/auth/login')).toHaveLength(0)
  })

  it('shows the backend error when credentials are rejected', async () => {
    const fetchMock = givenApi({
      '/api/auth/me': anonymousMe,
      '/api/auth/login': () =>
        jsonResponse(
          apiError(
            401,
            'Unauthorized',
            'Invalid email or password.',
            '/api/auth/login',
          ),
          401,
        ),
    })
    renderAt('/login')
    await screen.findByRole('heading', { name: 'Welcome back' })

    await fillLogin('ada@example.com', 'wrong-password-1')

    expect(await screen.findByText('Invalid email or password.')).toBeTruthy()
    expect(
      screen.getByRole('heading', { name: 'Welcome back' }),
    ).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeTruthy()
    expect(callsTo(fetchMock, '/api/auth/login')).toHaveLength(1)
    expect(localStore.length).toBe(0)
    expect(sessionStore.length).toBe(0)
  })

  it('redirects a protected route to sign-in and returns there after login', async () => {
    const fetchMock = givenApi({
      '/api/auth/me': anonymousMe,
      '/api/auth/login': () => authSuccess(USER),
    })
    renderAt({ pathname: '/workspace', search: '?lang=python' })

    expect(
      await screen.findByRole('heading', { name: 'Welcome back' }),
    ).toBeTruthy()
    expect(screen.queryByText('Workspace content')).toBeNull()

    await fillLogin('  ada@example.com  ', 'Correct-Horse-9')

    expect(await screen.findByText('Workspace content')).toBeTruthy()
    const loginCall = callsTo(fetchMock, '/api/auth/login')[0]
    expect(loginCall?.[1]?.credentials).toBe('include')
    expect(JSON.parse(String(loginCall?.[1]?.body))).toEqual({
      email: 'ada@example.com',
      password: 'Correct-Horse-9',
    })
    // The session lives in the HttpOnly cookie; nothing is kept in web storage.
    expect(localStore.length).toBe(0)
    expect(sessionStore.length).toBe(0)
  })

  it('renders the registration form and validates its fields', async () => {
    const fetchMock = givenApi({ '/api/auth/me': anonymousMe })
    renderAt('/register')

    expect(
      await screen.findByRole('heading', { name: 'Create your account' }),
    ).toBeTruthy()
    expect(
      screen.getByText(
        '8 to 72 characters, including at least one letter and one digit.',
      ),
    ).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('Enter your email address.')).toBeTruthy()
    expect(screen.getByText('Enter a password.')).toBeTruthy()
    expect(
      screen.getByText('Re-enter your password to confirm it.'),
    ).toBeTruthy()

    await fillRegistration('ada@example.com', 'short1', 'short1')
    expect(
      await screen.findByText('Password must be at least 8 characters.'),
    ).toBeTruthy()

    await fillRegistration('ada@example.com', 'alllettersonly', 'alllettersonly')
    expect(
      await screen.findByText(
        'Password must include at least one letter and one digit.',
      ),
    ).toBeTruthy()

    await fillRegistration(
      'ada@example.com',
      'Correct-Horse-9',
      'Different-pass-1',
    )
    expect(await screen.findByText('Passwords do not match.')).toBeTruthy()
    expect(callsTo(fetchMock, '/api/auth/register')).toHaveLength(0)
  })

  it('registers an account and opens the workspace', async () => {
    const fetchMock = givenApi({
      '/api/auth/me': anonymousMe,
      '/api/auth/register': () => jsonResponse(authBody(USER), 201),
    })
    renderAt('/register')
    await screen.findByRole('heading', { name: 'Create your account' })

    await fillRegistration('ada@example.com', 'Correct-Horse-9', 'Correct-Horse-9')

    expect(await screen.findByText('Workspace content')).toBeTruthy()
    const registerCall = callsTo(fetchMock, '/api/auth/register')[0]
    expect(registerCall?.[1]?.credentials).toBe('include')
    expect(JSON.parse(String(registerCall?.[1]?.body))).toEqual({
      email: 'ada@example.com',
      password: 'Correct-Horse-9',
    })
    expect(localStore.length).toBe(0)
    expect(sessionStore.length).toBe(0)
  })

  it('shows the duplicate-account message on registration conflict', async () => {
    givenApi({
      '/api/auth/me': anonymousMe,
      '/api/auth/register': () =>
        jsonResponse(
          apiError(
            409,
            'Conflict',
            'An account with this email already exists.',
            '/api/auth/register',
          ),
          409,
        ),
    })
    renderAt('/register')
    await screen.findByRole('heading', { name: 'Create your account' })

    await fillRegistration('ada@example.com', 'Correct-Horse-9', 'Correct-Horse-9')

    expect(
      await screen.findByText('An account with this email already exists.'),
    ).toBeTruthy()
    expect(
      screen.getByRole('heading', { name: 'Create your account' }),
    ).toBeTruthy()
  })

  it('signs out from the header and clears the signed-in controls', async () => {
    const fetchMock = givenApi({
      '/api/auth/me': () => jsonResponse(USER, 200),
      '/api/auth/logout': () => jsonResponse(undefined, 204),
    })
    renderAt('/')

    expect(await screen.findByText('ada@example.com')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))

    expect(await screen.findByRole('link', { name: 'Sign in' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Sign out' })).toBeNull()
    expect(screen.getByText('Home content')).toBeTruthy()

    const logoutCall = callsTo(fetchMock, '/api/auth/logout')[0]
    expect(logoutCall?.[1]?.method).toBe('POST')
    expect(logoutCall?.[1]?.credentials).toBe('include')
  })

  it('keeps the user signed in and reports a failed sign-out', async () => {
    givenApi({
      '/api/auth/me': () => jsonResponse(USER, 200),
      '/api/auth/logout': () =>
        jsonResponse(
          apiError(500, 'Internal Server Error', 'Unexpected error.', '/api/auth/logout'),
          500,
        ),
    })
    renderAt('/')
    await screen.findByText('ada@example.com')

    fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))

    expect(await screen.findByText('Sign out failed.')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
    expect(screen.getByText('ada@example.com')).toBeTruthy()
  })

  it('returns to sign-in with an expiry notice when the session expires', async () => {
    givenApi({
      '/api/auth/me': () => jsonResponse(USER, 200),
    })
    renderAt('/workspace')

    expect(await screen.findByText('Workspace content')).toBeTruthy()
    fireEvent.click(
      screen.getByRole('button', { name: 'Simulate expired session' }),
    )

    expect(
      await screen.findByText(
        'Your session expired. Sign in again to continue.',
      ),
    ).toBeTruthy()
    expect(
      screen.getByRole('heading', { name: 'Welcome back' }),
    ).toBeTruthy()
    expect(screen.queryByText('Workspace content')).toBeNull()
  })
})
