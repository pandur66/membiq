import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useParams } from 'react-router'
import { Alert, Button, TextField } from '../../components/ui'
import { ApiError, apiFetch, errorMessage } from '../../lib/api'
import type { ClaimPreview } from '../../lib/types'

type Phase = { name: 'loading' } | { name: 'ready'; preview: ClaimPreview } | { name: 'invalid' } | { name: 'error'; message: string }

// The invitation token is single use. React StrictMode runs effects twice in development, so the token read from the
// URL fragment is consumed once per page load and the promise is shared (also survives a remount).
let consumption: Promise<ClaimPreview> | undefined

function consumeOnce(): Promise<ClaimPreview> | undefined {
  if (consumption) return consumption
  const token = new URLSearchParams(window.location.hash.replace(/^#/, '')).get('token')
  // Remove the token from the address bar and history immediately.
  window.history.replaceState(null, '', window.location.pathname + window.location.search)
  if (!token) return undefined
  consumption = apiFetch<ClaimPreview>('/api/v1/public/claims/consume', { method: 'POST', json: { token } })
  return consumption
}

/** Test hook: forget the module-level state between tests. */
export function resetClaimForTests() {
  consumption = undefined
}

export default function ClaimPage() {
  const { organizationSlug = '' } = useParams()
  const [phase, setPhase] = useState<Phase>({ name: 'loading' })
  const started = useRef(false)

  useEffect(() => {
    if (started.current) return
    started.current = true
    const pending = consumeOnce()
    if (!pending) {
      // No token in the URL: a reload after consumption may still have a claim session.
      apiFetch<ClaimPreview>('/api/v1/public/claims/session')
        .then((preview) => setPhase({ name: 'ready', preview }))
        .catch(() => setPhase({ name: 'invalid' }))
      return
    }
    pending
      .then((preview) => setPhase({ name: 'ready', preview }))
      .catch((e) => setPhase(e instanceof ApiError && e.code === 'INVITATION_INVALID' ? { name: 'invalid' } : { name: 'error', message: errorMessage(e) }))
  }, [])

  return (
    <main className="mx-auto flex min-h-screen max-w-md flex-col justify-center gap-6 p-6">
      <p className="font-display text-lg font-semibold text-accent">Membiq</p>
      {phase.name === 'loading' && <p className="text-muted">A validar o convite…</p>}
      {phase.name === 'error' && <Alert>{phase.message}</Alert>}
      {phase.name === 'ready' && <Preview preview={phase.preview} />}
      {phase.name === 'invalid' && <RequestLink organizationSlug={organizationSlug} />}
    </main>
  )
}

function Preview({ preview }: { preview: ClaimPreview }) {
  const validUntil = preview.validUntil ? new Intl.DateTimeFormat('pt-PT').format(new Date(`${preview.validUntil}T00:00:00`)) : null
  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-semibold">O seu cartão de associado</h1>
      <div className="rounded-xl p-6 text-white" style={{ backgroundColor: preview.primaryColor }}>
        <p className="text-sm opacity-90">{preview.organizationName}</p>
        <p className="mt-4 text-xl font-semibold">{preview.memberDisplayName}</p>
        <p className="mt-1 font-mono text-sm">Nº {preview.membershipNumberMasked}</p>
        {validUntil && <p className="mt-1 text-sm">Válido até {validUntil}</p>}
      </div>
      <Alert tone="info">Brevemente poderá adicionar o cartão à Apple Wallet ou ao Google Wallet.</Alert>
    </section>
  )
}

function RequestLink({ organizationSlug }: { organizationSlug: string }) {
  const [membershipNumber, setNumber] = useState('')
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [error, setError] = useState<string>()

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      await apiFetch<void>('/api/v1/public/claims/request-link', {
        method: 'POST',
        json: { organizationSlug, membershipNumber: membershipNumber.trim(), email: email.trim() },
      })
      setDone(true)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-semibold">Esta ligação já não é válida</h1>
      <p className="text-sm text-muted">A ligação expirou, já foi utilizada ou não é válida. Pode pedir uma nova.</p>
      {done ? (
        <Alert tone="success">Se os dados corresponderem a um associado, enviámos uma nova ligação para o email registado.</Alert>
      ) : (
        <form onSubmit={submit} className="space-y-4" noValidate>
          {error && <Alert>{error}</Alert>}
          <TextField label="Número de associado" required value={membershipNumber} onChange={(e) => setNumber(e.target.value)} />
          <TextField label="Email registado" type="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
          <Button type="submit" disabled={busy || !membershipNumber.trim() || !email.trim()}>
            {busy ? 'A enviar…' : 'Pedir nova ligação'}
          </Button>
        </form>
      )}
    </section>
  )
}
