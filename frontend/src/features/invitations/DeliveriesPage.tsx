import { useCallback, useEffect, useState } from 'react'
import { Pill, type Tone } from '../../components/Pill'
import { Alert, Button, Card } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'
import type { OutboxItem, OutboxStatus, Page } from '../../lib/types'

const SIZE = 25
const STATUS: Record<OutboxStatus, { label: string; tone: Tone }> = {
  QUEUED: { label: 'Em fila', tone: 'warn' },
  PROCESSING: { label: 'A enviar', tone: 'warn' },
  COMPLETED: { label: 'Enviado', tone: 'ok' },
  FAILED: { label: 'Falhou', tone: 'danger' },
}
const TEMPLATE = { MEMBER_INVITATION: 'Convite', MEMBER_NEW_LINK: 'Nova ligação' } as const
const OUTCOME = { SENT: 'enviado', FAILED_TRANSIENT: 'falha temporária', FAILED_PERMANENT: 'falha definitiva' } as const
const fmt = (v: string) => new Intl.DateTimeFormat('pt-PT', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(v))

export default function DeliveriesPage() {
  const [status, setStatus] = useState('')
  const [page, setPage] = useState(0)
  const [data, setData] = useState<Page<OutboxItem>>()
  const [error, setError] = useState<string>()
  const [notice, setNotice] = useState<string>()

  const load = useCallback(() => {
    const query = new URLSearchParams({ page: String(page), size: String(SIZE) })
    if (status) query.set('status', status)
    apiFetch<Page<OutboxItem>>(`/api/v1/admin/outbox?${query}`)
      .then((d) => {
        setData(d)
        setError(undefined)
      })
      .catch((e) => setError(errorMessage(e)))
  }, [status, page])
  useEffect(load, [load])

  async function retry(item: OutboxItem) {
    setError(undefined)
    setNotice(undefined)
    try {
      await apiFetch<void>(`/api/v1/admin/outbox/${item.id}/retry`, { method: 'POST' })
      setNotice(`Envio para ${item.memberName} colocado novamente em fila.`)
      load()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="space-y-4">
      <h1 className="text-2xl font-semibold">Envios</h1>
      {error && <Alert>{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}
      <div className="space-y-1">
        <label htmlFor="out-status" className="block text-sm font-medium">Estado</label>
        <select id="out-status" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0) }} className="min-h-11 rounded-md border border-line bg-white px-3 text-sm">
          <option value="">Todos</option>
          {Object.entries(STATUS).map(([value, { label }]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </div>
      <Card className="overflow-x-auto p-0">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface text-xs text-muted">
            <tr>
              <th className="px-3 py-2">Associado</th>
              <th className="px-3 py-2">Tipo</th>
              <th className="px-3 py-2">Estado</th>
              <th className="px-3 py-2">Tentativas</th>
              <th className="px-3 py-2">Criado</th>
              <th className="px-3 py-2"><span className="sr-only">Ações</span></th>
            </tr>
          </thead>
          <tbody>
            {data?.items.map((item) => (
              <tr key={item.id} className="border-t border-line align-top">
                <td className="px-3 py-2">{item.memberName}<span className="block font-mono text-xs text-muted">{item.membershipNumber}</span></td>
                <td className="px-3 py-2">{TEMPLATE[item.template]}</td>
                <td className="px-3 py-2">
                  <Pill tone={STATUS[item.status].tone} label={STATUS[item.status].label} />
                  {item.lastErrorCode && <span className="block pt-1 font-mono text-xs text-muted">{item.lastErrorCode}</span>}
                </td>
                <td className="px-3 py-2">
                  {item.attemptCount}
                  <ul className="text-xs text-muted">
                    {item.attempts.map((a) => (
                      <li key={a.attemptNo}>#{a.attemptNo} {OUTCOME[a.outcome]}{a.errorCode ? ` (${a.errorCode})` : ''} · {fmt(a.createdAt)}</li>
                    ))}
                  </ul>
                </td>
                <td className="px-3 py-2">{fmt(item.createdAt)}</td>
                <td className="px-3 py-2">
                  {item.status === 'FAILED' && <Button variant="secondary" onClick={() => void retry(item)}>Tentar novamente</Button>}
                </td>
              </tr>
            ))}
            {data && data.items.length === 0 && (
              <tr><td colSpan={6} className="px-3 py-6 text-center text-muted">Ainda não há envios.</td></tr>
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
