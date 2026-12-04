import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import { mockFetch, sessionWith } from '../../test/fetchMock'

const session = { path: '/api/v1/auth/session', body: sessionWith('VERIFIED') }
beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => vi.unstubAllGlobals())

const renderAt = (path: string) =>
  render(
    <MemoryRouter initialEntries={[path]}>
      <AppRoutes />
    </MemoryRouter>,
  )

const member = (id: string, n: string, extra = {}) => ({
  memberId: id, membershipNumber: n, firstName: `Nome${n}`, lastName: 'Teste', memberStatus: 'ACTIVE', hasEmail: true, state: 'NOT_INVITED',
  expiresAt: null, lastSentAt: null, ...extra,
})
const page = (items: unknown[]) => ({ items, page: 0, size: 25, totalItems: items.length, totalPages: 1 })

test('selects only eligible members, sends and explains skipped ones', async () => {
  const { called } = mockFetch([
    session,
    {
      path: '/api/v1/admin/invitations',
      body: page([member('m1', '001'), member('m2', '002', { hasEmail: false }), member('m3', '003', { memberStatus: 'SUSPENDED' }), member('m4', '004', { state: 'PENDING' })]),
    },
    { method: 'POST', path: '/api/v1/admin/invitations', status: 202, body: { queued: 1, skipped: [{ memberId: 'm4', reason: 'ALREADY_QUEUED' }] } },
  ])
  renderAt('/invitations')
  const user = userEvent.setup()
  expect(await screen.findByLabelText('Selecionar Nome002 Teste')).toBeDisabled()
  expect(screen.getByLabelText('Selecionar Nome003 Teste')).toBeDisabled()
  expect(screen.getAllByText('Enviado, por usar').length).toBeGreaterThan(1) // filter option + status pill
  expect(screen.getByRole('button', { name: /Enviar convites \(0\)/ })).toBeDisabled()

  await user.click(screen.getByLabelText('Selecionar Nome001 Teste'))
  await user.click(screen.getByLabelText('Selecionar Nome004 Teste'))
  await user.click(screen.getByRole('button', { name: /Enviar convites \(2\)/ }))
  expect(await screen.findByText(/1 convites colocados em fila.*já existe um envio em curso/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/invitations')[0].body).toEqual({ memberIds: ['m1', 'm4'] })
})

const outbox = (status: string) => ({
  id: 'j1', memberId: 'm1', membershipNumber: '001', memberName: 'Ana Silva', template: 'MEMBER_INVITATION', status, attemptCount: 2,
  lastErrorCode: status === 'FAILED' ? 'NOT_CONFIGURED' : null, createdAt: '2026-12-04T10:00:00Z', availableAt: '2026-12-04T10:00:00Z', completedAt: null,
  attempts: [{ attemptNo: 1, outcome: 'FAILED_TRANSIENT', errorCode: 'TIMEOUT', createdAt: '2026-12-04T10:01:00Z' }],
})

test('delivery history offers retry for failed jobs only', async () => {
  const { called } = mockFetch([
    session,
    { path: '/api/v1/admin/outbox', body: page([outbox('FAILED'), { ...outbox('COMPLETED'), id: 'j2', memberName: 'Rui Costa' }]) },
    { method: 'POST', path: '/api/v1/admin/outbox/j1/retry', status: 204 },
  ])
  renderAt('/deliveries')
  const user = userEvent.setup()
  await screen.findByText('Rui Costa')
  const rows = screen.getAllByRole('row')
  expect(within(rows[1]).getByText('Falhou')).toBeInTheDocument()
  expect(within(rows[2]).getByText('Enviado')).toBeInTheDocument()
  expect(screen.getAllByRole('button', { name: 'Tentar novamente' })).toHaveLength(1)
  expect(screen.getAllByText(/#1 falha temporária \(TIMEOUT\)/)).toHaveLength(2)
  await user.click(screen.getByRole('button', { name: 'Tentar novamente' }))
  expect(await screen.findByText(/colocado novamente em fila/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/outbox/j1/retry')).toHaveLength(1)
})
