import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import { mockFetch, sessionWith, type MockRoute } from '../../test/fetchMock'

const member = { id: 'm1', membershipNumber: '001', firstName: 'Ana', lastName: 'Silva', email: 'ana@example.test', status: 'ACTIVE', validFrom: null, validUntil: null, externalReference: null, createdAt: '2026-12-03T10:00:00Z', updatedAt: '2026-12-03T10:00:00Z' }
const pass = (over: Record<string, unknown> = {}) => ({
  id: 'p1', provider: 'APPLE', integration: 'FAKE', status: 'ACTIVE', issuedAt: '2026-12-04T09:00:00Z', revokedAt: null, lastProviderSyncAt: null,
  providerErrorCode: null, credentialStatus: 'ACTIVE', credentialCreatedAt: '2026-12-04T09:00:00Z', credentialLastUsedAt: null, ...over,
})
const page = (items: unknown[]) => ({ items, page: 0, size: 10, totalItems: items.length, totalPages: 1 })
const session: MockRoute = { path: '/api/v1/auth/session', body: sessionWith('VERIFIED') }

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => vi.unstubAllGlobals())

const renderDetail = () =>
  render(
    <MemoryRouter initialEntries={['/members/m1']}>
      <AppRoutes />
    </MemoryRouter>,
  )

test('shows the card state and validation history, labelled as a simulation', async () => {
  mockFetch([
    session,
    { path: '/api/v1/admin/members/m1', body: member },
    { path: '/api/v1/admin/members/m1/events', body: [] },
    { path: '/api/v1/admin/members/m1/passes', body: [pass(), pass({ id: 'p2', provider: 'GOOGLE', status: 'REVOKED', revokedAt: '2026-12-04T09:30:00Z' })] },
    { path: '/api/v1/admin/members/m1/validations', body: page([{ id: 'v1', result: 'CARD_REVOKED', provider: 'GOOGLE', createdAt: '2026-12-04T09:40:00Z' }, { id: 'v2', result: 'VALID', provider: 'APPLE', createdAt: '2026-12-04T09:35:00Z' }]) },
  ])
  renderDetail()
  const list = await screen.findByRole('list', { name: 'Cartões emitidos' })
  expect(within(list).getByText('Apple Wallet')).toBeInTheDocument()
  expect(within(list).getByText('Ativo')).toBeInTheDocument()
  expect(within(list).getByText('Revogado')).toBeInTheDocument()
  expect(within(list).getAllByText('(simulação)')).toHaveLength(2)
  const history = screen.getByRole('list', { name: 'Histórico de validações' })
  expect(within(history).getByText('Cartão revogado')).toBeInTheDocument()
  expect(within(history).getByText('Associado válido')).toBeInTheDocument()
})

test('reissue needs confirmation, then revokes and reports the queued invitation', async () => {
  const { called } = mockFetch([
    session,
    { path: '/api/v1/admin/members/m1', body: member },
    { path: '/api/v1/admin/members/m1/events', body: [] },
    { path: '/api/v1/admin/members/m1/passes', body: [pass()] },
    { path: '/api/v1/admin/members/m1/validations', body: page([]) },
    { method: 'POST', path: '/api/v1/admin/members/m1/passes/reissue', body: { revoked: 1, invitation: 'QUEUED' } },
  ])
  renderDetail()
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Reemitir cartão' }))
  expect(called('POST', '/api/v1/admin/members/m1/passes/reissue')).toHaveLength(0)
  await user.click(screen.getByRole('button', { name: 'Confirmar: reemitir cartão' }))
  expect(await screen.findByText(/1 cartão\(ões\) revogado\(s\)\. Foi colocado em fila um novo convite/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/members/m1/passes/reissue')).toHaveLength(1)
})

test('revoke is offered only while a card is live', async () => {
  mockFetch([
    session,
    { path: '/api/v1/admin/members/m1', body: member },
    { path: '/api/v1/admin/members/m1/events', body: [] },
    { path: '/api/v1/admin/members/m1/passes', body: [pass({ status: 'REVOKED' })] },
    { path: '/api/v1/admin/members/m1/validations', body: page([]) },
  ])
  renderDetail()
  await screen.findByRole('list', { name: 'Cartões emitidos' })
  expect(screen.queryByRole('button', { name: 'Revogar cartão' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Reemitir cartão' })).toBeInTheDocument()
})
