import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ApiError, apiFetch, errorMessage, setUnauthorizedHandler } from './api'
import { mockFetch, problem } from '../test/fetchMock'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/'
})
afterEach(() => {
  setUnauthorizedHandler(undefined)
  vi.unstubAllGlobals()
})

test('GET requests carry no CSRF header', async () => {
  document.cookie = 'XSRF-TOKEN=abc; path=/'
  const { calls } = mockFetch([{ path: '/api/x', body: { ok: true } }])
  await apiFetch('/api/x')
  expect(calls[0].headers['X-XSRF-TOKEN']).toBeUndefined()
})

test('mutations send the CSRF token from the cookie', async () => {
  document.cookie = `XSRF-TOKEN=${encodeURIComponent('t/o+k')}; path=/`
  const { calls } = mockFetch([{ method: 'POST', path: '/api/x', status: 204 }])
  await apiFetch('/api/x', { method: 'POST', json: { a: 1 } })
  expect(calls[0].headers['X-XSRF-TOKEN']).toBe('t/o+k')
  expect(calls[0].body).toEqual({ a: 1 })
})

test('fetches the session first when no CSRF cookie exists', async () => {
  const { calls } = mockFetch([
    { path: '/api/v1/auth/session', body: {}, reply: undefined },
    { method: 'POST', path: '/api/x', status: 204 },
  ])
  await apiFetch('/api/x', { method: 'POST' })
  expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual(['GET /api/v1/auth/session', 'POST /api/x'])
})

test('parses the §9.8 error format', async () => {
  document.cookie = 'XSRF-TOKEN=abc; path=/'
  mockFetch([
    {
      method: 'POST',
      path: '/api/x',
      ...problem(400, 'VALIDATION_ERROR', 'Um ou mais campos são inválidos.', [
        { field: 'email', code: 'EMAIL', message: 'Indique um email válido.' },
      ]),
    },
  ])
  const error = (await apiFetch('/api/x', { method: 'POST' }).catch((e) => e)) as ApiError
  expect(error).toBeInstanceOf(ApiError)
  expect(error.status).toBe(400)
  expect(error.code).toBe('VALIDATION_ERROR')
  expect(error.fieldMessage('email')).toBe('Indique um email válido.')
  expect(errorMessage(error)).toBe('Um ou mais campos são inválidos.')
})

test('exposes Retry-After on rate limiting', async () => {
  mockFetch([{ path: '/api/x', ...problem(429, 'RATE_LIMITED', 'Demasiados pedidos.'), headers: { 'Retry-After': '42' } }])
  const error = (await apiFetch('/api/x').catch((e) => e)) as ApiError
  expect(error.retryAfterSeconds).toBe(42)
})

test('notifies when the session is gone or the second factor is missing, but not for bad credentials', async () => {
  const handler = vi.fn()
  setUnauthorizedHandler(handler)
  mockFetch([
    { path: '/api/a', ...problem(401, 'UNAUTHENTICATED', 'x') },
    { path: '/api/b', ...problem(401, 'MFA_REQUIRED', 'x') },
    { path: '/api/c', ...problem(401, 'INVALID_CREDENTIALS', 'x') },
  ])
  await apiFetch('/api/a').catch(() => undefined)
  await apiFetch('/api/b').catch(() => undefined)
  expect(handler).toHaveBeenCalledTimes(2)
  await apiFetch('/api/c').catch(() => undefined)
  expect(handler).toHaveBeenCalledTimes(2)
})

test('network failures produce a generic pt-PT message without internals', async () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
  const error = (await apiFetch('/api/x').catch((e) => e)) as ApiError
  expect(errorMessage(error)).toMatch(/Não foi possível contactar o servidor/)
  expect(errorMessage(error)).not.toMatch(/Failed to fetch/)
})

test('non-JSON error bodies fall back to the generic copy', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<html>boom</html>', { status: 502 })))
  const error = (await apiFetch('/api/x').catch((e) => e)) as ApiError
  expect(error).toBeInstanceOf(ApiError)
  expect(error.message).toMatch(/erro inesperado/)
})
