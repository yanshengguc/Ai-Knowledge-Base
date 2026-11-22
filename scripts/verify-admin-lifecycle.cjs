#!/usr/bin/env node
// Two DOM paths with real router/auth controls and loopback-only synthetic APIs.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5272'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/admin-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pause = ms => new Promise(resolve => setTimeout(resolve, ms))
async function until(check, label) {
  for (let n = 0; n < 400; n++) {
    if (check()) return
    await pause(20)
  }
  throw new Error(`Timed out: ${label}`)
}
async function fixture(browser, name) {
  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1440, height: 1000 } })
  const state = { name, requests: [], writes: [], external: [], unknown: [], errors: [], checks: [], deleted: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'admin-fixture-A')
    localStorage.setItem('akb_lang', 'zh')
    window.__nativeAuthEvents = []
    window.addEventListener('storage', event => {
      if (event.key === 'akb_token') window.__nativeAuthEvents.push({ trusted: event.isTrusted, newValue: event.newValue })
    })
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (url.pathname === '/fixture-identity-tab') {
      return route.fulfill({ contentType: 'text/html', body: '<title>Synthetic identity tab</title>' })
    }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    const call = {
      key: `${request.method()} ${url.pathname}`,
      query: Object.fromEntries(url.searchParams),
      authorization: request.headers().authorization || null,
    }
    state.requests.push(call)
    let data
    if (call.key === 'GET /api/user/me') {
      data = { id: call.authorization === 'Bearer admin-fixture-A' ? 1 : 2, username: 'Synthetic identity', admin: call.authorization === 'Bearer admin-fixture-A' }
    } else if (call.key === 'GET /api/admin/overview') {
      data = { userCount: state.deleted ? 10 : 11, knowledgeCount: 0, fileCount: 0, chunkCount: 0, fileStatus: {}, tokenUsage: {} }
    } else if (call.key === 'GET /api/admin/users') {
      const all = Array.from({ length: state.deleted ? 10 : 11 }, (_, i) => ({ id: i + 10, username: `fixture-user-${i + 1}`, nickname: 'Synthetic', role: 'user' }))
      const page = Number(call.query.page), size = Number(call.query.size)
      data = { list: all.slice((page - 1) * size, page * size), total: all.length, page, size }
      call.returned = { page, total: all.length, ids: data.list.map(row => row.id) }
    } else if (/^DELETE \/api\/admin\/users\/\d+$/.test(call.key)) {
      state.writes.push(call)
      if (call.key === 'DELETE /api/admin/users/20' && call.authorization === 'Bearer admin-fixture-A') state.deleted = true
      data = null
    } else if (call.key === 'GET /api/knowledge/page') {
      data = { list: [], total: 0, page: 1, size: 12 }
    } else if (call.key === 'GET /api/knowledge/categories') {
      data = []
    } else {
      state.unknown.push(call.key)
      return route.abort()
    }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(ok(data)) })
  })
  const page = await context.newPage()
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  const check = (label, pass) => state.checks.push({ label, pass })
  return { context, page, state, check }
}
async function enter(page) {
  // Normal /admin guard must obtain a synthetic admin /me before showing user data.
  await page.goto(`${base}/admin`)
  await page.locator('.admin .el-table__row').first().waitFor()
}
async function deleteLastPage(browser) {
  const { context, page, state, check } = await fixture(browser, 'delete-last-page')
  try {
    await enter(page)
    await page.locator('.admin .el-pager li.number').filter({ hasText: /^2$/ }).click()
    const row = page.locator('.admin .el-table__row').filter({ hasText: 'fixture-user-11' })
    await row.waitFor()
    state.beforeDelete = {
      rowCount: await page.locator('.admin .el-table__row').count(),
      activePage: await page.locator('.admin .el-pager .is-active').textContent(),
      usersRequestCount: state.requests.filter(call => call.key === 'GET /api/admin/users').length,
    }
    await row.getByRole('button', { name: '删除', exact: true }).click()
    await page.locator('.el-message-box').getByRole('button', { name: '删除', exact: true }).click()
    await until(() => state.deleted, 'current A delete accepted')
    await until(() => state.requests.filter(call => call.key === 'GET /api/admin/users').length >= 3, 'post-delete user query')
    await page.waitForTimeout(500)
    const queries = state.requests.filter(call => call.key === 'GET /api/admin/users')
    state.afterDelete = {
      queries: queries.map(call => call.query),
      usersRequestCount: queries.length,
      visibleRows: await page.locator('.admin .el-table__row').allTextContents(),
      activePager: await page.locator('.admin .el-pager .is-active').allTextContents(),
    }
    check('one legitimate current A delete succeeds', state.writes.length === 1 && state.writes[0].authorization === 'Bearer admin-fixture-A' && state.deleted)
    check('page 2 really displayed its unique user', state.beforeDelete.rowCount === 1 && state.beforeDelete.activePage.trim() === '2')
    check('post-delete queries request valid page 1 with same query', queries.slice(2).some(call => call.query.page === '1') && queries.at(-1).query.page === '1' && queries.every(call => call.query.size === '10' && !call.query.keyword))
    check('valid page actually displays remaining users', state.afterDelete.visibleRows.length === 10 && state.afterDelete.visibleRows.some(text => text.includes('fixture-user-1')) && !state.afterDelete.visibleRows.some(text => text.includes('fixture-user-11')))
    check('bounded query count prevents pagination feedback loop', queries.length <= 4)
    await page.screenshot({ path: path.join(out, 'delete-last-page.png'), fullPage: true })
  } catch (error) {
    state.error = error.message
    check('scenario completed', false)
  } finally {
    await context.close()
    state.contextClosed = true
  }
  return state
}
async function oldConfirmation(browser) {
  const { context, page, state, check } = await fixture(browser, 'storage-switch-old-confirmation')
  try {
    await enter(page)
    await page.locator('.admin .el-table__row').first().getByRole('button', { name: '删除', exact: true }).click()
    const dialog = page.locator('.el-message-box')
    await dialog.waitFor()
    const other = await context.newPage()
    await other.goto(`${base}/fixture-identity-tab`)
    await other.evaluate(() => localStorage.setItem('akb_token', 'admin-fixture-B'))
    await page.waitForFunction(() => window.__nativeAuthEvents.some(event => event.newValue === 'admin-fixture-B'))
    await page.waitForTimeout(350)
    state.nativeEvents = await page.evaluate(() => window.__nativeAuthEvents)
    state.afterSwitch = { path: new URL(page.url()).pathname, dialogVisible: await dialog.isVisible(), oldRows: await page.locator('.admin .el-table__row').count() }
    check('native cross-tab storage event delivered', state.nativeEvents.some(event => event.trusted && event.newValue === 'admin-fixture-B'))
    check('session change closes owned confirmation', !state.afterSwitch.dialogVisible)
    check('non-admin B leaves admin for knowledge', state.afterSwitch.path === '/knowledge')
    check('old admin data removed', state.afterSwitch.oldRows === 0)
    // On red, try the still-live real confirmation to prove whether old intent writes as B.
    if (state.afterSwitch.dialogVisible) {
      await dialog.getByRole('button', { name: '删除', exact: true }).click()
      await page.waitForTimeout(250)
    }
    check('old confirmation sends no mutation', state.writes.length === 0)
    await page.screenshot({ path: path.join(out, 'storage-switch-old-confirmation.png'), fullPage: true })
  } catch (error) {
    state.error = error.message
    check('scenario completed', false)
  } finally {
    await context.close()
    state.contextClosed = true
  }
  return state
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' })
  const results = []
  try {
    results.push(await deleteLastPage(browser))
    results.push(await oldConfirmation(browser))
  } finally {
    await browser.close()
    await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ base, results, browserClosed: !browser.isConnected() }, null, 2))
  }
  for (const result of results) console.log(result.name, JSON.stringify(result.checks), result.error || '')
  if (results.some(result => result.checks.some(check => !check.pass) || result.external.length || result.unknown.length || result.errors.length)) process.exitCode = 1
}
main().catch(error => { console.error(error); process.exitCode = 1 })


