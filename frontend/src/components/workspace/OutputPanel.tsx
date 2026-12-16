import {
  EXECUTION_TONE_CLASSES,
  formatExecutionTime,
  getExecutionStatusMeta,
} from '../../lib/executionPresentation'
import type { ExecutionTone } from '../../lib/executionPresentation'
import type {
  ExecutionResponse,
  ExecutionState,
} from '../../types/execution'
import { PaneHeader } from './PaneHeader'
import { Spinner } from './Spinner'

type OutputPanelProps = {
  execution: ExecutionState
  onClear: () => void
}

const badgeBase =
  'inline-flex items-center gap-1.5 rounded-md border px-2 py-0.5 text-[11px] font-medium'

/**
 * Output panel for the current Run.
 *
 * Shows stdout, stderr and the backend diagnostic separately, keeps the
 * execution status visible, and reports request-level failures without
 * pretending they are program output.
 */
export function OutputPanel({ execution, onClear }: OutputPanelProps) {
  const canClear = execution.phase === 'done' || execution.phase === 'error'

  return (
    <section className="border-line bg-surface rounded-panel flex min-h-[13rem] min-w-0 flex-1 flex-col overflow-hidden border">
      <PaneHeader
        title="Output"
        aside={
          <div className="flex items-center gap-2">
            <StatusBadge execution={execution} />
            {canClear && (
              <button
                type="button"
                onClick={onClear}
                title="Clear the current output"
                className="border-line bg-raised text-muted hover:bg-surface hover:text-ink focus-visible:outline-brand inline-flex items-center gap-1 rounded-md border px-2 py-0.5 text-[11px] font-medium transition-colors"
              >
                <svg
                  viewBox="0 0 24 24"
                  className="size-3"
                  fill="none"
                  aria-hidden="true"
                >
                  <path
                    d="M6 6l12 12M18 6 6 18"
                    stroke="currentColor"
                    strokeWidth="1.8"
                    strokeLinecap="round"
                  />
                </svg>
                Clear
              </button>
            )}
          </div>
        }
      />

      <div className="min-h-0 flex-1 overflow-auto" aria-live="polite">
        <OutputBody execution={execution} />
      </div>

      {execution.phase === 'done' && (
        <ExecutionFooter result={execution.result} />
      )}
    </section>
  )
}

function StatusBadge({ execution }: { execution: ExecutionState }) {
  if (execution.phase === 'idle') {
    return (
      <span className={`${badgeBase} border-line bg-raised text-faint`}>
        <span className="bg-faint size-1.5 rounded-full" />
        Ready
      </span>
    )
  }

  if (execution.phase === 'running') {
    return (
      <span
        className={`${badgeBase} border-brand/40 bg-brand/10 text-brand`}
        role="status"
      >
        <Spinner className="size-3" />
        Running
      </span>
    )
  }

  if (execution.phase === 'error') {
    return (
      <span
        className={`${badgeBase} border-danger/40 bg-danger/10 text-danger`}
        title="Execution request failed"
      >
        {execution.httpStatus ? `HTTP ${execution.httpStatus}` : 'Request failed'}
      </span>
    )
  }

  const meta = getExecutionStatusMeta(execution.result.status)
  const tone = EXECUTION_TONE_CLASSES[meta.tone]

  return (
    <span
      className={`${badgeBase} ${tone.badge}`}
      title={execution.result.status}
    >
      <span className={`size-1.5 rounded-full ${tone.dot}`} />
      {meta.label}
    </span>
  )
}

function OutputBody({ execution }: { execution: ExecutionState }) {
  if (execution.phase === 'idle') {
    return (
      <div className="flex h-full min-h-[10rem] flex-col items-center justify-center gap-2 px-6 py-8 text-center">
        <span className="border-line bg-raised text-faint flex size-9 items-center justify-center rounded-full border">
          <svg
            viewBox="0 0 24 24"
            className="size-4"
            fill="none"
            aria-hidden="true"
          >
            <path
              d="m5 7 4 5-4 5M11 17h8"
              stroke="currentColor"
              strokeWidth="1.6"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
        </span>
        <p className="text-ink text-sm font-medium">No output yet</p>
        <p className="text-faint max-w-xs text-xs leading-relaxed">
          Press Run to send the current code and standard input to the backend.
        </p>
      </div>
    )
  }

  if (execution.phase === 'running') {
    return (
      <div
        className="flex h-full min-h-[10rem] flex-col items-center justify-center gap-2 px-6 py-8 text-center"
        role="status"
      >
        <Spinner className="text-brand size-5" />
        <p className="text-brand text-sm font-medium">Running program…</p>
        <p className="text-faint max-w-xs text-xs leading-relaxed">
          Waiting for the execution service to return a result.
        </p>
      </div>
    )
  }

  if (execution.phase === 'error') {
    const hint = errorHint(execution.httpStatus)
    const tone = EXECUTION_TONE_CLASSES.danger

    return (
      <div className="p-3">
        <div className={`rounded-lg border p-3 ${tone.banner}`}>
          <div className="flex items-start gap-2">
            <StatusIcon
              tone="danger"
              className={`mt-0.5 size-4 shrink-0 ${tone.text}`}
            />
            <div className="min-w-0">
              <p className={`text-sm font-medium ${tone.text}`}>
                Execution request failed
                {execution.httpStatus ? ` · HTTP ${execution.httpStatus}` : ''}
              </p>
              <p className="text-ink mt-1 text-xs leading-relaxed break-words">
                {execution.message}
              </p>
              {hint && (
                <p className="text-muted mt-2 text-xs leading-relaxed">
                  {hint}
                </p>
              )}
            </div>
          </div>
        </div>
      </div>
    )
  }

  return <ExecutionResult result={execution.result} />
}

function ExecutionResult({ result }: { result: ExecutionResponse }) {
  const meta = getExecutionStatusMeta(result.status)
  const stderr = result.stderr.trim()
  const diagnostic = result.error?.trim() ?? ''
  const showStderr = stderr.length > 0 && stderr !== diagnostic
  const hasContent =
    result.output.length > 0 || showStderr || diagnostic.length > 0

  return (
    <div className="flex flex-col gap-3 p-3">
      {!result.success && <StatusBanner meta={meta} />}

      {result.output.length > 0 && (
        <OutputBlock label="Standard output" text={result.output} />
      )}

      {showStderr && (
        <OutputBlock label="Standard error" text={result.stderr} tone="danger" />
      )}

      {diagnostic.length > 0 && (
        <OutputBlock
          label={meta.diagnosticLabel}
          text={diagnostic}
          tone={diagnosticTone(meta.tone)}
        />
      )}

      {!hasContent && <EmptyResult result={result} meta={meta} />}
    </div>
  )
}

function StatusBanner({
  meta,
}: {
  meta: ReturnType<typeof getExecutionStatusMeta>
}) {
  const tone = EXECUTION_TONE_CLASSES[meta.tone]

  return (
    <div
      className={`flex items-start gap-2 rounded-lg border px-3 py-2 ${tone.banner}`}
    >
      <StatusIcon
        tone={meta.tone}
        className={`mt-0.5 size-4 shrink-0 ${tone.text}`}
      />
      <div className="min-w-0">
        <p className={`text-xs font-medium ${tone.text}`}>{meta.label}</p>
        <p className="text-muted mt-0.5 text-xs leading-relaxed">
          {meta.summary}
        </p>
      </div>
    </div>
  )
}

function EmptyResult({
  result,
  meta,
}: {
  result: ExecutionResponse
  meta: ReturnType<typeof getExecutionStatusMeta>
}) {
  const tone = EXECUTION_TONE_CLASSES[meta.tone]

  return (
    <div className="flex flex-col items-center justify-center gap-2 px-4 py-6 text-center">
      <StatusIcon tone={meta.tone} className={`size-5 ${tone.text}`} />
      <p className="text-ink text-sm font-medium">
        {result.success ? 'Finished with no output' : 'No output produced'}
      </p>
      <p className="text-faint max-w-xs text-xs leading-relaxed">
        {result.success
          ? 'The program completed successfully but wrote nothing to standard output.'
          : 'The program failed without additional output. Check the status above.'}
      </p>
    </div>
  )
}

function ExecutionFooter({ result }: { result: ExecutionResponse }) {
  const meta = getExecutionStatusMeta(result.status)
  const tone = EXECUTION_TONE_CLASSES[meta.tone]

  return (
    <div className="border-line/80 text-faint flex flex-wrap items-center justify-between gap-x-3 gap-y-1 border-t px-3 py-1.5 text-[11px]">
      <span className="flex items-center gap-1.5">
        <span className={`size-1.5 rounded-full ${tone.dot}`} />
        <span className="font-mono">{result.status}</span>
        <span aria-hidden="true">·</span>
        <span>{result.language}</span>
      </span>
      <span
        className="font-mono"
        title={`Execution time: ${result.executionTimeMs} ms`}
      >
        {formatExecutionTime(result.executionTimeMs)}
      </span>
    </div>
  )
}

function OutputBlock({
  label,
  text,
  tone = 'default',
}: {
  label: string
  text: string
  tone?: 'default' | 'danger' | 'warning'
}) {
  const toneClasses =
    tone === 'default' ? null : EXECUTION_TONE_CLASSES[tone]

  return (
    <div>
      <p
        className={`mb-1 font-mono text-[10px] font-medium tracking-wide uppercase ${
          toneClasses ? toneClasses.blockLabel : 'text-faint'
        }`}
      >
        {label}
      </p>
      <pre
        className={`bg-base/60 overflow-x-auto rounded-md border p-2.5 font-mono text-[12.5px] leading-5 break-words whitespace-pre-wrap ${
          toneClasses ? toneClasses.block : 'border-line text-ink'
        }`}
      >
        {text}
      </pre>
    </div>
  )
}

function StatusIcon({
  tone,
  className,
}: {
  tone: ExecutionTone
  className?: string
}) {
  if (tone === 'success') {
    return (
      <svg
        viewBox="0 0 24 24"
        className={className}
        fill="none"
        aria-hidden="true"
      >
        <circle
          cx="12"
          cy="12"
          r="9"
          stroke="currentColor"
          strokeWidth="1.6"
        />
        <path
          d="m8 12.5 2.5 2.5L16 9.5"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    )
  }

  if (tone === 'warning' || tone === 'danger') {
    return (
      <svg
        viewBox="0 0 24 24"
        className={className}
        fill="none"
        aria-hidden="true"
      >
        <path
          d="M12 4 2.8 20h18.4L12 4Z"
          stroke="currentColor"
          strokeWidth="1.6"
          strokeLinejoin="round"
        />
        <path
          d="M12 9v5M12 17h.01"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
        />
      </svg>
    )
  }

  return (
    <svg
      viewBox="0 0 24 24"
      className={className}
      fill="none"
      aria-hidden="true"
    >
      <circle cx="12" cy="12" r="9" stroke="currentColor" strokeWidth="1.6" />
      <path
        d="M12 8h.01M11 12h1v4h1"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
      />
    </svg>
  )
}

function diagnosticTone(
  tone: ExecutionTone,
): 'default' | 'danger' | 'warning' {
  return tone === 'danger' || tone === 'warning' ? tone : 'default'
}

function errorHint(httpStatus: number | undefined) {
  switch (httpStatus) {
    case 0:
      return 'Start the backend, then run again. The default address is http://localhost:8080.'
    case 400:
      return 'The backend rejected the request. Check the selected language and the code.'
    case 401:
      return 'Sign in again to run code. Your session may have expired.'
    case 403:
      return 'Your account is not allowed to perform this action.'
    case 405:
      return 'The backend rejected the HTTP method. Use the Run button rather than a direct request.'
    case 413:
      return 'The code or standard input is larger than the backend allows.'
    case 415:
      return 'The backend rejected the request content type.'
    case 429:
      return 'Too many requests. Wait a moment and run again.'
    case 501:
      return 'This language is recognised, but its runtime is not installed on the backend.'
    case 500:
      return 'The backend reported an internal error. Check its logs.'
    default:
      return null
  }
}
