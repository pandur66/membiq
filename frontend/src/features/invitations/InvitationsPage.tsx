import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router'
import { Pill, type Tone } from '../../components/Pill'
import { Alert, Button, Card } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'
import type { InvitationResult, InvitationRow, InvitationSkipReason, InvitationState, Page } from '../../lib/types'

const SIZE = 25

const STATE_LABEL: Record<InvitationState, { label: string; tone: Tone }> = {
  NOT_INVITED: { label: 'Sem convite', tone: 'neutral' },
  QUEUED: { label: 'Em fila de envio', tone: 'warn' },
  PENDING: { label: 'Enviado, por usar', tone: 'warn' },
  CONSUMED: { label: 'Utilizado', tone: 'ok' },
  EXPIRED: { label: 'Expirado', tone: 'neutral' },
  REVOKED: { label: 'Revogado', tone: 'neutral' },
  FAILED: { label: 'Falhou', tone: 'danger' },
}

const SKIP_LABEL: Record<InvitationSkipReason, string> = {
  NOT_FOUND: 'associado não encontrado',
  NOT_ACTIVE: 'associado não está ativo',
  NO_EMAIL: 'sem email registado',
  ALREADY_QUEUED: 'já existe um envio em curso',
}

const eligible = (r: InvitationRow) => r.memberStatus === 'ACTIVE' && r.hasEmail

export default function InvitationsPage() {
  const [q, setQ] = useState('')
  const [state, setState] = useState('')
  const [page, setPage] = useState(0)
  const [data, setData] = useState<Page<InvitationRow>>()
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const [error, setError] = useState<string>()
  const [notice, setNotice] = useState<string>()
  const [busy, setBusy] = useState(false)

  const load = useCallback(() => {
    const query = new URLSearchParams({ page: String(page), size: String(SIZE) })
    if (q.trim()) query.set('q', q.trim())
    if (state) query.set('state', state)
    apiFetch<Page<InvitationRow>>(`/api/v1/admin/invitations?${query}`)
      .then((d) => {
        setData(d)
        setError(undefined)
      })
      .catch((e) => setError(errorMessage(e)))
  }, [q, state, page])

  useEffect(() => {
    const timer = setTimeout(load, q ? 300 : 0)
    return () => clearTimeout(timer)
  }, [load, q])

  function toggle(id: string) {
    const next = new Set(selected)
    if (next.has(id)) next.delete(id)
    else next.add(id)
    setSelected(next)
  }

  const rows = data?.items ?? []
  const eligibleRows = rows.filter(eligible)
  const allSelected = eligibleRows.length > 0 && eligibleRows.every((r) => selected.has(r.memberId))

  function toggleAll() {
    const next = new Set(selected)
    for (const r of eligibleRows) {
      if (allSelected) next.delete(r.memberId)
      else next.add(r.memberId)
    }
    setSelected(next)
  }

  async function send() {
    setBusy(true)
    setError(undefined)
    setNotice(undefined)
    try {
      const result = await apiFetch<InvitationResult>('/api/v1/admin/invitations', { method: 'POST', json: { memberIds: [...selected] } })
      const skipped = result.skipped.length
        ? ` Ignorados ${result.skipped.length}: ${[...new Set(result.skipped.map((s) => SKIP_LABEL[s.reason]))].join('; ')}.`
        : ''
      setNotice(`${result.queued} convites colocados em fila de envio.${skipped}`)
      setSelected(new Set())
      load()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="space-y-4">
      <h1 className="text-2xl font-semibold">Convites</h1>
      <p className="text-sm text-muted">
        Os convites são enviados para o email registado, com uma ligação de uso único que expira. Acompanhe os envios em <Link to="/deliveries" className="text-accent underline">Envios</Link>.
      </p>
      {error && <Alert>{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}
      <div className="flex flex-wrap items-end gap-3">
        <div className="space-y-1">
          <label htmlFor="inv-q" className="block text-sm font-medium">Pesquisar</label>
          <input id="inv-q" value={q} onChange={(e) => { setQ(e.target.value); setPage(0) }} className="min-h-11 rounded-md border border-line bg-white px-3 text-sm" />
        </div>
        <div className="space-y-1">
          <label htmlFor="inv-state" className="block text-sm font-medium">Estado do convite</label>
          <select id="inv-state" value={state} onChange={(e) => { setState(e.target.value); setPage(0) }} className="min-h-11 rounded-md border border-line bg-white px-3 text-sm">
            <option value="">Todos</option>
            {Object.entries(STATE_LABEL).map(([value, { label }]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </div>
        <Button onClick={() => void send()} disabled={busy || selected.size === 0}>
          {busy ? 'A enviar…' : `Enviar convites (${selected.size})`}
        </Button>
      </div>
      <Card className="overflow-x-auto p-0">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface text-xs text-muted">
            <tr>
              <th className="px-3 py-2">
                <input type="checkbox" aria-label="Selecionar todos os elegíveis" checked={allSelected} onChange={toggleAll} />
              </th>
              <th className="px-3 py-2">Número</th>
              <th className="px-3 py-2">Nome</th>
              <th className="px-3 py-2">Convite</th>
              <th className="px-3 py-2">Expira</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.memberId} className="border-t border-line">
                <td className="px-3 py-2">
                  <input
                    type="checkbox"
                    aria-label={`Selecionar ${r.firstName} ${r.lastName}`}
                    disabled={!eligible(r)}
                    checked={selected.has(r.memberId)}
                    onChange={() => toggle(r.memberId)}
                  />
                </td>
                <td className="px-3 py-2 font-mono">{r.membershipNumber}</td>
                <td className="px-3 py-2">
                  {r.firstName} {r.lastName}
                  {!r.hasEmail && <span className="block text-xs text-muted">Sem email</span>}
                  {r.hasEmail && r.memberStatus !== 'ACTIVE' && <span className="block text-xs text-muted">Associado não ativo</span>}
                </td>
                <td className="px-3 py-2"><Pill tone={STATE_LABEL[r.state].tone} label={STATE_LABEL[r.state].label} /></td>
                <td className="px-3 py-2">{r.expiresAt ? new Intl.DateTimeFormat('pt-PT', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(r.expiresAt)) : '—'}</td>
              </tr>
            ))}
            {data && rows.length === 0 && (
              <tr><td colSpan={5} className="px-3 py-6 text-center text-muted">Nenhum associado encontrado.</td></tr>
            )}
          </tbody>
        </table>
      </Card>
      {data && data.totalPages > 1 && (
        <div className="flex items-center gap-3 text-sm">
          <Button variant="secondary" disabled={page === 0} onClick={() => setPage(page - 1)}>Anterior</Button>
          <span>Página {page + 1} de {data.totalPages}</span>
          <Button variant="secondary" disabled={page >= data.totalPages - 1} onClick={() => setPage(page + 1)}>Seguinte</Button>
        </div>
      )}
    </div>
  )
}
