import { useState, type FormEvent } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { Alert, Button, CenteredPage, TextField } from '../../components/ui'
import { ApiError, errorMessage } from '../../lib/api'
import { routeForSession, useAuth } from './AuthContext'

export default function LoginPage() {
  const { loading, session, login } = useAuth()
  const navigate = useNavigate()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  if (!loading && session.authenticated) return <Navigate to={routeForSession(session)} replace />

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      const next = await login(email.trim(), password)
      navigate(routeForSession(next), { replace: true })
    } catch (e) {
      setError(
        e instanceof ApiError && e.code === 'RATE_LIMITED' && e.retryAfterSeconds
          ? `Demasiadas tentativas. Tente novamente dentro de ${e.retryAfterSeconds} segundos.`
          : errorMessage(e),
      )
    } finally {
      setBusy(false)
    }
  }

  return (
    <CenteredPage title="Iniciar sessão">
      <form onSubmit={submit} className="space-y-4" noValidate>
        {error && <Alert>{error}</Alert>}
        <TextField label="Email" type="email" autoComplete="username" required value={email} onChange={(e) => setEmail(e.target.value)} />
        <TextField label="Palavra-passe" type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />
        <Button type="submit" disabled={busy || !email || !password} className="w-full">
          {busy ? 'A iniciar sessão…' : 'Iniciar sessão'}
        </Button>
      </form>
      <Link to="/forgot-password" className="text-sm text-accent underline">
        Esqueci-me da palavra-passe
      </Link>
    </CenteredPage>
  )
}
