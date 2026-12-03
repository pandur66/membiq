import { useEffect, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { Alert, Button, CenteredPage, TextField } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'

const MIN_LENGTH = 12

/** The token arrives in the URL fragment (never sent to servers or logs) and is removed from the address bar at once. */
function takeTokenFromHash(): string | undefined {
  const match = /token=([A-Za-z0-9_-]+)/.exec(window.location.hash)
  if (match) window.history.replaceState(null, '', window.location.pathname + window.location.search)
  return match?.[1]
}

export default function ResetPasswordPage() {
  const [token] = useState(takeTokenFromHash)
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [done, setDone] = useState(false)
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    document.title = 'Definir palavra-passe — Membiq'
  }, [])

  const mismatch = confirmation.length > 0 && confirmation !== password
  const tooShort = password.length > 0 && password.length < MIN_LENGTH

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!token) return
    setBusy(true)
    setError(undefined)
    try {
      await apiFetch<void>('/api/v1/auth/password/reset', { method: 'POST', json: { token, newPassword: password } })
      setDone(true)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  if (!token && !done) {
    return (
      <CenteredPage title="Definir palavra-passe">
        <Alert>A ligação é inválida ou está incompleta. Peça uma nova ligação.</Alert>
        <Link to="/forgot-password" className="text-sm text-accent underline">Pedir nova ligação</Link>
      </CenteredPage>
    )
  }

  return (
    <CenteredPage title="Definir palavra-passe">
      {done ? (
        <>
          <Alert tone="success">Palavra-passe definida. Já pode iniciar sessão.</Alert>
          <Link to="/login" className="text-sm text-accent underline">Iniciar sessão</Link>
        </>
      ) : (
        <form onSubmit={submit} className="space-y-4" noValidate>
          {error && <Alert>{error}</Alert>}
          <TextField
            label="Nova palavra-passe"
            type="password"
            autoComplete="new-password"
            required
            hint={`Pelo menos ${MIN_LENGTH} caracteres.`}
            error={tooShort ? `Use pelo menos ${MIN_LENGTH} caracteres.` : undefined}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <TextField
            label="Confirmar palavra-passe"
            type="password"
            autoComplete="new-password"
            required
            error={mismatch ? 'As palavras-passe não coincidem.' : undefined}
            value={confirmation}
            onChange={(e) => setConfirmation(e.target.value)}
          />
          <Button type="submit" disabled={busy || password.length < MIN_LENGTH || password !== confirmation} className="w-full">
            {busy ? 'A guardar…' : 'Guardar palavra-passe'}
          </Button>
        </form>
      )}
    </CenteredPage>
  )
}
