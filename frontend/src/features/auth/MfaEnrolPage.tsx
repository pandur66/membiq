import QRCode from 'qrcode'
import { useEffect, useState, type FormEvent } from 'react'
import { Navigate, useNavigate } from 'react-router'
import { Alert, Button, CenteredPage, TextField } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'
import type { Session } from '../../lib/types'
import { useAuth } from './AuthContext'

type Enrolment = { secret: string; otpauthUri: string }
type Confirmed = { recoveryCodes: string[]; session: Session }

export default function MfaEnrolPage() {
  const { session, setSession } = useAuth()
  const navigate = useNavigate()
  const [enrolment, setEnrolment] = useState<Enrolment>()
  const [qr, setQr] = useState<string>()
  const [code, setCode] = useState('')
  const [codes, setCodes] = useState<string[]>()
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)
  const alreadyEnrolled = session.mfa === 'CHALLENGE_REQUIRED' || session.mfa === 'VERIFIED'

  useEffect(() => {
    if (alreadyEnrolled) return
    let cancelled = false
    apiFetch<Enrolment>('/api/v1/auth/mfa/enrolment', { method: 'POST' })
      .then(async (data) => {
        if (cancelled) return
        setEnrolment(data)
        // Generated locally (no third-party QR service): the secret never leaves the browser/server pair.
        const svg = await QRCode.toString(data.otpauthUri, { type: 'svg', margin: 1 })
        if (!cancelled) setQr(`data:image/svg+xml;utf8,${encodeURIComponent(svg)}`)
      })
      .catch((e) => !cancelled && setError(errorMessage(e)))
    return () => {
      cancelled = true
    }
  }, [alreadyEnrolled])

  if (alreadyEnrolled && !codes) return <Navigate to={session.mfa === 'VERIFIED' ? '/members' : '/mfa'} replace />

  async function confirm(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      const result = await apiFetch<Confirmed>('/api/v1/auth/mfa/enrolment/confirm', { method: 'POST', json: { code: code.trim() } })
      setCodes(result.recoveryCodes)
      setSession(result.session)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  if (codes) {
    return (
      <CenteredPage title="Guarde os códigos de recuperação">
        <Alert tone="info">
          Estes códigos só são apresentados agora. Cada um pode ser usado uma vez se perder o acesso à aplicação de
          autenticação. Guarde-os num local seguro.
        </Alert>
        <ul aria-label="Códigos de recuperação" className="grid grid-cols-2 gap-2 rounded-md border border-line bg-white p-4 font-mono text-sm">
          {codes.map((c) => (
            <li key={c}>{c}</li>
          ))}
        </ul>
        <div className="flex gap-3">
          <Button variant="secondary" onClick={() => void navigator.clipboard?.writeText(codes.join('\n'))}>
            Copiar
          </Button>
          <Button onClick={() => navigate('/members', { replace: true })}>Guardei os códigos</Button>
        </div>
      </CenteredPage>
    )
  }

  return (
    <CenteredPage title="Ativar verificação em dois passos">
      <p className="text-sm text-muted">
        É necessário ativar a verificação em dois passos para aceder à administração. Leia o código QR com uma aplicação
        de autenticação (por exemplo, Google Authenticator, Microsoft Authenticator ou 1Password).
      </p>
      {error && <Alert>{error}</Alert>}
      {qr && <img src={qr} alt="Código QR para configurar a aplicação de autenticação" className="mx-auto h-48 w-48 rounded-md border border-line bg-white p-2" />}
      {enrolment && (
        <details className="text-sm">
          <summary className="cursor-pointer text-accent">Não consegue ler o código? Introduza a chave manualmente</summary>
          <p className="mt-2 break-all rounded-md bg-white p-3 font-mono" aria-label="Chave de configuração">{enrolment.secret}</p>
        </details>
      )}
      <form onSubmit={confirm} className="space-y-4" noValidate>
        <TextField label="Código de 6 dígitos" inputMode="numeric" autoComplete="one-time-code" required value={code} onChange={(e) => setCode(e.target.value)} />
        <Button type="submit" disabled={busy || !enrolment || code.trim().length !== 6} className="w-full">
          {busy ? 'A confirmar…' : 'Confirmar e ativar'}
        </Button>
      </form>
    </CenteredPage>
  )
}
