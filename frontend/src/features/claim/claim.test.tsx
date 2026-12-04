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
  expect(screen.getByText(/as carteiras são simuladas/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Adicionar à Apple Wallet' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Adicionar à Google Wallet' })).toBeInTheDocument()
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

test('adds the card to both wallets in one visit and lets a failed attempt be retried', async () => {
  let appleCalls = 0
  const { called } = mockFetch([
    { method: 'POST', path: '/api/v1/public/claims/consume', body: preview },
    {
      method: 'POST',
      path: '/api/v1/public/claims/wallet-link',
      reply: (body) => {
        const provider = (body as { provider: string }).provider
        if (provider === 'APPLE' && ++appleCalls === 1) return problem(502, 'WALLET_UNAVAILABLE', 'Não foi possível preparar o cartão para a carteira escolhida.')
        return { body: { provider, integration: 'FAKE', fake: true, addUrl: `https://fake-wallet.invalid/${provider.toLowerCase()}/x` } }
      },
    },
  ])
  renderClaim()
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Adicionar à Apple Wallet' }))
  expect(await screen.findByText('Não foi possível preparar o cartão para a carteira escolhida.')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Tentar novamente: Apple Wallet' }))
  expect(await screen.findByText(/Cartão preparado na Apple Wallet de demonstração \(simulação\)/)).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Adicionar à Google Wallet' }))
  expect(await screen.findByText(/Cartão preparado na Google Wallet de demonstração/)).toBeInTheDocument()
  expect(called('POST', '/api/v1/public/claims/wallet-link').map((c) => c.body)).toEqual([{ provider: 'APPLE' }, { provider: 'APPLE' }, { provider: 'GOOGLE' }])
})
