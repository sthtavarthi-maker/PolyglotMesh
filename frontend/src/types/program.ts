import type { LanguageId } from './language'

export const PROGRAM_TITLE_MAX_LENGTH = 120
export const PROGRAM_DESCRIPTION_MAX_LENGTH = 1000

/** A saved program returned by the backend. */
export type Program = {
  id: string
  title: string
  description: string
  sourceCode: string
  language: LanguageId
  owner: string
  createdAt: string
  updatedAt: string
}

/** Body for `POST /api/programs`. The owner is never supplied by the client. */
export type CreateProgramRequest = {
  title: string
  description?: string
  language: LanguageId
  sourceCode: string
}

/** Body for `PUT /api/programs/{id}`. */
export type UpdateProgramRequest = {
  title: string
  description?: string
  language: LanguageId
  sourceCode: string
}

/** Alias for a single-program response body. */
export type ProgramResponse = Program
