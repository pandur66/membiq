import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { StatusBadge } from '../../components/StatusBadge'
import { Alert, Button, Card } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'
import type { Member, MembershipStatus, Page } from '../../lib/types'

const PAGE_SIZE = 25

const COLUMNS: { key: string; label: string; sort?: string }[] = [
  { key: 'number', label: 'Número', sort: 'membershipNumber' },
  { key: 'name', label: 'Nome', sort: 'lastName' },
  { key: 'email', label: 'Email' },
  { key: 'status', label: 'Estado', sort: 'status' },
  { key: 'validity', label: 'Validade' },
]

export function formatDate(value: string | null): string {
  return value ? new Intl.DateTimeFormat('pt-PT').format(new Date(`${value}T00:00:00`)) : '—'
}

export default function MembersPage() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const status = params.get('status') ?? ''
  const page = Number(params.get('page') ?? '0')
  const sort = params.get('sort') ?? 'lastName'
  const direction = params.get('direction') ?? 'asc'

  const [search, setSearch] = useState(q)
  const [data, setData] = useState<Page<Member>>()
  const [error, setError] = useState<string>()
  const [loading, setLoading] = useState(true)

  function update(changes: Record<string, string | undefined>) {
    const next = new URLSearchParams(params)
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value)
      else next.delete(key)
    }
    setParams(next, { replace: true })
  }

  // Debounced search: resets to the first page.
  useEffect(() => {
    if (search === q) return
    const timer = setTimeout(() => update({ q: search.trim() || undefined, page: undefined }), 300)
    return () => clearTimeout(timer)
  }, [search])

  useEffect(() => {
    const controller = new AbortController()
    const query = new URLSearchParams({ page: String(page), size: String(PAGE_SIZE), sort, direction })
    if (q) query.set('q', q)
    if (status) query.set('status', status)
    setLoading(true)
    apiFetch<Page<Member>>(`/api/v1/admin/members?${query}`, { signal: controller.signal })
      .then((result) => {
        setData(result)
        setError(undefined)
      })
      .catch((e) => {
        if (!controller.signal.aborted) setError(errorMessage(e))
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })
    return () => controller.abort()
  }, [q, status, page, sort, direction])

  function toggleSort(column: string) {
    update(sort === column ? { direction: direction === 'asc' ? 'desc' : 'asc', page: undefined } : { sort: column, direction: 'asc', page: undefined })
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold">Associados</h1>
        <Link to="/members/new" className="inline-flex min-h-11 items-center rounded-md bg-accent px-4 text-sm font-medium text-white hover:bg-accent-strong">
          Novo associado
        </Link>
      </div>

      <Card className="flex flex-wrap items-end gap-4">
        <div className="min-w-64 flex-1 space-y-1">
          <label htmlFor="member-search" className="block text-sm font-medium">Pesquisar</label>
          <input
            id="member-search"
            type="search"
            placeholder="Nome, número ou email"
            className="block min-h-11 w-full rounded-md border border-line px-3 text-sm"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </div>
        <div className="space-y-1">
          <label htmlFor="member-status" className="block text-sm font-medium">Estado</label>
          <select
            id="member-status"
            className="block min-h-11 rounded-md border border-line bg-white px-3 text-sm"
            value={status}
            onChange={(e) => update({ status: e.target.value || undefined, page: undefined })}
          >
            <option value="">Todos</option>
            <option value="ACTIVE">Ativo</option>
            <option value="SUSPENDED">Suspenso</option>
            <option value="EXPIRED">Expirado</option>
            <option value="TERMINATED">Cessado</option>
          </select>
        </div>
      </Card>

      {error && <Alert>{error}</Alert>}

      <div className="overflow-x-auto rounded-lg border border-line bg-white">
        <table className="w-full text-left text-sm">
          <caption className="sr-only">Lista de associados</caption>
          <thead className="border-b border-line bg-surface text-xs uppercase text-muted">
            <tr>
              {COLUMNS.map((c) => (
                <th key={c.key} scope="col" className="px-4 py-3" aria-sort={c.sort && sort === c.sort ? (direction === 'asc' ? 'ascending' : 'descending') : undefined}>
                  {c.sort ? (
                    <button type="button" className="font-semibold uppercase" onClick={() => toggleSort(c.sort!)}>
                      {c.label}
                      {sort === c.sort ? (direction === 'asc' ? ' ↑' : ' ↓') : ''}
                    </button>
                  ) : (
                    c.label
                  )}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {data?.items.map((m) => (
              <tr key={m.id} className="border-b border-line last:border-0">
                <td className="px-4 py-3 font-mono">{m.membershipNumber}</td>
                <td className="px-4 py-3">
                  <Link to={`/members/${m.id}`} className="font-medium text-accent underline">
                    {m.firstName} {m.lastName}
                  </Link>
                </td>
                <td className="px-4 py-3 text-muted">{m.email ?? '—'}</td>
                <td className="px-4 py-3"><StatusBadge status={m.status as MembershipStatus} /></td>
                <td className="px-4 py-3 text-muted">{m.validUntil ? `até ${formatDate(m.validUntil)}` : '—'}</td>
              </tr>
            ))}
            {!loading && data?.items.length === 0 && (
              <tr><td colSpan={COLUMNS.length} className="px-4 py-8 text-center text-muted">Nenhum associado encontrado.</td></tr>
            )}
            {loading && !data && (
              <tr><td colSpan={COLUMNS.length} className="px-4 py-8 text-center text-muted">A carregar…</td></tr>
            )}
          </tbody>
        </table>
      </div>

      {data && (
        <nav aria-label="Paginação" className="flex flex-wrap items-center justify-between gap-3 text-sm">
          <p aria-live="polite">
            {data.totalItems} {data.totalItems === 1 ? 'associado' : 'associados'} · Página {data.totalPages === 0 ? 0 : data.page + 1} de {data.totalPages}
          </p>
          <div className="flex gap-2">
            <Button variant="secondary" disabled={page <= 0} onClick={() => update({ page: String(page - 1) })}>Anterior</Button>
            <Button variant="secondary" disabled={page + 1 >= data.totalPages} onClick={() => update({ page: String(page + 1) })}>Seguinte</Button>
          </div>
        </nav>
      )}
    </div>
  )
}
