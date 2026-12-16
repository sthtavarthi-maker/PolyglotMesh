import { useState } from 'react'
import { Link, NavLink, useNavigate } from 'react-router-dom'
import { useAuth } from '../../context/authContext'
import { BrandMark } from '../BrandMark'
import { Container } from './Container'

const NAV_ITEMS = [
  { to: '/', label: 'Home', end: true },
  { to: '/workspace', label: 'Workspace', end: false },
]

export function SiteHeader() {
  const { status, user, signOut } = useAuth()
  const navigate = useNavigate()
  const [signingOut, setSigningOut] = useState(false)
  const [signOutFailed, setSignOutFailed] = useState(false)

  async function handleSignOut() {
    if (signingOut) {
      return
    }
    setSigningOut(true)
    setSignOutFailed(false)
    try {
      await signOut()
      navigate('/')
    } catch {
      setSignOutFailed(true)
    } finally {
      setSigningOut(false)
    }
  }

  return (
    <header className="bg-base/85 border-line/80 sticky top-0 z-40 border-b backdrop-blur">
      <Container className="flex h-16 items-center justify-between gap-4">
        <Link
          to="/"
          className="text-ink flex items-center gap-2.5 rounded-lg text-[0.95rem] font-semibold tracking-tight"
        >
          <BrandMark className="size-8" />
          <span>PolyglotMesh</span>
        </Link>

        <div className="flex items-center gap-2 sm:gap-3">
          <nav aria-label="Primary" className="flex items-center gap-1">
            {NAV_ITEMS.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                className={({ isActive }) =>
                  [
                    'rounded-lg px-3 py-1.5 text-sm transition-colors',
                    // The brand mark already links home; save header width on tiny screens.
                    item.to === '/' ? 'hidden sm:inline-block' : '',
                    isActive
                      ? 'bg-raised text-ink'
                      : 'text-muted hover:text-ink hover:bg-raised/60',
                  ].join(' ')
                }
              >
                {item.label}
              </NavLink>
            ))}
          </nav>

          {(status === 'authenticated' && user) || status === 'anonymous' ? (
            <div className="border-line flex items-center gap-2 border-l pl-2 sm:pl-3">
              {status === 'authenticated' && user ? (
                <>
                  <span
                    className="text-muted hidden max-w-40 truncate text-xs sm:inline"
                    title={user.email}
                  >
                    {user.email}
                  </span>
                  <button
                    type="button"
                    onClick={() => void handleSignOut()}
                    disabled={signingOut}
                    className="border-line bg-surface hover:border-brand/60 hover:text-ink text-muted rounded-lg border px-3 py-1.5 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-60"
                  >
                    {signingOut ? 'Signing out...' : 'Sign out'}
                  </button>
                </>
              ) : (
                <Link
                  to="/login"
                  className="border-line bg-surface hover:border-brand/60 hover:text-ink text-muted rounded-lg border px-3 py-1.5 text-sm font-medium transition-colors"
                >
                  Sign in
                </Link>
              )}
              {signOutFailed && (
                <span role="alert" className="text-danger text-xs">
                  Sign out failed.
                </span>
              )}
            </div>
          ) : null}
        </div>
      </Container>
    </header>
  )
}
