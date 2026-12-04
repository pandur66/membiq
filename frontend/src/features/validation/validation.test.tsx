import { render, screen } from '@testing-library/react'
import { StrictMode } from 'react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ValidationRoutes } from '../../App'
import { mockFetch, problem } from '../../test/fetchMock'
import { resetValidationForTests } from './ValidatePage'

const result = (over: Record<string, unknown> = {}) => ({
  valid: true, displayStatus: 'MEMBER_VALID', memberDisplayName: 'Ana Silva', membershipNumberDisplay: '•••142', validUntil: '2027-06-30', checkedAt: '2026-12-04T10:00:00Z', ...over,
})

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
  resetValidationForTests()
  window.history.replaceState(null, '', '/v#opaque-token-value')
})
afterEach(() => vi.unstubAllGlobals())

const renderPage = () =>
  render(
    <StrictMode>
      <MemoryRouter initialEntries={['/v']}>
        <ValidationRoutes />
      </MemoryRouter>
    </StrictMode>,
  )

test('posts the fragment token once (body, never path), strips it and shows a large valid state with minimal data', async () => {
  const { called, calls } = mockFetch([{ method: 'POST', path: '/api/v1/public/validation', body: result() }])
  renderPage()
  expect(await screen.findByRole('heading', { name: 'Associado válido' })).toBeInTheDocument()
  expect(screen.getByText('Ana Silva')).toBeInTheDocument()
  expect(screen.getByText('•••142')).toBeInTheDocument()
  expect(screen.getByText('30/06/2027')).toBeInTheDocument()
  expect(screen.getByText(/Verificado em/)).toBeInTheDocument()
  const sent = called('POST', '/api/v1/public/validation')
  expect(sent).toHaveLength(1) // StrictMode must not validate twice
  expect(sent[0].body).toEqual({ token: 'opaque-token-value' })
  expect(calls.every((c) => !c.url.includes('opaque-token-value'))).toBe(true)
  expect(window.location.hash).toBe('')
})

test.each([
  ['MEMBERSHIP_INACTIVE', 'Associação inativa'],
  ['CARD_REVOKED', 'Cartão revogado'],
  ['CARD_INVALID', 'Cartão inválido'],
])('shows %s as icon + text, with no member data', async (displayStatus, label) => {
  mockFetch([{ method: 'POST', path: '/api/v1/public/validation', body: result({ valid: false, displayStatus, memberDisplayName: null, membershipNumberDisplay: null, validUntil: null }) }])
  renderPage()
  expect(await screen.findByRole('heading', { name: label })).toBeInTheDocument()
  expect(screen.queryByText('Ana Silva')).not.toBeInTheDocument()
  expect(document.querySelector('svg[aria-hidden="true"]')).not.toBeNull()
})

test('a page opened without a token reads as an invalid card and calls nothing', async () => {
  window.history.replaceState(null, '', '/v')
  const { calls } = mockFetch([])
  renderPage()
  expect(await screen.findByRole('heading', { name: 'Cartão inválido' })).toBeInTheDocument()
  expect(calls).toHaveLength(0)
})

test('rate limiting and server errors get a plain message', async () => {
  mockFetch([{ method: 'POST', path: '/api/v1/public/validation', ...problem(429, 'RATE_LIMITED', 'Demasiados pedidos.') }])
  renderPage()
  expect(await screen.findByRole('alert')).toHaveTextContent('Demasiados pedidos. Aguarde um momento')
})

test('opening another QR in the same tab (fragment-only navigation) validates it again', async () => {
  let n = 0
  const { called } = mockFetch([
    {
      method: 'POST',
      path: '/api/v1/public/validation',
      reply: () => ({ body: ++n === 1 ? result() : result({ valid: false, displayStatus: 'CARD_REVOKED', memberDisplayName: null, membershipNumberDisplay: null, validUntil: null }) }),
    },
  ])
  renderPage()
  expect(await screen.findByRole('heading', { name: 'Associado válido' })).toBeInTheDocument()
  window.location.hash = '#second-token'
  window.dispatchEvent(new HashChangeEvent('hashchange'))
  expect(await screen.findByRole('heading', { name: 'Cartão revogado' })).toBeInTheDocument()
  expect(called('POST', '/api/v1/public/validation').map((c) => c.body)).toEqual([{ token: 'opaque-token-value' }, { token: 'second-token' }])
  expect(window.location.hash).toBe('')
})

test('a slow answer for an earlier scan never overwrites the result of the latest scan', async () => {
  let releaseFirst: () => void = () => {}
  const firstGate = new Promise<void>((resolve) => (releaseFirst = resolve))
  let n = 0
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => {
      const mine = ++n
      if (mine === 1) await firstGate
      const body = mine === 1 ? result() : result({ valid: false, displayStatus: 'CARD_REVOKED', memberDisplayName: null, membershipNumberDisplay: null, validUntil: null })
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }),
  )
  renderPage()
  await vi.waitFor(() => expect(n).toBe(1))
  window.location.hash = '#second-token'
  window.dispatchEvent(new HashChangeEvent('hashchange'))
  expect(await screen.findByRole('heading', { name: 'Cartão revogado' })).toBeInTheDocument()
  releaseFirst() // the first scan's answer arrives last
  await new Promise((r) => setTimeout(r, 50))
  expect(screen.getByRole('heading', { name: 'Cartão revogado' })).toBeInTheDocument()
  expect(screen.queryByText('Ana Silva')).not.toBeInTheDocument()
})
