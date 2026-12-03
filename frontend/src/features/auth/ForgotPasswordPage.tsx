import { useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { Alert, Button, CenteredPage, TextField } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [sent, setSent] = useState(false)
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      await apiFetch<void>('/api/v1/auth/password/forgot', { method: 'POST', json: { email: email.trim() } })
      setSent(true)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <CenteredPage title="Repor a palavra-passe">
      {sent ? (
        // Same message whether or not the account exists: no account enumeration.
        <Alert tone="success">Se existir uma conta com este email, enviámos uma ligação para repor a palavra-passe.</Alert>
      ) : (
        <form onSubmit={submit} className="space-y-4" noValidate>
          {error && <Alert>{error}</Alert>}
          <TextField label="Email" type="email" autoComplete="username" required value={email} onChange={(e) => setEmail(e.target.value)} />
          <Button type="submit" disabled={busy || !email} className="w-full">
            {busy ? 'A enviar…' : 'Enviar ligação'}
          </Button>
        </form>
      )}
      <Link to="/login" className="text-sm text-accent underline">
        Voltar ao início de sessão
      </Link>
    </CenteredPage>
  )
}
