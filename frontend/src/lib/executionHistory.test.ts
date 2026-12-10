import { describe, expect, it } from 'vitest'
import type { ExecutionResponse } from '../types/execution'
import {
  clearExecutionHistory,
  HISTORY_LIMIT,
  HISTORY_STORAGE_KEY,
  historyEntryToResult,
  readExecutionHistory,
  recordExecution,
} from './executionHistory'
import type { ExecutionHistoryEntry } from './executionHistory'

class MemoryStorage {
  private readonly values = new Map<string, string>()
  maxBytes = Number.POSITIVE_INFINITY

  getItem(key: string): string | null {
    return this.values.get(key) ?? null
  }

  setItem(key: string, value: string): void {
    if (value.length > this.maxBytes) {
      const error = new Error('Quota exceeded')
      error.name = 'QuotaExceededError'
      throw error
    }

    this.values.set(key, value)
  }

  removeItem(key: string): void {
    this.values.delete(key)
  }
}

const successfulResult: ExecutionResponse = {
  success: true,
  language: 'javascript',
  output: 'hello\n',
  error: null,
  stderr: '',
  status: 'SUCCESS',
  executionTimeMs: 42,
}

function makeEntry(index: number): ExecutionHistoryEntry {
  return {
    id: `entry-${index}`,
    createdAt: new Date(2026, 0, 1, 0, index).toISOString(),
    language: 'javascript',
    code: `console.log(${index});`,
    input: '',
    status: 'SUCCESS',
    success: true,
    output: `${index}\n`,
    error: null,
    stderr: '',
    executionTimeMs: index,
  }
}

function seed(storage: MemoryStorage, entries: ExecutionHistoryEntry[]) {
  storage.setItem(HISTORY_STORAGE_KEY, JSON.stringify(entries))
}

describe('readExecutionHistory', () => {
  it('returns an empty list when nothing has been saved', () => {
    expect(readExecutionHistory(new MemoryStorage())).toEqual({
      entries: [],
      error: null,
    })
  })

  it('reports unavailable storage without throwing', () => {
    expect(readExecutionHistory(null)).toEqual({
      entries: [],
      error: 'unavailable',
    })
  })

  it('reports corrupt JSON and keeps the workspace alive', () => {
    const storage = new MemoryStorage()
    storage.setItem(HISTORY_STORAGE_KEY, '{not json')

    expect(readExecutionHistory(storage)).toEqual({
      entries: [],
      error: 'corrupt',
    })
  })

  it('rejects a document that is not an array', () => {
    const storage = new MemoryStorage()
    storage.setItem(HISTORY_STORAGE_KEY, '{"entries":[]}')

    expect(readExecutionHistory(storage)).toEqual({
      entries: [],
      error: 'corrupt',
    })
  })

  it('skips invalid entries but keeps valid ones', () => {
    const storage = new MemoryStorage()
    const valid = makeEntry(1)
    storage.setItem(
      HISTORY_STORAGE_KEY,
      JSON.stringify([valid, { id: 'broken' }, { ...valid, id: 'x', status: 'MYSTERY' }]),
    )

    expect(readExecutionHistory(storage)).toEqual({
      entries: [valid],
      error: 'corrupt',
    })
  })

  it('caps the list at the documented limit', () => {
    const storage = new MemoryStorage()
    seed(
      storage,
      Array.from({ length: HISTORY_LIMIT + 5 }, (_, index) => makeEntry(index)),
    )

    expect(readExecutionHistory(storage).entries).toHaveLength(HISTORY_LIMIT)
  })
})

describe('recordExecution', () => {
  it('stores the full run and puts the newest entry first', () => {
    const storage = new MemoryStorage()

    const first = recordExecution(
      {
        language: 'javascript',
        code: 'console.log(1);',
        input: 'Ada',
        result: successfulResult,
      },
      storage,
    )
    const second = recordExecution(
      {
        language: 'python',
        code: 'print(2)',
        input: '',
        result: { ...successfulResult, language: 'python', output: '2\n' },
      },
      storage,
    )

    expect(first.error).toBeNull()
    expect(second.error).toBeNull()
    expect(second.entries).toHaveLength(2)
    expect(second.entries?.[0].language).toBe('python')
    expect(second.entries?.[1]).toMatchObject({
      language: 'javascript',
      code: 'console.log(1);',
      input: 'Ada',
      status: 'SUCCESS',
      success: true,
      output: 'hello\n',
      stderr: '',
      executionTimeMs: 42,
    })
    expect(second.entries?.[0].createdAt).not.toBe('')
    expect(second.entries?.[0].id).not.toBe('')
  })

  it('keeps entries for failed program outcomes', () => {
    const storage = new MemoryStorage()
    const result: ExecutionResponse = {
      ...successfulResult,
      success: false,
      status: 'RUNTIME_ERROR',
      error: 'Error: boom',
      stderr: 'Error: boom',
    }

    const recorded = recordExecution(
      { language: 'javascript', code: 'throw 1', input: '', result },
      storage,
    )

    expect(recorded.entries?.[0]).toMatchObject({
      status: 'RUNTIME_ERROR',
      success: false,
      error: 'Error: boom',
      stderr: 'Error: boom',
    })
  })

  it('drops the oldest entries when storage is full', () => {
    const storage = new MemoryStorage()
    seed(storage, Array.from({ length: 5 }, (_, index) => makeEntry(index)))
    const seededLength = JSON.stringify(
      Array.from({ length: 5 }, (_, index) => makeEntry(index)),
    ).length
    storage.maxBytes = seededLength

    const recorded = recordExecution(
      {
        language: 'javascript',
        code: 'console.log(6);',
        input: '',
        result: successfulResult,
      },
      storage,
    )

    expect(recorded.error).toBeNull()
    expect(recorded.entries).not.toBeNull()
    expect(recorded.entries!.length).toBeLessThan(6)
    expect(recorded.entries?.[0].code).toBe('console.log(6);')
    expect(readExecutionHistory(storage).entries).toHaveLength(
      recorded.entries!.length,
    )
  })

  it('reports a write failure when even one entry cannot be stored', () => {
    const storage = new MemoryStorage()
    storage.maxBytes = 1

    const recorded = recordExecution(
      {
        language: 'javascript',
        code: 'console.log(1);',
        input: '',
        result: successfulResult,
      },
      storage,
    )

    expect(recorded).toEqual({ entries: null, error: 'write' })
  })

  it('reports unavailable storage', () => {
    expect(
      recordExecution(
        {
          language: 'javascript',
          code: 'console.log(1);',
          input: '',
          result: successfulResult,
        },
        null,
      ),
    ).toEqual({ entries: null, error: 'unavailable' })
  })
})

describe('clearExecutionHistory', () => {
  it('removes every saved run', () => {
    const storage = new MemoryStorage()
    recordExecution(
      {
        language: 'javascript',
        code: 'console.log(1);',
        input: '',
        result: successfulResult,
      },
      storage,
    )

    expect(clearExecutionHistory(storage)).toEqual({ ok: true, error: null })
    expect(readExecutionHistory(storage)).toEqual({ entries: [], error: null })
  })

  it('reports unavailable storage', () => {
    expect(clearExecutionHistory(null)).toEqual({
      ok: false,
      error: 'unavailable',
    })
  })
})

describe('historyEntryToResult', () => {
  it('rebuilds the API response shape', () => {
    expect(historyEntryToResult(makeEntry(3))).toEqual({
      success: true,
      language: 'javascript',
      output: '3\n',
      error: null,
      stderr: '',
      status: 'SUCCESS',
      executionTimeMs: 3,
    })
  })
})
