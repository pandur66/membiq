import { vi } from 'vitest'

export type MockRoute = {
  method?: string
  path: string | RegExp
  status?: number
  body?: unknown
  headers?: Record<string, string>
  /** Computes the response from the request body; takes precedence over `body`. */
  reply?: (body: unknown) => { status?: number; body?: unknown }
}

export type Call = { method: string; url: string; body: unknown; headers: Record<string, string> }

/** Replaces global fetch. Routes are matched first-to-last; unmatched calls fail the test loudly. */
export function mockFetch(routes: MockRoute[]) {
  const calls: Call[] = []
  const impl = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const method = (init?.method ?? 'GET').toUpperCase()
    const raw = init?.body
    const body = typeof raw === 'string' ? JSON.parse(raw) : raw
    calls.push({ method, url, body, headers: (init?.headers ?? {}) as Record<string, string> })
    const route = routes.find(
      (r) =>
        (r.method ?? 'GET') === method &&
        (typeof r.path === 'string' ? url === r.path || url.split('?')[0] === r.path : r.path.test(url)),
    )
    if (!route) throw new Error(`Unmocked fetch: ${method} ${url}`)
    const reply = route.reply?.(body)
    const status = reply?.status ?? route.status ?? 200
    const payload = reply ? reply.body : route.body
    return new Response(status === 204 || payload === undefined ? null : JSON.stringify(payload), {
      status,
      headers: { 'Content-Type': 'application/json', ...route.headers },
    })
  })
  vi.stubGlobal('fetch', impl)
  return { calls, impl, called: (method: string, path: string) => calls.filter((c) => c.method === method && c.url.split('?')[0] === path) }
}

export function problem(status: number, code: string, detail: string, fieldErrors: unknown[] = []) {
  return { status, body: { type: `https://layerone.pt/problems/${code}`, title: code, status, detail, code, fieldErrors } }
}

export const ANONYMOUS = { authenticated: false, displayName: null, email: null, role: null, organizationName: null, mfa: null }

export const sessionWith = (mfa: string) => ({
  authenticated: true,
  displayName: 'Ana Admin',
  email: 'ana@example.test',
  role: 'OWNER',
  organizationName: 'Associação Exemplo',
  mfa,
})
