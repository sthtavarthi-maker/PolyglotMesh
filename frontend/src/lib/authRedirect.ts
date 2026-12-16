/**
 * Reads the `from` location React Router stores when RequireAuth redirects a
 * visitor to the sign-in page. Only internal paths are accepted.
 */
export function redirectDestination(state: unknown, fallback = '/workspace'): string {
  if (typeof state !== 'object' || state === null) {
    return fallback
  }

  const from = (state as { from?: unknown }).from
  if (typeof from !== 'object' || from === null) {
    return fallback
  }

  const candidate = from as { pathname?: unknown; search?: unknown; hash?: unknown }
  if (typeof candidate.pathname !== 'string' || !candidate.pathname.startsWith('/')) {
    return fallback
  }
  // Protocol-relative URLs ("//evil.example") are not internal paths.
  if (candidate.pathname.startsWith('//')) {
    return fallback
  }

  const search = typeof candidate.search === 'string' ? candidate.search : ''
  const hash = typeof candidate.hash === 'string' ? candidate.hash : ''
  return `${candidate.pathname}${search}${hash}`
}
