import { afterEach, describe, expect, it, vi } from 'vitest'
import { fetchLanguages } from './languageApi'

function response(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as Response
}

describe('fetchLanguages', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('returns the capability list reported by the backend', async () => {
    const languages = [
      { id: 'java', displayName: 'Java', available: true },
      { id: 'c', displayName: 'C', available: false },
    ]
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(response({ languages })),
    )

    await expect(fetchLanguages()).resolves.toEqual(languages)
  })

  it('rejects a non-success HTTP status', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(response({}, 503)),
    )

    await expect(fetchLanguages()).rejects.toThrow(
      'The language check returned HTTP 503.',
    )
  })

  it('rejects a malformed payload instead of trusting it', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        response({ languages: [{ id: 'java', available: true }] }),
      ),
    )

    await expect(fetchLanguages()).rejects.toThrow(
      'The execution service returned an invalid language list.',
    )
  })

  it('reports an unreachable backend honestly', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockRejectedValue(new TypeError('Failed to fetch')),
    )

    await expect(fetchLanguages()).rejects.toThrow(
      'Cannot reach the execution service. Make sure the backend is running.',
    )
  })
})
