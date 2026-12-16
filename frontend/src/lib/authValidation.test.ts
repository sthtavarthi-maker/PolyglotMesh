import { describe, expect, it } from 'vitest'
import {
  hasFieldErrors,
  validateEmail,
  validateLoginForm,
  validatePasswordConfirmation,
  validateRegistrationForm,
  validateRegistrationPassword,
} from './authValidation'

describe('validateEmail', () => {
  it('requires a value', () => {
    expect(validateEmail('')).toBe('Enter your email address.')
    expect(validateEmail('   ')).toBe('Enter your email address.')
  })

  it('rejects malformed addresses', () => {
    expect(validateEmail('not-an-email')).toBe('Enter a valid email address.')
    expect(validateEmail('ada@example')).toBe('Enter a valid email address.')
    expect(validateEmail('ada @example.com')).toBe('Enter a valid email address.')
  })

  it('accepts a normal address and trims surrounding whitespace', () => {
    expect(validateEmail('ada@example.com')).toBeNull()
    expect(validateEmail('  ada@example.com  ')).toBeNull()
  })

  it('rejects addresses longer than 254 characters', () => {
    expect(validateEmail(`${'a'.repeat(250)}@example.com`)).toBe(
      'Email address must be at most 254 characters.',
    )
  })
})

describe('validateRegistrationPassword', () => {
  it('requires at least 8 characters', () => {
    expect(validateRegistrationPassword('')).toBe('Enter a password.')
    expect(validateRegistrationPassword('short1')).toBe(
      'Password must be at least 8 characters.',
    )
  })

  it('requires a letter and a digit', () => {
    expect(validateRegistrationPassword('onlyletters')).toBe(
      'Password must include at least one letter and one digit.',
    )
    expect(validateRegistrationPassword('12345678')).toBe(
      'Password must include at least one letter and one digit.',
    )
  })

  it('rejects more than 72 characters or 72 UTF-8 bytes', () => {
    expect(validateRegistrationPassword(`${'a'.repeat(72)}1`)).toBe(
      'Password must be at most 72 characters.',
    )
    // 41 characters, but 40 x 2 + 1 = 81 UTF-8 bytes.
    expect(validateRegistrationPassword(`${'é'.repeat(40)}1`)).toBe(
      'Password must be at most 72 bytes.',
    )
  })

  it('accepts a policy-compliant password', () => {
    expect(validateRegistrationPassword('Correct-Horse-9')).toBeNull()
    expect(validateRegistrationPassword('abcdefg1')).toBeNull()
  })
})

describe('validatePasswordConfirmation', () => {
  it('requires the confirmation field', () => {
    expect(validatePasswordConfirmation('Correct-Horse-9', '')).toBe(
      'Re-enter your password to confirm it.',
    )
  })

  it('requires both entries to match', () => {
    expect(validatePasswordConfirmation('Correct-Horse-9', 'Correct-Horse-8')).toBe(
      'Passwords do not match.',
    )
    expect(validatePasswordConfirmation('Correct-Horse-9', 'Correct-Horse-9')).toBeNull()
  })
})

describe('form validators', () => {
  it('collects login errors per field', () => {
    const errors = validateLoginForm({ email: '', password: '' })
    expect(errors).toEqual({
      email: 'Enter your email address.',
      password: 'Enter your password.',
    })
    expect(hasFieldErrors(errors)).toBe(true)

    expect(validateLoginForm({ email: 'ada@example.com', password: 'x' })).toEqual({})
    expect(hasFieldErrors({})).toBe(false)
  })

  it('collects registration errors per field', () => {
    const errors = validateRegistrationForm({
      email: 'ada@example.com',
      password: 'Correct-Horse-9',
      confirmPassword: 'Different-pass-1',
    })
    expect(errors).toEqual({ confirmPassword: 'Passwords do not match.' })

    expect(
      validateRegistrationForm({
        email: 'ada@example.com',
        password: 'Correct-Horse-9',
        confirmPassword: 'Correct-Horse-9',
      }),
    ).toEqual({})
  })
})
