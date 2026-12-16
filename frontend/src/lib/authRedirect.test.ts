import { describe, expect, it } from 'vitest'
import { redirectDestination } from './authRedirect'

describe('redirectDestination', () => {
  it('falls back to the workspace when there is no state', () => {
    expect(redirectDestination(null)).toBe('/workspace')
    expect(redirectDestination(undefined)).toBe('/workspace')
    expect(redirectDestination({})).toBe('/workspace')
  })

  it('keeps the path, query and hash of the requested page', () => {
    expect(
      redirectDestination({
        from: { pathname: '/workspace', search: '?lang=java', hash: '#editor' },
      }),
    ).toBe('/workspace?lang=java#editor')
  })

  it('rejects destinations that are not internal paths', () => {
    expect(redirectDestination({ from: { pathname: 'https://evil.example' } })).toBe(
      '/workspace',
    )
    expect(redirectDestination({ from: { pathname: '//evil.example' } })).toBe(
      '/workspace',
    )
    expect(redirectDestination({ from: 'workspace' })).toBe('/workspace')
  })

  it('ignores non-string query and hash parts', () => {
    expect(
      redirectDestination({ from: { pathname: '/workspace', search: 5, hash: null } }),
    ).toBe('/workspace')
  })
})
