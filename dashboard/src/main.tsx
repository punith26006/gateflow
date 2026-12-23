import { StrictMode, useCallback, useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { createRoot } from 'react-dom/client'
import { ApiError, api } from './api'
import type { Metrics, Route, Snapshot, State } from './api'
import './styles.css'

const allMethods = ['GET', 'HEAD', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS']
const number = new Intl.NumberFormat(undefined, { maximumFractionDigits: 0 })
const blank: Route = {
  id: '', prefix: '', auth: 'PUBLIC', methods: ['GET', 'HEAD'], enabled: true, upstreams: [],
  capacity: 100, refillPerSecond: 25, algorithm: 'TOKEN_BUCKET', windowSeconds: 0, balance: 'ROUND_ROBIN', cacheSeconds: 0,
}

type Editor = { draft: Route; editing: boolean; revision: number }
type View = 'routes' | 'upstreams'

function Brand() {
  return <div className="brand"><span className="mark" aria-hidden="true"><i /><i /><i /></span><span>GateFlow</span></div>
}

function Login({ onLogin }: { onLogin: (token: string, data: Snapshot) => void }) {
  const [token, setToken] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function signIn(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      onLogin(token.trim(), await api<Snapshot>(token.trim(), 'routes'))
    } catch (failure) {
      setError(text(failure))
    } finally {
      setBusy(false)
    }
  }

  return <main className="login">
    <section className="panel login-card">
      <Brand />
      <h1>Sign in to administration</h1>
      <p>Use the administrator token generated for this local deployment.</p>
      <form onSubmit={signIn}>
        <label htmlFor="admin-token">Administrator token</label>
        <input id="admin-token" type="password" autoComplete="off" required value={token}
          onChange={event => setToken(event.target.value)} />
        {error && <p role="alert" className="error">{error}</p>}
        <button className="primary w-full" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
      </form>
    </section>
  </main>
}

function text(value: unknown) {
  return value instanceof Error ? value.message : 'The request failed.'
}

function App() {
  const session = useRef<object | null>(null)
  const [token, setToken] = useState('')
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null)
  const [state, setState] = useState<State | null>(null)
  const [metrics, setMetrics] = useState<Metrics | null>(null)
  const [view, setView] = useState<View>('routes')
  const [search, setSearch] = useState('')
  const [editor, setEditor] = useState<Editor | null>(null)
  const [deleting, setDeleting] = useState<{ route: Route; revision: number } | null>(null)
  const [problem, setProblem] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)

  const applySnapshot = useCallback((next: Snapshot) => {
    setSnapshot(previous => previous && previous.revision > next.revision ? previous : next)
  }, [])

  const refresh = useCallback(async () => {
    const activeSession = session.current
    if (!token || !activeSession) return
    const results = await Promise.allSettled([
      api<Snapshot>(token, 'routes'), api<State>(token, 'state'), api<Metrics>(token, 'metrics'),
    ] as const)
    if (session.current !== activeSession) return
    if (results[0].status === 'fulfilled') applySnapshot(results[0].value)
    setState(results[1].status === 'fulfilled' ? results[1].value : null)
    setMetrics(results[2].status === 'fulfilled' ? results[2].value : null)
  }, [token, applySnapshot])

  useEffect(() => {
    if (!token) return
    void refresh()
    const interval = window.setInterval(() => void refresh(), 4000)
    return () => window.clearInterval(interval)
  }, [token, refresh])

  if (!token || !snapshot) {
    return <Login onLogin={(value, data) => {
      session.current = {}
      setToken(value)
      setSnapshot(data)
      setProblem('')
    }} />
  }

  const filtered = snapshot.routes.filter(route => `${route.id} ${route.prefix}`.toLowerCase().includes(search.toLowerCase()))
  const requests = new Map(metrics?.requests.map(sample => [sample.metric.route, Number(sample.value[1])]))
  const total = [...requests.values()].reduce((left, right) => left + right, 0)
  const healthy = metrics?.replicas.filter(sample => sample.value[1] === '1').length
  const circuitStates = metrics?.circuits ?? []

  async function mutate(method: string, route: Route, revision: number) {
    const activeSession = session.current
    if (!activeSession) return
    setBusy(true)
    setProblem('')
    setNotice('')
    try {
      const endpoint = method === 'POST' ? 'routes' : `routes/${encodeURIComponent(route.id)}`
      const result = await api<Snapshot>(token, endpoint, { method, revision, route: method === 'DELETE' ? undefined : route })
      if (session.current !== activeSession) return
      applySnapshot(result)
      setEditor(null)
      setDeleting(null)
      setNotice(method === 'DELETE' ? `Deleted ${route.id}.` : `Saved ${route.id}.`)
      void refresh()
    } catch (failure) {
      if (session.current !== activeSession) return
      setProblem(text(failure))
      if (failure instanceof ApiError && failure.status === 412) {
        setEditor(null)
        setDeleting(null)
        void refresh()
      }
    } finally {
      if (session.current === activeSession) setBusy(false)
    }
  }

  function signOut() {
    session.current = null
    setToken('')
    setSnapshot(null)
    setState(null)
    setMetrics(null)
    setEditor(null)
    setDeleting(null)
    setNotice('')
    setProblem('')
    setBusy(false)
    setSearch('')
    setView('routes')
  }

  return <div className="app-shell">
    <aside className="sidebar">
      <Brand />
      <nav aria-label="Administration">
        <button className={view === 'routes' ? 'nav-active' : ''} onClick={() => setView('routes')}><span aria-hidden="true">⇢</span> Routes</button>
        <button className={view === 'upstreams' ? 'nav-active' : ''} onClick={() => setView('upstreams')}><span aria-hidden="true">⌁</span> Upstreams</button>
      </nav>
      <button className="logout" onClick={signOut}>Sign out</button>
    </aside>
    <main className="workspace">
      <div className="topline">
        <span>Administration</span>
        <span className={`pill ${state?.sourceHealthy ? 'good' : 'warn'}`}>
          <i />{state?.sourceHealthy ? 'Control plane online' : 'Control plane unavailable'}
        </span>
      </div>
      <header className="page-heading">
        <div>
          <h1>{view === 'routes' ? 'Routes' : 'Upstream health'}</h1>
          <p>{view === 'routes' ? 'Manage routing, access and quotas across gateway replicas.' : 'Inspect each replica’s view of the upstream circuits.'}</p>
        </div>
        {view === 'routes' && <button className="primary" disabled={!state?.sourceHealthy}
          onClick={() => { setProblem(''); setEditor({ draft: { ...blank }, editing: false, revision: snapshot.revision }) }}>＋ New route</button>}
      </header>
      <section className="stats" aria-label="Gateway overview">
        <Stat label="Active routes" value={snapshot.routes.filter(route => route.enabled).length} detail={`${snapshot.routes.length} configured · Revision ${snapshot.revision}`} />
        <Stat label="Gateway replicas" value={healthy === undefined ? '—' : `${healthy} / 2`} detail="Prometheus scrape status" />
        <Stat label="Requests observed" value={metrics ? number.format(total) : '—'} detail="Current replica counters" />
        <Stat label="Open circuits" value={metrics ? circuitStates.filter(item => item.value[1] === '1').length : '—'} detail="Across configured upstreams" />
      </section>
      {!editor && !deleting && problem && <p className="error inline" role="alert">{problem}</p>}
      {notice && <p className="notice inline" role="status">{notice}</p>}
      {view === 'routes' ? <section className="panel">
        <div className="panel-head">
          <h2>Route configuration</h2>
          <input aria-label="Filter routes" placeholder="Filter routes…" value={search} onChange={event => setSearch(event.target.value)} />
        </div>
        <div className="table-scroll">
          <table>
            <thead><tr><th>Route</th><th>Access</th><th>Upstreams</th><th>Rate limit</th><th>Requests</th><th>Actions</th></tr></thead>
            <tbody>
              {filtered.map(route => <tr key={route.id}>
                <td><strong>{route.id}</strong> <span className={`pill ${route.enabled ? 'good' : 'muted'}`}><i />{route.enabled ? 'Enabled' : 'Disabled'}</span><code>{route.prefix}</code></td>
                <td>{({ PUBLIC: 'Public', API_KEY: 'API key', JWT: 'JWT', EITHER: 'API key or JWT' })[route.auth]}<small>{route.methods.join(' · ')}</small></td>
                <td>{route.upstreams.join(', ')}<small>{route.balance === 'ROUND_ROBIN' ? 'Round robin' : 'Least connections'}</small></td>
                <td>{route.capacity} {route.algorithm === 'SLIDING_WINDOW' ? 'requests' : 'tokens'}
                  <small>{route.algorithm === 'SLIDING_WINDOW' ? `per ${route.windowSeconds}s` : `${route.refillPerSecond} / s refill`}</small></td>
                <td className="tabular-nums">{metrics ? number.format(requests.get(route.id) ?? 0) : '—'}</td>
                <td><div className="actions">
                  <button disabled={busy || !state?.sourceHealthy} onClick={() => { setProblem(''); setEditor({ draft: route, editing: true, revision: snapshot.revision }) }}>Edit</button>
                  <button disabled={busy || !state?.sourceHealthy} onClick={() => void mutate('PUT', { ...route, enabled: !route.enabled }, snapshot.revision)}>{route.enabled ? 'Disable' : 'Enable'}</button>
                  <button className="danger" disabled={busy || !state?.sourceHealthy} onClick={() => {
                    setProblem(''); setDeleting({ route, revision: snapshot.revision })
                  }}>Delete</button>
                </div></td>
              </tr>)}
            </tbody>
          </table>
          {!filtered.length && <p className="empty">{search ? 'No routes match this filter.' : 'No routes configured.'}</p>}
        </div>
      </section> : <section className="panel">
        <div className="panel-head"><h2>Replica status</h2><button onClick={() => void refresh()}>Refresh</button></div>
        {!metrics ? <p className="empty">Metrics are temporarily unavailable.</p> : <div className="table-scroll">
          <table>
            <thead><tr><th>Replica</th><th>Scrape status</th><th>Route revision</th><th>Upstream</th><th>HTTP probe</th><th>Circuit state</th></tr></thead>
            <tbody>{metrics.replicas.flatMap(replica => {
              const host = replica.metric.instance
              const revision = metrics.revisions.find(item => item.metric.instance === host)?.value[1]
              return (state?.upstreams ?? []).map(upstream => {
                const circuit = metrics.circuits.find(item => item.metric.instance === host && item.metric.upstream === upstream)
                const probe = metrics.probes?.find(item => item.metric.instance === host && item.metric.upstream === upstream)?.value[1]
                const label = ({ '0': 'Closed', '1': 'Open', '2': 'Half open', '3': 'Other' } as Record<string, string>)[circuit?.value[1] ?? ''] ?? 'Unknown'
                return <tr key={`${host}-${upstream}`}><td><strong>{host.split(':')[0]}</strong></td>
                  <td>{replica.value[1] === '1' ? 'Up' : 'Down'}</td><td>{revision ?? '—'}</td>
                  <td>{upstream}</td><td>{replica.value[1] !== '1' ? 'Unknown' : probe === '1' ? 'Responding' : probe === '0' ? 'Unavailable' : 'Unknown'}</td>
                  <td><span className={`pill ${label === 'Closed' ? 'good' : 'warn'}`}><i />{label}</span></td></tr>
              })
            })}</tbody>
          </table>
        </div>}
      </section>}
    </main>
    {editor && <RouteDialog key={`${editor.draft.id}-${editor.editing}`} editor={editor} nodes={state?.upstreams ?? []}
      busy={busy} failure={problem} close={() => { setEditor(null); setProblem('') }}
      save={route => void mutate(editor.editing ? 'PUT' : 'POST', route, editor.revision)} />}
    {deleting && <Dialog title="Delete route" close={() => setDeleting(null)}>
      <p>Delete <strong>{deleting.route.id}</strong> from both gateway replicas?</p>
      {problem && <p role="alert" className="error">{problem}</p>}
      <div className="dialog-actions"><button onClick={() => setDeleting(null)}>Cancel</button>
        <button className="destructive" disabled={busy} onClick={() => void mutate('DELETE', deleting.route, deleting.revision)}>Delete route</button></div>
    </Dialog>}
  </div>
}

function Stat({ label, value, detail }: { label: string; value: string | number; detail: string }) {
  return <article className="panel stat"><span>{label}</span><strong>{value}</strong><small>{detail}</small></article>
}

function Dialog({ title, children, close }: { title: string; children: React.ReactNode; close: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => { if (!ref.current?.open) ref.current?.showModal() }, [])
  return <dialog ref={ref} aria-labelledby="dialog-title" onCancel={event => { event.preventDefault(); close() }}>
    <div className="panel-head"><h2 id="dialog-title">{title}</h2><button aria-label="Close" onClick={close}>×</button></div>
    <div className="dialog-content">{children}</div>
  </dialog>
}

function RouteDialog({ editor, nodes, busy, failure, close, save }: {
  editor: Editor; nodes: string[]; busy: boolean; failure: string; close: () => void; save: (route: Route) => void
}) {
  const [draft, setDraft] = useState(editor.draft)
  const [validation, setValidation] = useState('')
  const set = <K extends keyof Route>(field: K, value: Route[K]) => setDraft(previous => ({ ...previous, [field]: value }))
  const toggle = (field: 'methods' | 'upstreams', value: string) =>
    setDraft(previous => ({ ...previous, [field]: previous[field].includes(value)
      ? previous[field].filter(item => item !== value) : [...previous[field], value] }))

  function submit(event: FormEvent) {
    event.preventDefault()
    if (!draft.methods.length || !draft.upstreams.length) {
      setValidation('Choose at least one method and one upstream.')
      return
    }
    save(draft)
  }

  return <Dialog title={editor.editing ? 'Edit route' : 'New route'} close={close}>
    <form onSubmit={submit} className="route-form">
      <div className="form-grid">
        <label>Route ID<input value={draft.id} onChange={e => set('id', e.target.value)} disabled={editor.editing}
          required pattern="[a-z][a-z0-9\-]{0,47}" placeholder="orders" /></label>
        <label>Path prefix<input value={draft.prefix} onChange={e => set('prefix', e.target.value)} required maxLength={128} placeholder="/api/orders" /></label>
        <label>Authentication<select value={draft.auth} onChange={e => setDraft(previous => ({ ...previous, auth: e.target.value as Route['auth'],
          cacheSeconds: e.target.value === 'PUBLIC' ? previous.cacheSeconds : 0 }))}>
          <option value="PUBLIC">Public</option><option value="API_KEY">API key</option><option value="JWT">JWT</option><option value="EITHER">API key or JWT</option>
        </select></label>
        <label>Balancing<select value={draft.balance} onChange={e => set('balance', e.target.value as Route['balance'])}>
          <option value="ROUND_ROBIN">Round robin</option><option value="LEAST_CONNECTIONS">Least connections</option>
        </select></label>
      </div>
      <fieldset><legend>Allowed methods</legend><div className="choices">{allMethods.map(method => <label key={method}>
        <input type="checkbox" checked={draft.methods.includes(method)} onChange={() => toggle('methods', method)} /> {method}
      </label>)}</div></fieldset>
      <fieldset><legend>Upstream services</legend><div className="choices">{nodes.map(node => <label key={node}>
        <input type="checkbox" checked={draft.upstreams.includes(node)} onChange={() => toggle('upstreams', node)} /> {node}
      </label>)}</div></fieldset>
      <div className="form-grid">
        <label>Quota algorithm<select value={draft.algorithm} onChange={e => setDraft(previous => ({ ...previous,
          algorithm: e.target.value as Route['algorithm'], refillPerSecond: e.target.value === 'TOKEN_BUCKET' ? 25 : 0,
          windowSeconds: e.target.value === 'SLIDING_WINDOW' ? 60 : 0 }))}>
          <option value="TOKEN_BUCKET">Token bucket</option><option value="SLIDING_WINDOW">Sliding window</option>
        </select></label>
        <label>Capacity<input type="number" min={1} max={draft.algorithm === 'TOKEN_BUCKET' ? 1000000 : 10000} required value={draft.capacity}
          onChange={e => set('capacity', Number(e.target.value))} /></label>
        {draft.algorithm === 'TOKEN_BUCKET'
          ? <label>Refill per second<input type="number" min={1} max={100000} required value={draft.refillPerSecond} onChange={e => set('refillPerSecond', Number(e.target.value))} /></label>
          : <label>Window seconds<input type="number" min={1} max={3600} required value={draft.windowSeconds} onChange={e => set('windowSeconds', Number(e.target.value))} /></label>}
        <label>Public cache seconds<input type="number" min={0} max={60} required value={draft.cacheSeconds} disabled={draft.auth !== 'PUBLIC'}
          onChange={e => set('cacheSeconds', Number(e.target.value))} /></label>
      </div>
      <label className="choice"><input type="checkbox" checked={draft.enabled} onChange={e => set('enabled', e.target.checked)} /> Route enabled</label>
      {(failure || validation) && <p role="alert" className="error">{failure || validation}</p>}
      <div className="dialog-actions"><button type="button" onClick={close}>Cancel</button>
        <button className="primary" disabled={busy}>{busy ? 'Saving…' : 'Save route'}</button></div>
    </form>
  </Dialog>
}

createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>)
