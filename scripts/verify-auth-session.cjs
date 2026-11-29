#!/usr/bin/env node
// Actual login/logout/navigation with synthetic same-origin HTTP responses only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5191'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/auth-session-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
async function fixture(context) {
  const state = { requests: [], external: [], unknown: [], errors: [], expectedHttp401Diagnostics: [], gates: [], oldGate: null, oldShape: '', loginGate: null, posts: {}, expectedAborts: new Set(), cancellations: [], oldRequest: null, closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_lang', 'zh')
    window.__authMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) {
      if (node.matches('.el-message')) window.__authMessages.push(node.textContent)
      for (const message of node.querySelectorAll('.el-message')) window.__authMessages.push(message.textContent)
    } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const url = new URL(route.request().url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) {
      if (url.pathname === '/fixture-identity-tab') return route.fulfill({ contentType: 'text/html', body: '<title>Fixture identity tab</title>' })
      return route.continue()
    }
    assert.equal(url.origin, base)
    const method = route.request().method(), key = `${method} ${url.pathname}`, authorization = route.request().headers().authorization || '', user = authorization.replace('Bearer synthetic-', '')
    state.requests.push({ key, user })
    let data, status = 200
    if (key === 'POST /api/user/login') {
      const body = route.request().postDataJSON()
      assert.equal(body.password, 'synthetic-password')
      state.posts[body.username] = (state.posts[body.username] || 0) + 1
      if (body.username === 'C' && state.loginGate) await state.loginGate.promise
      data = body.username === 'C' && state.leaveUnauthorized ? { code: 401, message: 'late login C unauthorized', data: null } : ok(`synthetic-${body.username}`)
    } else if (key === 'GET /api/user/me') data = ok(user === 'AdminB' ? { id: 3, username: 'AdminB', admin: true } : { id: user === 'B' ? 2 : 1, username: user, admin: false })
    else if (key === 'GET /api/knowledge/categories') data = ok([])
    else if (key === 'GET /api/knowledge/page') {
      if (user === 'A' && state.oldGate) {
        state.oldRequest = route.request()
        state.expectedAborts.add(state.oldRequest)
        const gate = state.oldGate; await gate.promise
        status = state.oldShape === 'http401' ? 401 : 200
        data = { code: 401, message: 'late A unauthorized', data: null }
      } else data = ok({ list: [], total: 0, page: 1, size: 12 })
    } else { state.unknown.push(key); return route.abort() }
    try { await route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(data) }) }
    catch (error) {
      if (!state.closing && !(state.expectedAborts.has(route.request()) && route.request().failure()?.errorText === 'net::ERR_ABORTED')) throw error
    }
  })
  state.gate = name => { const gate = pending(); state[name] = gate; state.gates.push(gate); return gate }
  return state
}
async function until(check, label) { const deadline = Date.now() + 8000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 15)) } }
async function login(page, name) {
  await page.getByPlaceholder('用户名', { exact: true }).fill(name)
  await page.getByPlaceholder('密码', { exact: true }).fill('synthetic-password')
  await page.getByPlaceholder('密码', { exact: true }).press('Enter')
}
async function logout(page) {
  await page.locator('.header-right .el-dropdown').last().getByRole('button').click()
  await page.getByRole('menuitem', { name: '退出登录', exact: true }).click()
  await page.waitForURL(`${base}/login`)
}
async function screenshot(page, name) {
  await page.locator('.el-message').last().waitFor({ state: 'hidden', timeout: 6000 })
  await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true })
}
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('requestfailed', request => {
    if (state.closing) return
    if (state.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') state.cancellations.push({ url: request.url(), authorization: request.headers().authorization, error: request.failure().errorText })
    else state.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`)
  })
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => {
    if (message.type() !== 'error') return
    const location = message.location().url
    if (state.oldShape === 'http401' && location.startsWith(`${base}/api/knowledge/page`) && /status of 401/.test(message.text())) state.expectedHttp401Diagnostics.push(message.text())
    else state.errors.push(message.text())
  })
  try {
    // Warm all lazy routes before holding HTTP responses: Vite can reload on first optimization.
    await page.goto(`${base}/register`); await page.getByPlaceholder('用户名', { exact: true }).waitFor()
    await page.locator('.auth-footer a').click(); await page.waitForURL(`${base}/login`)
    await login(page, 'Warm'); await page.locator('.knowledge-list .empty').waitFor(); await logout(page)
    for (const shape of ['business401', 'http401']) {
      state.oldShape = shape
      state.oldRequest = null
      const gate = state.gate('oldGate')
      const before = state.requests.length
      await login(page, 'A'); await page.locator('.header .username').filter({ hasText: /^A$/ }).waitFor()
      await until(() => state.requests.slice(before).some(x => x.key === 'GET /api/knowledge/page' && x.user === 'A'), 'held A page request')
      const oldRequest = state.oldRequest
      assert.ok(oldRequest)
      assert.equal(new URL(oldRequest.url()).pathname, '/api/knowledge/page')
      assert.equal(oldRequest.headers().authorization, 'Bearer synthetic-A')
      const cancelled = page.waitForEvent('requestfailed', { predicate: request => request === oldRequest })
      await logout(page)
      const failedRequest = await cancelled
      assert.equal(failedRequest.failure()?.errorText, 'net::ERR_ABORTED')
      await login(page, 'B'); await page.locator('.header .username').filter({ hasText: /^B$/ }).waitFor(); await page.locator('.knowledge-list .empty').waitFor()
      gate.resolve(); await page.waitForLoadState('networkidle')
      assert.equal(new URL(page.url()).pathname, '/knowledge')
      assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), 'synthetic-B')
      assert.equal(await page.locator('.header .username').innerText(), 'B')
      assert.equal((await page.evaluate(() => window.__authMessages)).filter(x => /late A|登录已过期/.test(x)).length, 0)
      await screenshot(page, `${device}-${shape}-B-preserved`)
      result.checks.push(`real A logout aborts its exact page request before B login; planned ${shape} was not delivered`)
      state.oldGate = null
      await logout(page)
    }
    await login(page, 'A')
    await page.locator('.header .username').filter({ hasText: /^A$/ }).waitFor()
    await page.waitForLoadState('networkidle')
    if (device === 'desktop') {
      assert.equal(await page.locator('.aside .el-menu-item', { hasText: '管理端' }).count(), 0)
    } else {
      await page.getByRole('button', { name: '打开导航菜单', exact: true }).click()
      await page.locator('.el-drawer:visible').waitFor()
      assert.equal(await page.locator('.el-drawer:visible .el-menu-item', { hasText: '管理端' }).count(), 0)
      await page.keyboard.press('Escape')
      await page.locator('.el-drawer').waitFor({ state: 'hidden' })
    }
    const otherTab = await context.newPage()
    await otherTab.goto(`${base}/fixture-identity-tab`)
    await otherTab.evaluate(() => localStorage.setItem('akb_token', 'synthetic-AdminB'))
    await page.locator('.header .username').filter({ hasText: /^AdminB$/ }).waitFor()
    await page.waitForLoadState('networkidle')
    assert.equal(new URL(page.url()).pathname, '/knowledge')
    if (device === 'desktop') {
      assert.equal(await page.locator('.aside .el-menu-item', { hasText: '管理端' }).count(), 1)
    } else {
      await page.getByRole('button', { name: '打开导航菜单', exact: true }).click()
      await page.locator('.el-drawer:visible').waitFor()
      assert.equal(await page.locator('.el-drawer:visible .el-menu-item', { hasText: '管理端' }).count(), 1)
      await page.keyboard.press('Escape')
      await page.locator('.el-drawer').waitFor({ state: 'hidden' })
    }
    await screenshot(page, `${device}-crosstab-adminB`)
    await otherTab.evaluate(() => localStorage.setItem('akb_token', 'synthetic-A'))
    await page.locator('.header .username').filter({ hasText: /^A$/ }).waitFor()
    await page.waitForLoadState('networkidle')
    if (device === 'desktop') {
      assert.equal(await page.locator('.aside .el-menu-item', { hasText: '管理端' }).count(), 0)
    } else {
      await page.getByRole('button', { name: '打开导航菜单', exact: true }).click()
      await page.locator('.el-drawer:visible').waitFor()
      assert.equal(await page.locator('.el-drawer:visible .el-menu-item', { hasText: '管理端' }).count(), 0)
      await page.keyboard.press('Escape')
      await page.locator('.el-drawer').waitFor({ state: 'hidden' })
    }
    const beforeCrossTabLogout = state.requests.length
    await otherTab.evaluate(() => localStorage.removeItem('akb_token'))
    await page.locator('.header .username').filter({ hasText: /^用户$/ }).waitFor()
    await page.waitForTimeout(200)
    assert.equal(state.requests.slice(beforeCrossTabLogout).filter(r => r.key === 'GET /api/user/me').length, 0)
    assert.equal(state.requests.filter(r => r.key === 'GET /api/user/me' && !r.user).length, 0)
    await otherTab.close()
    await page.goto(`${base}/login`)
    await page.getByPlaceholder('用户名', { exact: true }).waitFor()
    result.checks.push(`cross-tab switch A -> AdminB -> A updates header username and admin menu on ${device}; cross-tab logout clears identity with zero /user/me`)
    const gate = state.gate('loginGate'); state.leaveUnauthorized = device === 'mobile'
    const messagesBeforeC = await page.evaluate(() => window.__authMessages.length)
    await page.getByPlaceholder('用户名', { exact: true }).fill('C')
    await page.getByPlaceholder('密码', { exact: true }).fill('synthetic-password')
    await page.getByPlaceholder('密码', { exact: true }).press('Enter')
    await page.getByPlaceholder('密码', { exact: true }).press('Enter')
    await until(() => state.posts.C === 1, 'one C login POST')
    await page.locator('.auth-footer a').click(); await page.waitForURL(`${base}/register`)
    const response = page.waitForResponse(r => new URL(r.url()).pathname === '/api/user/login' && r.request().postDataJSON().username === 'C')
    gate.resolve(); await response; await page.waitForTimeout(150)
    assert.equal(new URL(page.url()).pathname, '/register')
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), null)
    assert.equal(state.posts.C, 1)
    assert.equal((await page.evaluate(() => window.__authMessages)).slice(messagesBeforeC).filter(x => /登录成功|late login C/.test(x)).length, 0)
    await screenshot(page, `${device}-left-login`)
    result.checks.push(`two real Enter events POST once; leaving ignores late ${state.leaveUnauthorized ? '401' : 'success'}`)
    assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    assert.equal(state.cancellations.length, 2)
    return { ...result, requests: state.requests, loginPosts: state.posts, external: state.external, unknown: state.unknown, errors: state.errors, cancellations: state.cancellations, expectedHttp401Diagnostics: state.expectedHttp401Diagnostics }
  } catch (error) { await screenshot(page, `${device}-failure`).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, loginPosts: state.posts, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.gates.forEach(gate => gate.resolve()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const file of ['frontend/src/utils/auth.ts', 'frontend/src/api/request.ts', 'frontend/src/stores/user.ts', 'frontend/src/views/auth/Login.vue', 'frontend/src/layouts/Layout.vue']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} authentication session browser checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
