/**
 * Client-side mirror of the backend's account rules.
 *
 * These checks only spare the user a round trip; the backend re-validates every
 * field. Messages are written for people, not copied from constraint names.
 */

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const MAX_EMAIL_CHARS = 254
const MIN_PASSWORD_CHARS = 8
const MAX_PASSWORD_CHARS = 72
/** BCrypt reads at most 72 bytes of password. */
const MAX_PASSWORD_BYTES = 72

export type LoginFieldErrors = {
  email?: string
  password?: string
}

export type RegistrationFieldErrors = {
  email?: string
  password?: string
  confirmPassword?: string
}

function passwordByteLength(password: string): number {
  return new TextEncoder().encode(password).length
}

/** @returns a message when the address is unusable, otherwise null */
export function validateEmail(email: string): string | null {
  const trimmed = email.trim()
  if (trimmed.length === 0) {
    return 'Enter your email address.'
  }
  if (trimmed.length > MAX_EMAIL_CHARS) {
    return `Email address must be at most ${MAX_EMAIL_CHARS} characters.`
  }
  if (!EMAIL_PATTERN.test(trimmed)) {
    return 'Enter a valid email address.'
  }
  return null
}

/** @returns a message when the new password breaks the policy, otherwise null */
export function validateRegistrationPassword(password: string): string | null {
  if (password.length === 0) {
    return 'Enter a password.'
  }
  if (password.length < MIN_PASSWORD_CHARS) {
    return `Password must be at least ${MIN_PASSWORD_CHARS} characters.`
  }
  if (password.length > MAX_PASSWORD_CHARS) {
    return `Password must be at most ${MAX_PASSWORD_CHARS} characters.`
  }
  if (passwordByteLength(password) > MAX_PASSWORD_BYTES) {
    return `Password must be at most ${MAX_PASSWORD_BYTES} bytes.`
  }
  if (!/[A-Za-z]/.test(password) || !/[0-9]/.test(password)) {
    return 'Password must include at least one letter and one digit.'
  }
  return null
}

export function validatePasswordConfirmation(
  password: string,
  confirmPassword: string,
): string | null {
  if (confirmPassword.length === 0) {
    return 'Re-enter your password to confirm it.'
  }
  if (confirmPassword !== password) {
    return 'Passwords do not match.'
  }
  return null
}

export function validateLoginForm(input: {
  email: string
  password: string
}): LoginFieldErrors {
  const errors: LoginFieldErrors = {}
  const email = validateEmail(input.email)
  if (email) {
    errors.email = email
  }
  if (input.password.length === 0) {
    errors.password = 'Enter your password.'
  }
  return errors
}

export function validateRegistrationForm(input: {
  email: string
  password: string
  confirmPassword: string
}): RegistrationFieldErrors {
  const errors: RegistrationFieldErrors = {}
  const email = validateEmail(input.email)
  if (email) {
    errors.email = email
  }
  const password = validateRegistrationPassword(input.password)
  if (password) {
    errors.password = password
  }
  const confirmation = validatePasswordConfirmation(
    input.password,
    input.confirmPassword,
  )
  if (confirmation) {
    errors.confirmPassword = confirmation
  }
  return errors
}

export function hasFieldErrors(errors: Record<string, string | undefined>): boolean {
  return Object.values(errors).some((message) => message !== undefined)
}
