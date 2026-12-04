import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { StatusBadge, statusLabel } from '../../components/StatusBadge'
import { Alert, Button, Card } from '../../components/ui'
import { apiFetch, ApiError, errorMessage } from '../../lib/api'
import type { Member, MemberEvent, MembershipStatus } from '../../lib/types'
import { MemberCardSection } from './MemberCardSection'
import { MemberForm, toFormValues, toPayload } from './MemberForm'
import { formatDate } from './MembersPage'

type Action = { path: 'activate' | 'suspend' | 'expire' | 'terminate'; label: string; target: MembershipStatus; variant: 'primary' | 'secondary' | 'danger' }

const ACTIONS: Action[] = [
  { path: 'activate', label: 'Ativar', target: 'ACTIVE', variant: 'primary' },
  { path: 'suspend', label: 'Suspender', target: 'SUSPENDED', variant: 'secondary' },
  { path: 'expire', label: 'Marcar como expirado', target: 'EXPIRED', variant: 'secondary' },
  { path: 'terminate', label: 'Cessar', target: 'TERMINATED', variant: 'danger' },
]

// Mirrors the server's transition table for presentation only; the server enforces it.
const ALLOWED: Record<MembershipStatus, MembershipStatus[]> = {
  ACTIVE: ['SUSPENDED', 'EXPIRED', 'TERMINATED'],
  SUSPENDED: ['ACTIVE', 'EXPIRED', 'TERMINATED'],
  EXPIRED: ['ACTIVE', 'TERMINATED'],
  TERMINATED: ['ACTIVE'],
}

const EVENT_LABEL: Record<string, string> = { MEMBER_CREATED: 'Associado criado', STATUS_CHANGED: 'Estado alterado' }

export default function MemberDetailPage() {
  const { memberId } = useParams()
  const [member, setMember] = useState<Member>()
  const [events, setEvents] = useState<MemberEvent[]>([])
  const [error, setError] = useState<string>()
  const [editing, setEditing] = useState(false)
  const [pending, setPending] = useState<Action>()
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState<string>()

  const load = useCallback(async () => {
    try {
      const [m, e] = await Promise.all([
        apiFetch<Member>(`/api/v1/admin/members/${memberId}`),
        apiFetch<MemberEvent[]>(`/api/v1/admin/members/${memberId}/events`),
      ])
      setMember(m)
      setEvents(e)
      setError(undefined)
    } catch (e) {
      setError(errorMessage(e))
    }
  }, [memberId])

  useEffect(() => {
    void load()
  }, [load])

  async function invite() {
    setError(undefined)
    setNotice(undefined)
    try {
      const result = await apiFetch<{ queued: number }>('/api/v1/admin/invitations', { method: 'POST', json: { memberIds: [memberId] } })
      setNotice(result.queued > 0 ? 'Convite colocado em fila de envio.' : 'Não foi enviado: já existe um envio em curso ou o associado não é elegível.')
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function confirmTransition(event: FormEvent) {
    event.preventDefault()
    if (!pending) return
    setBusy(true)
    setError(undefined)
    try {
      await apiFetch<Member>(`/api/v1/admin/members/${memberId}/${pending.path}`, { method: 'POST', json: reason.trim() ? { reason: reason.trim() } : {} })
      setPending(undefined)
      setReason('')
      await load()
    } catch (e) {
      setError(e instanceof ApiError ? e.message : errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  if (!member) {
    return error ? <Alert>{error}</Alert> : <p className="text-muted">A carregar…</p>
  }

  const available = ACTIONS.filter((a) => ALLOWED[member.status].includes(a.target))
  const reasonRequired = member.status === 'TERMINATED' && pending?.target === 'ACTIVE'

  return (
    <div className="space-y-6">
      <p><Link to="/members" className="text-sm text-accent underline">← Associados</Link></p>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-2xl font-semibold">{member.firstName} {member.lastName}</h1>
        <StatusBadge status={member.status} />
      </div>
      {error && <Alert>{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}

      <Card className="space-y-4">
        {editing ? (
          <MemberForm
            initial={toFormValues(member)}
            submitLabel="Guardar alterações"
            onCancel={() => setEditing(false)}
            onSubmit={async (values) => {
              setMember(await apiFetch<Member>(`/api/v1/admin/members/${memberId}`, { method: 'PATCH', json: toPayload(values, true) }))
              setEditing(false)
              await load()
            }}
          />
        ) : (
          <>
            <dl className="grid gap-4 text-sm sm:grid-cols-2">
              <div><dt className="text-muted">Número de associado</dt><dd className="font-mono">{member.membershipNumber}</dd></div>
              <div><dt className="text-muted">Email</dt><dd>{member.email ?? '—'}</dd></div>
              <div><dt className="text-muted">Válido desde</dt><dd>{formatDate(member.validFrom)}</dd></div>
              <div><dt className="text-muted">Válido até</dt><dd>{formatDate(member.validUntil)}</dd></div>
              <div><dt className="text-muted">Referência externa</dt><dd>{member.externalReference ?? '—'}</dd></div>
            </dl>
            <div className="flex flex-wrap gap-3">
              <Button variant="secondary" onClick={() => setEditing(true)}>Editar dados</Button>
              {member.status === 'ACTIVE' && member.email && <Button variant="secondary" onClick={() => void invite()}>Enviar convite</Button>}
            </div>
          </>
        )}
      </Card>

      <MemberCardSection memberId={member.id} refreshKey={`${member.status}:${member.updatedAt}`} />

      <Card className="space-y-4">
        <h2 className="text-lg font-semibold">Estado da adesão</h2>
        {pending ? (
          <form onSubmit={confirmTransition} className="space-y-3" noValidate>
            <p className="text-sm">Confirma a alteração para <strong>{statusLabel(pending.target)}</strong>?</p>
            <div className="space-y-1">
              <label htmlFor="reason" className="block text-sm font-medium">{reasonRequired ? 'Motivo (obrigatório)' : 'Motivo (opcional)'}</label>
              <textarea id="reason" maxLength={500} rows={2} className="block w-full rounded-md border border-line px-3 py-2 text-sm" value={reason} onChange={(e) => setReason(e.target.value)} />
            </div>
            <div className="flex gap-3">
              <Button type="submit" variant={pending.variant} disabled={busy || (reasonRequired && !reason.trim())}>
                {busy ? 'A guardar…' : `Confirmar: ${pending.label}`}
              </Button>
              <Button variant="secondary" onClick={() => { setPending(undefined); setReason('') }}>Cancelar</Button>
            </div>
          </form>
        ) : (
          <div className="flex flex-wrap gap-3">
            {available.map((a) => (
              <Button key={a.path} variant={a.variant} onClick={() => setPending(a)}>{a.label}</Button>
            ))}
          </div>
        )}

        <h3 className="pt-2 text-sm font-semibold">Histórico</h3>
        <ol className="space-y-2 text-sm" aria-label="Histórico do associado">
          {events.map((ev) => (
            <li key={ev.id} className="rounded-md border border-line px-3 py-2">
              <span className="font-medium">{EVENT_LABEL[ev.eventType] ?? ev.eventType}</span>
              {ev.previousStatus && <> · {statusLabel(ev.previousStatus as MembershipStatus)} → {statusLabel(ev.newStatus as MembershipStatus)}</>}
              {!ev.previousStatus && <> · {statusLabel(ev.newStatus as MembershipStatus)}</>}
              <span className="block text-xs text-muted">{new Intl.DateTimeFormat('pt-PT', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(ev.createdAt))}</span>
              {ev.reason && <span className="block text-muted">Motivo: {ev.reason}</span>}
            </li>
          ))}
        </ol>
      </Card>
    </div>
  )
}
