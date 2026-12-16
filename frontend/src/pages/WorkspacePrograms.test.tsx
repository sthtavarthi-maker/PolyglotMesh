// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react'
import type { ChangeEvent } from 'react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { RequireAuth } from '../components/auth/RequireAuth'
import { AuthProvider } from '../context/AuthProvider'
import { LANGUAGES } from '../data/languages'
import type { AuthUser } from '../types/auth'
import type { LanguageId } from '../types/language'
import type { Program } from '../types/program'
import { LoginPage } from './LoginPage'
import { WorkspacePage } from './WorkspacePage'

vi.mock('../components/workspace/EditorPane', async () => {
  const React = await import('react')
  type MockEditorPaneProps = {
    language: { fileName: string }
    code: string
    onChange: (code: string) => void
  }
  return {
    EditorPane: ({ language, code, onChange }: MockEditorPaneProps) =>
      React.createElement(
        'div',
        null,
        React.createElement(
          'span',
          { 'data-testid': 'editor-file-name' },
          language.fileName,
        ),
        React.createElement('textarea', {
          'aria-label': 'Editor content',
          value: code,
          onChange: (event: ChangeEvent<HTMLTextAreaElement>) =>
            onChange(event.target.value),
        }),
      ),
  }
})

const USER: AuthUser = { id: 'user-1', email: 'ada@example.com' }

type RecordedCall = {
  method: string
  path: string
  body: unknown
  credentials: RequestCredentials | undefined
}

type FailHandler = (
  method: string,
  path: string,
  body: unknown,
) => Response | null

type GateHandler = (method: string, path: string) => Promise<void> | null

function jsonResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as Response
}

function errorResponse(
  status: number,
  message: string,
  path: string,
  error = 'Error',
): Response {
  return jsonResponse(
    {
      timestamp: '2026-12-16T12:00:00Z',
      status,
      error,
      message,
      path,
    },
    status,
  )
}

function noContentResponse(): Response {
  return {
    ok: true,
    status: 204,
    json: async () => {
      throw new Error('204 responses have no body')
    },
  } as unknown as Response
}

function makeProgram(overrides: Partial<Program> = {}): Program {
  return {
    id: 'program-1',
    title: 'Hello World',
    description: 'A saved program',
    sourceCode: 'print("hello")',
    language: 'python',
    owner: USER.id,
    createdAt: '2026-12-16T10:00:00.000Z',
    updatedAt: '2026-12-16T10:00:00.000Z',
    ...overrides,
  }
}

type ProgramBody = {
  title?: string
  description?: string
  language?: LanguageId
  sourceCode?: string
}

/** Stateful in-memory stand-in for the Day 30 backend endpoints. */
class FakeBackend {
  programs: Program[]
  calls: RecordedCall[] = []
  fail: FailHandler | null = null
  gate: GateHandler | null = null
  private counter = 0
  private tickMs = Date.UTC(2026, 11, 16, 12, 0, 0)

  constructor(options: { programs?: Program[] } = {}) {
    this.programs = (options.programs ?? []).map((program) => ({
      ...program,
    }))
  }

  install() {
    const fetchMock = vi.fn(
      async (input: RequestInfo | URL, init?: RequestInit) => {
        const path = new URL(String(input)).pathname
        const method = (init?.method ?? 'GET').toUpperCase()
        let parsedBody: unknown
        const rawBody = init?.body
        if (typeof rawBody === 'string') {
          parsedBody = JSON.parse(rawBody)
        }

        this.calls.push({
          method,
          path,
          body: parsedBody,
          credentials: init?.credentials,
        })

        const gate = this.gate?.(method, path)
        if (gate) {
          await gate
        }

        const failure = this.fail?.(method, path, parsedBody)
        if (failure) {
          return failure
        }

        return this.handle(method, path, parsedBody)
      },
    )
    vi.stubGlobal('fetch', fetchMock)
    return fetchMock
  }

  callsTo(method: string, path: string): RecordedCall[] {
    return this.calls.filter(
      (call) => call.method === method && call.path === path,
    )
  }

  private nextIso(after?: string): string {
    if (after) {
      const afterMs = Date.parse(after)
      if (Number.isFinite(afterMs) && afterMs + 1000 > this.tickMs) {
        this.tickMs = afterMs + 1000
      }
    }
    const iso = new Date(this.tickMs).toISOString()
    this.tickMs += 60_000
    return iso
  }

  private list(): Program[] {
    return [...this.programs].sort(
      (left, right) =>
        Date.parse(right.updatedAt) - Date.parse(left.updatedAt),
    )
  }

  private notFound(path: string): Response {
    return errorResponse(404, 'Program not found.', path, 'Not Found')
  }

  private handle(method: string, path: string, body: unknown): Response {
    if (method === 'GET' && path === '/api/auth/me') {
      return jsonResponse(USER, 200)
    }

    if (method === 'GET' && path === '/api/languages') {
      return jsonResponse(
        {
          languages: LANGUAGES.map((language) => ({
            id: language.id,
            displayName: language.name,
            available: true,
          })),
        },
        200,
      )
    }

    if (path === '/api/programs') {
      if (method === 'GET') {
        return jsonResponse(this.list(), 200)
      }
      if (method === 'POST') {
        const request = body as ProgramBody
        const now = this.nextIso()
        const created: Program = {
          id: `program-${++this.counter}`,
          title: (request.title ?? '').trim(),
          description: (request.description ?? '').trim(),
          language: request.language ?? 'java',
          sourceCode: request.sourceCode ?? '',
          owner: USER.id,
          createdAt: now,
          updatedAt: now,
        }
        this.programs.push(created)
        return jsonResponse(created, 201)
      }
    }

    const itemMatch = /^\/api\/programs\/([^/]+)$/.exec(path)
    if (itemMatch) {
      const id = decodeURIComponent(itemMatch[1])
      const index = this.programs.findIndex((program) => program.id === id)
      if (index < 0) {
        return this.notFound(path)
      }
      const existing = this.programs[index]

      if (method === 'GET') {
        return jsonResponse(existing, 200)
      }
      if (method === 'PUT') {
        const request = body as ProgramBody
        const updated: Program = {
          ...existing,
          title:
            request.title === undefined
              ? existing.title
              : request.title.trim(),
          description:
            request.description === undefined
              ? ''
              : request.description.trim(),
          language: request.language ?? existing.language,
          sourceCode: request.sourceCode ?? existing.sourceCode,
          updatedAt: this.nextIso(existing.updatedAt),
        }
        this.programs[index] = updated
        return jsonResponse(updated, 200)
      }
      if (method === 'DELETE') {
        this.programs.splice(index, 1)
        return noContentResponse()
      }
    }

    const duplicateMatch = /^\/api\/programs\/([^/]+)\/duplicate$/.exec(path)
    if (duplicateMatch && method === 'POST') {
      const id = decodeURIComponent(duplicateMatch[1])
      const source = this.programs.find((program) => program.id === id)
      if (!source) {
        return this.notFound(path)
      }
      const now = this.nextIso()
      const suffix = ' (copy)'
      const base = source.title.slice(0, 120 - suffix.length)
      const copy: Program = {
        ...source,
        id: `program-${++this.counter}`,
        title: base + suffix,
        createdAt: now,
        updatedAt: now,
      }
      this.programs.push(copy)
      return jsonResponse(copy, 201)
    }

    if (method === 'POST' && path === '/api/execute') {
      return jsonResponse(
        {
          success: true,
          language: 'java',
          output: '',
          error: null,
          stderr: '',
          status: 'SUCCESS',
          executionTimeMs: 1,
        },
        200,
      )
    }

    return errorResponse(
      404,
      `Unexpected request ${method} ${path}`,
      path,
      'Not Found',
    )
  }
}

/**
 * Node 25 exposes experimental global localStorage/sessionStorage objects that
 * shadow jsdom's. Replace them with a real in-memory Storage.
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

function renderWorkspace() {
  return render(
    <MemoryRouter initialEntries={['/workspace']}>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route element={<RequireAuth />}>
            <Route path="/workspace" element={<WorkspacePage />} />
          </Route>
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  )
}

async function waitForWorkspace() {
  await screen.findByRole('heading', { name: 'Compiler workspace' })
  await screen.findByLabelText('Editor content')
}

function editor(): HTMLTextAreaElement {
  return screen.getByLabelText('Editor content') as HTMLTextAreaElement
}

function languageSelect(): HTMLSelectElement {
  return screen.getByLabelText('Programming language') as HTMLSelectElement
}

function savedProgramsSection(): HTMLElement {
  const heading = screen.getByRole('heading', { name: 'Saved programs' })
  const section = heading.closest('section')
  if (!section) {
    throw new Error('Saved programs section was not rendered.')
  }
  return section
}

async function expectSavedCount(count: number) {
  const label = `${count} saved`
  expect(await within(savedProgramsSection()).findByText(label)).toBeTruthy()
}

function programRow(title: string): HTMLElement {
  const section = savedProgramsSection()
  const heading = within(section).getByRole('heading', {
    level: 3,
    name: title,
  })
  const row = heading.closest('li')
  if (!row) {
    throw new Error(`Program row for "${title}" was not rendered.`)
  }
  return row
}

async function openProgramFromList(title: string) {
  const row = programRow(title)
  fireEvent.click(within(row).getByRole('button', { name: 'Open' }))
}

async function openSaveDialog(): Promise<HTMLElement> {
  fireEvent.click(screen.getByRole('button', { name: 'Save' }))
  return screen.getByRole('dialog', { name: 'Save program' })
}

describe('workspace program management', () => {
  beforeEach(() => {
    vi.stubGlobal('localStorage', createMemoryStorage())
    vi.stubGlobal('sessionStorage', createMemoryStorage())
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('loads and displays saved programs newest-first with details and actions', async () => {
    const backend = new FakeBackend({
      programs: [
        makeProgram({
          id: 'older',
          title: 'Older Java',
          description: 'Older description',
          language: 'java',
          sourceCode: 'class Main {}',
          updatedAt: '2026-12-16T09:00:00.000Z',
        }),
        makeProgram({
          id: 'newer',
          title: 'Newer Python',
          description: 'Newer description',
          language: 'python',
          sourceCode: 'print("newer")',
          updatedAt: '2026-12-16T11:00:00.000Z',
        }),
      ],
    })
    backend.install()
    renderWorkspace()
    await waitForWorkspace()

    await expectSavedCount(2)
    const section = savedProgramsSection()
    const headings = within(section).getAllByRole('heading', { level: 3 })
    expect(headings.map((heading) => heading.textContent)).toEqual([
      'Newer Python',
      'Older Java',
    ])

    const newerRow = programRow('Newer Python')
    expect(within(newerRow).getByText('Python')).toBeTruthy()
    expect(within(newerRow).getByText('Newer description')).toBeTruthy()
    expect(within(newerRow).getByText(/^Updated /)).toBeTruthy()
    expect(newerRow.querySelector('time')?.getAttribute('datetime')).toBe(
      '2026-12-16T11:00:00.000Z',
    )
    expect(within(newerRow).getByRole('button', { name: 'Open' })).toBeTruthy()
    expect(within(newerRow).getByRole('button', { name: 'Edit' })).toBeTruthy()
    expect(
      within(newerRow).getByRole('button', { name: 'Duplicate' }),
    ).toBeTruthy()
    expect(
      within(newerRow).getByRole('button', { name: 'Delete' }),
    ).toBeTruthy()

    const olderRow = programRow('Older Java')
    expect(within(olderRow).getByText('Java')).toBeTruthy()
    expect(within(olderRow).getByText('Older description')).toBeTruthy()

    const listCalls = backend.callsTo('GET', '/api/programs')
    expect(listCalls).toHaveLength(1)
    expect(listCalls[0].credentials).toBe('include')
  })

  it('shows the exact empty state when the account has no saved programs', async () => {
    const backend = new FakeBackend()
    backend.install()
    renderWorkspace()
    await waitForWorkspace()

    expect(
      await screen.findByText(
        "You haven't saved any programs yet. Start coding and save your first program.",
      ),
    ).toBeTruthy()
    await expectSavedCount(0)
    expect(screen.getByText('No saved programs')).toBeTruthy()
    expect(
      within(savedProgramsSection()).queryByRole('heading', { level: 3 }),
    ).toBeNull()
  })

  it('shows a loading indicator while saved programs are being fetched', async () => {
    let release!: () => void
    const waiting = new Promise<void>((resolve) => {
      release = resolve
    })
    const backend = new FakeBackend({
      programs: [makeProgram({ id: 'after', title: 'After loading' })],
    })
    backend.gate = (method, path) =>
      method === 'GET' && path === '/api/programs' ? waiting : null
    backend.install()
    renderWorkspace()
    await waitForWorkspace()

    const section = savedProgramsSection()
    expect(
      await within(section).findByText('Loading saved programs…'),
    ).toBeTruthy()
    expect(within(section).getByText('Loading…')).toBeTruthy()
    expect(
      within(section).queryByRole('heading', {
        level: 3,
        name: 'After loading',
      }),
    ).toBeNull()

    await act(async () => {
      release()
      await waiting
    })

    expect(
      await within(savedProgramsSection()).findByRole('heading', {
        level: 3,
        name: 'After loading',
      }),
    ).toBeTruthy()
    await expectSavedCount(1)
  })

  it('shows a list error with retry and recovers when the request succeeds', async () => {
    const backend = new FakeBackend({
      programs: [makeProgram({ id: 'recovered', title: 'Recovered program' })],
    })
    let failFirst = true
    backend.fail = (method, path) => {
      if (method === 'GET' && path === '/api/programs' && failFirst) {
        failFirst = false
        return errorResponse(
          500,
          'The program service encountered an error. Please try again.',
          path,
          'Internal Server Error',
        )
      }
      return null
    }
    backend.install()
    renderWorkspace()
    await waitForWorkspace()

    expect(
      await screen.findByText('Saved programs could not be loaded'),
    ).toBeTruthy()
    expect(
      screen.getByText(
        'The program service encountered an error. Please try again.',
      ),
    ).toBeTruthy()
    expect(screen.getByText('Unavailable')).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(
      await within(savedProgramsSection()).findByRole('heading', {
        level: 3,
        name: 'Recovered program',
      }),
    ).toBeTruthy()
    await expectSavedCount(1)
    expect(backend.callsTo('GET', '/api/programs')).toHaveLength(2)
  })

  it('opens the save dialog with the selected language and current editor content, then saves without executing', async () => {
    const backend = new FakeBackend()
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(0)

    fireEvent.change(languageSelect(), { target: { value: 'python' } })
    fireEvent.change(editor(), { target: { value: 'print("saved")' } })
    const dialog = await openSaveDialog()

    expect(within(dialog).getByLabelText('Program title')).toBeTruthy()
    expect(within(dialog).getByLabelText('Description (optional)')).toBeTruthy()
    expect(within(dialog).getByText('Python')).toBeTruthy()
    expect(within(dialog).getByText(/1 line · 14 characters/)).toBeTruthy()

    fireEvent.change(within(dialog).getByLabelText('Program title'), {
      target: { value: '  My Python Program  ' },
    })
    fireEvent.change(within(dialog).getByLabelText('Description (optional)'), {
      target: { value: '  Saves a greeting  ' },
    })
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Save program' }),
    )

    expect(
      await screen.findByText('Saved "My Python Program".'),
    ).toBeTruthy()
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(
      await screen.findByRole('button', { name: 'Save Changes' }),
    ).toBeTruthy()
    await expectSavedCount(1)

    const row = programRow('My Python Program')
    expect(within(row).getByText('Python')).toBeTruthy()
    expect(within(row).getByText('Saves a greeting')).toBeTruthy()
    expect(within(row).getByText('In editor')).toBeTruthy()

    const createCalls = backend.callsTo('POST', '/api/programs')
    expect(createCalls).toHaveLength(1)
    expect(createCalls[0].credentials).toBe('include')
    expect(createCalls[0].body).toEqual({
      title: 'My Python Program',
      description: 'Saves a greeting',
      language: 'python',
      sourceCode: 'print("saved")',
    })
    expect(
      Object.keys(createCalls[0].body as Record<string, unknown>).sort(),
    ).toEqual(['description', 'language', 'sourceCode', 'title'])

    expect(editor().value).toBe('print("saved")')
    expect(backend.calls.filter((call) => call.path === '/api/execute')).toHaveLength(0)
  })

  it('blocks saving blank code and validates dialog fields before calling the API', async () => {
    const backend = new FakeBackend()
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(0)

    fireEvent.change(editor(), { target: { value: '   \n  ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByRole('alert')).toBeTruthy()
    expect(
      screen.getByText('Add some code before saving a program.'),
    ).toBeTruthy()
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(0)

    fireEvent.change(editor(), { target: { value: 'console.log(1)' } })
    const dialog = await openSaveDialog()
    const submit = within(dialog).getByRole('button', { name: 'Save program' })

    fireEvent.click(submit)
    expect(await within(dialog).findByText('Enter a program title.')).toBeTruthy()

    const titleInput = within(dialog).getByLabelText('Program title')
    fireEvent.change(titleInput, { target: { value: 'x'.repeat(121) } })
    fireEvent.click(submit)
    expect(
      await within(dialog).findByText('Use at most 120 characters.'),
    ).toBeTruthy()

    fireEvent.change(titleInput, { target: { value: 'Valid title' } })
    fireEvent.change(within(dialog).getByLabelText('Description (optional)'), {
      target: { value: 'd'.repeat(1001) },
    })
    fireEvent.click(submit)
    expect(
      await within(dialog).findByText('Use at most 1000 characters.'),
    ).toBeTruthy()

    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(0)
    expect(editor().value).toBe('console.log(1)')
  })

  it('cancels the save dialog without changing editor content or calling the API', async () => {
    const backend = new FakeBackend()
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(0)

    fireEvent.change(editor(), { target: { value: '// unsaved work' } })
    const dialog = await openSaveDialog()
    fireEvent.change(within(dialog).getByLabelText('Program title'), {
      target: { value: 'Discarded title' },
    })

    fireEvent.keyDown(window, { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(editor().value).toBe('// unsaved work')

    const reopened = await openSaveDialog()
    expect(
      (within(reopened).getByLabelText('Program title') as HTMLInputElement)
        .value,
    ).toBe('')
    fireEvent.click(within(reopened).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())

    expect(editor().value).toBe('// unsaved work')
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(0)
  })

  it('opens a saved program without executing it and preserves unsaved drafts in other languages', async () => {
    const backend = new FakeBackend({
      programs: [
        makeProgram({
          id: 'p-js',
          title: 'Saved JavaScript',
          description: 'JS sample',
          language: 'javascript',
          sourceCode: 'console.log("loaded")',
          updatedAt: '2026-12-16T11:00:00.000Z',
        }),
      ],
    })
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    fireEvent.change(editor(), { target: { value: '// unsaved java draft' } })
    await openProgramFromList('Saved JavaScript')

    expect(await screen.findByText('Opened "Saved JavaScript".')).toBeTruthy()
    expect(editor().value).toBe('console.log("loaded")')
    expect(languageSelect().value).toBe('javascript')
    expect(
      await screen.findByRole('button', { name: 'Save Changes' }),
    ).toBeTruthy()
    expect(within(programRow('Saved JavaScript')).getByText('In editor')).toBeTruthy()
    expect(backend.calls.filter((call) => call.path === '/api/execute')).toHaveLength(0)
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(0)
    expect(backend.callsTo('PUT', '/api/programs/p-js')).toHaveLength(0)

    fireEvent.change(languageSelect(), { target: { value: 'java' } })
    expect(editor().value).toBe('// unsaved java draft')
    expect(await screen.findByRole('button', { name: 'Save' })).toBeTruthy()
    expect(
      within(programRow('Saved JavaScript')).queryByText('In editor'),
    ).toBeNull()
  })

  it('updates the active program with Save Changes without creating a duplicate', async () => {
    const original = makeProgram({
      id: 'p-1',
      title: 'Existing Program',
      description: 'Original description',
      language: 'python',
      sourceCode: 'print("old")',
    })
    const backend = new FakeBackend({ programs: [original] })
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    await openProgramFromList('Existing Program')
    expect(editor().value).toBe('print("old")')
    fireEvent.change(editor(), { target: { value: 'print("new")' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save Changes' }))

    expect(
      await screen.findByText('Updated "Existing Program".'),
    ).toBeTruthy()
    await waitFor(() => {
      expect(
        (screen.getByRole('button', { name: 'Save Changes' }) as HTMLButtonElement)
          .disabled,
      ).toBe(false)
    })

    const updates = backend.callsTo('PUT', '/api/programs/p-1')
    expect(updates).toHaveLength(1)
    expect(updates[0].body).toEqual({
      title: 'Existing Program',
      description: 'Original description',
      language: 'python',
      sourceCode: 'print("new")',
    })
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(0)
    expect(backend.programs).toHaveLength(1)
    expect(backend.programs[0].sourceCode).toBe('print("new")')
    expect(backend.programs[0].updatedAt).not.toBe(original.updatedAt)

    await expectSavedCount(1)
    expect(
      within(savedProgramsSection()).getAllByRole('heading', { level: 3 }),
    ).toHaveLength(1)
    const row = programRow('Existing Program')
    expect(row.querySelector('time')?.getAttribute('datetime')).toBe(
      backend.programs[0].updatedAt,
    )
    expect(within(row).getByText('In editor')).toBeTruthy()
    expect(editor().value).toBe('print("new")')
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeTruthy()
  })

  it('edits a program title and description without loading it or touching the editor', async () => {
    const stored = makeProgram({
      id: 'p-1',
      title: 'Stored Program',
      description: 'Old description',
      language: 'python',
      sourceCode: 'print("stored code")',
    })
    const backend = new FakeBackend({ programs: [stored] })
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    fireEvent.change(editor(), { target: { value: '// current unsaved java code' } })
    fireEvent.click(
      within(programRow('Stored Program')).getByRole('button', { name: 'Edit' }),
    )

    const dialog = screen.getByRole('dialog', {
      name: 'Edit program details',
    })
    const titleInput = within(dialog).getByLabelText(
      'Program title',
    ) as HTMLInputElement
    const descriptionInput = within(dialog).getByLabelText(
      'Description (optional)',
    ) as HTMLTextAreaElement
    expect(titleInput.value).toBe('Stored Program')
    expect(descriptionInput.value).toBe('Old description')
    expect(within(dialog).getByText('Python')).toBeTruthy()
    expect(within(dialog).getByText(/20 characters/)).toBeTruthy()

    fireEvent.change(titleInput, { target: { value: 'Renamed Program' } })
    fireEvent.change(descriptionInput, {
      target: { value: 'New description' },
    })
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Save changes' }),
    )

    expect(await screen.findByText('Updated "Renamed Program".')).toBeTruthy()
    expect(screen.queryByRole('dialog')).toBeNull()

    const updates = backend.callsTo('PUT', '/api/programs/p-1')
    expect(updates).toHaveLength(1)
    expect(updates[0].body).toEqual({
      title: 'Renamed Program',
      description: 'New description',
      language: 'python',
      sourceCode: 'print("stored code")',
    })
    expect(editor().value).toBe('// current unsaved java code')
    expect(languageSelect().value).toBe('java')
    expect(screen.getByRole('button', { name: 'Save' })).toBeTruthy()
    expect(
      within(programRow('Renamed Program')).queryByText('In editor'),
    ).toBeNull()
    await expectSavedCount(1)
  })

  it('confirms deletion by program title, refreshes the list from the server, and keeps editor content', async () => {
    const backend = new FakeBackend({
      programs: [
        makeProgram({
          id: 'p-keep',
          title: 'Keep Me',
          language: 'java',
          sourceCode: 'class Main {}',
          updatedAt: '2026-12-16T10:00:00.000Z',
        }),
        makeProgram({
          id: 'p-delete',
          title: 'Delete Me',
          description: 'Remove this one',
          language: 'javascript',
          sourceCode: 'console.log("bye")',
          updatedAt: '2026-12-16T11:00:00.000Z',
        }),
      ],
    })
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(2)

    await openProgramFromList('Delete Me')
    expect(editor().value).toBe('console.log("bye")')
    fireEvent.click(
      within(programRow('Delete Me')).getByRole('button', { name: 'Delete' }),
    )

    let dialog = screen.getByRole('alertdialog', { name: 'Delete program?' })
    expect(
      within(dialog).getByText(
        'Delete "Delete Me"? This action cannot be undone.',
      ),
    ).toBeTruthy()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(backend.callsTo('DELETE', '/api/programs/p-delete')).toHaveLength(0)
    expect(programRow('Delete Me')).toBeTruthy()

    fireEvent.click(
      within(programRow('Delete Me')).getByRole('button', { name: 'Delete' }),
    )
    dialog = screen.getByRole('alertdialog', { name: 'Delete program?' })
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Delete program' }),
    )

    expect(await screen.findByText('Deleted "Delete Me".')).toBeTruthy()
    await waitFor(() =>
      expect(
        screen.queryByRole('heading', { level: 3, name: 'Delete Me' }),
      ).toBeNull(),
    )
    await expectSavedCount(1)
    expect(programRow('Keep Me')).toBeTruthy()

    const deleteCalls = backend.callsTo('DELETE', '/api/programs/p-delete')
    expect(deleteCalls).toHaveLength(1)
    expect(deleteCalls[0].credentials).toBe('include')
    expect(backend.callsTo('GET', '/api/programs')).toHaveLength(2)

    expect(editor().value).toBe('console.log("bye")')
    expect(await screen.findByRole('button', { name: 'Save' })).toBeTruthy()
  })

  it('duplicates a saved program into an independent list entry without changing the editor', async () => {
    const backend = new FakeBackend({
      programs: [
        makeProgram({
          id: 'p-1',
          title: 'Original',
          language: 'python',
          sourceCode: 'print("original")',
        }),
      ],
    })
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    fireEvent.change(editor(), { target: { value: '// current work' } })
    fireEvent.click(
      within(programRow('Original')).getByRole('button', { name: 'Duplicate' }),
    )

    expect(
      await screen.findByText('Duplicated "Original" as "Original (copy)".'),
    ).toBeTruthy()
    await expectSavedCount(2)
    expect(programRow('Original')).toBeTruthy()
    expect(programRow('Original (copy)')).toBeTruthy()
    expect(editor().value).toBe('// current work')
    expect(languageSelect().value).toBe('java')

    expect(
      backend.callsTo('POST', '/api/programs/p-1/duplicate'),
    ).toHaveLength(1)
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(0)
    expect(backend.programs).toHaveLength(2)
    expect(
      backend.programs.find((program) => program.title === 'Original (copy)')
        ?.sourceCode,
    ).toBe('print("original")')
  })

  it('shows a backend validation error in the save dialog and preserves the editor content', async () => {
    const backend = new FakeBackend()
    backend.fail = (method, path) => {
      if (method === 'POST' && path === '/api/programs') {
        return errorResponse(400, 'title must not be blank', path, 'Bad Request')
      }
      return null
    }
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(0)

    fireEvent.change(editor(), { target: { value: 'print("keep me")' } })
    const dialog = await openSaveDialog()
    fireEvent.change(within(dialog).getByLabelText('Program title'), {
      target: { value: 'Bad Title' },
    })
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Save program' }),
    )

    expect(await within(dialog).findByRole('alert')).toBeTruthy()
    expect(within(dialog).getByText('title must not be blank')).toBeTruthy()
    expect(screen.getByRole('dialog', { name: 'Save program' })).toBeTruthy()
    expect(editor().value).toBe('print("keep me")')
    expect(within(dialog).getByText('Java')).toBeTruthy()
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(1)
    expect(backend.programs).toHaveLength(0)

    backend.fail = null
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Save program' }),
    )
    expect(await screen.findByText('Saved "Bad Title".')).toBeTruthy()
    expect(backend.callsTo('POST', '/api/programs')).toHaveLength(2)
  })

  it('keeps the delete dialog open and reports a permission error', async () => {
    const backend = new FakeBackend({
      programs: [
        makeProgram({ id: 'p-1', title: 'Protected Program' }),
      ],
    })
    backend.fail = (method, path) =>
      method === 'DELETE' && path === '/api/programs/p-1'
        ? errorResponse(
            403,
            'You do not have permission to access this program.',
            path,
            'Forbidden',
          )
        : null
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    fireEvent.click(
      within(programRow('Protected Program')).getByRole('button', {
        name: 'Delete',
      }),
    )
    const dialog = screen.getByRole('alertdialog', { name: 'Delete program?' })
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Delete program' }),
    )

    expect(await within(dialog).findByRole('alert')).toBeTruthy()
    expect(
      within(dialog).getByText(
        'You do not have permission to access this program.',
      ),
    ).toBeTruthy()
    expect(
      screen.getByRole('alertdialog', { name: 'Delete program?' }),
    ).toBeTruthy()
    expect(programRow('Protected Program')).toBeTruthy()
    await expectSavedCount(1)
    expect(backend.callsTo('DELETE', '/api/programs/p-1')).toHaveLength(1)
  })

  it('reports a duplicate failure without changing the editor or list', async () => {
    const backend = new FakeBackend({
      programs: [makeProgram({ id: 'p-1', title: 'Original' })],
    })
    backend.fail = (method, path) =>
      method === 'POST' && path === '/api/programs/p-1/duplicate'
        ? errorResponse(404, 'This program could not be found.', path, 'Not Found')
        : null
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    fireEvent.change(editor(), { target: { value: '// untouched' } })
    fireEvent.click(
      within(programRow('Original')).getByRole('button', { name: 'Duplicate' }),
    )

    expect(
      await screen.findByText('This program could not be found.'),
    ).toBeTruthy()
    expect(screen.getByRole('alert').textContent).toContain(
      'This program could not be found.',
    )
    await expectSavedCount(1)
    expect(editor().value).toBe('// untouched')
    expect(
      within(programRow('Original')).getByRole('button', { name: 'Duplicate' }),
    ).toBeTruthy()
  })

  it('reports Save Changes failures without losing editor content or the active program', async () => {
    const original = makeProgram({
      id: 'p-1',
      title: 'Active Program',
      language: 'python',
      sourceCode: 'print("old")',
    })
    const backend = new FakeBackend({ programs: [original] })
    backend.fail = (method, path) =>
      method === 'PUT' && path === '/api/programs/p-1'
        ? errorResponse(
            500,
            'The program service encountered an error. Please try again.',
            path,
            'Internal Server Error',
          )
        : null
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(1)

    await openProgramFromList('Active Program')
    fireEvent.change(editor(), { target: { value: 'print("new")' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save Changes' }))

    expect(
      await screen.findByText(
        'The program service encountered an error. Please try again.',
      ),
    ).toBeTruthy()
    expect(editor().value).toBe('print("new")')
    expect(screen.getByRole('button', { name: 'Save Changes' })).toBeTruthy()
    const row = programRow('Active Program')
    expect(within(row).getByText('In editor')).toBeTruthy()
    expect(backend.programs[0].sourceCode).toBe('print("old")')
  })

  it('redirects to sign-in when loading saved programs returns 401', async () => {
    const backend = new FakeBackend()
    backend.fail = (method, path) =>
      method === 'GET' && path === '/api/programs'
        ? errorResponse(401, 'Authentication required.', path, 'Unauthorized')
        : null
    backend.install()
    renderWorkspace()

    expect(
      await screen.findByText(
        'Your session expired. Sign in again to continue.',
      ),
    ).toBeTruthy()
    expect(
      screen.getByRole('heading', { name: 'Welcome back' }),
    ).toBeTruthy()
    expect(
      screen.queryByRole('heading', { name: 'Compiler workspace' }),
    ).toBeNull()
    expect(backend.callsTo('GET', '/api/programs')).toHaveLength(1)
  })

  it('redirects to sign-in with an expiry notice when saving returns 401', async () => {
    const backend = new FakeBackend()
    backend.fail = (method, path) =>
      method === 'POST' && path === '/api/programs'
        ? errorResponse(401, 'Authentication required.', path, 'Unauthorized')
        : null
    backend.install()
    renderWorkspace()
    await waitForWorkspace()
    await expectSavedCount(0)

    const dialog = await openSaveDialog()
    fireEvent.change(within(dialog).getByLabelText('Program title'), {
      target: { value: 'Expired Save' },
    })
    fireEvent.click(
      within(dialog).getByRole('button', { name: 'Save program' }),
    )

    expect(
      await screen.findByText(
        'Your session expired. Sign in again to continue.',
      ),
    ).toBeTruthy()
    expect(
      screen.getByRole('heading', { name: 'Welcome back' }),
    ).toBeTruthy()
    expect(
      screen.queryByRole('heading', { name: 'Compiler workspace' }),
    ).toBeNull()
    expect(screen.queryByRole('dialog')).toBeNull()
  })
})
