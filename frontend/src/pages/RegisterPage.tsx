import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { AuthCard } from '../components/auth/AuthCard'
import { AuthField } from '../components/auth/AuthField'
import { Container } from '../components/layout/Container'
import { Spinner } from '../components/workspace/Spinner'
import { useAuth } from '../context/authContext'
import { useDocumentTitle } from '../hooks/useDocumentTitle'
import { redirectDestination } from '../lib/authRedirect'
import {
  hasFieldErrors,
  validateRegistrationForm,
} from '../lib/authValidation'
import type { RegistrationFieldErrors } from '../lib/authValidation'
import { AuthApiError } from '../services/authApi'

export function RegisterPage() {
  useDocumentTitle('Create account')

  const { status, register } = useAuth()
  const location = useLocation()
  const destination = redirectDestination(location.state)

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [fieldErrors, setFieldErrors] = useState<RegistrationFieldErrors>({})
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  if (status === 'loading') {
    return (
      <Container className="py-16">
        <div
          role="status"
          className="text-muted mx-auto flex max-w-md items-center justify-center gap-2 text-sm"
        >
          <Spinner className="text-brand size-4" />
          Checking your session...
        </div>
      </Container>
    )
  }

  if (status === 'authenticated') {
    return <Navigate to={destination} replace />
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitting) {
      return
    }

    const nextErrors = validateRegistrationForm({
      email,
      password,
      confirmPassword,
    })
    setFieldErrors(nextErrors)
    setSubmitError(null)
    if (hasFieldErrors(nextErrors)) {
      return
    }

    setSubmitting(true)
    try {
      await register({ email: email.trim(), password })
    } catch (error) {
      setSubmitError(
        error instanceof AuthApiError
          ? error.message
          : 'Registration failed. Please try again.',
      )
      setSubmitting(false)
    }
  }

  return (
    <AuthCard
      title="Create your account"
      description="Register to open the compiler workspace and run code on the backend."
      footer={
        <>
          Already have an account?{' '}
          <Link
            to="/login"
            state={location.state}
            className="text-brand hover:text-ink font-medium"
          >
            Sign in
          </Link>
        </>
      }
    >
      <form onSubmit={handleSubmit} noValidate className="space-y-4">
        <AuthField
          id="register-email"
          label="Email"
          type="email"
          name="email"
          autoComplete="email"
          placeholder="you@example.com"
          value={email}
          disabled={submitting}
          error={fieldErrors.email}
          onChange={(event) => {
            setEmail(event.target.value)
            setFieldErrors((current) => ({ ...current, email: undefined }))
          }}
        />

        <AuthField
          id="register-password"
          label="Password"
          type="password"
          name="password"
          autoComplete="new-password"
          value={password}
          disabled={submitting}
          error={fieldErrors.password}
          hint="8 to 72 characters, including at least one letter and one digit."
          onChange={(event) => {
            setPassword(event.target.value)
            setFieldErrors((current) => ({ ...current, password: undefined }))
          }}
        />

        <AuthField
          id="register-confirm-password"
          label="Confirm password"
          type="password"
          name="confirmPassword"
          autoComplete="new-password"
          value={confirmPassword}
          disabled={submitting}
          error={fieldErrors.confirmPassword}
          onChange={(event) => {
            setConfirmPassword(event.target.value)
            setFieldErrors((current) => ({
              ...current,
              confirmPassword: undefined,
            }))
          }}
        />

        {submitError && (
          <div
            role="alert"
            className="border-danger/40 bg-danger/10 text-danger rounded-lg border px-3 py-2 text-sm"
          >
            {submitError}
          </div>
        )}

        <button
          type="submit"
          disabled={submitting}
          className="bg-brand-strong hover:bg-brand-deep inline-flex w-full items-center justify-center gap-2 rounded-lg px-4 py-2.5 text-sm font-medium text-white transition-colors disabled:cursor-not-allowed disabled:opacity-60"
        >
          {submitting && <Spinner className="size-4" />}
          {submitting ? 'Creating account...' : 'Create account'}
        </button>
      </form>
    </AuthCard>
  )
}
