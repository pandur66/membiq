import { useState, type FormEvent } from 'react'
import { StatusBadge } from '../../components/StatusBadge'
import { Alert, Button, Card } from '../../components/ui'
import { ApiError, apiFetch, errorMessage } from '../../lib/api'
import type { ImportDelimiter, ImportIssue, ImportMode, ImportView } from '../../lib/types'

const PAGE = 50
const ACTION_LABEL = { CREATE: 'Criar', UPDATE: 'Atualizar', UNCHANGED: 'Sem alterações' } as const
const FIELD_LABEL: Record<string, string> = {
  firstName: 'Nome próprio',
  lastName: 'Apelido',
  email: 'Email',
  status: 'Estado',
  validUntil: 'Válido até',
  externalReference: 'Referência externa',
}

function Issues({ title, issues, tone }: { title: string; issues: ImportIssue[]; tone: 'error' | 'warn' }) {
  if (issues.length === 0) return null
  return (
    <section aria-label={title} className="space-y-2">
      <h3 className={`text-sm font-semibold ${tone === 'error' ? 'text-danger' : 'text-warn'}`}>
        <span aria-hidden="true">{tone === 'error' ? '✕ ' : '⚠ '}</span>
        {title} ({issues.length})
      </h3>
      <div className="overflow-x-auto rounded-md border border-line">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface text-xs text-muted">
            <tr>
              <th className="px-3 py-2">Linha</th>
              <th className="px-3 py-2">Campo</th>
              <th className="px-3 py-2">Código</th>
              <th className="px-3 py-2">Mensagem</th>
            </tr>
          </thead>
          <tbody>
            {issues.map((issue, i) => (
              <tr key={i} className="border-t border-line">
                <td className="px-3 py-2 font-mono">{issue.row || '—'}</td>
                <td className="px-3 py-2">{issue.field ?? '—'}</td>
                <td className="px-3 py-2 font-mono text-xs">{issue.code}</td>
                <td className="px-3 py-2">{issue.message}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  )
}

function Counts({ view }: { view: ImportView }) {
  const items = [
    ['Linhas lidas', view.totalRows],
    ['A criar', view.createRows],
    ['A atualizar', view.updateRows],
    ['Sem alterações', view.unchangedRows],
    ['Rejeitadas', view.rejectedRows],
  ] as const
  return (
    <dl className="grid grid-cols-2 gap-3 text-sm sm:grid-cols-5">
      {items.map(([label, value]) => (
        <div key={label} className="rounded-md border border-line px-3 py-2">
          <dt className="text-xs text-muted">{label}</dt>
          <dd className="text-lg font-semibold">{value}</dd>
        </div>
      ))}
    </dl>
  )
}

function RowsTable({ view }: { view: ImportView }) {
  const [page, setPage] = useState(0)
  const pages = Math.max(1, Math.ceil(view.rows.length / PAGE))
  const slice = view.rows.slice(page * PAGE, (page + 1) * PAGE)
  if (view.rows.length === 0) return null
  return (
    <section aria-label="Linhas a importar" className="space-y-2">
      <h3 className="text-sm font-semibold">Linhas a importar ({view.rows.length})</h3>
      <div className="overflow-x-auto rounded-md border border-line">
        <table className="w-full text-left text-sm">
          <thead className="bg-surface text-xs text-muted">
            <tr>
              <th className="px-3 py-2">Linha</th>
              <th className="px-3 py-2">Ação</th>
              <th className="px-3 py-2">Número</th>
              <th className="px-3 py-2">Nome</th>
              <th className="px-3 py-2">Estado</th>
              <th className="px-3 py-2">Campos alterados</th>
            </tr>
          </thead>
          <tbody>
            {slice.map((r) => (
              <tr key={r.row} className="border-t border-line">
                <td className="px-3 py-2 font-mono">{r.row}</td>
                <td className="px-3 py-2">{ACTION_LABEL[r.action]}</td>
                <td className="px-3 py-2 font-mono">{r.membershipNumber}</td>
                <td className="px-3 py-2">{r.firstName} {r.lastName}</td>
                <td className="px-3 py-2">{r.status ? <StatusBadge status={r.status} /> : <span className="text-muted">Ativo (por confirmar)</span>}</td>
                <td className="px-3 py-2">{r.changedFields.map((f) => FIELD_LABEL[f] ?? f).join(', ') || '—'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {pages > 1 && (
        <div className="flex items-center gap-3 text-sm">
          <Button variant="secondary" disabled={page === 0} onClick={() => setPage(page - 1)}>Anterior</Button>
          <span>Página {page + 1} de {pages}</span>
          <Button variant="secondary" disabled={page >= pages - 1} onClick={() => setPage(page + 1)}>Seguinte</Button>
        </div>
      )}
    </section>
  )
}

export default function ImportPage() {
  const [file, setFile] = useState<File>()
  const [mode, setMode] = useState<ImportMode>('CREATE_ONLY')
  const [delimiter, setDelimiter] = useState<ImportDelimiter>('AUTO')
  const [view, setView] = useState<ImportView>()
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)
  const [skipRejected, setSkipRejected] = useState(false)
  const [confirmActive, setConfirmActive] = useState(false)

  async function preview(event: FormEvent) {
    event.preventDefault()
    if (!file) return
    setBusy(true)
    setError(undefined)
    try {
      const form = new FormData()
      form.append('file', file)
      form.append('mode', mode)
      form.append('delimiter', delimiter)
      setView(await apiFetch<ImportView>('/api/v1/admin/imports/preview', { method: 'POST', form }))
      setSkipRejected(false)
      setConfirmActive(false)
    } catch (e) {
      setError(e instanceof ApiError ? e.message : errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function commit() {
    if (!view) return
    setBusy(true)
    setError(undefined)
    try {
      setView(
        await apiFetch<ImportView>('/api/v1/admin/imports/commit', {
          method: 'POST',
          json: { importId: view.id, confirm: true, skipRejectedRows: skipRejected, confirmDefaultStatusActive: confirmActive },
        }),
      )
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  function restart() {
    setView(undefined)
    setFile(undefined)
    setError(undefined)
  }

  const needsSkip = (view?.rejectedRows ?? 0) > 0
  const needsActive = (view?.defaultedStatusRows ?? 0) > 0
  const nothingToImport = (view?.createRows ?? 0) + (view?.updateRows ?? 0) === 0
  const canCommit = !busy && !nothingToImport && (!needsSkip || skipRejected) && (!needsActive || confirmActive)

  return (
    <div className="space-y-6">
      <h1 className="text-2xl font-semibold">Importar associados</h1>
      {error && <Alert>{error}</Alert>}

      {!view && (
        <Card className="space-y-4">
          <h2 className="text-lg font-semibold">1. Escolher ficheiro</h2>
          <p className="text-sm text-muted">
            Ficheiro CSV em UTF-8 (no Excel: «Guardar como» → «CSV UTF-8»). Colunas: membership_number, first_name, last_name, email, status, valid_until (AAAA-MM-DD), external_reference.
          </p>
          <p className="flex flex-wrap gap-4 text-sm">
            <a className="text-accent underline" href="/api/v1/admin/imports/template?delimiter=comma" download>Modelo (vírgula)</a>
            <a className="text-accent underline" href="/api/v1/admin/imports/template?delimiter=semicolon" download>Modelo (ponto e vírgula, Excel PT)</a>
          </p>
          <form onSubmit={preview} className="space-y-4">
            <div className="space-y-1">
              <label htmlFor="csv-file" className="block text-sm font-medium">Ficheiro CSV</label>
              <input id="csv-file" type="file" accept=".csv,text/csv" onChange={(e) => setFile(e.target.files?.[0])} className="block text-sm" />
            </div>
            <fieldset className="space-y-2">
              <legend className="text-sm font-medium">Modo de importação</legend>
              <label className="flex items-start gap-2 text-sm">
                <input type="radio" name="mode" checked={mode === 'CREATE_ONLY'} onChange={() => setMode('CREATE_ONLY')} className="mt-1" />
                <span><strong>Apenas criar</strong> — rejeita linhas cujo número de associado já existe.</span>
              </label>
              <label className="flex items-start gap-2 text-sm">
                <input type="radio" name="mode" checked={mode === 'UPDATE_MATCHING'} onChange={() => setMode('UPDATE_MATCHING')} className="mt-1" />
                <span><strong>Atualizar existentes</strong> — atualiza os associados com o mesmo número; linhas sem correspondência são rejeitadas.</span>
              </label>
            </fieldset>
            <div className="space-y-1">
              <label htmlFor="delimiter" className="block text-sm font-medium">Separador</label>
              <select id="delimiter" value={delimiter} onChange={(e) => setDelimiter(e.target.value as ImportDelimiter)} className="min-h-11 rounded-md border border-line bg-white px-3 text-sm">
                <option value="AUTO">Detetar automaticamente</option>
                <option value="COMMA">Vírgula (,)</option>
                <option value="SEMICOLON">Ponto e vírgula (;)</option>
              </select>
            </div>
            <Button type="submit" disabled={!file || busy}>{busy ? 'A analisar…' : 'Pré-visualizar'}</Button>
          </form>
        </Card>
      )}

      {view && view.status === 'PREVIEWED' && (
        <Card className="space-y-5">
          <h2 className="text-lg font-semibold">2. Pré-visualização — {view.filename}</h2>
          <Counts view={view} />
          <Issues title="Erros" issues={view.errors} tone="error" />
          <Issues title="Avisos" issues={view.warnings} tone="warn" />
          <RowsTable view={view} />

          <section aria-label="Confirmação" className="space-y-3 border-t border-line pt-4">
            <h2 className="text-lg font-semibold">3. Confirmar</h2>
            {nothingToImport && <Alert tone="info">Não há linhas válidas para importar.</Alert>}
            {needsSkip && (
              <label className="flex items-start gap-2 text-sm">
                <input type="checkbox" checked={skipRejected} onChange={(e) => setSkipRejected(e.target.checked)} className="mt-1" />
                <span>Confirmo importar as linhas válidas e ignorar as {view.rejectedRows} linhas rejeitadas.</span>
              </label>
            )}
            {needsActive && (
              <label className="flex items-start gap-2 text-sm">
                <input type="checkbox" checked={confirmActive} onChange={(e) => setConfirmActive(e.target.checked)} className="mt-1" />
                <span>Confirmo que as {view.defaultedStatusRows} linhas sem estado entram como Ativo.</span>
              </label>
            )}
            <div className="flex gap-3">
              <Button onClick={() => void commit()} disabled={!canCommit}>{busy ? 'A importar…' : 'Confirmar importação'}</Button>
              <Button variant="secondary" onClick={restart}>Cancelar</Button>
            </div>
          </section>
        </Card>
      )}

      {view && view.status !== 'PREVIEWED' && (
        <Card className="space-y-4">
          <h2 className="text-lg font-semibold">4. Resultado</h2>
          {view.status === 'COMPLETED' ? (
            <Alert tone="success">
              <span aria-hidden="true">✓ </span>Importação concluída: {view.createRows} criados, {view.updateRows} atualizados, {view.unchangedRows} sem alterações, {view.rejectedRows} ignorados.
            </Alert>
          ) : (
            <Alert>A importação não foi concluída (estado: {view.status}).</Alert>
          )}
          <Issues title="Linhas ignoradas" issues={view.errors} tone="error" />
          <Button onClick={restart}>Nova importação</Button>
        </Card>
      )}
    </div>
  )
}
