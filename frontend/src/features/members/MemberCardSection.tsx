import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card } from '../../components/ui'
import { apiFetch, errorMessage } from '../../lib/api'
import type { PassStatus, PassView, ReissueResult, ValidationEventView } from '../../lib/types'

type Page<T> = { items: T[]; totalItems: number }

// Status is never conveyed by colour alone: icon + text + colour (ADR 0008).
const PASS_STATUS: Record<PassStatus, { label: string; style: string; icon: string }> = {
  ACTIVE: { label: 'Ativo', style: 'bg-green-50 text-ok border-ok/40', icon: 'M5 13l4 4L19 7' },
  PENDING: { label: 'Pendente', style: 'bg-amber-50 text-warn border-warn/40', icon: 'M12 7v5l3 2M12 3a9 9 0 100 18 9 9 0 000-18z' },
  EXPIRED: { label: 'Expirado', style: 'bg-slate-100 text-muted border-line', icon: 'M12 7v5l3 2M12 3a9 9 0 100 18 9 9 0 000-18z' },
  REVOKED: { label: 'Revogado', style: 'bg-red-50 text-danger border-danger/40', icon: 'M6 6l12 12M18 6L6 18' },
  ERROR: { label: 'Erro', style: 'bg-red-50 text-danger border-danger/40', icon: 'M12 7v6M12 17h.01' },
}

const RESULT_LABEL: Record<string, string> = {
  VALID: 'Associado válido',
  MEMBERSHIP_INACTIVE: 'Associação inativa',
  CARD_REVOKED: 'Cartão revogado',
  CARD_INVALID: 'Cartão inválido',
}

const WALLET_LABEL = { APPLE: 'Apple Wallet', GOOGLE: 'Google Wallet' } as const

const INVITATION_NOTICE: Record<ReissueResult['invitation'], string> = {
  QUEUED: 'Foi colocado em fila um novo convite: o associado recebe o novo cartão ao abrir a ligação.',
  NOT_ACTIVE: 'Não foi enviado novo convite porque o associado não está ativo.',
  NO_EMAIL: 'Não foi enviado novo convite porque o associado não tem email.',
  ALREADY_QUEUED: 'Já existia um convite em fila de envio.',
  NOT_FOUND: 'Associado não encontrado.',
}

const fmt = (iso: string | null) => (iso ? new Intl.DateTimeFormat('pt-PT', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(iso)) : '—')

export function MemberCardSection({ memberId, refreshKey }: { memberId: string; refreshKey: string }) {
  const [passes, setPasses] = useState<PassView[]>()
  const [history, setHistory] = useState<Page<ValidationEventView>>()
  const [error, setError] = useState<string>()
  const [notice, setNotice] = useState<string>()
  const [confirming, setConfirming] = useState<'revoke' | 'reissue'>()
  const [busy, setBusy] = useState(false)

  const load = useCallback(async () => {
    try {
      const [p, h] = await Promise.all([
        apiFetch<PassView[]>(`/api/v1/admin/members/${memberId}/passes`),
        apiFetch<Page<ValidationEventView>>(`/api/v1/admin/members/${memberId}/validations?size=10`),
      ])
      setPasses(p)
      setHistory(h)
      setError(undefined)
    } catch (e) {
      setError(errorMessage(e))
    }
  }, [memberId])

  useEffect(() => {
    void load()
  }, [load, refreshKey])

  async function run(action: 'revoke' | 'reissue') {
    setBusy(true)
    setError(undefined)
    setNotice(undefined)
    try {
      if (action === 'revoke') {
        const r = await apiFetch<{ revoked: number }>(`/api/v1/admin/members/${memberId}/passes/revoke`, { method: 'POST', json: {} })
        setNotice(r.revoked > 0 ? `${r.revoked} cartão(ões) revogado(s). Os códigos QR deixam de validar de imediato.` : 'Não havia cartões ativos para revogar.')
      } else {
        const r = await apiFetch<ReissueResult>(`/api/v1/admin/members/${memberId}/passes/reissue`, { method: 'POST', json: {} })
        setNotice(`${r.revoked} cartão(ões) revogado(s). ${INVITATION_NOTICE[r.invitation]}`)
      }
      setConfirming(undefined)
      await load()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  const live = passes?.some((p) => p.status === 'ACTIVE' || p.status === 'EXPIRED' || p.status === 'PENDING')

  return (
    <Card className="space-y-4">
      <h2 className="text-lg font-semibold">Cartão digital</h2>
      <p className="text-sm text-muted">
        Versão de demonstração: as carteiras são simuladas (a integração com a Apple Wallet e o Google Wallet chega em marcos posteriores).
      </p>
      {error && <Alert>{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}
      {passes && passes.length === 0 && <p className="text-sm text-muted">Ainda não foi emitido nenhum cartão. O associado obtém-no ao abrir o convite.</p>}
      {passes && passes.length > 0 && (
        <ul className="space-y-2 text-sm" aria-label="Cartões emitidos">
          {passes.map((p) => {
            const s = PASS_STATUS[p.status]
            return (
              <li key={p.id} className="rounded-md border border-line px-3 py-2">
                <span className="font-medium">{WALLET_LABEL[p.provider]}</span>{' '}
                {p.integration === 'FAKE' && <span className="text-xs text-muted">(simulação)</span>}{' '}
                <span className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-xs font-medium ${s.style}`}>
                  <svg aria-hidden="true" viewBox="0 0 24 24" className="h-3.5 w-3.5" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round"><path d={s.icon} /></svg>
                  {s.label}
                </span>
                <span className="block text-xs text-muted">
                  Emitido em {fmt(p.issuedAt)} · Última validação: {fmt(p.credentialLastUsedAt)}
                  {p.revokedAt && <> · Revogado em {fmt(p.revokedAt)}</>}
                </span>
                {p.providerErrorCode && <span className="block text-xs text-danger">Erro da carteira: {p.providerErrorCode}</span>}
              </li>
            )
          })}
        </ul>
      )}
      {confirming ? (
        <div className="space-y-3 rounded-md border border-line p-3">
          <p className="text-sm">
            {confirming === 'revoke'
              ? 'Revogar os cartões ativos? Os códigos QR deixam de validar de imediato e o associado não recebe um novo cartão.'
              : 'Reemitir o cartão? Os cartões atuais são revogados (deixam de validar) e é enviado um novo convite; o novo cartão só existe depois de o associado abrir a ligação.'}
          </p>
          <div className="flex gap-3">
            <Button variant={confirming === 'revoke' ? 'danger' : 'primary'} disabled={busy} onClick={() => void run(confirming)}>
              {busy ? 'A processar…' : confirming === 'revoke' ? 'Confirmar: revogar cartão' : 'Confirmar: reemitir cartão'}
            </Button>
            <Button variant="secondary" onClick={() => setConfirming(undefined)}>Cancelar</Button>
          </div>
        </div>
      ) : (
        <div className="flex flex-wrap gap-3">
          <Button variant="secondary" onClick={() => setConfirming('reissue')}>Reemitir cartão</Button>
          {live && <Button variant="danger" onClick={() => setConfirming('revoke')}>Revogar cartão</Button>}
        </div>
      )}

      <h3 className="pt-2 text-sm font-semibold">Histórico de validações</h3>
      {history && history.items.length === 0 && <p className="text-sm text-muted">Sem validações registadas.</p>}
      {history && history.items.length > 0 && (
        <ol className="space-y-2 text-sm" aria-label="Histórico de validações">
          {history.items.map((e) => (
            <li key={e.id} className="rounded-md border border-line px-3 py-2">
              <span className="font-medium">{RESULT_LABEL[e.result] ?? e.result}</span> · {WALLET_LABEL[e.provider]}
              <span className="block text-xs text-muted">{fmt(e.createdAt)}</span>
            </li>
          ))}
          {history.totalItems > history.items.length && <li className="text-xs text-muted">Mostradas as {history.items.length} validações mais recentes de {history.totalItems}.</li>}
        </ol>
      )}
    </Card>
  )
}
