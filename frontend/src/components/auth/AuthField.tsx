import type { InputHTMLAttributes } from 'react'

type AuthFieldProps = {
  id: string
  label: string
  error?: string
  hint?: string
} & Omit<InputHTMLAttributes<HTMLInputElement>, 'id'>

/**
 * Labelled text input with optional hint and error text. Error and hint ids
 * are wired through aria-describedby so screen readers announce them with the
 * field, and errors are marked with aria-invalid.
 */
export function AuthField({
  id,
  label,
  error,
  hint,
  ...inputProps
}: AuthFieldProps) {
  const errorId = `${id}-error`
  const hintId = `${id}-hint`
  const showHint = Boolean(hint) && !error
  const describedBy = [error ? errorId : null, showHint ? hintId : null]
    .filter(Boolean)
    .join(' ')

  return (
    <div>
      <label htmlFor={id} className="text-ink mb-1.5 block text-sm font-medium">
        {label}
      </label>
      <input
        id={id}
        {...inputProps}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy || undefined}
        className={[
          'bg-base/60 text-ink placeholder:text-faint w-full rounded-lg border px-3 py-2 text-sm transition-colors focus:border-brand',
          error ? 'border-danger/70' : 'border-line',
        ].join(' ')}
      />
      {showHint && (
        <p id={hintId} className="text-faint mt-1.5 text-xs leading-relaxed">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId} role="alert" className="text-danger mt-1.5 text-xs">
          {error}
        </p>
      )}
    </div>
  )
}
