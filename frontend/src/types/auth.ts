/** Public view of the signed-in account. Never contains a password or hash. */
export type AuthUser = {
  id: string
  email: string
}

/** Credentials submitted to `POST /api/auth/register` and `/api/auth/login`. */
export type AuthCredentials = {
  email: string
  password: string
}

/**
 * Body returned by register and login.
 *
 * `token` is issued for non-browser API clients. The browser never reads or
 * stores it: authentication rides on the HttpOnly cookie set by the same
 * response. The field is typed so the shape stays honest, not so the UI can use it.
 */
export type AuthResponse = {
  token: string
  tokenType: string
  expiresInSeconds: number
  user: AuthUser
}
