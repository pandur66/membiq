import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import { mockFetch, problem, sessionWith } from '../../test/fetchMock'

const organisation = (over: Record<string, unknown> = {}) => ({
  id: 'o1', name: 'Associação Exemplo', legalName: null, slug: 'exemplo', primaryColor: '#0B6E69', contactEmail: null,
  websiteUrl: null, partnerDirectoryUrl: null, timezone: 'Europe/Lisbon', hasLogo: false, logoUrl: null, ...over,
})
const session = { path: '/api/v1/auth/session', body: sessionWith('VERIFIED') }

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => vi.unstubAllGlobals())

const renderPage = () =>
  render(
    <MemoryRouter initialEntries={['/organisation']}>
      <AppRoutes />
    </MemoryRouter>,
  )

test('loads and saves organisation settings', async () => {
  const { called } = mockFetch([session, { path: '/api/v1/admin/organization', body: organisation() }, { method: 'PATCH', path: '/api/v1/admin/organization', body: organisation({ name: 'Nova Associação', contactEmail: 'geral@example.test' }) }])
  renderPage()
  const user = userEvent.setup()
  const name = await screen.findByLabelText(/^Nome/)
  expect(name).toHaveValue('Associação Exemplo')
  await user.clear(name)
  await user.type(name, 'Nova Associação')
  await user.type(screen.getByLabelText('Email de contacto'), 'geral@example.test')
  await user.click(screen.getByRole('button', { name: 'Guardar alterações' }))
  expect(await screen.findByText('Alterações guardadas.')).toBeInTheDocument()
  expect(called('PATCH', '/api/v1/admin/organization')[0].body).toMatchObject({ name: 'Nova Associação', contactEmail: 'geral@example.test', primaryColor: '#0B6E69' })
})

test('shows field errors from the API next to the fields', async () => {
  mockFetch([
    session,
    { path: '/api/v1/admin/organization', body: organisation() },
    { method: 'PATCH', path: '/api/v1/admin/organization', ...problem(400, 'VALIDATION_ERROR', 'Um ou mais campos são inválidos.', [{ field: 'primaryColor', code: 'PATTERN', message: 'Indique uma cor no formato #RRGGBB.' }]) },
  ])
  renderPage()
  const user = userEvent.setup()
  await user.clear(await screen.findByLabelText(/Cor principal/))
  await user.type(screen.getByLabelText(/Cor principal/), 'red')
  await user.click(screen.getByRole('button', { name: 'Guardar alterações' }))
  expect(await screen.findByText('Indique uma cor no formato #RRGGBB.')).toBeInTheDocument()
})

test('uploads a logo as multipart form data and can remove it', async () => {
  const { called } = mockFetch([
    session,
    { path: '/api/v1/admin/organization', body: organisation() },
    { method: 'PUT', path: '/api/v1/admin/organization/logo', body: organisation({ hasLogo: true, logoUrl: '/api/v1/admin/organization/logo' }) },
    { method: 'DELETE', path: '/api/v1/admin/organization/logo', status: 204 },
  ])
  renderPage()
  const user = userEvent.setup()
  const file = new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], 'logo.png', { type: 'image/png' })
  await user.upload(await screen.findByLabelText('Carregar imagem'), file)
  const img = await screen.findByAltText(/Logótipo de Associação Exemplo/)
  expect(img.getAttribute('src')).toMatch(/^\/api\/v1\/admin\/organization\/logo\?v=/)
  const sent = called('PUT', '/api/v1/admin/organization/logo')[0].body as FormData
  expect(sent).toBeInstanceOf(FormData)
  expect((sent.get('file') as File).name).toBe('logo.png')
  await user.click(screen.getByRole('button', { name: 'Remover logótipo' }))
  await waitFor(() => expect(screen.getByText('Sem logótipo.')).toBeInTheDocument())
})

test('reports an invalid logo from the server', async () => {
  mockFetch([
    session,
    { path: '/api/v1/admin/organization', body: organisation() },
    { method: 'PUT', path: '/api/v1/admin/organization/logo', ...problem(400, 'INVALID_IMAGE', 'Formato não suportado. Utilize PNG ou JPEG.') },
  ])
  renderPage()
  const user = userEvent.setup({ applyAccept: false })
  await user.upload(await screen.findByLabelText('Carregar imagem'), new File(['<svg/>'], 'logo.svg', { type: 'image/svg+xml' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Formato não suportado')
})
