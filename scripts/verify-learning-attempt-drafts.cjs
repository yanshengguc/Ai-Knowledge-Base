#!/usr/bin/env node
// Real /review parent-child UI and synthetic same-origin immutable attempt receipts.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5199'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/learning-attempt-drafts-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const raw = '  Browser raw answer\n精确原文 📝  '
const record = id => ({ id, userId: 1, nodeId: id, fileId: 101, title: `Question ${id}`, question: `Explain ${id}`, answer: 'First immutable answer', referenceRevealed: false, referenceAnswer: null, answeredAfterReveal: false, sourceState: 'current', criteriaState: 'legacy', criteria: null, createdAt: '2026-10-01T00:00:00', answeredAt: '2026-10-02T00:00:00', sources: [{ fileId: 101, chunkId: id, content: 'Owned source', hash: 'fixture' }] })
async function until(check, label) { const deadline = Date.now() + 12000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 20)) } }
async function fixture(context, mode) {
  const s = { mode, requests: [], authorizations: [], posts: [], receipts: new Map(), records: new Map([[501, record(501)], [502, record(502)]]), due: [501, 502], plans: [], readPlans: new Map(), held: [], external: [], unknown: [], errors: [], closing: false }
  await context.addInitScript(({ origin, mode }) => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'attempt-draft-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__attemptDraftMessages = []
    new MutationObserver(() => document.querySelectorAll('.el-message').forEach(node => {
      const entry = { text: node.textContent.trim(), error: node.classList.contains('el-message--error') }
      if (!window.__attemptDraftMessages.some(value => value.text === entry.text && value.error === entry.error)) window.__attemptDraftMessages.push(entry)
    })).observe(document, { childList: true, subtree: true })
    const nativeStorage = window.sessionStorage
    if (mode === 'blocked') Object.defineProperty(window, 'sessionStorage', { get() { throw new Error('Synthetic storage blocked') } })
    if (mode === 'stale') {
      nativeStorage.setItem('aikb.learning.reanswer.v1:1:501', JSON.stringify({ draft: 'Older stored answer', pending: null }))
      Object.defineProperty(window, 'sessionStorage', { value: { getItem: key => nativeStorage.getItem(key), setItem() { throw new Error('Synthetic quota failure') }, removeItem: key => nativeStorage.removeItem(key) } })
    }
  }, { origin: base, mode })
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { s.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    const key = `${request.method()} ${url.pathname}`; s.requests.push(key)
    s.authorizations.push({ key, value: request.headers().authorization || null })
    const match = url.pathname.match(/^\/api\/learning\/records\/(\d+)(\/attempts|\/reveal)?$/), id = Number(match?.[1]); let wire, plan
    if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic attempt drafts', admin: false })
    else if (key === 'GET /api/learning/records/attempts/status') wire = ok(true)
    else if (key === 'GET /api/learning/review') wire = ok(s.due.map(id => ({ recordId: id, knowledgeId: 1, fileId: 101, fileName: 'Study.md', title: `Question ${id}`, question: `Explain ${id}`, lastAnsweredAt: '2026-10-02T00:00:00', dueAt: '2026-10-03T00:00:00' })))
    else if (key === 'GET /api/learning/feedback/status') wire = ok(false)
    else if (match && !match[2] && request.method() === 'GET') wire = ok({ ...s.records.get(id) })
    else if (match?.[2] === '/reveal' && request.method() === 'POST') { const updated = { ...s.records.get(id), referenceRevealed: true, referenceAnswer: 'Recorded explanation' }; s.records.set(id, updated); wire = ok({ ...updated }) }
    else if (match?.[2] === '/attempts' && request.method() === 'GET') wire = ok([...s.receipts.values()].filter(row => row.recordId === id))
    else if (match?.[2] === '/attempts' && request.method() === 'POST') {
      const body = request.postDataJSON(); assert.deepEqual(Object.keys(body).sort(), ['answer', 'requestId']); assert.match(body.requestId, /^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$/i)
      s.posts.push({ path: url.pathname, body })
      const receiptKey = `${id}:${body.requestId.toLowerCase()}`, existing = s.receipts.get(receiptKey)
      if (existing && existing.answer !== body.answer) wire = { code: 409, message: 'Immutable answer conflict' }
      else {
        if (!existing) s.receipts.set(receiptKey, { id: 900 + s.receipts.size, recordId: id, requestId: body.requestId.toLowerCase(), answer: body.answer, answeredAfterReveal: s.records.get(id).referenceRevealed, answeredAt: `2026-11-01T00:00:0${s.receipts.size}` })
        wire = ok({ ...s.receipts.get(receiptKey) }); s.due = s.due.filter(value => value !== id)
      }
      plan = s.plans.shift()
      if (plan) { plan.request = request; await plan.promise; if (plan.wire) wire = plan.wire }
    } else { s.unknown.push(key); return route.abort() }
    const readPlan = s.readPlans.get(key)?.shift()
    if (readPlan) { readPlan.request = request; await readPlan.promise; if (readPlan.wire) wire = readPlan.wire }
    try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) }) }
    catch (error) { if (!s.closing) { s.errors.push(`Route fulfill ${key}: ${error.message}`); throw error } }
  })
  s.hold = wire => { const p = { ...pending(), wire }; s.plans.push(p); s.held.push(p); return p }
  s.holdRead = (key, wire) => { const p = { ...pending(), wire }; if (!s.readPlans.has(key)) s.readPlans.set(key, []); s.readPlans.get(key).push(p); s.held.push(p); return p }
  return s
}
const editor = page => page.locator('.answer-attempts')
const input = page => editor(page).locator('textarea')
const button = (page, name) => editor(page).getByRole('button', { name, exact: true })
const count = (s, key) => s.requests.filter(value => value === key).length
async function openRecord(page, id) { await page.locator('.review-list-item').filter({ hasText: `Question ${id}` }).click(); await editor(page).waitFor(); await editor(page).locator('.attempt-hint').filter({ hasText: '正在加载再次回答' }).waitFor({ state: 'hidden' }) }
async function begin(page) { if (await input(page).count() === 0) await button(page, '再答一次').click(); await input(page).waitFor() }
async function reveal(page) { await page.getByRole('button', { name: '查看本题解释', exact: true }).click(); await page.locator('.review-explanation').filter({ hasText: 'Recorded explanation' }).waitFor() }
async function saved(page) { await page.locator('.review-saved').waitFor(); await button(page, '再答一次').waitFor() }
async function scenario(browser, device, viewport, mode) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' }), s = await fixture(context, mode), page = await context.newPage(), result = { mode, checks: [], contextClosed: false }
  page.on('pageerror', error => s.errors.push(error.message)); page.on('console', m => { if (m.type() === 'error') s.errors.push(m.text()) }); page.on('requestfailed', request => { if (!s.closing) s.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try {
    await page.goto(`${base}/review`); await openRecord(page, 501); await begin(page); await input(page).fill(raw)
    if (mode === 'stale') {
      const unknown = s.hold({ code: 503, message: 'Synthetic acknowledgement lost', data: null })
      await button(page, '保存再次回答').click(); await until(() => unknown.request, 'first immutable POST entered'); const firstReceipt = { ...[...s.receipts.values()][0] }
      unknown.resolve(); await editor(page).getByRole('alert').filter({ hasText: 'Synthetic acknowledgement lost' }).waitFor()
      assert.equal(await input(page).inputValue(), raw); assert.equal(await input(page).isDisabled(), true); assert.equal(s.posts.length, 1)
      result.checks.push('readable-old/write-failed storage retains raw immutable pending after unknown acknowledged response; no automatic POST')
      const status = count(s, 'GET /api/learning/records/attempts/status'), attempts = count(s, 'GET /api/learning/records/501/attempts')
      await reveal(page); assert.equal(await input(page).inputValue(), raw); assert.equal(await input(page).isDisabled(), true); assert.equal(count(s, 'GET /api/learning/records/attempts/status'), status); assert.equal(count(s, 'GET /api/learning/records/501/attempts'), attempts)
      await editor(page).scrollIntoViewIfNeeded(); await page.screenshot({ path: path.join(out, `${device}-${mode}-reveal.png`), fullPage: true })
      await button(page, '重试保存本次回答').click(); await saved(page)
      assert.equal(s.posts.length, 2); assert.deepEqual(s.posts[0], s.posts[1]); assert.deepEqual([...s.receipts.values()], [firstReceipt]); assert.equal(firstReceipt.answeredAfterReveal, false)
      result.checks.push('real first reveal cannot restore stale D0/lose UUID; explicit retry uses exact same payload and fixed original receipt once')
    } else {
      const status = count(s, 'GET /api/learning/records/attempts/status'), attempts = count(s, 'GET /api/learning/records/501/attempts')
      await reveal(page); assert.equal(await input(page).inputValue(), raw); assert.equal(await input(page).isEnabled(), true); assert.equal(s.posts.length, 0); assert.equal(count(s, 'GET /api/learning/records/attempts/status'), status); assert.equal(count(s, 'GET /api/learning/records/501/attempts'), attempts)
      if (mode === 'blocked') await editor(page).getByRole('status').filter({ hasText: '本机暂存不可用' }).waitFor()
      await editor(page).scrollIntoViewIfNeeded(); await page.screenshot({ path: path.join(out, `${device}-${mode}-reveal.png`), fullPage: true })
      result.checks.push(`${mode} storage: actual Review first reveal preserves editable raw draft and makes no attempt/status/list side request`)
      if (mode === 'normal') {
        const unknown = s.hold({ code: 503, message: 'Synthetic acknowledgement lost', data: null })
        await button(page, '保存再次回答').click(); await until(() => unknown.request, 'unknown write before explicit GET'); unknown.resolve(); await editor(page).getByRole('alert').filter({ hasText: 'Synthetic acknowledgement lost' }).waitFor()
        await button(page, '刷新再次回答').click(); await saved(page); assert.equal(s.posts.length, 1); assert.equal(s.receipts.size, 1)
        result.checks.push('explicit GET reconciles the exact pending submission and clears it without another POST')
        const statusBefore = count(s, 'GET /api/learning/records/attempts/status'), postsBefore = s.posts.length
        const oldRead = s.holdRead('GET /api/learning/records/501/attempts', { code: 401, message: 'Synthetic old-token delayed 401' })
        await button(page, '刷新再次回答').click(); await until(() => oldRead.request, 'owned read before real logout')
        assert.equal(oldRead.request.headers().authorization, 'Bearer attempt-draft-synthetic-A')
        const messagesBeforeLogout = await page.evaluate(() => [...window.__attemptDraftMessages])
        assert.deepEqual(messagesBeforeLogout.filter(item => item.error).map(item => item.text), ['Synthetic acknowledgement lost'])
        await page.getByRole('button', { name: '账户菜单', exact: true }).click()
        await page.getByRole('menuitem', { name: '退出登录', exact: true }).click()
        await page.waitForURL(`${base}/login`); await page.locator('.el-message').filter({ hasText: '已退出登录' }).waitFor()
        assert.equal(await editor(page).count(), 0)
        oldRead.resolve(); await until(() => !page.url().includes('/review'), 'logged out route'); await page.waitForLoadState('networkidle')
        const messages = await page.evaluate(() => window.__attemptDraftMessages)
        const logoutMessages = messages.slice(messagesBeforeLogout.length)
        assert.equal(count(s, 'GET /api/learning/records/attempts/status'), statusBefore)
        assert.deepEqual(s.authorizations.filter(item => item.value === null), [])
        assert.equal(s.posts.length, postsBefore); assert.deepEqual(logoutMessages.filter(item => item.error), [])
        assert.ok(logoutMessages.some(item => item.text.includes('已退出登录')))
        result.logout = { statusRequestsAdded: count(s, 'GET /api/learning/records/attempts/status') - statusBefore, messagesBeforeLogout, messages, logoutMessages, route: page.url(), oldReadAuthorization: oldRead.request.headers().authorization, postsBefore, postsAfter: s.posts.length, editorUnmounted: await editor(page).count() === 0 }
        result.checks.push('real account logout adds no anonymous status; owned late 401 cannot notify, save, or issue another write')
      } else {
        await button(page, '保存再次回答').click(); await saved(page)
        await openRecord(page, 502); await begin(page); await input(page).fill(raw)
        const held = s.hold(), reads = count(s, 'GET /api/learning/review')
        await button(page, '保存再次回答').click(); await until(() => held.request, 'in-flight write before reveal'); const firstReceipt = { ...[...s.receipts.values()].at(-1) }
        await reveal(page); assert.equal(await input(page).inputValue(), raw); assert.equal(await input(page).isDisabled(), true); assert.equal(await button(page, '重试保存本次回答').isDisabled(), true); assert.equal(s.posts.length, 2)
        held.resolve(); await saved(page); await until(() => count(s, 'GET /api/learning/review') === reads + 1, 'one saved queue refresh'); assert.equal(s.receipts.size, 2); assert.deepEqual([...s.receipts.values()].at(-1), firstReceipt); assert.equal(firstReceipt.answeredAfterReveal, false)
        result.checks.push('blocked storage in-flight reveal retains busy/UUID; original acknowledgement is consumed once and saves original reveal fact')
      }
    }
    assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, []); assert.ok(s.posts.every(post => post.body.answer === raw))
    return Object.assign(result, { requests: s.requests, authorizations: s.authorizations, posts: s.posts, receipts: [...s.receipts.values()], external: s.external, unknown: s.unknown, errors: s.errors })
  } catch (error) { await page.screenshot({ path: path.join(out, `${device}-${mode}-failure.png`), fullPage: true }).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: s.requests, posts: s.posts, receipts: [...s.receipts.values()], external: s.external, unknown: s.unknown, errors: s.errors } }) }
  finally { s.closing = true; s.held.forEach(p => p.resolve()); await context.close(); result.contextClosed = true }
}
async function warm(browser) {
  const context = await browser.newContext({ serviceWorkers: 'block' }), s = await fixture(context, 'normal'), page = await context.newPage(), result = { purpose: 'independent server module compilation; no measured user session prewarming', contextClosed: false }
  page.on('pageerror', e => s.errors.push(e.message)); page.on('console', m => { if (m.type() === 'error') s.errors.push(m.text()) }); page.on('requestfailed', request => { if (!s.closing) s.errors.push(`Warmup request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try { await page.goto(`${base}/review`); await openRecord(page, 501); await begin(page); await reveal(page); await page.waitForLoadState('networkidle'); await page.getByRole('button', { name: '账户菜单', exact: true }).click(); await page.getByRole('menuitem', { name: '退出登录', exact: true }).click(); await page.waitForURL(`${base}/login`); await page.waitForLoadState('networkidle'); assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, []) }
  finally { s.closing = true; await context.close(); Object.assign(result, { contextClosed: true, requests: s.requests, errors: s.errors, external: s.external, unknown: s.unknown }); await fs.writeFile(path.join(out, 'server-warmup.json'), JSON.stringify(result, null, 2)) }
  return result
}
async function main() {
  await fs.mkdir(out, { recursive: true }); const sources = {}
  for (const file of ['frontend/src/features/learning/LearningAnswerAttempts.vue', 'frontend/src/views/learning/Review.vue', 'frontend/src/api/learning.ts']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []; let serverWarmup
  try {
    serverWarmup = await warm(browser)
    for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) {
      const cases = []; for (const mode of ['blocked', 'stale', 'normal']) cases.push(await scenario(browser, device, viewport, mode))
      results.push({ device, viewport, cases, checks: cases.flatMap(c => c.checks), errors: cases.flatMap(c => c.errors), external: cases.flatMap(c => c.external), unknown: cases.flatMap(c => c.unknown) }); console.log(`PASS ${device} three storage modes / seven learning draft groups including real logout`)
    }
  } finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, serverWarmup, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
