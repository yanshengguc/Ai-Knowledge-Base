#!/usr/bin/env node
// Real List + ElementPlus interactions, with local synthetic HTTP only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5197'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/knowledge-create-drafts-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
async function fixture(context) {
  const state = { requests: [], bodies: [], external: [], unknown: [], errors: [], held: [], plans: [], persisted: [], categories: ['Existing'], pageFailure: false, categoryFailure: false, failedRefreshes: 0, closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'create-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__createMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) {
      if (node.matches('.el-message')) window.__createMessages.push(node.textContent)
      for (const message of node.querySelectorAll('.el-message')) window.__createMessages.push(message.textContent)
    } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    const key = `${request.method()} ${url.pathname}`
    state.requests.push(key)
    let wire
    if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic create', admin: false })
    else if (key === 'GET /api/knowledge/page') {
      if (state.pageFailure) { state.pageFailure = false; state.failedRefreshes++; wire = { code: 500, message: 'Synthetic list refresh failed', data: null } }
      else wire = ok({ list: [...state.persisted], total: state.persisted.length, page: Number(url.searchParams.get('page')), size: Number(url.searchParams.get('size')) })
    } else if (key === 'GET /api/knowledge/categories') {
      if (state.categoryFailure) { state.categoryFailure = false; wire = { code: 500, message: 'Synthetic categories refresh failed', data: null } }
      else wire = ok([...state.categories])
    } else if (key === 'POST /api/knowledge') {
      const body = request.postDataJSON(), plan = state.plans.shift()
      state.bodies.push(body)
      if (plan) { plan.request = request; await plan.gate.promise }
      wire = plan?.wire || ok(null)
      if (wire.code === 200) {
        state.persisted.push({ id: 100 + state.persisted.length, ...body })
        if (body.category && !state.categories.includes(body.category)) state.categories.push(body.category)
      }
    } else { state.unknown.push(key); return route.abort() }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) })
  })
  state.hold = wire => { const plan = { gate: pending(), request: null, wire }; state.plans.push(plan); state.held.push(plan); return plan }
  return state
}
async function until(check, label) { const deadline = Date.now() + 10000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 15)) } }
const dialog = page => page.locator('.el-dialog:visible')
const title = page => dialog(page).locator('input').first()
const category = page => dialog(page).locator('input').nth(1)
const body = page => dialog(page).locator('textarea')
const createButton = page => dialog(page).getByRole('button', { name: '创建', exact: true })
async function open(page) { await page.locator('.page-header').getByRole('button', { name: '新建知识', exact: true }).click(); await dialog(page).waitFor() }
async function close(page) { await dialog(page).getByRole('button', { name: '取消', exact: true }).click(); await dialog(page).waitFor({ state: 'hidden' }) }
async function fill(page, heading, text, cat = '') { await title(page).fill(heading); await category(page).fill(cat); await body(page).fill(text) }
async function save(page) { await createButton(page).click() }
async function card(page, heading) { await page.locator('.card-title').filter({ hasText: new RegExp(`^${heading}$`) }).waitFor() }
const messages = page => page.evaluate(() => window.__createMessages)
async function screenshot(page, name) { await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true }) }
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', request => { if (!state.closing) state.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try {
    await page.goto(`${base}/knowledge`); await page.locator('.knowledge-list .page-header').waitFor()
    await open(page)
    await save(page)
    await dialog(page).getByText('请输入标题', { exact: true }).waitFor(); await dialog(page).getByText('请输入内容', { exact: true }).waitFor()
    assert.equal(state.bodies.length, 0)
    const first = state.hold(), firstMessageCount = (await messages(page)).length
    await fill(page, 'First submitted', '  First body\nline  '); await save(page); await until(() => first.request, 'first POST')
    assert.deepEqual(state.bodies[0], { title: 'First submitted', content: '  First body\nline  ' })
    assert.equal(await title(page).isEnabled(), true); assert.equal(await body(page).isEnabled(), true)
    await fill(page, 'Continued draft', '  Continued body\nline  ', 'New category')
    first.gate.resolve(); await card(page, 'First submitted')
    assert.equal(await dialog(page).count(), 1); assert.equal(await title(page).inputValue(), 'Continued draft'); assert.equal(await category(page).inputValue(), 'New category'); assert.equal(await body(page).inputValue(), '  Continued body\nline  ')
    assert.equal((await messages(page)).length, firstMessageCount)
    await screenshot(page, `${device}-continued-draft`)
    await save(page); await dialog(page).waitFor({ state: 'hidden' }); await card(page, 'Continued draft')
    await open(page); assert.equal(await title(page).inputValue(), ''); assert.equal(await category(page).inputValue(), ''); assert.equal(await body(page).inputValue(), ''); await close(page)
    result.checks.push('actual required validation makes zero POST; pending success preserves continued input/raw body; explicit save persists and clears')

    const same = state.hold()
    await open(page); await fill(page, 'Reopened same', 'Same pending body'); await save(page); await until(() => same.request, 'same draft POST')
    const sameCount = state.bodies.length, sameMessages = (await messages(page)).length
    await close(page); await open(page)
    assert.equal(await title(page).inputValue(), 'Reopened same'); assert.equal(await body(page).inputValue(), 'Same pending body'); assert.equal(await createButton(page).isDisabled(), true)
    assert.equal(state.bodies.length, sameCount)
    same.gate.resolve(); await card(page, 'Reopened same')
    assert.equal(await dialog(page).count(), 1); assert.equal(await title(page).inputValue(), 'Reopened same'); assert.equal((await messages(page)).length, sameMessages)
    await close(page); await open(page); assert.equal(await body(page).inputValue(), 'Same pending body')
    await fill(page, 'Reopened explicit', 'A new explicit submission'); await save(page); await dialog(page).waitFor({ state: 'hidden' }); await card(page, 'Reopened explicit')
    result.checks.push('real cancel/reopen keeps same raw draft; in-flight button stays locked; old success cannot complete new session')

    const different = state.hold()
    await open(page); await fill(page, 'Before reopen', 'Before reopened body'); await save(page); await until(() => different.request, 'different draft POST')
    await close(page); await open(page); await fill(page, 'After reopen', '\n After reopened body ', 'Other category')
    const differentMessages = (await messages(page)).length
    different.gate.resolve(); await card(page, 'Before reopen')
    assert.equal(await dialog(page).count(), 1); assert.equal(await title(page).inputValue(), 'After reopen'); assert.equal(await category(page).inputValue(), 'Other category'); assert.equal(await body(page).inputValue(), '\n After reopened body '); assert.equal((await messages(page)).length, differentMessages)
    await screenshot(page, `${device}-reopened-draft`)
    await save(page); await dialog(page).waitFor({ state: 'hidden' }); await card(page, 'After reopen')
    result.checks.push('real cancel/reopen/new input survives old success and is submitted only by explicit later click')

    const failure = state.hold({ code: 500, message: 'Synthetic create failure', data: null })
    await open(page); await fill(page, 'Retry draft', 'Retry body'); await save(page); await until(() => failure.request, 'failed POST'); const failureCount = state.bodies.length
    failure.gate.resolve(); await page.getByText('Synthetic create failure', { exact: true }).waitFor()
    assert.equal(state.bodies.length, failureCount)
    assert.equal(await dialog(page).count(), 1); assert.equal(await title(page).inputValue(), 'Retry draft'); assert.equal(await body(page).inputValue(), 'Retry body')
    await save(page); await dialog(page).waitFor({ state: 'hidden' }); await card(page, 'Retry draft'); assert.equal(state.bodies.length, failureCount + 1)
    result.checks.push('current error preserves editable draft and one explicit retry creates exactly one persisted item')

    const refresh = state.hold()
    await open(page); await fill(page, 'Saved before refresh failure', 'Saved body'); await save(page); await until(() => refresh.request, 'refresh-failure POST')
    await fill(page, 'Draft after refresh failure', 'Still unsaved body'); state.pageFailure = true; state.categoryFailure = true; refresh.gate.resolve()
    await until(() => state.failedRefreshes === 1, 'list failed refresh'); await page.getByText('Synthetic list refresh failed', { exact: true }).waitFor(); await page.getByText('Synthetic categories refresh failed', { exact: true }).waitFor()
    assert.equal(await title(page).inputValue(), 'Draft after refresh failure'); assert.equal(await body(page).inputValue(), 'Still unsaved body')
    const refreshCount = state.bodies.length
    await close(page); await page.locator('.knowledge-list .empty').getByRole('button', { name: '重试', exact: true }).click(); await card(page, 'Saved before refresh failure')
    assert.equal(state.bodies.length, refreshCount)
    await open(page); assert.equal(await title(page).inputValue(), 'Draft after refresh failure'); await save(page); await dialog(page).waitFor({ state: 'hidden' }); await card(page, 'Draft after refresh failure')
    result.checks.push('saved POST plus failed list/categories refresh preserves later draft; real GET retry recovers without repeating POST')
    await screenshot(page, `${device}-persisted-list`)

    const expired = state.hold({ code: 401, message: 'Synthetic session expired', data: null })
    await open(page); await fill(page, 'Expired session draft', 'Expired body'); await save(page); await until(() => expired.request, '401 POST')
    expired.gate.resolve(); await page.waitForURL(`${base}/login`)
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), null)
    assert.equal(await dialog(page).count(), 0); assert.equal(state.persisted.some(x => x.title === 'Expired session draft'), false)
    result.checks.push('current business401 still clears auth and follows real production router to login')

    assert.deepEqual(state.bodies.map(x => x.title), ['First submitted', 'Continued draft', 'Reopened same', 'Reopened explicit', 'Before reopen', 'After reopen', 'Retry draft', 'Retry draft', 'Saved before refresh failure', 'Draft after refresh failure', 'Expired session draft'])
    assert.equal(state.persisted.length, 9); assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    return { ...result, requests: state.requests, mutationBodies: state.bodies, persisted: state.persisted, external: state.external, unknown: state.unknown, errors: state.errors }
  } catch (error) { await screenshot(page, `${device}-failure`).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, mutationBodies: state.bodies, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.held.forEach(plan => plan.gate.resolve()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const file of ['frontend/src/views/knowledge/List.vue']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} knowledge create draft browser checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
