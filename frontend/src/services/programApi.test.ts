import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Program } from '../types/program'
import { API_BASE_URL } from './apiBaseUrl'
import {
  ProgramApiError,
  createProgram,
  deleteProgram,
  duplicateProgram,
  getProgram,
  listPrograms,
  updateProgram,
} from './programApi'

type Call = [RequestInfo | URL, RequestInit | undefined]

const PROGRAM: Program = {
  id: '6a7c9e1e-5b0f-4f6e-9d5e-2c4f1b8a7d10',
  title: 'Hello World',
  description: 'My first program',
  sourceCode: 'print("hello")',
  language: 'python',
  owner: '4f1c2c7e-2c1a-4e8e-9a4e-1b2c3d4e5f60',
  createdAt: '2026-12-16T10:00:00.000Z',
  updatedAt: '2026-12-16T10:05:00.000Z',
}

function jsonResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as Response
}

function apiError(status: number, message: string, path = '/api/programs') {
  return {
    timestamp: '2026-12-16T10:00:00Z',
    status,
    error: 'Error',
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

describe('programApi', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('lists programs with cookie authentication and no request body', async () => {
    const fetchMock = stubFetch(jsonResponse([PROGRAM], 200))

    const programs = await listPrograms()

    expect(programs).toEqual([PROGRAM])
    const call = lastCall(fetchMock)
    expect(String(call[0])).toBe(`${API_BASE_URL}/api/programs`)
    expect(call[1]?.method).toBe('GET')
    expect(call[1]?.credentials).toBe('include')
    expect(call[1]?.headers).toEqual({ Accept: 'application/json' })
    expect(call[1]?.body).toBeUndefined()
  })

  it('sends create, get, update, duplicate and delete requests', async () => {
    const fetchMock = vi.fn()
    fetchMock
      .mockResolvedValueOnce(jsonResponse(PROGRAM, 201))
      .mockResolvedValueOnce(jsonResponse(PROGRAM, 200))
      .mockResolvedValueOnce(jsonResponse(PROGRAM, 200))
      .mockResolvedValueOnce(
        jsonResponse({ ...PROGRAM, id: 'copy-id', title: 'Hello World (copy)' }, 201),
      )
      .mockResolvedValueOnce({
        ok: true,
        status: 204,
        json: async () => {
          throw new Error('204 responses must not be parsed')
        },
      } as unknown as Response)
    vi.stubGlobal('fetch', fetchMock)

    const newProgram = {
      title: 'Hello World',
      description: 'My first program',
      language: 'python' as const,
      sourceCode: 'print("hello")',
    }
    const created = await createProgram(newProgram)
    expect(created).toEqual(PROGRAM)

    const fetched = await getProgram(PROGRAM.id)
    expect(fetched).toEqual(PROGRAM)

    const updated = await updateProgram(PROGRAM.id, {
      title: 'Renamed',
      description: '',
      language: 'javascript',
      sourceCode: 'console.log("hello")',
    })
    expect(updated).toEqual(PROGRAM)

    const copy = await duplicateProgram(PROGRAM.id)
    expect(copy.id).toBe('copy-id')

    await expect(deleteProgram(PROGRAM.id)).resolves.toBeUndefined()

    const calls = fetchMock.mock.calls as unknown as Call[]
    expect(calls).toHaveLength(5)

    expect(String(calls[0][0])).toBe(`${API_BASE_URL}/api/programs`)
    expect(calls[0][1]?.method).toBe('POST')
    expect(calls[0][1]?.credentials).toBe('include')
    expect(calls[0][1]?.headers).toEqual({
      Accept: 'application/json',
      'Content-Type': 'application/json',
    })
    expect(JSON.parse(String(calls[0][1]?.body))).toEqual(newProgram)

    expect(String(calls[1][0])).toBe(
      `${API_BASE_URL}/api/programs/${PROGRAM.id}`,
    )
    expect(calls[1][1]?.method).toBe('GET')

    expect(String(calls[2][0])).toBe(
      `${API_BASE_URL}/api/programs/${PROGRAM.id}`,
    )
    expect(calls[2][1]?.method).toBe('PUT')
    expect(calls[2][1]?.credentials).toBe('include')
    expect(JSON.parse(String(calls[2][1]?.body))).toEqual({
      title: 'Renamed',
      description: '',
      language: 'javascript',
      sourceCode: 'console.log("hello")',
    })

    expect(String(calls[3][0])).toBe(
      `${API_BASE_URL}/api/programs/${PROGRAM.id}/duplicate`,
    )
    expect(calls[3][1]?.method).toBe('POST')
    expect(calls[3][1]?.credentials).toBe('include')
    expect(calls[3][1]?.body).toBeUndefined()

    expect(String(calls[4][0])).toBe(
      `${API_BASE_URL}/api/programs/${PROGRAM.id}`,
    )
    expect(calls[4][1]?.method).toBe('DELETE')
    expect(calls[4][1]?.credentials).toBe('include')
  })

  it('encodes the program id in request paths', async () => {
    const fetchMock = stubFetch(jsonResponse(PROGRAM, 200))

    await getProgram('id/with spaces')

    expect(String(lastCall(fetchMock)[0])).toBe(
      `${API_BASE_URL}/api/programs/id%2Fwith%20spaces`,
    )
  })

  it.each([
    [400, 'title must not be blank'],
    [401, 'Authentication required.'],
    [403, 'You do not have permission to access this program.'],
    [404, 'Program not found.'],
    [500, 'The program service encountered an error.'],
  ])('surfaces the backend message for HTTP %i', async (status, message) => {
    stubFetch(
      jsonResponse(
        apiError(status, message, '/api/programs'),
        status,
      ),
    )

    const error = await listPrograms().catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(ProgramApiError)
    const programError = error as ProgramApiError
    expect(programError.name).toBe('ProgramApiError')
    expect(programError.status).toBe(status)
    expect(programError.message).toBe(message)
    expect(programError.body).toMatchObject({ status, message })
  })

  it.each([
    [
      400,
      'The program request was invalid. Check the title, description, language and source code.',
    ],
    [401, 'Your session has expired. Sign in again to continue.'],
    [403, 'You do not have permission to access this program.'],
    [404, 'This program could not be found.'],
    [413, 'The program is too large to save.'],
    [500, 'The program service encountered an error. Please try again.'],
  ])(
    'falls back to a readable message for a non-ApiError HTTP %i response',
    async (status, expectedMessage) => {
      stubFetch(jsonResponse('not an ApiError body', status))

      const error = await updateProgram(PROGRAM.id, {
        title: 'Title',
        language: 'python',
        sourceCode: 'print(1)',
      }).catch((caught: unknown) => caught)

      expect(error).toBeInstanceOf(ProgramApiError)
      const programError = error as ProgramApiError
      expect(programError.status).toBe(status)
      expect(programError.message).toBe(expectedMessage)
      expect(programError.body).toBeNull()
    },
  )

  it('rejects malformed success payloads as unexpected responses', async () => {
    stubFetch(
      jsonResponse(
        [{ ...PROGRAM, language: 'cobol', sourceCode: undefined }],
        200,
      ),
    )

    await expect(listPrograms()).rejects.toMatchObject({
      name: 'ProgramApiError',
      status: 200,
      message: 'The program service returned an unexpected response.',
    })
  })

  it('reports an unreadable success body instead of trusting it', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        json: async () => {
          throw new SyntaxError('Unexpected token')
        },
      }) as unknown as Response),
    )

    await expect(getProgram(PROGRAM.id)).rejects.toMatchObject({
      name: 'ProgramApiError',
      status: 200,
      message: 'The program service returned an unreadable response.',
    })
  })

  it('reports unreachable backends with status 0', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => {
        throw new TypeError('Failed to fetch')
      }),
    )

    await expect(listPrograms()).rejects.toMatchObject({
      name: 'ProgramApiError',
      status: 0,
      message: 'Cannot reach the program service. Make sure the backend is running.',
    })
  })
})
