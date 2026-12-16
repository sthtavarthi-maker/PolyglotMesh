import { createContext, useContext } from 'react'
import type { AuthCredentials, AuthUser } from '../types/auth'

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous'

export type AuthContextValue = {
  /** `loading` while the session cookie is being checked on first load. */
  status: AuthStatus
  user: AuthUser | null
  /** True when the last session ended because the backend returned 401. */
  sessionExpired: boolean
  login: (credentials: AuthCredentials) => Promise<AuthUser>
  register: (credentials: AuthCredentials) => Promise<AuthUser>
  signOut: () => Promise<void>
  /** Marks the browser signed out after a protected call was rejected with 401. */
  expireSession: () => void
}

export const AuthContext = createContext<AuthContextValue | null>(null)

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider.')
  }
  return context
}
