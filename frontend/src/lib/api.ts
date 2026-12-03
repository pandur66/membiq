export type FieldError = { field: string; code: string; message: string }

/** Error in the API format of SPECIFICATION.md §9.8. `detail` is already pt-PT copy. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fieldErrors: FieldError[]
  readonly retryAfterSeconds?: number

  constructor(
    status: number,
    code: string,
    detail: string,
    fieldErrors: FieldError[] = [],
    retryAfterSeconds?: number,
  ) {
    super(detail)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
    this.retryAfterSeconds = retryAfterSeconds
  }

  fieldMessage(field: string): string | undefined {
    return this.fieldErrors.find((e) => e.field === field)?.message
  }
}

const CSRF_COOKIE = 'XSRF-TOKEN'
const CSRF_HEADER = 'X-XSRF-TOKEN'

function readCookie(name: string): string | undefined {
  const match = document.cookie.split('; ').find((c) => c.startsWith(`${name}=`))
  return match ? decodeURIComponent(match.slice(name.length + 1)) : undefined
}

let unauthorizedHandler: (() => void) | undefined

/** Called when an API call finds the session gone or the second factor missing. */
export function setUnauthorizedHandler(handler: (() => void) | undefined) {
  unauthorizedHandler = handler
}

async function ensureCsrfToken(): Promise<string | undefined> {
  let token = readCookie(CSRF_COOKIE)
  if (!token) {
    // The session endpoint is public and makes the server issue the CSRF cookie.
    await fetch('/api/v1/auth/session', { credentials: 'same-origin' })
    token = readCookie(CSRF_COOKIE)
  }
  return token
}

type Options = {
  method?: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE'
  json?: unknown
  form?: FormData
  signal?: AbortSignal
}

export async function apiFetch<T>(path: string, options: Options = {}): Promise<T> {
  const method = options.method ?? 'GET'
  const headers: Record<string, string> = { Accept: 'application/json' }
  let body: BodyInit | undefined
  if (options.json !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.json)
  } else if (options.form) {
    body = options.form
  }
  if (method !== 'GET') {
    const token = await ensureCsrfToken()
    if (token) headers[CSRF_HEADER] = token
  }
  const response = await fetch(path, {
    method,
    headers,
    body,
    credentials: 'same-origin',
    signal: options.signal,
  })
  if (response.ok) {
    if (response.status === 204) return undefined as T
    const text = await response.text()
    return (text ? JSON.parse(text) : undefined) as T
  }
  let code = 'UNKNOWN_ERROR'
  let detail = 'Ocorreu um erro inesperado. Tente novamente.'
  let fieldErrors: FieldError[] = []
  try {
    const problem = await response.json()
    code = problem.code ?? code
    detail = problem.detail ?? detail
    fieldErrors = problem.fieldErrors ?? []
  } catch {
    // Non-JSON error body: keep the generic copy.
  }
  const retry = response.headers.get('Retry-After')
  const error = new ApiError(response.status, code, detail, fieldErrors, retry ? Number(retry) : undefined)
  if (response.status === 401 && (code === 'UNAUTHENTICATED' || code === 'MFA_REQUIRED')) {
    unauthorizedHandler?.()
  }
  throw error
}

/** Message safe to show to the user for any thrown value. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message
  return 'Não foi possível contactar o servidor. Verifique a ligação e tente novamente.'
}
