import { useNavigate } from 'react-router'
import { Card } from '../../components/ui'
import { apiFetch } from '../../lib/api'
import type { Member } from '../../lib/types'
import { MemberForm, toFormValues, toPayload } from './MemberForm'

export default function MemberCreatePage() {
  const navigate = useNavigate()
  return (
    <div className="space-y-4">
      <h1 className="text-2xl font-semibold">Novo associado</h1>
      <Card>
        <MemberForm
          initial={toFormValues()}
          submitLabel="Criar associado"
          onCancel={() => navigate('/members')}
          onSubmit={async (values) => {
            const created = await apiFetch<Member>('/api/v1/admin/members', { method: 'POST', json: toPayload(values, false) })
            navigate(`/members/${created.id}`)
          }}
        />
      </Card>
    </div>
  )
}
