const DEFAULT_API_BASE_URL = 'http://localhost:8080'

/**
 * Base URL of the backend API.
 *
 * Vite exposes `VITE_API_BASE_URL` at build time; the local default keeps the
 * development setup working without an `.env` file. Trailing slashes are
 * removed so endpoint paths can be appended safely.
 */
export const API_BASE_URL = (
  import.meta.env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL
).replace(/\/+$/, '')
