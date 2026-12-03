import { useState, type FormEvent } from 'react'
import { Navigate, useNavigate } from 'react-router'
import { Alert, Button, CenteredPage, TextField } from '../../components/ui'
import { errorMessage } from '../../lib/api'
import { routeForSession, useAuth } from './AuthContext'

export default function MfaChallengePage() {
  const { session, challenge, logout } = useAuth()
  const navigate = useNavigate()
  const [code, setCode] = useState('')
  const [recovery, setRecovery] = useState(false)
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  if (session.mfa === 'ENROLMENT_REQUIRED') return <Navigate to="/mfa/enrol" replace />
  if (session.mfa === 'VERIFIED' || session.mfa === 'NOT_REQUIRED') return <Navigate to="/members" replace />

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      const next = await challenge(code.trim())
      navigate(routeForSession(next), { replace: true })
    } catch (e) {
      setError(errorMessage(e))
      setCode('')
    } finally {
      setBusy(false)
    }
  }

  return (
    <CenteredPage title="Verificação em dois passos">
      <form onSubmit={submit} className="space-y-4" noValidate>
        <p className="text-sm text-muted">
          {recovery
            ? 'Introduza um dos seus códigos de recuperação. Cada código só pode ser usado uma vez.'
            : 'Introduza o código de 6 dígitos da sua aplicação de autenticação.'}
        </p>
        {error && <Alert>{error}</Alert>}
        <TextField
          label={recovery ? 'Código de recuperação' : 'Código de verificação'}
          inputMode={recovery ? 'text' : 'numeric'}
          autoComplete="one-time-code"
          autoFocus
          required
          value={code}
          onChange={(e) => setCode(e.target.value)}
        />
        <Button type="submit" disabled={busy || !code} className="w-full">
          {busy ? 'A verificar…' : 'Verificar'}
        </Button>
      </form>
      <div className="flex flex-wrap gap-4 text-sm">
        <button type="button" className="text-accent underline" onClick={() => { setRecovery(!recovery); setCode(''); setError(undefined) }}>
          {recovery ? 'Usar o código da aplicação' : 'Usar um código de recuperação'}
        </button>
        <button type="button" className="text-muted underline" onClick={() => void logout().then(() => navigate('/login'))}>
          Terminar sessão
        </button>
      </div>
    </CenteredPage>
  )
}
