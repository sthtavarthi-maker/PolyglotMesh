import { LANGUAGES } from '../../data/languages'
import type { Program } from '../../types/program'
import { PaneHeader } from './PaneHeader'
import { Spinner } from './Spinner'

type ProgramsPhase = 'loading' | 'ready' | 'error'

type SavedProgramsPanelProps = {
  programs: Program[]
  phase: ProgramsPhase
  error: string | null
  activeProgramId: string | null
  duplicatingId: string | null
  onRetry: () => void
  onOpen: (program: Program) => void
  onEdit: (program: Program) => void
  onDelete: (program: Program) => void
  onDuplicate: (program: Program) => void
}

const smallButton =
  'inline-flex items-center gap-1 rounded-md border border-line bg-raised px-2 py-0.5 text-[11px] font-medium text-muted transition-colors hover:bg-surface hover:text-ink focus-visible:outline-brand disabled:cursor-not-allowed disabled:opacity-55'

const dangerButton =
  'inline-flex items-center gap-1 rounded-md border border-danger/40 bg-danger/10 px-2 py-0.5 text-[11px] font-medium text-danger transition-colors hover:bg-danger/20 focus-visible:outline-brand disabled:cursor-not-allowed disabled:opacity-55'

/**
 * The signed-in account's saved programs.
 *
 * Opening a program only loads it into the editor; it never executes it.
 * Deletion and metadata edits are handled by dialogs in the workspace.
 */
export function SavedProgramsPanel({
  programs,
  phase,
  error,
  activeProgramId,
  duplicatingId,
  onRetry,
  onOpen,
  onEdit,
  onDelete,
  onDuplicate,
}: SavedProgramsPanelProps) {
  return (
    <section className="border-line bg-surface rounded-panel flex max-h-80 min-h-[12rem] min-w-0 shrink-0 flex-col overflow-hidden border">
      <PaneHeader
        title="Saved programs"
        aside={
          <span className="text-faint text-[11px]">
            {phase === 'ready'
              ? `${programs.length} saved`
              : phase === 'loading'
                ? 'Loading…'
                : 'Unavailable'}
          </span>
        }
      />

      <div className="min-h-0 flex-1 overflow-auto">
        {phase === 'loading' && (
          <div
            role="status"
            className="text-muted flex h-full min-h-[9rem] items-center justify-center gap-2 px-4 py-6 text-xs"
          >
            <Spinner className="text-brand size-4" />
            Loading saved programs…
          </div>
        )}

        {phase === 'error' && (
          <div
            role="alert"
            className="flex h-full min-h-[9rem] flex-col items-center justify-center gap-2 px-5 py-6 text-center"
          >
            <p className="text-ink text-sm font-medium">
              Saved programs could not be loaded
            </p>
            <p className="text-danger max-w-xs text-xs leading-relaxed">
              {error ?? 'Please try again.'}
            </p>
            <button type="button" onClick={onRetry} className={smallButton}>
              Try again
            </button>
          </div>
        )}

        {phase === 'ready' && programs.length === 0 && <EmptyPrograms />}

        {phase === 'ready' && programs.length > 0 && (
          <ul className="divide-line/70 divide-y">
            {programs.map((program) => (
              <ProgramRow
                key={program.id}
                program={program}
                isActive={activeProgramId === program.id}
                isDuplicating={duplicatingId === program.id}
                onOpen={onOpen}
                onEdit={onEdit}
                onDelete={onDelete}
                onDuplicate={onDuplicate}
              />
            ))}
          </ul>
        )}
      </div>

      <p className="border-line/70 text-faint border-t px-3 py-1.5 text-[10px]">
        Stored in your account · private to you
      </p>
    </section>
  )
}

function ProgramRow({
  program,
  isActive,
  isDuplicating,
  onOpen,
  onEdit,
  onDelete,
  onDuplicate,
}: {
  program: Program
  isActive: boolean
  isDuplicating: boolean
  onOpen: (program: Program) => void
  onEdit: (program: Program) => void
  onDelete: (program: Program) => void
  onDuplicate: (program: Program) => void
}) {
  const language =
    LANGUAGES.find((candidate) => candidate.id === program.language)?.name ??
    program.language

  return (
    <li className="px-3 py-2.5" aria-busy={isDuplicating}>
      <div className="flex items-start justify-between gap-2">
        <h3 className="text-ink min-w-0 text-sm font-medium break-words">
          {program.title}
        </h3>
        {isActive && (
          <span className="border-brand/40 bg-brand/10 text-brand shrink-0 rounded-md border px-1.5 py-0.5 text-[10px] font-medium">
            In editor
          </span>
        )}
      </div>

      <p className="text-faint mt-0.5 flex flex-wrap items-center gap-1.5 text-[11px]">
        <span className="text-muted font-medium">{language}</span>
        <span aria-hidden="true">·</span>
        <time dateTime={program.updatedAt} title={program.updatedAt}>
          Updated {formatUpdatedAt(program.updatedAt)}
        </time>
      </p>

      <p className="text-muted mt-1 line-clamp-2 text-xs leading-relaxed break-words">
        {program.description || 'No description'}
      </p>

      <div className="mt-2 flex flex-wrap items-center gap-1.5">
        <button
          type="button"
          onClick={() => onOpen(program)}
          disabled={isDuplicating}
          title={`Open "${program.title}" in the editor`}
          className={smallButton}
        >
          Open
        </button>
        <button
          type="button"
          onClick={() => onEdit(program)}
          disabled={isDuplicating}
          title={`Edit details for "${program.title}"`}
          className={smallButton}
        >
          Edit
        </button>
        <button
          type="button"
          onClick={() => onDuplicate(program)}
          disabled={isDuplicating}
          title={`Duplicate "${program.title}"`}
          className={smallButton}
        >
          {isDuplicating && <Spinner className="size-3" />}
          {isDuplicating ? 'Duplicating…' : 'Duplicate'}
        </button>
        <button
          type="button"
          onClick={() => onDelete(program)}
          disabled={isDuplicating}
          title={`Delete "${program.title}"`}
          className={dangerButton}
        >
          Delete
        </button>
      </div>
    </li>
  )
}

function EmptyPrograms() {
  return (
    <div className="flex h-full min-h-[9rem] flex-col items-center justify-center gap-2 px-6 py-6 text-center">
      <span className="border-line bg-raised text-faint flex size-9 items-center justify-center rounded-full border">
        <svg
          viewBox="0 0 24 24"
          className="size-4"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M6 4h9l3 3v13H6V4Z"
            stroke="currentColor"
            strokeWidth="1.6"
            strokeLinejoin="round"
          />
          <path
            d="M9 11h6M9 14.5h6"
            stroke="currentColor"
            strokeWidth="1.6"
            strokeLinecap="round"
          />
        </svg>
      </span>
      <p className="text-ink text-sm font-medium">No saved programs</p>
      <p className="text-faint max-w-xs text-xs leading-relaxed">
        You haven't saved any programs yet. Start coding and save your first
        program.
      </p>
    </div>
  )
}

function formatUpdatedAt(value: string): string {
  const timestamp = Date.parse(value)
  if (!Number.isFinite(timestamp)) {
    return 'Unknown date'
  }
  return new Date(timestamp).toLocaleString(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}
