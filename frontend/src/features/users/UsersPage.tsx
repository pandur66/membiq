import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { Alert, Button, Card, TextField } from '../../components/ui'
import { ApiError, apiFetch, errorMessage } from '../../lib/api'
import type { OrgUser } from '../../lib/types'
import { useAuth } from '../auth/AuthContext'

const ROLE_LABEL = { OWNER: 'Proprietário', ADMIN: 'Administrador' } as const

export default function UsersPage() {
  const { session } = useAuth()
  const isOwner = session.role === 'OWNER'
  const [users, setUsers] = useState<OrgUser[]>()
  const [error, setError] = useState<ApiError | string>()
  const [notice, setNotice] = useState<string>()
  const [email, setEmail] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [busy, setBusy] = useState(false)
  const [confirmingReset, setConfirmingReset] = useState<string>()

  const load = useCallback(() => {
    apiFetch<OrgUser[]>('/api/v1/admin/users')
      .then(setUsers)
      .catch((e) => setError(errorMessage(e)))
  }, [])
  useEffect(load, [load])

  const fieldError = (field: string) => (error instanceof ApiError ? error.fieldMessage(field) : undefined)
  const general =
    typeof error === 'string' ? error : error instanceof ApiError && error.fieldErrors.length === 0 ? error.message : undefined

  async function invite(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError(undefined)
    setNotice(undefined)
    try {
      const created = await apiFetch<OrgUser>('/api/v1/admin/users', {
        method: 'POST',
        json: { email: email.trim(), displayName: displayName.trim(), role: 'ADMIN' },
      })
      setNotice(`Convite enviado para ${created.email}. A pessoa define a palavra-passe através da ligação recebida por email.`)
      setEmail('')
      setDisplayName('')
      load()
    } catch (e) {
      setError(e instanceof ApiError ? e : errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function resetMfa(user: OrgUser) {
    setError(undefined)
    setNotice(undefined)
    try {
      await apiFetch<void>(`/api/v1/admin/users/${user.userId}/mfa/reset`, { method: 'POST' })
      setNotice(`Autenticação de dois fatores de ${user.displayName} reposta. A sessão foi terminada e terá de a configurar de novo.`)
      setConfirmingReset(undefined)
      load()
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div className="space-y-6">
      <h1 className="text-2xl font-semibold">Utilizadores</h1>
      {general && <Alert>{general}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}

      {isOwner && (
        <Card>
          <h2 className="mb-4 text-lg font-semibold">Convidar administrador</h2>
          <form onSubmit={invite} className="space-y-4" noValidate>
            <div className="grid gap-4 sm:grid-cols-2">
              <TextField label="Nome" required value={displayName} onChange={(e) => setDisplayName(e.target.value)} error={fieldError('displayName')} />
              <TextField label="Email" type="email" required value={email} onChange={(e) => setEmail(e.target.value)} error={fieldError('email')} />
            </div>
            <Button type="submit" disabled={busy || !email.trim() || !displayName.trim()}>
              {busy ? 'A enviar…' : 'Enviar convite'}
            </Button>
          </form>
        </Card>
      )}

      <Card className="overflow-x-auto p-0">
        {!users ? (
          <p className="p-6 text-muted">A carregar…</p>
        ) : (
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Utilizadores da organização</caption>
            <thead className="border-b border-line bg-surface text-xs uppercase text-muted">
              <tr>
                <th scope="col" className="px-4 py-3">Nome</th>
                <th scope="col" className="px-4 py-3">Email</th>
                <th scope="col" className="px-4 py-3">Função</th>
                <th scope="col" className="px-4 py-3">Autenticação de dois fatores</th>
                {isOwner && <th scope="col" className="px-4 py-3"><span className="sr-only">Ações</span></th>}
              </tr>
            </thead>
            <tbody>
              {users.map((u) => (
                <tr key={u.userId} className="border-b border-line last:border-0">
                  <td className="px-4 py-3 font-medium">{u.displayName}</td>
                  <td className="px-4 py-3">{u.email}</td>
                  <td className="px-4 py-3">{ROLE_LABEL[u.role]}</td>
                  <td className="px-4 py-3">{u.mfaEnabled ? '✓ Ativa' : '✗ Não configurada'}</td>
                  {isOwner && (
                    <td className="px-4 py-3 text-right">
                      {u.email !== session.email && u.mfaEnabled &&
                        (confirmingReset === u.userId ? (
                          <span className="inline-flex flex-wrap items-center justify-end gap-2">
                            <span>Repor o MFA de {u.displayName}?</span>
                            <Button variant="danger" onClick={() => void resetMfa(u)}>Confirmar reposição</Button>
                            <Button variant="secondary" onClick={() => setConfirmingReset(undefined)}>Cancelar</Button>
                          </span>
                        ) : (
                          <Button variant="secondary" aria-label={`Repor MFA de ${u.displayName}`} onClick={() => setConfirmingReset(u.userId)}>
                            Repor MFA
                          </Button>
                        ))}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>
    </div>
  )
}
