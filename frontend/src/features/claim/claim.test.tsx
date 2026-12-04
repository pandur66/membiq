import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ClaimRoutes } from '../../App'
import { mockFetch, problem } from '../../test/fetchMock'
import { resetClaimForTests } from './ClaimPage'

const preview = {
  organizationName: 'Associação Exemplo', primaryColor: '#0B6E69', memberDisplayName: 'Ana Silva', membershipNumberMasked: '•••142',
  validUntil: '2027-06-30', sessionExpiresAt: '2026-12-04T11:00:00Z',
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=test-token; path=/'
  resetClaimForTests()
  window.history.replaceState(null, '', '/claim/associacao-exemplo#token=secret-token-value')
})
afterEach(() => vi.unstubAllGlobals())

const renderClaim = () =>
  render(
    <StrictMode>
      <MemoryRouter initialEntries={['/claim/associacao-exemplo']}>
        <ClaimRoutes />
      </MemoryRouter>
    </StrictMode>,
  )

test('consumes the token exactly once (even in StrictMode), strips the fragment and shows the card preview', async () => {
  const { called } = mockFetch([{ method: 'POST', path: '/api/v1/public/claims/consume', body: preview }])
  renderClaim()
  expect(await screen.findByText('Ana Silva')).toBeInTheDocument()
  expect(screen.getByText(/Nº •••142/)).toBeInTheDocument()
  expect(screen.getByText(/Brevemente poderá adicionar o cartão/)).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Wallet/ })).not.toBeInTheDocument()
  const calls = called('POST', '/api/v1/public/claims/consume')
  expect(calls).toHaveLength(1)
  expect(calls[0].body).toEqual({ token: 'secret-token-value' })
  expect(window.location.hash).toBe('')
})

test('an invalid link offers a new-link request with a generic confirmation', async () => {
  const { called } = mockFetch([
    { method: 'POST', path: '/api/v1/public/claims/consume', ...problem(400, 'INVITATION_INVALID', 'A ligação é inválida, expirou ou já foi utilizada.') },
    { method: 'POST', path: '/api/v1/public/claims/request-link', status: 202 },
  ])
  renderClaim()
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText(/Número de associado/), '142')
  await user.type(screen.getByLabelText(/Email registado/), 'ana@example.test')
  await user.click(screen.getByRole('button', { name: 'Pedir nova ligação' }))
  expect(await screen.findByText('Se os dados corresponderem a um associado, enviámos uma nova ligação para o email registado.')).toBeInTheDocument()
  expect(called('POST', '/api/v1/public/claims/request-link')[0].body).toEqual({
    organizationSlug: 'associacao-exemplo', membershipNumber: '142', email: 'ana@example.test',
  })
  expect(window.location.hash).toBe('')
})
