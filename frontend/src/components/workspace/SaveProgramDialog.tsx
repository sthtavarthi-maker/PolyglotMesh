import { useEffect, useId, useState } from 'react'
import type { FormEvent } from 'react'
import {
  PROGRAM_DESCRIPTION_MAX_LENGTH,
  PROGRAM_TITLE_MAX_LENGTH,
} from '../../types/program'
import { Spinner } from './Spinner'

type SaveProgramDialogProps = {
  mode: 'create' | 'edit'
  initialTitle: string
  initialDescription: string
  languageName: string
  sourceCode: string
  isSubmitting: boolean
  error: string | null
  onCancel: () => void
  onSubmit: (values: { title: string; description: string }) => void
}

/**
 * Save Program dialog for both new programs and metadata edits.
 *
 * The language and editor content shown here are the values that will be sent
 * to the backend; saving never executes the code.
 */
export function SaveProgramDialog({
  mode,
  initialTitle,
  initialDescription,
  languageName,
  sourceCode,
  isSubmitting,
  error,
  onCancel,
  onSubmit,
}: SaveProgramDialogProps) {
  const titleId = useId()
  const descriptionId = useId()
  const titleErrorId = useId()
  const descriptionErrorId = useId()
  const summaryId = useId()

  const [title, setTitle] = useState(initialTitle)
  const [description, setDescription] = useState(initialDescription)
  const [titleError, setTitleError] = useState<string | null>(null)
  const [descriptionError, setDescriptionError] = useState<string | null>(null)

  useEffect(() => {
    function handleKeyDown(event: KeyboardEvent) {
      if (event.key === 'Escape' && !isSubmitting) {
        event.preventDefault()
        onCancel()
      }
    }
    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [isSubmitting, onCancel])

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (isSubmitting) {
      return
    }

    const trimmedTitle = title.trim()
    const trimmedDescription = description.trim()
    let nextTitleError: string | null = null
    let nextDescriptionError: string | null = null

    if (!trimmedTitle) {
      nextTitleError = 'Enter a program title.'
    } else if (trimmedTitle.length > PROGRAM_TITLE_MAX_LENGTH) {
      nextTitleError = `Use at most ${PROGRAM_TITLE_MAX_LENGTH} characters.`
    }

    if (trimmedDescription.length > PROGRAM_DESCRIPTION_MAX_LENGTH) {
      nextDescriptionError = `Use at most ${PROGRAM_DESCRIPTION_MAX_LENGTH} characters.`
    }

    setTitleError(nextTitleError)
    setDescriptionError(nextDescriptionError)
    if (nextTitleError || nextDescriptionError) {
      return
    }

    onSubmit({ title: trimmedTitle, description: trimmedDescription })
  }

  const actionLabel = mode === 'create' ? 'Save program' : 'Save changes'
  const lines = lineCount(sourceCode)

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center overflow-y-auto bg-black/70 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !isSubmitting) {
          onCancel()
        }
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={summaryId}
        className="border-line bg-surface rounded-panel w-full max-w-lg border p-5 shadow-2xl"
      >
        <h2 id={titleId} className="text-ink text-lg font-semibold">
          {mode === 'create' ? 'Save program' : 'Edit program details'}
        </h2>
        <p className="text-faint mt-1 text-xs leading-relaxed">
          {mode === 'create'
            ? 'Name this program and save the current editor content to your account.'
            : 'Update the title and description. The program keeps its existing record.'}
        </p>

        <form onSubmit={handleSubmit} noValidate className="mt-4 space-y-4">
          <div>
            <label
              htmlFor={titleId + '-input'}
              className="text-muted mb-1.5 block text-xs font-medium"
            >
              Program title
            </label>
            <input
              id={titleId + '-input'}
              type="text"
              name="title"
              autoFocus
              value={title}
              disabled={isSubmitting}
              maxLength={PROGRAM_TITLE_MAX_LENGTH}
              placeholder="e.g. Hello World"
              aria-invalid={titleError ? true : undefined}
              aria-describedby={titleError ? titleErrorId : undefined}
              onChange={(event) => {
                setTitle(event.target.value)
                setTitleError(null)
              }}
              className="border-line bg-raised text-ink placeholder:text-faint focus-visible:outline-brand w-full rounded-lg border px-3 py-2 text-sm disabled:opacity-60"
            />
            {titleError && (
              <p id={titleErrorId} className="text-danger mt-1 text-xs">
                {titleError}
              </p>
            )}
          </div>

          <div>
            <label
              htmlFor={descriptionId + '-input'}
              className="text-muted mb-1.5 block text-xs font-medium"
            >
              Description (optional)
            </label>
            <textarea
              id={descriptionId + '-input'}
              name="description"
              rows={3}
              value={description}
              disabled={isSubmitting}
              maxLength={PROGRAM_DESCRIPTION_MAX_LENGTH}
              placeholder="What does this program do?"
              aria-invalid={descriptionError ? true : undefined}
              aria-describedby={
                descriptionError ? descriptionErrorId : undefined
              }
              onChange={(event) => {
                setDescription(event.target.value)
                setDescriptionError(null)
              }}
              className="border-line bg-raised text-ink placeholder:text-faint focus-visible:outline-brand w-full resize-y rounded-lg border px-3 py-2 text-sm disabled:opacity-60"
            />
            {descriptionError && (
              <p id={descriptionErrorId} className="text-danger mt-1 text-xs">
                {descriptionError}
              </p>
            )}
          </div>

          <div
            id={summaryId}
            className="border-line bg-raised/60 grid gap-2 rounded-lg border px-3 py-2.5 text-xs sm:grid-cols-2"
          >
            <div>
              <span className="text-faint block">Language</span>
              <span className="text-ink mt-0.5 block font-medium">
                {languageName}
              </span>
            </div>
            <div>
              <span className="text-faint block">Editor content</span>
              <span className="text-ink mt-0.5 block font-medium">
                {lines} {lines === 1 ? 'line' : 'lines'} ·{' '}
                {sourceCode.length.toLocaleString()} characters
              </span>
            </div>
          </div>

          {error && (
            <div
              role="alert"
              className="border-danger/40 bg-danger/10 text-danger rounded-lg border px-3 py-2 text-xs leading-relaxed"
            >
              {error}
            </div>
          )}

          <div className="flex flex-wrap justify-end gap-2 pt-1">
            <button
              type="button"
              onClick={onCancel}
              disabled={isSubmitting}
              className="border-line bg-raised text-muted hover:bg-surface hover:text-ink focus-visible:outline-brand inline-flex items-center rounded-lg border px-3 py-1.5 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-55"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={isSubmitting}
              aria-busy={isSubmitting}
              className="border-brand-strong bg-brand-strong hover:border-brand-deep hover:bg-brand-deep inline-flex items-center gap-1.5 rounded-lg border px-4 py-1.5 text-sm font-medium text-white disabled:cursor-not-allowed disabled:opacity-60"
            >
              {isSubmitting && <Spinner className="size-4" />}
              {isSubmitting ? 'Saving…' : actionLabel}
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}

function lineCount(sourceCode: string): number {
  return sourceCode.replace(/\n$/, '').split('\n').length
}
