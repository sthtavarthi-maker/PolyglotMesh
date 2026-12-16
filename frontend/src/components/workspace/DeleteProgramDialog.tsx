import { useEffect, useId } from 'react'
import { Spinner } from './Spinner'

type DeleteProgramDialogProps = {
  programTitle: string
  isDeleting: boolean
  error: string | null
  onCancel: () => void
  onConfirm: () => void
}

/** Confirmation dialog that names the program before deleting it. */
export function DeleteProgramDialog({
  programTitle,
  isDeleting,
  error,
  onCancel,
  onConfirm,
}: DeleteProgramDialogProps) {
  const titleId = useId()
  const messageId = useId()

  useEffect(() => {
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape' && !isDeleting) {
        event.preventDefault()
        onCancel()
      }
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [isDeleting, onCancel])

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center overflow-y-auto bg-black/70 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !isDeleting) {
          onCancel()
        }
      }}
    >
      <div
        role="alertdialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={messageId}
        className="border-line bg-surface rounded-panel w-full max-w-md border p-5 shadow-2xl"
      >
        <h2 id={titleId} className="text-ink text-lg font-semibold">
          Delete program?
        </h2>
        <p
          id={messageId}
          className="text-muted mt-2 text-sm leading-relaxed break-words"
        >
          {`Delete "${programTitle}"? This action cannot be undone.`}
        </p>

        {error && (
          <div
            role="alert"
            className="border-danger/40 bg-danger/10 text-danger mt-3 rounded-lg border px-3 py-2 text-xs leading-relaxed"
          >
            {error}
          </div>
        )}

        <div className="mt-5 flex flex-wrap justify-end gap-2">
          <button
            type="button"
            autoFocus
            onClick={onCancel}
            disabled={isDeleting}
            className="border-line bg-raised text-muted hover:bg-surface hover:text-ink focus-visible:outline-brand inline-flex items-center rounded-lg border px-3 py-1.5 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-55"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={onConfirm}
            disabled={isDeleting}
            aria-busy={isDeleting}
            className="border-danger/60 bg-danger/15 text-danger hover:bg-danger/25 inline-flex items-center gap-1.5 rounded-lg border px-4 py-1.5 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60"
          >
            {isDeleting && <Spinner className="size-4" />}
            {isDeleting ? 'Deleting…' : 'Delete program'}
          </button>
        </div>
      </div>
    </div>
  )
}
