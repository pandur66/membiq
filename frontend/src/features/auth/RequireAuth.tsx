import { Navigate, Outlet, useLocation } from 'react-router'
import { routeForSession, useAuth } from './AuthContext'

/** Guard for the admin area. Server-side authorisation is authoritative; this only follows its state. */
export function RequireAuth() {
  const { loading, session } = useAuth()
  const location = useLocation()
  if (loading) return <p className="p-6 text-muted">A carregar…</p>
  const target = routeForSession(session)
  if (target !== '/members') return <Navigate to={target} replace state={{ from: location.pathname }} />
  return <Outlet />
}

/** Guard for the MFA screens: they need a password-authenticated session, not a completed second factor. */
export function RequirePasswordSession() {
  const { loading, session } = useAuth()
  if (loading) return <p className="p-6 text-muted">A carregar…</p>
  if (!session.authenticated) return <Navigate to="/login" replace />
  return <Outlet />
}
