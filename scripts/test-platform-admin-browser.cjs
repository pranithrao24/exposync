const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require('../.cache/browser/node_modules/playwright-core')

const dist = path.resolve(__dirname, '../frontend/dist')

async function main() {
  const backendPort = Number(process.argv[2])
  const password = process.env.EXPOSYNC_FIXTURE_PASSWORD
  assert(backendPort && password, 'Run this browser check through test-platform-admin.py.')
  const server = http.createServer((request, response) => {
    const url = new URL(request.url, 'http://localhost')
    if (url.pathname.startsWith('/api/v1/')) {
      const proxy = http.request({ host: '127.0.0.1', port: backendPort, path: request.url,
        method: request.method, headers: request.headers }, upstream => {
        response.writeHead(upstream.statusCode, upstream.headers)
        upstream.pipe(response)
      })
      proxy.on('error', () => response.writeHead(502).end())
      request.pipe(proxy)
      return
    }
    const file = url.pathname.startsWith('/assets/') ? path.join(dist, url.pathname) : path.join(dist, 'index.html')
    const mime = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html' }
    fs.readFile(file, (error, data) => {
      if (error) { response.writeHead(404).end(); return }
      response.setHeader('Content-Type', mime[path.extname(file)] ?? 'application/octet-stream')
      response.end(data)
    })
  })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const origin = 'http://127.0.0.1:' + server.address().port
  let browser
  try {
    browser = await chromium.launch({ channel: 'chrome' })
    const page = await browser.newPage()
    page.setDefaultTimeout(12_000)
    await page.goto(origin + '/portals/admin')
    await page.waitForURL('**/login')
    await page.getByLabel('Email').fill('admin@example.test')
    await page.getByLabel('Password', { exact: true }).fill(password)
    await page.getByRole('button', { name: 'Sign in', exact: true }).click()
    await page.getByRole('heading', { name: 'Overview', exact: true }).waitFor()
    await page.getByText('Registered colleges', { exact: true }).waitFor()
    await page.getByRole('button', { name: 'Collapse sidebar' }).click()
    await page.getByRole('button', { name: 'Expand sidebar' }).click()

    await page.getByRole('link', { name: 'Verification requests' }).click()
    await page.getByRole('searchbox', { name: 'Search' }).fill('Browser College')
    await page.getByRole('button', { name: 'Search', exact: true }).click()
    await page.getByRole('button', { name: 'Browser College' }).click()
    const recognition = page.getByRole('row').filter({ hasText: 'Recognition' })
    const [download] = await Promise.all([
      page.waitForEvent('download'),
      recognition.getByRole('button', { name: 'Download' }).click(),
    ])
    assert.match(download.suggestedFilename(), /^verification-\d+\.png$/)

    for (const name of ['Recognition', 'Affiliation', 'Representative']) {
      const row = page.getByRole('row').filter({ hasText: name })
      await row.getByRole('button', { name: 'Accept document' }).click()
      await page.getByRole('dialog').getByLabel('Reason').fill('Reviewed synthetic evidence.')
      await page.getByRole('button', { name: 'Confirm', exact: true }).click()
      await row.getByText('Accepted', { exact: true }).waitFor()
    }
    await page.getByRole('button', { name: 'Approve', exact: true }).click()
    await page.getByRole('dialog').getByLabel('Reason').fill('Verified synthetic institution and representative.')
    await page.getByRole('button', { name: 'Confirm', exact: true }).click()
    await page.getByRole('button', { name: 'Suspend', exact: true }).waitFor()

    await page.getByRole('link', { name: 'User management' }).click()
    await page.getByLabel('Role', { exact: true }).selectOption('COLLEGE_ADMIN')
    await page.getByRole('button', { name: 'Browser Representative', exact: true }).click()
    await page.getByRole('button', { name: 'Suspend account' }).click()
    await page.getByRole('dialog').getByLabel('Reason').fill('Fixture suspension.')
    await page.getByRole('button', { name: 'Confirm', exact: true }).click()
    await page.getByRole('button', { name: 'Reactivate account' }).click()
    await page.getByRole('dialog').getByLabel('Reason').fill('Fixture reactivation.')
    await page.getByRole('button', { name: 'Confirm', exact: true }).click()
    await page.getByRole('button', { name: 'Suspend account' }).waitFor()

    await page.getByRole('link', { name: 'Audit logs' }).click()
    await page.getByText('Account reactivate', { exact: true }).waitFor()
    await page.getByRole('link', { name: 'Account settings' }).click()
    await page.getByRole('heading', { name: 'Google account connected' }).waitFor()
    assert.equal(await page.getByLabel('Current password').count(), 0)
    await page.setViewportSize({ width: 390, height: 844 })
    await page.getByRole('button', { name: 'Open navigation' }).click()
    await page.getByRole('link', { name: 'Colleges' }).click()
    await page.getByRole('heading', { name: 'Colleges' }).waitFor()
    assert.equal(await page.getByRole('navigation', { name: 'Administration' }).isVisible(), false)
    await page.locator('summary').click()
    await page.getByRole('button', { name: 'Sign out' }).click()
    await page.waitForURL('**/login')
    await page.goto(origin + '/portals/admin/audit')
    await page.waitForURL('**/login')
    console.log('Chrome passed real API sign-in, search, download, reviews, approval, account changes, audit, responsive navigation and sign-out.')
  } finally {
    await browser?.close()
    await new Promise(resolve => server.close(resolve))
  }
}

main().catch(error => { console.error(error); process.exitCode = 1 })
