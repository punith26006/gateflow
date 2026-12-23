import { expect, test } from '@playwright/test'
import { randomBytes } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

function adminToken(): string {
  return (JSON.parse(readFileSync(resolve(process.env.GATEFLOW_TEST_CREDENTIALS
    ?? '../.local/demo-credentials.json'), 'utf-8')) as { admin_token: string }).admin_token
}

test('administrator edits live routes and sees operational data', async ({ page, request }) => {
  const credentials = { admin_token: adminToken() }
  const id = `ui-${randomBytes(5).toString('hex')}`
  const initial = `/${id}`
  const edited = `${initial}-edited`
  const gateways = [process.env.GATEFLOW_A_PORT ?? '8080', process.env.GATEFLOW_B_PORT ?? '8081']
  const pacing = process.env.GATEFLOW_VIDEO === '1'
  const pause = (milliseconds: number) => pacing ? page.waitForTimeout(milliseconds) : Promise.resolve()

  async function replicaStatuses(path: string, status: number) {
    await expect.poll(async () => Promise.all(gateways.map(async port =>
      (await request.get(`http://127.0.0.1:${port}${path}`)).status()))).toEqual([status, status])
  }

  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Sign in to administration' })).toBeVisible()
  await page.getByLabel('Administrator token').fill(credentials.admin_token)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Route configuration' })).toBeVisible()
  await expect(page.getByText('Control plane online')).toBeVisible()
  await pause(6000)
  const row = page.getByRole('row').filter({ hasText: id })

  try {
    await page.getByRole('button', { name: 'New route' }).click()
    await page.getByLabel('Route ID').fill(id)
    await page.getByLabel('Path prefix').fill(initial)
    await page.getByLabel('upstream-a').check()
    await page.getByLabel('upstream-b').check()
    await pause(8500)
    await page.getByRole('button', { name: 'Save route' }).click()
    await expect(row).toContainText(initial)
    await replicaStatuses(initial, 200)
    await pause(6500)

    await row.getByRole('button', { name: 'Edit' }).click()
    await page.getByLabel('Path prefix').fill(edited)
    await page.getByLabel('Capacity').fill('65')
    await page.getByLabel('Balancing').selectOption('LEAST_CONNECTIONS')
    await pause(8500)
    await page.getByRole('button', { name: 'Save route' }).click()
    await expect(row).toContainText('65 tokens')
    await expect(row).toContainText('Least connections')
    await replicaStatuses(initial, 404)
    await replicaStatuses(edited, 200)

    await row.getByRole('button', { name: 'Disable' }).click()
    await replicaStatuses(edited, 404)
    await expect(row).toContainText('Disabled')
    await pause(6500)
    await row.getByRole('button', { name: 'Enable' }).click()
    await replicaStatuses(edited, 200)
    await expect(row).toContainText('Enabled')

    await page.getByRole('button', { name: 'Upstreams' }).click()
    await expect(page.getByRole('heading', { name: 'Upstream health' })).toBeVisible()
    await expect(page.getByRole('cell', { name: 'gateway-a', exact: true }).first()).toBeVisible()
    await expect(page.getByRole('cell', { name: 'gateway-b', exact: true }).first()).toBeVisible()
    await expect(page.getByRole('cell', { name: 'Closed', exact: true }).first()).toBeVisible()
    await expect(page.getByRole('cell', { name: 'Responding', exact: true })).toHaveCount(4)
    if (process.env.GATEFLOW_HEALTH_SCREENSHOT) {
      await page.screenshot({ path: process.env.GATEFLOW_HEALTH_SCREENSHOT, fullPage: true })
    }
    await pause(12000)
    await page.getByRole('button', { name: 'Routes', exact: true }).click()
    if (process.env.GATEFLOW_SCREENSHOT) await page.screenshot({ path: process.env.GATEFLOW_SCREENSHOT, fullPage: true })

    await row.getByRole('button', { name: 'Delete' }).click()
    await pause(6500)
    await page.getByRole('button', { name: 'Delete route' }).click()
    await expect(row).toHaveCount(0)
    await replicaStatuses(edited, 404)
    await pause(6000)
    await page.getByRole('button', { name: 'Sign out' }).click()
    await expect(page.getByRole('heading', { name: 'Sign in to administration' })).toBeVisible()
  } finally {
    const endpoint = `http://127.0.0.1:${gateways[0]}/control/routes`
    const headers = { Authorization: `Bearer ${credentials.admin_token}` }
    const snapshot = await request.get(endpoint, { headers })
    if (snapshot.ok() && (await snapshot.json()).routes.some((route: { id: string }) => route.id === id)) {
      const revision = snapshot.headers()['etag']
      await request.delete(`${endpoint}/${id}`, { headers: { ...headers, 'If-Match': revision } })
    }
  }
})

test('mobile console shows sign-in errors and keeps the viewport usable', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  await page.getByLabel('Administrator token').fill('fixture-invalid-admin-token')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('alert')).toContainText('invalid')
  await page.getByLabel('Administrator token').fill(adminToken())
  let resume = () => {}
  const held = new Promise<void>(resolveRequest => { resume = resolveRequest })
  await page.route('**/control/routes', async route => {
    await held
    await route.continue()
  }, { times: 1 })
  await page.getByRole('button', { name: 'Sign in' }).click()
  try {
    await expect(page.getByRole('button', { name: 'Signing in…' })).toBeDisabled()
  } finally {
    resume()
  }
  await expect(page.getByRole('heading', { name: 'Route configuration' })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await page.getByRole('button', { name: 'New route' }).click()
  await page.getByLabel('Route ID').fill(`ui-invalid-${randomBytes(4).toString('hex')}`)
  await page.getByLabel('Path prefix').fill('relative-path')
  await page.getByLabel('upstream-a').check()
  await page.getByRole('button', { name: 'Save route' }).click()
  await expect(page.getByRole('dialog').getByRole('alert')).toContainText('failed validation')
  await page.getByRole('button', { name: 'Cancel' }).click()
  await page.getByRole('button', { name: 'Upstreams' }).click()
  await expect(page.getByRole('heading', { name: 'Upstream health' })).toBeVisible()
})

test('a delayed route update from before sign-out cannot change the new session', async ({ page, request }) => {
  const token = adminToken()
  const id = `ui-session-${randomBytes(4).toString('hex')}`
  const headers = { Authorization: `Bearer ${token}` }
  const endpoint = '/control/routes'
  const listing = await request.get(endpoint, { headers })
  expect(listing.ok()).toBeTruthy()
  const fixture = (await listing.json()).routes.find((route: { id: string }) => route.id === 'catalog')
  expect(fixture).toBeDefined()
  const created = await request.post(endpoint, {
    headers: { ...headers, 'If-Match': listing.headers()['etag'] },
    data: { ...fixture, id, prefix: `/${id}` },
  })
  expect(created.status()).toBe(201)

  let release = () => {}
  let reportStatus = (_status: number) => {}
  const held = new Promise<void>(resolveResponse => { release = resolveResponse })
  const upstreamStatus = new Promise<number>(resolveStatus => { reportStatus = resolveStatus })
  const updatePath = `${endpoint}/${id}`
  async function signIn() {
    await page.getByLabel('Administrator token').fill(token)
    await page.getByRole('button', { name: 'Sign in' }).click()
    await expect(page.getByRole('heading', { name: 'Route configuration' })).toBeVisible()
  }

  try {
    await page.goto('/')
    await signIn()
    await page.route(`**${updatePath}`, async route => {
      const response = await route.fetch()
      reportStatus(response.status())
      await held
      await route.fulfill({ response })
    }, { times: 1 })
    const row = page.getByRole('row').filter({ hasText: id })
    await row.getByRole('button', { name: 'Disable' }).click()
    expect(await upstreamStatus).toBe(200)
    await page.getByRole('button', { name: 'Sign out' }).click()
    await signIn()
    await expect(row).toContainText('Disabled')
    await page.getByRole('button', { name: 'New route' }).click()
    const delivered = page.waitForEvent('requestfinished', req => req.url().endsWith(updatePath))
    release()
    await delivered
    await page.evaluate(() => new Promise<void>(resolveFrame =>
      requestAnimationFrame(() => requestAnimationFrame(() => resolveFrame()))))
    await expect(page.getByRole('dialog')).toBeVisible()
    await expect(page.getByText(`Saved ${id}.`)).toHaveCount(0)
  } finally {
    release()
    const latest = await request.get(endpoint, { headers })
    if (latest.ok()) {
      await request.delete(updatePath, { headers: { ...headers, 'If-Match': latest.headers()['etag'] } })
    }
  }
})
