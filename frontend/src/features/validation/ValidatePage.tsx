import { useEffect, useRef, useState } from 'react'
import { ApiError, apiFetch, errorMessage } from '../../lib/api'
import type { DisplayStatus, ValidationResult } from '../../lib/types'

type Phase = { name: 'loading' } | { name: 'result'; result: ValidationResult } | { name: 'error'; message: string }

// The token lives in the URL fragment (never sent to the server, logs or referrers). It is read once, removed from the
// address bar and history, and posted in the request body. The promise is shared so React StrictMode (which runs
// effects twice in development) does not validate, record an event and spend rate-limit budget twice.
let validation: Promise<ValidationResult> | undefined

function validateOnce(): Promise<ValidationResult> | undefined {
  const token = window.location.hash.replace(/^#/, '')
  // No fragment: this is the second StrictMode effect run (or a reload) and the earlier promise, if any, still applies.
  if (!token) return validation
  window.history.replaceState(null, '', window.location.pathname + window.location.search)
  validation = apiFetch<ValidationResult>('/api/v1/public/validation', { method: 'POST', json: { token } })
  return validation
}

/** Test hook: forget the module-level state between tests. */
export function resetValidationForTests() {
  validation = undefined
}

// Status is never conveyed by colour alone: large icon + text + colour (ADR 0008). Text/background pairs keep >= 4.5:1.
const PRESENTATION: Record<DisplayStatus, { label: string; hint: string; panel: string; icon: string }> = {
  MEMBER_VALID: { label: 'Associado válido', hint: 'Confirme que o nome corresponde à pessoa que apresenta o cartão.', panel: 'bg-green-50 border-green-800 text-green-900', icon: 'M5 13l4 4L19 7' },
  MEMBERSHIP_INACTIVE: { label: 'Associação inativa', hint: 'Este cartão não dá direito a benefícios neste momento.', panel: 'bg-amber-50 border-amber-800 text-amber-950', icon: 'M12 7v6M12 17h.01M12 3a9 9 0 100 18 9 9 0 000-18z' },
  CARD_REVOKED: { label: 'Cartão revogado', hint: 'Este cartão foi substituído ou cancelado.', panel: 'bg-red-50 border-red-800 text-red-900', icon: 'M6 6l12 12M18 6L6 18' },
  CARD_INVALID: { label: 'Cartão inválido', hint: 'O código lido não corresponde a nenhum cartão.', panel: 'bg-red-50 border-red-800 text-red-900', icon: 'M6 6l12 12M18 6L6 18' },
}

export default function ValidatePage() {
  const [phase, setPhase] = useState<Phase>({ name: 'loading' })
  const started = useRef(false)

  useEffect(() => {
    function run() {
      const pending = validateOnce()
      if (!pending) {
        setPhase({ name: 'result', result: { valid: false, displayStatus: 'CARD_INVALID', memberDisplayName: null, membershipNumberDisplay: null, validUntil: null, checkedAt: new Date().toISOString() } })
        return
      }
      setPhase({ name: 'loading' })
      // Rapid rescans: only the newest validation may update the screen (an older, slower answer must not overwrite it).
      const current = () => validation === pending
      pending
        .then((result) => current() && setPhase({ name: 'result', result }))
        .catch((e) =>
          current() &&
          setPhase({
            name: 'error',
            message: e instanceof ApiError && e.status === 429 ? 'Demasiados pedidos. Aguarde um momento e leia o código novamente.' : errorMessage(e),
          }),
        )
    }
    if (!started.current) {
      started.current = true
      run()
    }
    // Opening another QR in this tab only changes the fragment: the page does not reload, so validate again.
    const onHashChange = () => {
      if (window.location.hash.length > 1) run()
    }
    window.addEventListener('hashchange', onHashChange)
    return () => window.removeEventListener('hashchange', onHashChange)
  }, [])

  return (
    <main className="mx-auto flex min-h-screen max-w-md flex-col justify-center gap-4 p-4" aria-live="polite">
      {phase.name === 'loading' && <p className="text-center text-lg text-muted">A validar o cartão…</p>}
      {phase.name === 'error' && (
        <div role="alert" className="rounded-xl border-2 border-red-800 bg-red-50 p-6 text-red-900">
          <h1 className="text-2xl font-bold">Não foi possível validar</h1>
          <p className="mt-2">{phase.message}</p>
        </div>
      )}
      {phase.name === 'result' && <Result result={phase.result} />}
    </main>
  )
}

function Result({ result }: { result: ValidationResult }) {
  const p = PRESENTATION[result.displayStatus]
  const validUntil = result.validUntil ? new Intl.DateTimeFormat('pt-PT').format(new Date(`${result.validUntil}T00:00:00`)) : null
  const checked = new Intl.DateTimeFormat('pt-PT', { dateStyle: 'short', timeStyle: 'medium' }).format(new Date(result.checkedAt))
  return (
    <section className={`rounded-xl border-2 p-6 ${p.panel}`}>
      <svg aria-hidden="true" viewBox="0 0 24 24" className="mx-auto h-20 w-20" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
        <path d={p.icon} />
      </svg>
      <h1 className="mt-2 text-center text-3xl font-bold">{p.label}</h1>
      <p className="mt-2 text-center">{p.hint}</p>
      {result.valid && (
        <dl className="mt-6 space-y-2 text-lg">
          <div><dt className="text-sm">Nome</dt><dd className="text-2xl font-semibold">{result.memberDisplayName}</dd></div>
          <div><dt className="text-sm">Número de associado</dt><dd className="font-mono">{result.membershipNumberDisplay}</dd></div>
          {validUntil && <div><dt className="text-sm">Válido até</dt><dd>{validUntil}</dd></div>}
        </dl>
      )}
      <p className="mt-6 text-sm">Verificado em {checked}</p>
    </section>
  )
}
