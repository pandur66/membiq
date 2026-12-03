import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AppRoutes } from '../../App'
import { ANONYMOUS, mockFetch, problem, sessionWith, type MockRoute } from '../../test/fetchMock'

const EMPTY_PAGE = { items: [], page: 0, size: 25, totalItems: 0, totalPages: 0 }

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
})
afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <AppRoutes />
    </MemoryRouter>,
  )
}

const session = (body: unknown): MockRoute => ({ path: '/api/v1/auth/session', body })
const members: MockRoute = { path: '/api/v1/admin/members', body: EMPTY_PAGE }

test('anonymous visitors are sent to the login page', async () => {
  mockFetch([session(ANONYMOUS)])
  renderAt('/members')
  expect(await screen.findByRole('heading', { name: 'Iniciar sessão' })).toBeInTheDocument()
})

test('a password-only session is sent to the second factor instead of the admin area', async () => {
  mockFetch([session(sessionWith('CHALLENGE_REQUIRED')), members])
  renderAt('/members')
  expect(await screen.findByRole('heading', { name: 'Verificação em dois passos' })).toBeInTheDocument()
})

test('a session that must enrol is sent to enrolment', async () => {
  mockFetch([session(sessionWith('ENROLMENT_REQUIRED')), { method: 'POST', path: '/api/v1/auth/mfa/enrolment', body: { secret: 'JBSWY3DPEHPK3PXP', otpauthUri: 'otpauth://totp/Membiq:a?secret=JBSWY3DPEHPK3PXP' } }])
  renderAt('/members')
  expect(await screen.findByRole('heading', { name: 'Ativar verificação em dois passos' })).toBeInTheDocument()
})

test('login with a wrong password shows the server message and stays on the page', async () => {
  mockFetch([
    session(ANONYMOUS),
    { method: 'POST', path: '/api/v1/auth/login', ...problem(401, 'INVALID_CREDENTIALS', 'Email ou palavra-passe incorretos.') },
  ])
  renderAt('/login')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Email'), 'ana@example.test')
  await user.type(screen.getByLabelText('Palavra-passe'), 'wrong-password')
  await user.click(screen.getByRole('button', { name: 'Iniciar sessão' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Email ou palavra-passe incorretos.')
  expect(screen.getByRole('heading', { name: 'Iniciar sessão' })).toBeInTheDocument()
})

test('a locked account and rate limiting are explained', async () => {
  let attempt = 0
  mockFetch([
    session(ANONYMOUS),
    {
      method: 'POST',
      path: '/api/v1/auth/login',
      reply: () => (attempt++ === 0 ? problem(423, 'ACCOUNT_LOCKED', 'Conta bloqueada temporariamente.') : problem(429, 'RATE_LIMITED', 'x')),
    },
  ])
  renderAt('/login')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Email'), 'ana@example.test')
  await user.type(screen.getByLabelText('Palavra-passe'), 'whatever-password')
  await user.click(screen.getByRole('button', { name: 'Iniciar sessão' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Conta bloqueada temporariamente.')
})

test('login then TOTP challenge reaches the members list', async () => {
  let current: unknown = ANONYMOUS
  const { called } = mockFetch([
    { path: '/api/v1/auth/session', reply: () => ({ body: current }) },
    { method: 'POST', path: '/api/v1/auth/login', reply: () => ((current = sessionWith('CHALLENGE_REQUIRED')), { body: current }) },
    { method: 'POST', path: '/api/v1/auth/mfa/challenge', reply: () => ((current = sessionWith('VERIFIED')), { body: current }) },
    members,
  ])
  renderAt('/login')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Email'), 'ana@example.test')
  await user.type(screen.getByLabelText('Palavra-passe'), 'correct-horse-battery')
  await user.click(screen.getByRole('button', { name: 'Iniciar sessão' }))
  expect(await screen.findByRole('heading', { name: 'Verificação em dois passos' })).toBeInTheDocument()
  await user.type(screen.getByLabelText('Código de verificação'), '123456')
  await user.click(screen.getByRole('button', { name: 'Verificar' }))
  expect(await screen.findByRole('heading', { name: 'Associados' })).toBeInTheDocument()
  expect(called('POST', '/api/v1/auth/mfa/challenge')[0].body).toEqual({ code: '123456' })
  expect(called('POST', '/api/v1/auth/login')[0].headers['X-XSRF-TOKEN']).toBe('test-token')
})

test('a wrong second-factor code is reported and can be switched to a recovery code', async () => {
  mockFetch([
    session(sessionWith('CHALLENGE_REQUIRED')),
    { method: 'POST', path: '/api/v1/auth/mfa/challenge', ...problem(401, 'INVALID_MFA_CODE', 'O código não é válido. Tente novamente.') },
  ])
  renderAt('/mfa')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Código de verificação'), '000000')
  await user.click(screen.getByRole('button', { name: 'Verificar' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('O código não é válido.')
  await user.click(screen.getByRole('button', { name: 'Usar um código de recuperação' }))
  expect(screen.getByLabelText('Código de recuperação')).toBeInTheDocument()
})

test('enrolment shows a locally generated QR, the manual key and the recovery codes once', async () => {
  const codes = Array.from({ length: 10 }, (_, i) => `AAAA-BBBB-${String(1000 + i)}`)
  const { called } = mockFetch([
    session(sessionWith('ENROLMENT_REQUIRED')),
    { method: 'POST', path: '/api/v1/auth/mfa/enrolment', body: { secret: 'JBSWY3DPEHPK3PXP', otpauthUri: 'otpauth://totp/Membiq:ana?secret=JBSWY3DPEHPK3PXP&issuer=Membiq' } },
    { method: 'POST', path: '/api/v1/auth/mfa/enrolment/confirm', body: { recoveryCodes: codes, session: sessionWith('VERIFIED') } },
    members,
  ])
  renderAt('/mfa/enrol')
  const user = userEvent.setup()
  const qr = await screen.findByAltText(/Código QR/)
  expect(qr.getAttribute('src')).toMatch(/^data:image\/svg\+xml/) // no third-party QR service
  expect(await screen.findByLabelText('Chave de configuração')).toHaveTextContent('JBSWY3DPEHPK3PXP')
  await user.type(screen.getByLabelText('Código de 6 dígitos'), '654321')
  await user.click(screen.getByRole('button', { name: 'Confirmar e ativar' }))
  const list = await screen.findByRole('list', { name: 'Códigos de recuperação' })
  expect(list.querySelectorAll('li')).toHaveLength(10)
  expect(called('POST', '/api/v1/auth/mfa/enrolment/confirm')[0].body).toEqual({ code: '654321' })
  await user.click(screen.getByRole('button', { name: 'Guardei os códigos' }))
  expect(await screen.findByRole('heading', { name: 'Associados' })).toBeInTheDocument()
})

test('forgot password gives the same neutral message for any email', async () => {
  const { called } = mockFetch([session(ANONYMOUS), { method: 'POST', path: '/api/v1/auth/password/forgot', status: 202 }])
  renderAt('/forgot-password')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Email'), 'qualquer@example.test')
  await user.click(screen.getByRole('button', { name: 'Enviar ligação' }))
  expect(await screen.findByRole('status')).toHaveTextContent('Se existir uma conta com este email')
  expect(called('POST', '/api/v1/auth/password/forgot')[0].body).toEqual({ email: 'qualquer@example.test' })
})

test('reset reads the token from the URL fragment, removes it from the address bar and submits it', async () => {
  window.history.replaceState(null, '', '/admin/reset-password#token=abc_DEF-123')
  const { called } = mockFetch([session(ANONYMOUS), { method: 'POST', path: '/api/v1/auth/password/reset', status: 204 }])
  renderAt('/reset-password')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Nova palavra-passe'), 'a-long-new-passphrase')
  expect(window.location.hash).toBe('') // token no longer visible, so not kept in history or referrers
  const save = screen.getByRole('button', { name: 'Guardar palavra-passe' })
  expect(save).toBeDisabled()
  await user.type(screen.getByLabelText('Confirmar palavra-passe'), 'a-long-new-passphrase')
  await user.click(save)
  expect(await screen.findByRole('status')).toHaveTextContent('Palavra-passe definida')
  expect(called('POST', '/api/v1/auth/password/reset')[0].body).toEqual({ token: 'abc_DEF-123', newPassword: 'a-long-new-passphrase' })
})

test('reset validates length and confirmation before enabling submit', async () => {
  window.history.replaceState(null, '', '/admin/reset-password#token=abc')
  mockFetch([session(ANONYMOUS)])
  renderAt('/reset-password')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Nova palavra-passe'), 'short')
  expect(screen.getByText('Use pelo menos 12 caracteres.')).toBeInTheDocument()
  await user.clear(screen.getByLabelText('Nova palavra-passe'))
  await user.type(screen.getByLabelText('Nova palavra-passe'), 'a-long-new-passphrase')
  await user.type(screen.getByLabelText('Confirmar palavra-passe'), 'different-passphrase')
  expect(screen.getByText('As palavras-passe não coincidem.')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Guardar palavra-passe' })).toBeDisabled()
})

test('reset without a token explains the link is invalid', async () => {
  mockFetch([session(ANONYMOUS)])
  renderAt('/reset-password')
  expect(await screen.findByRole('alert')).toHaveTextContent('A ligação é inválida')
})

test('an expired reset link reports the server error and keeps the form', async () => {
  window.history.replaceState(null, '', '/admin/reset-password#token=expired')
  mockFetch([session(ANONYMOUS), { method: 'POST', path: '/api/v1/auth/password/reset', ...problem(400, 'INVALID_TOKEN', 'A ligação é inválida ou expirou. Peça uma nova ligação.') }])
  renderAt('/reset-password')
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Nova palavra-passe'), 'a-long-new-passphrase')
  await user.type(screen.getByLabelText('Confirmar palavra-passe'), 'a-long-new-passphrase')
  await user.click(screen.getByRole('button', { name: 'Guardar palavra-passe' }))
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('expirou'))
})

test('signing out returns to the login page', async () => {
  let current: unknown = sessionWith('VERIFIED')
  const { called } = mockFetch([
    { path: '/api/v1/auth/session', reply: () => ({ body: current }) },
    { method: 'POST', path: '/api/v1/auth/logout', reply: () => ((current = ANONYMOUS), { status: 204 }) },
    members,
  ])
  renderAt('/members')
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Terminar sessão' }))
  expect(await screen.findByRole('heading', { name: 'Iniciar sessão' })).toBeInTheDocument()
  expect(called('POST', '/api/v1/auth/logout')).toHaveLength(1)
})
