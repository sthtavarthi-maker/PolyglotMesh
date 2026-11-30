export type ExecutionStatus =
  | 'SUCCESS'
  | 'COMPILE_ERROR'
  | 'SYNTAX_ERROR'
  | 'RUNTIME_ERROR'
  | 'TIMEOUT'
  | 'CANCELLED'
  | 'INTERNAL_ERROR'

export type ExecutionRequest = {
  language: string
  code: string
  input: string
}

export type ExecutionResponse = {
  success: boolean
  language: string
  output: string
  error: string | null
  stderr: string
  status: ExecutionStatus
  executionTimeMs: number
}

/** Uniform error body returned for request-level failures. */
export type ApiError = {
  timestamp: string
  status: number
  error: string
  message: string
  path: string
}

/** UI state for one Run action. */
export type ExecutionState =
  | { phase: 'idle' }
  | { phase: 'running' }
  | { phase: 'done'; result: ExecutionResponse }
  | { phase: 'error'; message: string; httpStatus?: number }
