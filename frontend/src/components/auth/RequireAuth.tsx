import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { useAuth } from '../../context/authContext'
import { Container } from '../layout/Container'
import { Spinner } from '../workspace/Spinner'

/**
 * Route guard for pages that need an account.
 *
 * While the session cookie is being checked the visitor sees a status message
 * rather than the protected page or a premature redirect. Anonymous visitors
 * are sent to /login with the location they wanted so sign-in can return them.
 */
export function RequireAuth() {
  const { status } = useAuth()
  const location = useLocation()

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

  if (status !== 'authenticated') {
    return <Navigate to="/login" replace state={{ from: location }} />
  }

  return <Outlet />
}
