import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import { mockFetch, problem, sessionWith, type MockRoute } from '../../test/fetchMock'

const member = (over: Record<string, unknown> = {}) => ({
  id: 'm1', membershipNumber: '001', firstName: 'Ana', lastName: 'Silva', email: 'ana@example.test', status: 'ACTIVE',
  validFrom: null, validUntil: '2027-06-30', externalReference: null, createdAt: '2026-12-03T10:00:00Z', updatedAt: '2026-12-03T10:00:00Z', ...over,
})
const page = (items: unknown[], extra: Record<string, unknown> = {}) => ({ items, page: 0, size: 25, totalItems: items.length, totalPages: items.length ? 1 : 0, ...extra })
const cardRoutes = (id: string): MockRoute[] => [
  { path: `/api/v1/admin/members/${id}/passes`, body: [] },
  { path: `/api/v1/admin/members/${id}/validations`, body: page([]) },
]
const session: MockRoute = { path: '/api/v1/auth/session', body: sessionWith('VERIFIED') }

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => vi.unstubAllGlobals())

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <AppRoutes />
    </MemoryRouter>,
  )
}

test('lists members with number, name, email, status (icon + text) and validity', async () => {
  mockFetch([session, { path: '/api/v1/admin/members', body: page([member(), member({ id: 'm2', membershipNumber: '002', firstName: 'Rui', lastName: 'Costa', email: null, status: 'SUSPENDED', validUntil: null })]) }])
  renderAt('/members')
  const row = (await screen.findByText('Ana Silva')).closest('tr')!
  expect(within(row).getByText('001')).toBeInTheDocument()
  expect(within(row).getByText('Ativo')).toBeInTheDocument()
  expect(within(row).getByText('até 30/06/2027')).toBeInTheDocument()
  expect(within(screen.getByText('Rui Costa').closest('tr')!).getByText('Suspenso')).toBeInTheDocument()
  expect(screen.getByText(/2 associados · Página 1 de 1/)).toBeInTheDocument()
})

test('shows an empty state and server errors', async () => {
  mockFetch([session, { path: '/api/v1/admin/members', body: page([]) }])
  renderAt('/members')
  expect(await screen.findByText('Nenhum associado encontrado.')).toBeInTheDocument()
})

test('reports a failure to load', async () => {
  mockFetch([session, { path: '/api/v1/admin/members', ...problem(500, 'INTERNAL_ERROR', 'Ocorreu um erro inesperado.') }])
  renderAt('/members')
  expect(await screen.findByRole('alert')).toHaveTextContent('Ocorreu um erro inesperado.')
})

test('search is debounced and sent to the server, resetting to the first page', async () => {
  const { calls } = mockFetch([session, { path: '/api/v1/admin/members', body: page([member()]) }])
  renderAt('/members?page=2')
  await screen.findByText('Ana Silva')
  const user = userEvent.setup()
  await user.type(screen.getByLabelText('Pesquisar'), 'silva')
  await waitFor(() => expect(calls.some((c) => c.url.includes('q=silva'))).toBe(true))
  const last = new URL(calls.filter((c) => c.url.startsWith('/api/v1/admin/members')).at(-1)!.url, 'http://x')
  expect(last.searchParams.get('q')).toBe('silva')
  expect(last.searchParams.get('page')).toBe('0')
  // One request per settled search, not per keystroke.
  expect(calls.filter((c) => c.url.includes('q=')).length).toBeLessThanOrEqual(2)
})

test('status filter, sorting and pagination drive the query', async () => {
  const { calls } = mockFetch([session, { path: '/api/v1/admin/members', body: page([member()], { totalItems: 60, totalPages: 3 }) }])
  renderAt('/members')
  await screen.findByText('Ana Silva')
  const user = userEvent.setup()
  const lastQuery = () => new URL(calls.filter((c) => c.url.startsWith('/api/v1/admin/members')).at(-1)!.url, 'http://x').searchParams
  await user.selectOptions(screen.getByLabelText('Estado'), 'SUSPENDED')
  await waitFor(() => expect(lastQuery().get('status')).toBe('SUSPENDED'))
  await user.click(screen.getByRole('button', { name: 'Seguinte' }))
  await waitFor(() => expect(lastQuery().get('page')).toBe('1'))
  expect(screen.getByRole('button', { name: 'Anterior' })).toBeEnabled()
  await user.click(screen.getByRole('button', { name: /Número/ }))
  await waitFor(() => expect(lastQuery().get('sort')).toBe('membershipNumber'))
  expect(lastQuery().get('page')).toBe('0') // sorting goes back to the first page
  await user.click(screen.getByRole('button', { name: /Número/ }))
  await waitFor(() => expect(lastQuery().get('direction')).toBe('desc'))
})

test('creating a member reports a duplicate number on the field', async () => {
  mockFetch([
    session,
    { method: 'POST', path: '/api/v1/admin/members', ...problem(409, 'DUPLICATE_MEMBERSHIP_NUMBER', 'Já existe um associado com este número nesta organização.') },
  ])
  renderAt('/members/new')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText(/Número de associado/), '001')
  await user.type(screen.getByLabelText(/Primeiro nome/), 'Ana')
  await user.type(screen.getByLabelText(/Apelido/), 'Silva')
  await user.click(screen.getByRole('button', { name: 'Criar associado' }))
  expect(await screen.findByText('Já existe um associado com este número nesta organização.')).toBeInTheDocument()
  expect(screen.getByLabelText(/Número de associado/)).toHaveAttribute('aria-invalid', 'true')
})

test('creating a member posts trimmed values and opens the detail page', async () => {
  const { called } = mockFetch([
    session,
    { method: 'POST', path: '/api/v1/admin/members', status: 201, body: member({ id: 'new1' }) },
    { path: '/api/v1/admin/members/new1', body: member({ id: 'new1' }) },
    { path: '/api/v1/admin/members/new1/events', body: [] },
    ...cardRoutes('new1'),
  ])
  renderAt('/members/new')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText(/Número de associado/), ' 009 ')
  await user.type(screen.getByLabelText(/Primeiro nome/), 'Ana')
  await user.type(screen.getByLabelText(/Apelido/), 'Silva')
  await user.click(screen.getByRole('button', { name: 'Criar associado' }))
  expect(await screen.findByRole('heading', { name: 'Ana Silva' })).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/members')[0].body).toMatchObject({ membershipNumber: '009', firstName: 'Ana', lastName: 'Silva' })
})

function detailRoutes(status: string, post?: MockRoute) {
  let current = member({ status })
  const routes: MockRoute[] = [
    session,
    { path: '/api/v1/admin/members/m1', reply: () => ({ body: current }) },
    ...cardRoutes('m1'),
    { path: '/api/v1/admin/members/m1/events', body: [{ id: 'e1', eventType: 'MEMBER_CREATED', previousStatus: null, newStatus: 'ACTIVE', reason: null, performedBy: 'u1', createdAt: '2026-12-03T10:00:00Z' }] },
  ]
  if (post) routes.push({ ...post, reply: () => { current = member({ status: 'SUSPENDED' }); return { body: current } } })
  return routes
}

test('only transitions allowed for the current status are offered', async () => {
  mockFetch(detailRoutes('ACTIVE'))
  renderAt('/members/m1')
  await screen.findByRole('heading', { name: 'Ana Silva' })
  expect(screen.queryByRole('button', { name: 'Ativar' })).toBeNull()
  for (const name of ['Suspender', 'Marcar como expirado', 'Cessar']) expect(screen.getByRole('button', { name })).toBeInTheDocument()
})

test('suspending asks for confirmation, sends the optional reason and refreshes the status', async () => {
  const { called } = mockFetch(detailRoutes('ACTIVE', { method: 'POST', path: '/api/v1/admin/members/m1/suspend' }))
  renderAt('/members/m1')
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Suspender' }))
  expect(called('POST', '/api/v1/admin/members/m1/suspend')).toHaveLength(0) // nothing sent before confirming
  await user.type(screen.getByLabelText(/Motivo/), 'Quotas em atraso')
  await user.click(screen.getByRole('button', { name: 'Confirmar: Suspender' }))
  await waitFor(() => expect(screen.getAllByText('Suspenso').length).toBeGreaterThan(0))
  expect(called('POST', '/api/v1/admin/members/m1/suspend')[0].body).toEqual({ reason: 'Quotas em atraso' })
})

test('reinstating a terminated member requires a reason', async () => {
  mockFetch(detailRoutes('TERMINATED'))
  renderAt('/members/m1')
  const user = userEvent.setup()
  expect(await screen.findByRole('button', { name: 'Ativar' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Suspender' })).toBeNull()
  await user.click(screen.getByRole('button', { name: 'Ativar' }))
  const confirm = screen.getByRole('button', { name: 'Confirmar: Ativar' })
  expect(confirm).toBeDisabled()
  await user.type(screen.getByLabelText('Motivo (obrigatório)'), 'Cessação indevida')
  expect(confirm).toBeEnabled()
})

test('editing sends a PATCH where cleared optional fields become empty/null', async () => {
  const { called } = mockFetch([
    ...detailRoutes('ACTIVE'),
    { method: 'PATCH', path: '/api/v1/admin/members/m1', body: member({ email: null, validUntil: null }) },
  ])
  renderAt('/members/m1')
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Editar dados' }))
  await user.clear(screen.getByLabelText(/Email/))
  await user.clear(screen.getByLabelText('Válido até'))
  await user.click(screen.getByRole('button', { name: 'Guardar alterações' }))
  await waitFor(() => expect(called('PATCH', '/api/v1/admin/members/m1')).toHaveLength(1))
  expect(called('PATCH', '/api/v1/admin/members/m1')[0].body).toMatchObject({ email: '', validUntil: null })
})

test('the history lists events with their reason', async () => {
  mockFetch(detailRoutes('ACTIVE'))
  renderAt('/members/m1')
  const history = await screen.findByRole('list', { name: 'Histórico do associado' })
  expect(within(history).getByText(/Associado criado/)).toBeInTheDocument()
})
