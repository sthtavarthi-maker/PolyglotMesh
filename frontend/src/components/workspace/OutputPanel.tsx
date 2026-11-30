import type { ExecutionState } from '../../types/execution'
import { PaneHeader } from './PaneHeader'

type OutputPanelProps = {
  execution: ExecutionState
}

const badgeBase = 'rounded-md border px-2 py-0.5 text-[11px] font-medium'

/**
 * Output panel for the current Run.
 *
 * Shows stdout, stderr and the backend diagnostic separately, keeps the
 * execution status visible, and reports request-level failures without
 * pretending they are program output.
 */
export function OutputPanel({ execution }: OutputPanelProps) {
  return (
    <section className="border-line bg-surface rounded-panel flex min-h-[13rem] min-w-0 flex-1 flex-col overflow-hidden border">
      <PaneHeader
        title="Output"
        aside={<StatusBadge execution={execution} />}
      />

      <div className="min-h-0 flex-1 overflow-auto" aria-live="polite">
        <OutputBody execution={execution} />
      </div>

      {execution.phase === 'done' && (
        <div className="border-line/80 text-faint flex items-center justify-between gap-3 border-t px-3 py-1.5 text-[11px]">
          <span>{execution.result.language}</span>
          <span className="font-mono">
            {execution.result.executionTimeMs} ms
          </span>
        </div>
      )}
    </section>
  )
}

function StatusBadge({ execution }: OutputPanelProps) {
  if (execution.phase === 'idle') {
    return (
      <span className={`${badgeBase} border-line bg-raised text-faint`}>
        Ready
      </span>
    )
  }

  if (execution.phase === 'running') {
    return (
      <span className={`${badgeBase} border-brand/40 bg-brand/10 text-brand`}>
        Running
      </span>
    )
  }

  if (execution.phase === 'error') {
    return (
      <span
        className={`${badgeBase} border-danger/40 bg-danger/10 text-danger`}
      >
        {execution.httpStatus ? `HTTP ${execution.httpStatus}` : 'Error'}
      </span>
    )
  }

  return (
    <span
      className={`${badgeBase} ${
        execution.result.success
          ? 'border-success/40 bg-success/10 text-success'
          : 'border-danger/40 bg-danger/10 text-danger'
      }`}
    >
      {execution.result.status}
    </span>
  )
}

function OutputBody({ execution }: OutputPanelProps) {
  if (execution.phase === 'idle') {
    return (
      <div className="flex h-full min-h-[10rem] flex-col items-center justify-center gap-2 px-6 py-8 text-center">
        <p className="text-ink text-sm font-medium">No output yet</p>
        <p className="text-faint max-w-xs text-xs leading-relaxed">
          Press Run to send the current code and standard input to the backend.
        </p>
      </div>
    )
  }

  if (execution.phase === 'running') {
    return (
      <div className="flex h-full min-h-[10rem] flex-col items-center justify-center gap-2 px-6 py-8 text-center">
        <p className="text-brand text-sm font-medium">Running program…</p>
        <p className="text-faint max-w-xs text-xs leading-relaxed">
          Waiting for the execution service to return a result.
        </p>
      </div>
    )
  }

  if (execution.phase === 'error') {
    const hint = errorHint(execution.httpStatus)

    return (
      <div className="flex flex-col gap-2 p-4">
        <p className="text-danger text-sm font-medium">
          Execution request failed
        </p>
        <p className="text-muted text-xs leading-relaxed">
          {execution.message}
        </p>
        {hint && (
          <p className="text-faint text-xs leading-relaxed">{hint}</p>
        )}
      </div>
    )
  }

  const { result } = execution
  const hasContent =
    result.output.length > 0 ||
    result.stderr.length > 0 ||
    (result.error?.length ?? 0) > 0

  return (
    <div className="flex flex-col gap-3 p-3">
      {result.output.length > 0 && (
        <OutputBlock label="stdout" text={result.output} />
      )}

      {result.stderr.length > 0 && (
        <OutputBlock label="stderr" text={result.stderr} tone="danger" />
      )}

      {result.error && result.error.length > 0 && (
        <OutputBlock label="diagnostic" text={result.error} tone="danger" />
      )}

      {!hasContent && (
        <p className="text-faint px-1 py-3 text-xs">
          {result.success
            ? 'The program finished without output.'
            : 'The program failed without producing output or a diagnostic.'}
        </p>
      )}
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
  tone?: 'default' | 'danger'
}) {
  return (
    <div>
      <p
        className={`mb-1 font-mono text-[10px] tracking-wide uppercase ${
          tone === 'danger' ? 'text-danger' : 'text-faint'
        }`}
      >
        {label}
      </p>
      <pre
        className={`border-line bg-base/60 overflow-x-auto rounded-md border p-2.5 font-mono text-[12.5px] leading-5 break-words whitespace-pre-wrap ${
          tone === 'danger' ? 'text-danger' : 'text-ink'
        }`}
      >
        {text}
      </pre>
    </div>
  )
}

function errorHint(httpStatus: number | undefined) {
  switch (httpStatus) {
    case 0:
      return 'Start the backend, then run again. The default address is http://localhost:8080.'
    case 400:
      return 'The backend rejected the request. Check the selected language and the code.'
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
