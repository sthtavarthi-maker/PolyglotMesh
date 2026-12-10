import type { ExecutionStatus } from '../types/execution'

export type ExecutionTone = 'success' | 'danger' | 'warning' | 'neutral'

export type ExecutionStatusMeta = {
  label: string
  tone: ExecutionTone
  diagnosticLabel: string
  summary: string
}

/**
 * Human-readable presentation for an execution outcome.
 *
 * The backend status stays the source of truth; this only decides how it is
 * labelled and coloured in the workspace.
 */
export const EXECUTION_STATUS_META: Record<ExecutionStatus, ExecutionStatusMeta> = {
  SUCCESS: {
    label: 'Success',
    tone: 'success',
    diagnosticLabel: 'Diagnostic',
    summary: 'The program finished successfully.',
  },
  COMPILE_ERROR: {
    label: 'Compile error',
    tone: 'danger',
    diagnosticLabel: 'Compiler diagnostic',
    summary: 'The compiler rejected the program.',
  },
  SYNTAX_ERROR: {
    label: 'Syntax error',
    tone: 'danger',
    diagnosticLabel: 'Syntax error',
    summary: 'The program could not be parsed.',
  },
  RUNTIME_ERROR: {
    label: 'Runtime error',
    tone: 'danger',
    diagnosticLabel: 'Runtime error',
    summary: 'The program stopped while running.',
  },
  TIMEOUT: {
    label: 'Timed out',
    tone: 'warning',
    diagnosticLabel: 'Timeout detail',
    summary: 'The program exceeded the execution time limit.',
  },
  CANCELLED: {
    label: 'Cancelled',
    tone: 'warning',
    diagnosticLabel: 'Detail',
    summary: 'The execution was cancelled.',
  },
  INTERNAL_ERROR: {
    label: 'Server error',
    tone: 'danger',
    diagnosticLabel: 'Server detail',
    summary: 'The execution service failed.',
  },
}

/**
 * Used when a response carries a status this client does not know, e.g. when an
 * older backend is running. The workspace must never crash or imply success in
 * that case.
 */
const UNKNOWN_STATUS_META: ExecutionStatusMeta = {
  label: 'Unknown result',
  tone: 'neutral',
  diagnosticLabel: 'Detail',
  summary: 'The backend returned a status this client does not recognise.',
}

export function getExecutionStatusMeta(
  status: string | null | undefined,
): ExecutionStatusMeta {
  if (
    status &&
    Object.prototype.hasOwnProperty.call(EXECUTION_STATUS_META, status)
  ) {
    return EXECUTION_STATUS_META[status as ExecutionStatus]
  }

  return UNKNOWN_STATUS_META
}

type ToneClasses = {
  badge: string
  banner: string
  text: string
  dot: string
  block: string
  blockLabel: string
}

/**
 * Static Tailwind classes per tone. They stay explicit so Tailwind can see
 * every class it needs to generate.
 */
export const EXECUTION_TONE_CLASSES: Record<ExecutionTone, ToneClasses> = {
  success: {
    badge: 'border-success/40 bg-success/10 text-success',
    banner: 'border-success/30 bg-success/5',
    text: 'text-success',
    dot: 'bg-success',
    block: 'border-success/30 text-success',
    blockLabel: 'text-success',
  },
  danger: {
    badge: 'border-danger/40 bg-danger/10 text-danger',
    banner: 'border-danger/30 bg-danger/5',
    text: 'text-danger',
    dot: 'bg-danger',
    block: 'border-danger/30 text-danger',
    blockLabel: 'text-danger',
  },
  warning: {
    badge: 'border-warning/40 bg-warning/10 text-warning',
    banner: 'border-warning/30 bg-warning/5',
    text: 'text-warning',
    dot: 'bg-warning',
    block: 'border-warning/30 text-warning',
    blockLabel: 'text-warning',
  },
  neutral: {
    badge: 'border-line bg-raised text-faint',
    banner: 'border-line bg-raised',
    text: 'text-muted',
    dot: 'bg-faint',
    block: 'border-line text-ink',
    blockLabel: 'text-faint',
  },
}

/** Formats backend milliseconds without losing precision for short runs. */
export function formatExecutionTime(milliseconds: number): string {
  if (!Number.isFinite(milliseconds) || milliseconds < 0) {
    return '—'
  }

  if (milliseconds < 1000) {
    return `${Math.round(milliseconds)} ms`
  }

  const seconds = milliseconds / 1000
  return `${seconds.toFixed(seconds < 10 ? 2 : 1)} s`
}

/** Short, human-readable age for a stored history entry. */
export function formatHistoryTimestamp(
  createdAt: string,
  now: number = Date.now(),
): string {
  const timestamp = Date.parse(createdAt)
  if (!Number.isFinite(timestamp)) {
    return 'Unknown time'
  }

  const elapsed = Math.max(0, now - timestamp)

  if (elapsed < 60_000) {
    return 'Just now'
  }

  if (elapsed < 3_600_000) {
    const minutes = Math.floor(elapsed / 60_000)
    return `${minutes} min ago`
  }

  if (elapsed < 86_400_000) {
    const hours = Math.floor(elapsed / 3_600_000)
    return `${hours} h ago`
  }

  return new Date(timestamp).toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
  })
}
