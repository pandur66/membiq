import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import { mockFetch, problem, sessionWith } from '../../test/fetchMock'

const users = [
  { userId: 'u1', email: 'ana@example.test', displayName: 'Ana Admin', role: 'OWNER', status: 'ACTIVE', mfaEnabled: true },
  { userId: 'u2', email: 'rui@example.test', displayName: 'Rui Admin', role: 'ADMIN', status: 'ACTIVE', mfaEnabled: true },
  { userId: 'u3', email: 'eva@example.test', displayName: 'Eva Admin', role: 'ADMIN', status: 'ACTIVE', mfaEnabled: false },
]
const session = { path: '/api/v1/auth/session', body: sessionWith('VERIFIED') }

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => vi.unstubAllGlobals())

const renderPage = () =>
  render(
    <MemoryRouter initialEntries={['/users']}>
      <AppRoutes />
    </MemoryRouter>,
  )

test('lists users and offers MFA reset only for other users with MFA', async () => {
  mockFetch([session, { path: '/api/v1/admin/users', body: users }])
  renderPage()
  expect(await screen.findByText('Rui Admin')).toBeInTheDocument()
  expect(screen.getAllByRole('button', { name: /Repor MFA/ })).toHaveLength(1)
  expect(screen.getByRole('button', { name: 'Repor MFA de Rui Admin' })).toBeInTheDocument()
})

test('invites an administrator and reloads the list', async () => {
  const { called } = mockFetch([
    session,
    { path: '/api/v1/admin/users', body: users },
    { method: 'POST', path: '/api/v1/admin/users', status: 201, body: { ...users[2], email: 'novo@example.test' } },
  ])
  renderPage()
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText(/^Nome/), 'Novo Admin')
  await user.type(screen.getByLabelText(/^Email/), 'novo@example.test')
  await user.click(screen.getByRole('button', { name: 'Enviar convite' }))
  expect(await screen.findByText(/Convite enviado para novo@example.test/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/users')[0].body).toEqual({ email: 'novo@example.test', displayName: 'Novo Admin', role: 'ADMIN' })
})

test('shows the API error when the email is already in use', async () => {
  mockFetch([
    session,
    { path: '/api/v1/admin/users', body: users },
    { method: 'POST', path: '/api/v1/admin/users', ...problem(409, 'EMAIL_IN_USE', 'Já existe uma conta com este email.') },
  ])
  renderPage()
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText(/^Nome/), 'Rui')
  await user.type(screen.getByLabelText(/^Email/), 'rui@example.test')
  await user.click(screen.getByRole('button', { name: 'Enviar convite' }))
  expect(await screen.findByText('Já existe uma conta com este email.')).toBeInTheDocument()
})

test('resets MFA only after confirmation', async () => {
  const { called } = mockFetch([
    session,
    { path: '/api/v1/admin/users', body: users },
    { method: 'POST', path: '/api/v1/admin/users/u2/mfa/reset', status: 204 },
  ])
  renderPage()
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Repor MFA de Rui Admin' }))
  expect(called('POST', '/api/v1/admin/users/u2/mfa/reset')).toHaveLength(0)
  await user.click(screen.getByRole('button', { name: 'Confirmar reposição' }))
  expect(await screen.findByText(/Autenticação de dois fatores de Rui Admin reposta/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/users/u2/mfa/reset')).toHaveLength(1)
})

test('administrators who are not owners cannot invite or reset', async () => {
  mockFetch([
    { path: '/api/v1/auth/session', body: { ...sessionWith('VERIFIED'), role: 'ADMIN', email: 'rui@example.test' } },
    { path: '/api/v1/admin/users', body: users },
  ])
  renderPage()
  const table = await screen.findByRole('table')
  expect(within(table).getByText('Ana Admin')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Enviar convite' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Repor MFA/ })).not.toBeInTheDocument()
})
