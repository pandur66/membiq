import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { apiFetch, setUnauthorizedHandler } from '../../lib/api'
import type { Session } from '../../lib/types'

const ANONYMOUS: Session = {
  authenticated: false,
  displayName: null,
  email: null,
  role: null,
  organizationName: null,
  mfa: null,
}

type AuthContextValue = {
  loading: boolean
  session: Session
  refresh: () => Promise<Session>
  login: (email: string, password: string) => Promise<Session>
  challenge: (code: string) => Promise<Session>
  logout: () => Promise<void>
  setSession: (session: Session) => void
}

const AuthContext = createContext<AuthContextValue | undefined>(undefined)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [loading, setLoading] = useState(true)
  const [session, setSession] = useState<Session>(ANONYMOUS)

  const refresh = useCallback(async () => {
    try {
      const next = await apiFetch<Session>('/api/v1/auth/session')
      setSession(next)
      return next
    } catch {
      setSession(ANONYMOUS)
      return ANONYMOUS
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void refresh()
    setUnauthorizedHandler(() => void refresh())
    return () => setUnauthorizedHandler(undefined)
  }, [refresh])

  const value = useMemo<AuthContextValue>(
    () => ({
      loading,
      session,
      refresh,
      setSession,
      login: async (email, password) => {
        const next = await apiFetch<Session>('/api/v1/auth/login', { method: 'POST', json: { email, password } })
        setSession(next)
        return next
      },
      challenge: async (code) => {
        const next = await apiFetch<Session>('/api/v1/auth/mfa/challenge', { method: 'POST', json: { code } })
        setSession(next)
        return next
      },
      logout: async () => {
        try {
          await apiFetch<void>('/api/v1/auth/logout', { method: 'POST' })
        } finally {
          setSession(ANONYMOUS)
        }
      },
    }),
    [loading, session, refresh],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth must be used inside AuthProvider')
  return context
}

/** Where a session has to go next: the SPA never decides access, it only follows the server's state. */
export function routeForSession(session: Session): string {
  if (!session.authenticated) return '/login'
  if (session.mfa === 'ENROLMENT_REQUIRED') return '/mfa/enrol'
  if (session.mfa === 'CHALLENGE_REQUIRED') return '/mfa'
  return '/members'
}
