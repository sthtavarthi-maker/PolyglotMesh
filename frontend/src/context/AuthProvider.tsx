import { useCallback, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import {
  getCurrentUser,
  login as loginRequest,
  logout as logoutRequest,
  register as registerRequest,
} from '../services/authApi'
import type { AuthCredentials, AuthUser } from '../types/auth'
import { AuthContext } from './authContext'
import type { AuthContextValue, AuthStatus } from './authContext'

/**
 * Session state for the browser.
 *
 * The JWT itself lives in an HttpOnly cookie and is never visible to this code.
 * The provider only keeps the public account view in memory and asks
 * `GET /api/auth/me` once on load to restore it. Nothing is written to
 * localStorage or sessionStorage.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null)
  const [status, setStatus] = useState<AuthStatus>('loading')
  const [sessionExpired, setSessionExpired] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    getCurrentUser(controller.signal).then(
      (account) => {
        if (controller.signal.aborted) {
          return
        }
        setUser(account)
        setStatus('authenticated')
      },
      () => {
        // 401, a timeout or an unreachable backend all leave the visitor
        // anonymous; protected routes redirect to sign-in.
        if (controller.signal.aborted) {
          return
        }
        setUser(null)
        setStatus('anonymous')
      },
    )
    return () => controller.abort()
  }, [])

  const login = useCallback(async (credentials: AuthCredentials) => {
    const account = await loginRequest(credentials)
    setUser(account)
    setStatus('authenticated')
    setSessionExpired(false)
    return account
  }, [])

  const register = useCallback(async (credentials: AuthCredentials) => {
    const account = await registerRequest(credentials)
    setUser(account)
    setStatus('authenticated')
    setSessionExpired(false)
    return account
  }, [])

  const signOut = useCallback(async () => {
    await logoutRequest()
    setUser(null)
    setStatus('anonymous')
    setSessionExpired(false)
  }, [])

  const expireSession = useCallback(() => {
    setUser(null)
    setStatus('anonymous')
    setSessionExpired(true)
  }, [])

  const value = useMemo<AuthContextValue>(
    () => ({
      status,
      user,
      sessionExpired,
      login,
      register,
      signOut,
      expireSession,
    }),
    [status, user, sessionExpired, login, register, signOut, expireSession],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
