import { getLanguage } from '../../data/languages'
import type { LanguageId } from '../../types/language'
import type { EditorTheme } from '../../types/workspace'
import { LanguageSelect } from './LanguageSelect'
import { Spinner } from './Spinner'
import { ThemeSelect } from './ThemeSelect'

type WorkspaceToolbarProps = {
  languageId: LanguageId
  onLanguageChange: (id: LanguageId) => void
  theme: EditorTheme
  onThemeChange: (theme: EditorTheme) => void
  onRun: () => void
  canRun: boolean
  /** Why Run is disabled, or null when the backend confirmed support. */
  runBlockedReason: string | null
  /** Extra explanation shown under the toolbar, or null when Run is usable. */
  runNote: string | null
  isRunning: boolean
  onSave: () => void
  onSaveChanges: () => void
  /** Title of the program currently open in the editor, or null for a new one. */
  activeProgramTitle: string | null
  isSaving: boolean
}

const NOTE_ID = 'execution-note'
const SHARE_DISABLED_REASON = 'Sharing is not implemented yet'

/*
 * Save is enabled for signed-in users: it creates a program or updates the open
 * one. Share remains disabled. Run is enabled only for languages with a real
 * runtime and while no other program is running.
 */
const secondaryButtonEnabled =
  'inline-flex items-center gap-1.5 rounded-lg border border-line bg-raised px-3 py-1.5 text-sm font-medium text-muted transition-colors hover:bg-surface hover:text-ink focus-visible:outline-brand disabled:cursor-not-allowed disabled:opacity-55'
const secondaryButtonDisabled =
  'inline-flex items-center gap-1.5 rounded-lg border border-line px-3 py-1.5 text-sm font-medium text-muted opacity-55 cursor-not-allowed'
const primaryButtonBase =
  'inline-flex items-center gap-1.5 rounded-lg border px-4 py-1.5 text-sm font-medium'
const primaryButtonEnabled =
  `${primaryButtonBase} border-brand-strong bg-brand-strong text-white hover:border-brand-deep hover:bg-brand-deep`
const primaryButtonDisabled =
  `${primaryButtonBase} border-line bg-raised text-faint cursor-not-allowed`

/**
 * Compiler navigation bar: language, theme, save and run actions.
 *
 * Run is enabled only when the backend's live capability list confirms the
 * selected language is executable. Save creates a new program; Save Changes
 * updates the program currently open in the editor. Share remains disabled.
 */
export function WorkspaceToolbar({
  languageId,
  onLanguageChange,
  theme,
  onThemeChange,
  onRun,
  canRun,
  runBlockedReason,
  runNote,
  isRunning,
  onSave,
  onSaveChanges,
  activeProgramTitle,
  isSaving,
}: WorkspaceToolbarProps) {
  const language = getLanguage(languageId)
  const runTitle =
    runBlockedReason ??
    (isRunning
      ? 'A program is already running. Wait for it to finish.'
      : 'Run this program on the backend')
  const saveTitle = activeProgramTitle
    ? `Update "${activeProgramTitle}" with the current editor content`
    : 'Save this program to your account'
  const saveAction = activeProgramTitle ? onSaveChanges : onSave

  return (
    <div className="border-line bg-surface/70 rounded-panel border">
      <div className="flex flex-wrap items-center justify-between gap-3 p-2.5">
        <div className="flex items-center gap-2">
          <LanguageSelect value={languageId} onChange={onLanguageChange} />
          <ThemeSelect value={theme} onChange={onThemeChange} />
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={saveAction}
            disabled={isSaving}
            title={saveTitle}
            aria-describedby={NOTE_ID}
            aria-busy={isSaving}
            className={secondaryButtonEnabled}
          >
            {isSaving ? (
              <Spinner className="size-4" />
            ) : (
              <svg
                viewBox="0 0 24 24"
                className="size-4"
                fill="none"
                aria-hidden="true"
              >
                <path
                  d="M12 3v11m0 0 4-4m-4 4-4-4M5 17v2a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-2"
                  stroke="currentColor"
                  strokeWidth="1.6"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                />
              </svg>
            )}
            {isSaving
              ? 'Saving…'
              : activeProgramTitle
                ? 'Save Changes'
                : 'Save'}
          </button>

          <button
            type="button"
            disabled
            title={SHARE_DISABLED_REASON}
            aria-describedby={NOTE_ID}
            className={secondaryButtonDisabled}
          >
            <svg
              viewBox="0 0 24 24"
              className="size-4"
              fill="none"
              aria-hidden="true"
            >
              <circle cx="6" cy="12" r="2.5" stroke="currentColor" strokeWidth="1.6" />
              <circle cx="18" cy="6" r="2.5" stroke="currentColor" strokeWidth="1.6" />
              <circle cx="18" cy="18" r="2.5" stroke="currentColor" strokeWidth="1.6" />
              <path
                d="m8.2 10.9 7.6-3.8M8.2 13.1l7.6 3.8"
                stroke="currentColor"
                strokeWidth="1.6"
                strokeLinecap="round"
              />
            </svg>
            Share
          </button>

          <button
            type="button"
            onClick={onRun}
            disabled={!canRun || isRunning}
            title={runTitle}
            aria-describedby={NOTE_ID}
            aria-busy={isRunning}
            className={
              canRun && !isRunning ? primaryButtonEnabled : primaryButtonDisabled
            }
          >
            {isRunning ? (
              <Spinner className="size-4" />
            ) : (
              <svg
                viewBox="0 0 24 24"
                className="size-4"
                fill="none"
                aria-hidden="true"
              >
                <path
                  d="M8 5.5v13l10-6.5-10-6.5Z"
                  stroke="currentColor"
                  strokeWidth="1.6"
                  strokeLinejoin="round"
                />
              </svg>
            )}
            {isRunning ? 'Running…' : 'Run'}
          </button>
        </div>
      </div>

      <p
        id={NOTE_ID}
        className="border-line/70 text-faint border-t px-3 py-2 text-[11px]"
      >
        {isRunning
          ? `Running ${language.name} on the backend. Run stays disabled until the result returns.`
          : activeProgramTitle
            ? `Editing "${activeProgramTitle}". Save Changes updates this saved record; Share is not implemented yet.`
            : runNote ??
              'Run sends the current code and standard input to the backend. Save stores code in your account; Share is not implemented yet.'}
      </p>
    </div>
  )
}
