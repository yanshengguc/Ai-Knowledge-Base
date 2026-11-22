#!/usr/bin/env node
// Real Detail/Chat selection entrances with only synthetic same-origin HTTP.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5194'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/locate-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const alpha = 'Alpha lookup text.', beta = 'Beta lookup text.', historyText = 'Chat lookup history.'
const hit = text => ({ fileId: 202, fileName: 'Current-source.md', chunkIndex: 0, score: 1, content: text })
async function fixture(context) {
  const state = { requests: [], queries: [], external: [], unknown: [], errors: [], aborted: [], releaseAfterAbort: [], expected: new Set(), held: [], plans: new Map(), closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'locate-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__locateMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) {
      if (node.matches('.el-message')) window.__locateMessages.push(node.textContent)
      for (const message of node.querySelectorAll('.el-message')) window.__locateMessages.push(message.textContent)
    } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    assert.equal(url.origin, base)
    const key = `${request.method()} ${url.pathname}`; state.requests.push(key)
    let wire
    if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic locate', admin: false })
    else if (key === 'GET /api/knowledge/1') wire = ok({ id: 1, title: 'Locate synthetic knowledge', content: `# Selection source\n\n${alpha}\n\n${beta}` })
    else if (key === 'GET /api/file/list/1') wire = ok([])
    else if (key === 'GET /api/knowledge/page') wire = ok({ list: [{ id: 1, title: 'Locate synthetic knowledge', category: 'fixture' }], total: 1, page: 1, size: 12 })
    else if (key === 'GET /api/knowledge/categories') wire = ok([])
    else if (key === 'GET /api/chat/history') wire = ok([{ role: 'assistant', content: historyText }])
    else if (key === 'GET /api/token-usage/summary') wire = ok({ chat: {}, embedding: {}, trend: [] })
    else if (key === 'GET /api/file/202/content') wire = ok({ id: 202, fileName: 'Current-source.md', fileType: 'text/markdown', content: `# Current original\n\n${beta}\n\n${historyText}` })
    else if (key === 'POST /api/retrieval/locate') {
      const body = request.postDataJSON(); state.queries.push(body)
      assert.equal(typeof body.query, 'string'); assert.deepEqual(Object.keys(body), ['query'])
      const plan = state.plans.get(body.query)?.shift()
      if (plan) { plan.request = request; if (plan.gate) await plan.gate.promise; wire = plan.wire }
      else wire = ok([hit(body.query)])
      try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) }) }
      catch (error) { if (state.expected.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') state.releaseAfterAbort.push({ query: body.query, message: error.message }); else if (!state.closing) { state.errors.push(`Route fulfill: ${error.message}`); throw error } }
      return
    } else { state.unknown.push(key); return route.abort() }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) })
  })
  state.plan = (query, wire, held = true) => { const plan = { wire, gate: held ? pending() : null, request: null }; const queue = state.plans.get(query) || []; queue.push(plan); state.plans.set(query, queue); state.held.push(plan); return plan }
  state.expectAbort = plan => { assert.ok(plan.request); state.expected.add(plan.request) }
  return state
}
async function until(check, label) { const deadline = Date.now() + 8000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 15)) } }
const resultsDialog = page => page.locator('.el-dialog:visible').filter({ has: page.locator('.locate-list, .locate-loading') })
const preview = page => page.locator('.el-drawer:visible').filter({ has: page.locator('.fp-header') })
async function selectAndLocate(page, selector, index = 0) {
  const paragraph = page.locator(selector).nth(index)
  await paragraph.evaluate(element => element.scrollIntoView({ block: 'center', behavior: 'instant' }))
  await page.waitForTimeout(120)
  await paragraph.evaluate(element => { const range = document.createRange(); range.selectNodeContents(element); const selection = getSelection(); selection.removeAllRanges(); selection.addRange(range); document.dispatchEvent(new MouseEvent('mouseup', { bubbles: true })) })
  const button = page.locator('.selection-locate-btn'); await button.waitFor(); await page.waitForTimeout(50)
  const rect = await button.boundingBox(); assert.ok(rect && rect.y >= 0 && rect.y + rect.height <= page.viewportSize().height)
  await page.mouse.click(rect.x + rect.width / 2, rect.y + rect.height / 2)
}
async function closeResults(page, escape = false) { if (escape) await page.keyboard.press('Escape'); else await resultsDialog(page).locator('.el-dialog__headerbtn').click(); await resultsDialog(page).waitFor({ state: 'hidden' }) }
const messages = page => page.evaluate(() => window.__locateMessages)
async function screenshot(page, name) { await page.locator('.el-message').last().waitFor({ state: 'hidden', timeout: 6000 }); await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true }) }
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', request => { if (state.expected.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') state.aborted.push(request.postDataJSON().query); else if (!state.closing) state.errors.push(`Unexpected request failure: ${request.url()} ${request.failure()?.errorText}`) })
  try {
    // Warm both actual caller routes before delayed requests; no business state injected.
    await page.goto(`${base}/knowledge/1`); await page.locator('.detail-content p').first().waitFor(); await page.waitForTimeout(500)
    await page.goto(`${base}/chat`); await page.locator('.msg-content p').filter({ hasText: historyText }).waitFor(); await page.waitForTimeout(500)
    await page.goto(`${base}/knowledge`); await page.locator('.card-main').click(); await page.locator('.detail-content p').first().waitFor(); await page.waitForTimeout(250)

    const a = state.plan(alpha, { code: 500, message: 'obsolete A failure' }), b = state.plan(beta, ok([hit(beta)]))
    const before = (await messages(page)).length
    await selectAndLocate(page, '.detail-content p', 0); await until(() => a.request, 'A actual locating POST'); state.expectAbort(a)
    await closeResults(page, device === 'mobile'); await until(() => state.aborted.length === 1, 'A owned HTTP abort')
    await selectAndLocate(page, '.detail-content p', 1); await until(() => b.request, 'B POST while A is not released')
    assert.deepEqual(state.queries.slice(-2), [{ query: alpha }, { query: beta }])
    a.gate.resolve(); await page.waitForTimeout(100)
    assert.equal(await resultsDialog(page).locator('.locate-loading').count(), 1); assert.equal((await messages(page)).length, before)
    b.gate.resolve(); await resultsDialog(page).locator('.locate-item').filter({ hasText: beta }).waitFor()
    await screenshot(page, `${device}-B-results`)
    result.checks.push('real Detail A close then B starts before A release; old failure/finally cannot affect B')
    await resultsDialog(page).getByRole('button', { name: '查看原文', exact: true }).click()
    await preview(page).locator('.fp-locate-highlight').filter({ hasText: beta }).waitFor()
    await screenshot(page, `${device}-B-preview`)
    await preview(page).locator('.el-drawer__close-btn').click(); await preview(page).waitFor({ state: 'hidden' })
    assert.equal(await resultsDialog(page).locator('.locate-item').count(), 1); await closeResults(page)
    result.checks.push('current B original opens and highlights; closing preview returns to the unchanged result list')

    state.plan(alpha, ok([]), false)
    const beforeEmpty = (await messages(page)).length
    await selectAndLocate(page, '.detail-content p', 0)
    await until(() => state.queries.at(-1)?.query === alpha && state.queries.length >= 3, 'current empty query')
    await page.waitForFunction(start => window.__locateMessages.slice(start).some(text => text.includes('未在知识库中找到相关片段')), beforeEmpty)
    await resultsDialog(page).waitFor({ state: 'hidden' })
    assert.equal((await messages(page)).slice(beforeEmpty).filter(text => text.includes('未在知识库中找到相关片段')).length, 1)
    state.plan(alpha, { code: 500, message: 'Current locating failure' }, false)
    await selectAndLocate(page, '.detail-content p', 0); await page.waitForFunction(() => window.__locateMessages.some(text => text.includes('Current locating failure'))); await resultsDialog(page).waitFor({ state: 'hidden' })
    assert.ok((await messages(page)).some(text => text.includes('Current locating failure')))
    await selectAndLocate(page, '.detail-content p', 1); await resultsDialog(page).locator('.locate-item').filter({ hasText: beta }).waitFor(); await closeResults(page)
    result.checks.push('current empty warns once; genuine error remains reported and explicit new selection recovers')

    const leaving = state.plan(alpha, ok([])); const beforeLeave = (await messages(page)).length
    await selectAndLocate(page, '.detail-content p', 0); await until(() => leaving.request, 'locate pending before history leave'); state.expectAbort(leaving)
    await page.goBack(); await page.waitForURL(`${base}/knowledge`); await until(() => state.aborted.length === 2, 'unmount owned abort')
    leaving.gate.resolve(); await page.waitForTimeout(100); assert.equal((await messages(page)).length, beforeLeave); assert.equal(await resultsDialog(page).count(), 0)
    result.checks.push('real history navigation unmounts pending lookup without late empty warning')

    await page.goto(`${base}/chat`); await page.locator('.msg-content p').filter({ hasText: historyText }).waitFor()
    await selectAndLocate(page, '.msg-content p', 0); await resultsDialog(page).locator('.locate-item').filter({ hasText: historyText }).waitFor()
    assert.deepEqual(state.queries.at(-1), { query: historyText })
    await resultsDialog(page).getByRole('button', { name: '查看原文', exact: true }).click(); await preview(page).locator('.fp-locate-highlight').filter({ hasText: historyText }).waitFor()
    await screenshot(page, `${device}-chat-history-preview`)
    result.checks.push('actual Chat history selection uses locating POST and opens the normal highlighted original without chat generation')
    assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    return { ...result, requests: state.requests, queries: state.queries, expectedAbortedQueries: state.aborted, releaseAfterAbort: state.releaseAfterAbort, external: state.external, unknown: state.unknown, errors: state.errors }
  } catch (error) { await screenshot(page, `${device}-failure`).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, queries: state.queries, expectedAbortedQueries: state.aborted, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.held.forEach(plan => plan.gate?.resolve()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true }); const sources = {}
  for (const file of ['frontend/src/features/locate/KnowledgeLocatePanel.vue', 'frontend/src/api/modules/knowledge.ts']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} locate lifecycle browser checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
