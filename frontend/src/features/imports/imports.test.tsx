import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import type { ImportView } from '../../lib/types'
import { mockFetch, problem, sessionWith } from '../../test/fetchMock'

const session = { path: '/api/v1/auth/session', body: sessionWith('VERIFIED') }

const base: ImportView = {
  id: 'job-1', filename: 'socios.csv', mode: 'CREATE_ONLY', status: 'PREVIEWED', totalRows: 3, acceptedRows: 2, rejectedRows: 1,
  createRows: 2, updateRows: 0, unchangedRows: 0, defaultedStatusRows: 2, createdAt: '2026-12-04T10:00:00Z', expiresAt: '2026-12-04T11:00:00Z',
  completedAt: null,
  errors: [{ row: 4, field: 'email', code: 'INVALID_EMAIL', message: 'Email inválido.' }],
  warnings: [{ row: 2, field: 'email', code: 'SHARED_EMAIL', message: 'Email partilhado com outro associado.' }],
  rows: [
    { row: 2, action: 'CREATE', membershipNumber: '001', firstName: 'Ana', lastName: 'Silva', status: null, changedFields: [] },
    { row: 3, action: 'CREATE', membershipNumber: '002', firstName: 'João', lastName: 'Sá', status: null, changedFields: [] },
  ],
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => vi.unstubAllGlobals())

const renderPage = () =>
  render(
    <MemoryRouter initialEntries={['/imports']}>
      <AppRoutes />
    </MemoryRouter>,
  )

async function upload(user: ReturnType<typeof userEvent.setup>) {
  const file = new File(['membership_number;first_name\n001;Ana'], 'socios.csv', { type: 'text/csv' })
  await user.upload(await screen.findByLabelText('Ficheiro CSV'), file)
  await user.click(screen.getByRole('button', { name: 'Pré-visualizar' }))
}

test('commit stays disabled until every required confirmation is ticked, then shows the result', async () => {
  const completed = { ...base, status: 'COMPLETED', rows: [] }
  const { called } = mockFetch([
    session,
    { method: 'POST', path: '/api/v1/admin/imports/preview', body: base },
    { method: 'POST', path: '/api/v1/admin/imports/commit', body: completed },
  ])
  renderPage()
  const user = userEvent.setup()
  expect(await screen.findByRole('link', { name: 'Modelo (vírgula)' })).toHaveAttribute('href', '/api/v1/admin/imports/template?delimiter=comma')
  await upload(user)

  expect(await screen.findByText('Email inválido.')).toBeInTheDocument()
  expect(screen.getByText('Email partilhado com outro associado.')).toBeInTheDocument()
  const commit = screen.getByRole('button', { name: 'Confirmar importação' })
  expect(commit).toBeDisabled()

  await user.click(screen.getByLabelText(/ignorar as 1 linhas rejeitadas/))
  expect(commit).toBeDisabled()
  await user.click(screen.getByLabelText(/2 linhas sem estado entram como Ativo/))
  expect(commit).toBeEnabled()
  await user.click(commit)

  expect(await screen.findByText(/Importação concluída: 2 criados/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/admin/imports/commit')[0].body).toEqual({
    importId: 'job-1', confirm: true, skipRejectedRows: true, confirmDefaultStatusActive: true,
  })
  const form = called('POST', '/api/v1/admin/imports/preview')[0].body as FormData
  expect(form.get('mode')).toBe('CREATE_ONLY')
  expect(form.get('delimiter')).toBe('AUTO')
})

test('without rejected or defaulted rows no acknowledgement boxes are shown', async () => {
  mockFetch([
    session,
    { method: 'POST', path: '/api/v1/admin/imports/preview', body: { ...base, rejectedRows: 0, defaultedStatusRows: 0, errors: [] } },
  ])
  renderPage()
  const user = userEvent.setup()
  await upload(user)
  expect(await screen.findByRole('button', { name: 'Confirmar importação' })).toBeEnabled()
  expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
})

test('shows the server message when the file is rejected', async () => {
  mockFetch([
    session,
    { method: 'POST', path: '/api/v1/admin/imports/preview', ...problem(400, 'CSV_INVALID_ENCODING', 'O ficheiro não está em UTF-8. Guarde como CSV UTF-8.') },
  ])
  renderPage()
  await upload(userEvent.setup())
  expect(await screen.findByRole('alert')).toHaveTextContent('Guarde como CSV UTF-8')
})

test('paginates the preview rows client-side (50 per page)', async () => {
  const rows = Array.from({ length: 120 }, (_, i) => ({
    row: i + 2, action: 'CREATE' as const, membershipNumber: String(i).padStart(3, '0'), firstName: 'N', lastName: `L${i}`, status: null, changedFields: [],
  }))
  mockFetch([session, { method: 'POST', path: '/api/v1/admin/imports/preview', body: { ...base, rows, rejectedRows: 0, defaultedStatusRows: 0, errors: [] } }])
  renderPage()
  const user = userEvent.setup()
  await upload(user)
  expect(await screen.findByText('Página 1 de 3')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Seguinte' }))
  expect(screen.getByText('Página 2 de 3')).toBeInTheDocument()
  expect(screen.getByText('N L50')).toBeInTheDocument()
})
