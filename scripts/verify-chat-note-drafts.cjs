#!/usr/bin/env node
// Actual Chat history/save UI; only explicitly listed same-origin synthetic APIs.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5195'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/chat-note-drafts-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const history = [{ role: 'user', content: 'Question A' }, { role: 'assistant', content: 'Answer A' }, { role: 'user', content: 'Question B' }, { role: 'assistant', content: 'Answer B' }]
async function until(check, label) { const deadline = Date.now() + 8000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 15)) } }
async function fixture(context) {
  const state = { requests: [], writes: [], external: [], unknown: [], errors: [], held: [], plans: [], listPlans: [], expectedAborts: new Set(), aborts: [], closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'chat-note-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__chatNoteMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) {
      if (node.matches('.el-message')) window.__chatNoteMessages.push(node.textContent)
      for (const message of node.querySelectorAll('.el-message')) window.__chatNoteMessages.push(message.textContent)
    } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    const key = `${request.method()} ${url.pathname}`; state.requests.push(key)
    let wire
    if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic chat-note', admin: false })
    else if (key === 'GET /api/graph') wire = ok({ nodes: [], edges: [] })
    else if (key === 'GET /api/chat/history') wire = ok(history)
    else if (key === 'GET /api/token-usage/summary') wire = ok({ chat: {}, embedding: {}, trend: [] })
    else if (key === 'GET /api/knowledge') {
      const plan = state.listPlans.shift()
      if (plan) { plan.request = request; await plan.promise; wire = plan.wire ?? ok([{ id: 1, title: 'K1', content: 'First target' }, { id: 2, title: 'K2', content: 'Second target' }]) }
      else wire = ok([{ id: 1, title: 'K1', content: 'First target' }, { id: 2, title: 'K2', content: 'Second target' }])
    }
    else if (/^POST \/api\/knowledge\/[12]\/note$/.test(key)) {
      const body = request.postDataJSON(); state.writes.push({ path: url.pathname, body })
      const plan = state.plans.shift()
      if (plan) { plan.request = request; await plan.promise }
      wire = ok({ id: 700 + state.writes.length })
    } else { state.unknown.push(key); return route.abort() }
    try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) }) }
    catch (error) { if (!state.closing && !state.expectedAborts.has(request) && !request.failure()) { state.errors.push(`Route fulfill: ${error.message}`); throw error } }
  })
  state.hold = () => { const plan = pending(); state.plans.push(plan); state.held.push(plan); return plan }
  state.holdList = wire => { const plan = pending(); plan.wire = wire; state.listPlans.push(plan); state.held.push(plan); return plan }
  return state
}
const dialog = page => page.locator('.el-dialog:visible')
const messages = page => page.evaluate(() => window.__chatNoteMessages)
async function open(page, index) {
  await page.locator('.msg-row.assistant .msg-actions').nth(index).getByRole('button', { name: '存为笔记', exact: true }).click()
  await dialog(page).waitFor(); await page.waitForTimeout(180)
}
async function choose(page, target) {
  await dialog(page).locator('.el-select').click()
  await page.locator('.el-select-dropdown:visible .el-select-dropdown__item').filter({ hasText: new RegExp(`^${target}$`) }).click()
}
async function fill(page, title, content, target) {
  await choose(page, target)
  await dialog(page).locator('input.el-input__inner').last().fill(title)
  await dialog(page).locator('textarea').fill(content)
}
async function assertDraft(page, title, content, target) {
  assert.equal(await dialog(page).locator('input.el-input__inner').last().inputValue(), title)
  assert.equal(await dialog(page).locator('textarea').inputValue(), content)
  assert.equal((await dialog(page).locator('.el-select').innerText()).trim(), target)
  assert.equal(await dialog(page).getByRole('button', { name: '确认入库', exact: true }).isEnabled(), true)
}
async function save(page) { await dialog(page).getByRole('button', { name: '确认入库', exact: true }).click() }
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', request => { if (!state.closing) state.errors.push(`Unexpected request failure: ${request.url()} ${request.failure()?.errorText}`) })
  try {
    await page.goto(`${base}/chat`); await page.locator('.msg-row.assistant').last().waitFor(); await page.waitForTimeout(500)
    // Warm actual lazy dialog/ElSelect before holding a write. No business state injected.
    await open(page, 0); await choose(page, 'K1'); await dialog(page).getByRole('button', { name: '取消', exact: true }).click(); await dialog(page).waitFor({ state: 'hidden' })
    await open(page, 0)
    assert.equal(await dialog(page).locator('input.el-input__inner').last().inputValue(), 'Question A')
    assert.equal(await dialog(page).locator('textarea').inputValue(), 'Answer A')
    const first = { title: '  First title  ', content: '  First body\n ' }, next = { title: '  Edited title  ', content: '  Edited body\n ' }
    await fill(page, first.title, first.content, 'K1'); const old = state.hold(); await save(page); await until(() => old.request, 'real pending K1 POST')
    await fill(page, next.title, next.content, 'K2'); const before = (await messages(page)).length
    old.resolve(); await until(() => state.writes.length === 1, 'one accepted write'); await page.waitForTimeout(250)
    await assertDraft(page, next.title, next.content, 'K2'); assert.equal((await messages(page)).length, before)
    await page.screenshot({ path: path.join(out, `${device}-continued-draft.png`), fullPage: true })
    result.checks.push('real K1 pending write allows target/text editing; old success preserves K2 raw draft without success toast')
    await save(page); await dialog(page).waitFor({ state: 'hidden' }); assert.equal(state.writes.length, 2)
    result.checks.push('user explicitly saves edited draft to K2 and normal success closes')

    if (await page.locator('.mobile-tools-toggle').isVisible()) await page.locator('.mobile-tools-toggle').click()
    await page.locator('.agent-switch').click(); assert.equal(await page.locator('.agent-switch input').isChecked(), true)
    await open(page, 0); await fill(page, first.title, first.content, 'K1'); const older = state.hold(); await save(page); await until(() => older.request, 'second pending K1 POST')
    await dialog(page).getByRole('button', { name: '取消', exact: true }).click(); await dialog(page).waitFor({ state: 'hidden' })
    await open(page, 1)
    assert.equal(await dialog(page).locator('input.el-input__inner').last().inputValue(), 'Question B')
    assert.equal(await dialog(page).locator('textarea').inputValue(), 'Answer B')
    await fill(page, next.title, next.content, 'K2'); const beforeReopen = (await messages(page)).length
    assert.equal(await dialog(page).getByRole('button', { name: '确认入库', exact: true }).isEnabled(), false)
    assert.equal(state.writes.length, 3)
    older.resolve(); await page.waitForTimeout(250); await assertDraft(page, next.title, next.content, 'K2'); assert.equal((await messages(page)).length, beforeReopen)
    await page.screenshot({ path: path.join(out, `${device}-reopened-draft.png`), fullPage: true })
    result.checks.push('actual cancel/another history answer reopens a distinct draft; old lock survives and old success cannot close/toast it')
    await save(page); await dialog(page).waitFor({ state: 'hidden' }); assert.equal(state.writes.length, 4)
    result.checks.push('real Agent mode switch/history entrance keeps ai-chat source and second explicit K2 save works without generation')
    assert.deepEqual(state.writes, [
      { path: '/api/knowledge/1/note', body: { title: 'First title', content: first.content, source: 'ai-chat' } },
      { path: '/api/knowledge/2/note', body: { title: 'Edited title', content: next.content, source: 'ai-chat' } },
      { path: '/api/knowledge/1/note', body: { title: 'First title', content: first.content, source: 'ai-chat' } },
      { path: '/api/knowledge/2/note', body: { title: 'Edited title', content: next.content, source: 'ai-chat' } },
    ])
    assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    return { ...result, requests: state.requests, writes: state.writes, external: state.external, unknown: state.unknown, errors: state.errors }
  } catch (error) { await page.screenshot({ path: path.join(out, `${device}-failure.png`), fullPage: true }).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, writes: state.writes, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.held.forEach(plan => plan.resolve()); await context.close() }
}
async function runListDeparture(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', request => {
    const error = request.failure()?.errorText
    if (state.expectedAborts.has(request)) {
      const url = new URL(request.url())
      state.aborts.push({ key: `${request.method()} ${url.pathname}`, error })
      return
    }
    if (!state.closing) state.errors.push(`Unexpected request failure: ${request.url()} ${error}`)
  })
  try {
    await page.goto(`${base}/graph`); await page.locator('.graph-header').waitFor()
    if (device === 'mobile') {
      await page.getByRole('button', { name: '打开导航菜单', exact: true }).click()
      await page.locator('.el-drawer:visible .el-menu-item').filter({ hasText: '智能问答' }).click()
    } else {
      await page.locator('.aside .el-menu-item').filter({ hasText: '智能问答' }).click()
    }
    await page.waitForURL(`${base}/chat`); await page.locator('.msg-row.assistant').last().waitFor()
    const heldList = state.holdList({ code: 503, message: 'STALE_NOTE_LIST_ERROR', data: null })
    await page.locator('.msg-row.assistant .msg-actions').nth(0).getByRole('button', { name: '存为笔记', exact: true }).click()
    await until(() => heldList.request, 'pending GET /api/knowledge')
    state.expectedAborts.add(heldList.request)
    const beforeMessages = await messages(page)
    await page.goBack()
    await page.waitForURL(`${base}/graph`); await page.locator('.graph-header').waitFor()
    await until(() => state.aborts.some(x => x.key === 'GET /api/knowledge' && x.error === 'net::ERR_ABORTED'), 'aborted GET /api/knowledge')
    heldList.resolve(); await page.waitForTimeout(250)
    const afterMessages = await messages(page)
    assert.equal(afterMessages.includes('STALE_NOTE_LIST_ERROR'), false)
    assert.equal(afterMessages.length, beforeMessages.length)
    assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    result.checks.push('leaving chat via browser back aborts pending GET /api/knowledge without stale error toast')
    return { ...result, requests: state.requests, aborts: state.aborts, external: state.external, unknown: state.unknown, errors: state.errors }
  } catch (error) { await page.screenshot({ path: path.join(out, `${device}-list-departure-failure.png`), fullPage: true }).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, aborts: state.aborts, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.held.forEach(plan => plan.resolve()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true }); const sources = {}
  for (const file of ['frontend/src/views/chat/components/SaveAsNoteDialog.vue']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} chat note draft browser checks`); results.push(await runListDeparture(browser, device, viewport)); console.log(`PASS ${device} chat note list departure abort checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
