const metrics = ['healthy_replicas', 'catalog_requests', 'open_circuits']
const updated = document.querySelector('#updated')

async function refresh() {
  try {
    const response = await fetch('/status.json', { cache: 'no-store', signal: AbortSignal.timeout(5000) })
    if (!response.ok) throw new Error('No snapshot')
    const snapshot = await response.json()
    const timestamp = Date.parse(snapshot.updated_at)
    const age = Date.now() - timestamp
    if (!Number.isFinite(timestamp) || age > 30_000 || age < -60_000) throw new Error('Stale snapshot')
    for (const field of metrics) {
      const value = snapshot[field]
      document.getElementById(field).textContent = Number.isSafeInteger(value) ? value.toLocaleString() : 'Unavailable'
    }
    updated.textContent = 'Last sample ' + new Date(timestamp).toLocaleTimeString()
  } catch {
    for (const field of metrics) document.getElementById(field).textContent = '—'
    updated.textContent = 'Metrics are temporarily unavailable'
  } finally {
    window.setTimeout(refresh, 10_000)
  }
}

refresh()
