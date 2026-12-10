const assert = require('node:assert/strict')
const { test } = require('node:test')
const { chromium } = require('../.cache/browser/node_modules/playwright-core')

const origin = process.env.EXPOSYNC_BROWSER_TEST_ORIGIN ?? 'http://localhost:5173'
const cases = [
  { name: 'linked password account', flags: { googleLinked: true, passwordAvailable: true }, connected: true },
  { name: 'password account returning after linking', flags: { googleLinked: true, passwordAvailable: true }, connected: true, callback: 'linked' },
  { name: 'Google-only account returning from Google', flags: { googleLinked: true, passwordAvailable: false }, connected: true, callback: 'success' },
  { name: 'eligible password account', flags: { googleLinked: false, passwordAvailable: true }, eligible: true },
  { name: 'account without a password', flags: { googleLinked: false, passwordAvailable: false } },
  { name: 'older account payload without capability flags', flags: {} },
]

test('portal Google account linking', async (t) => {
  const browser = await chromium.launch({ channel: 'chrome' })
  try {
    for (const fixture of cases) {
      await t.test(fixture.name, async () => {
        const page = await browser.newPage()
        let statusRequests = 0
        let linkBody
        try {
          await page.route('**/api/v1/**', async (route) => {
            const path = new URL(route.request().url()).pathname
            switch (path) {
              case '/api/v1/auth/refresh':
                return route.fulfill({ json: {
                  accessToken: 'browser-fixture-token',
                  account: { id: 1, organizationId: 2, roles: ['STUDENT'], ...fixture.flags },
                } })
              case '/api/v1/portals/student':
                return route.fulfill({ json: {} })
              case '/api/v1/auth/google/status':
                statusRequests++
                return route.fulfill({ json: { enabled: true, browserOrigin: origin } })
              case '/api/v1/auth/google/link/start':
                linkBody = route.request().postDataJSON()
                return route.fulfill({ json: { authorizationUrl: '/api/v1/oauth2/authorization/google' } })
              case '/api/v1/oauth2/authorization/google':
                return route.fulfill({ contentType: 'text/plain', body: 'OAuth fixture' })
              default:
                return route.fulfill({ status: 404 })
            }
          })
          await page.goto(`${origin}${fixture.callback ? `/auth/google/callback?result=${fixture.callback}` : '/portals/student'}`)
          if (fixture.callback === 'linked') {
            await page.locator('a[href="/portals/student"]').click()
          }
          await page.getByRole('heading', { name: 'Student portal' }).waitFor()
          assert.equal(await page.getByRole('heading', { name: 'Google account connected' }).count(), Number(Boolean(fixture.connected)))
          assert.equal(await page.getByLabel('Current password').count(), Number(Boolean(fixture.eligible)))
          assert.equal(await page.getByRole('button', { name: 'Link Google', exact: true }).count(), Number(Boolean(fixture.eligible)))
          if (fixture.eligible) {
            await page.getByLabel('Current password').fill('fixture-passphrase')
            await page.getByRole('button', { name: 'Link Google', exact: true }).click()
            await page.getByText('OAuth fixture').waitFor()
            assert.deepEqual(linkBody, { password: 'fixture-passphrase' })
          } else {
            assert.equal(statusRequests, 0)
            assert.equal(linkBody, undefined)
          }
        } finally {
          await page.close()
        }
      })
    }
  } finally {
    await browser.close()
  }
})
