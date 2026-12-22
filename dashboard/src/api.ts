export type Route = {
  id: string
  prefix: string
  enabled: boolean
  auth: 'PUBLIC' | 'API_KEY' | 'JWT' | 'EITHER'
  methods: string[]
  upstreams: string[]
  capacity: number
  refillPerSecond: number
  balance: 'ROUND_ROBIN' | 'LEAST_CONNECTIONS'
  algorithm: 'TOKEN_BUCKET' | 'SLIDING_WINDOW'
  windowSeconds: number
  cacheSeconds: number
}

export type Snapshot = { revision: number; routes: Route[] }
export type State = { activeRevision: number; sourceHealthy: boolean; upstreams: string[] }
type Sample = { metric: Record<string, string>; value: [number, string] }
export type Metrics = { requests: Sample[]; circuits: Sample[]; replicas: Sample[]; revisions: Sample[]; probes: Sample[] }

const messages: Record<string, string> = {
  unauthorized: 'The administrator token is invalid.',
  invalid_route: 'The route failed validation. Check its prefix, upstreams and policy settings.',
  revision_conflict: 'Another change was saved first. Refresh the route and edit the current revision.',
  route_id_exists: 'A route with this ID already exists.',
  control_store_unavailable: 'The route database is unavailable. Existing gateway routes remain active.',
}

export class ApiError extends Error {
  constructor(readonly status: number, code: string) {
    super(messages[code] ?? `The control plane returned HTTP ${status}.`)
  }
}

export async function api<T>(token: string, path: string, options?: { method: string; revision: number; route?: Route }): Promise<T> {
  const headers = new Headers({ Authorization: `Bearer ${token}`, Accept: 'application/json' })
  if (options) headers.set('If-Match', `"${options.revision}"`)
  if (options?.route) headers.set('Content-Type', 'application/json')
  const reply = await fetch(`/control/${path}`, {
    method: options?.method,
    headers,
    body: options?.route ? JSON.stringify(options.route) : undefined,
    cache: 'no-store',
    signal: AbortSignal.timeout(6500),
  })
  if (!reply.ok) {
    const error = await reply.json().catch(() => ({})) as { error?: string }
    throw new ApiError(reply.status, error.error ?? '')
  }
  return reply.json() as Promise<T>
}
