#!/usr/bin/env node
// Real List controls/navigation, strict local synthetic API and immutable GET snapshots.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5200'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/knowledge-list-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const entry = (id, title, category = 'Existing') => ({ id, title, category, content: 'Synthetic owned knowledge', createTime: '2026-11-01T00:00:00', updateTime: '2026-11-01T00:00:00' })
async function until(check, label) { const limit = Date.now() + 12000; while (!check()) { if (Date.now() > limit) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 20)) } }
async function fixture(context) {
  const s = { records: Array.from({ length: 30 }, (_, i) => entry(i + 1, `Alpha ${String(i + 1).padStart(2, '0')}`)), categories: ['Existing'], requests: [], posts: [], plans: [], held: [], expectedAborts: new Set(), aborts: [], external: [], unknown: [], errors: [], closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'list-synthetic-A')
    localStorage.setItem('akb_lang', 'zh')
    window.__listMessages = []; const seen = new WeakSet()
    new MutationObserver(() => document.querySelectorAll('.el-message').forEach(node => {
      if (!seen.has(node)) { seen.add(node); window.__listMessages.push({ text: node.textContent.trim(), error: node.classList.contains('el-message--error') }) }
    })).observe(document, { childList: true, subtree: true })
  }, base)
  await context.routeWebSocket('**/*', socket => {
    if (new URL(socket.url()).origin !== base.replace('http:', 'ws:')) s.external.push(socket.url())
    // No server connection is needed for these fixtures, including HMR.
  })
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { s.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) {
      if (request.method() !== 'GET') { s.unknown.push(request.method() + ' ' + url.pathname); return route.abort() }
      if (url.pathname === '/fixture-identity-tab') return route.fulfill({ contentType: 'text/html', body: '<title>Fixture identity tab</title>' })
      return route.continue()
    }
    const key = `${request.method()} ${url.pathname}`, params = Object.fromEntries(url.searchParams), call = { key, params, authorization: request.headers().authorization || null }
    s.requests.push(call); let wire, reply
    if (key === 'GET /api/knowledge/export' && s.exportReply) { wire = null; reply = s.exportReply }
    else if (key === 'POST /api/user/login' && s.exportLogin) { assert.deepEqual(request.postDataJSON(), { username: 'export-B', password: 'synthetic-password' }); wire = ok('list-synthetic-B') }
    else if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic list', admin: false })
    else if (key === 'GET /api/knowledge/page') {
      const owned = call.authorization === 'Bearer list-synthetic-B' ? [entry(91, 'Beta 91')] : s.records
      const rows = owned.filter(row => (!params.keyword || row.title.toLowerCase().includes(params.keyword.toLowerCase())) && (!params.category || row.category === params.category))
      wire = ok({ list: rows.slice((Number(params.page) - 1) * 12, Number(params.page) * 12), total: rows.length, page: Number(params.page), size: Number(params.size) })
    } else if (key === 'GET /api/knowledge/categories') wire = ok([...s.categories])
    else if (key === 'POST /api/knowledge') {
      const body = request.postDataJSON(); assert.deepEqual(Object.keys(body).sort(), ['category', 'content', 'title']); s.posts.push(body)
      s.records.push(entry(100 + s.posts.length, body.title, body.category)); if (body.category && !s.categories.includes(body.category)) s.categories.push(body.category)
      wire = ok(null)
    } else if (/^DELETE \/api\/knowledge\/(1|13)$/.test(key)) {
      const id = Number(url.pathname.split('/').pop())
      const index = s.records.findIndex(row => row.id === id)
      call.page = new URL(request.frame().url()).pathname
      if (call.authorization !== 'Bearer list-synthetic-A' || index < 0) wire = { code: 403, message: 'Synthetic owner rejected', data: null }
      else if (s.failDeleteOnce) { s.failDeleteOnce = false; wire = { code: 503, message: 'Synthetic delete failed', data: null } }
      else { s.records.splice(index, 1); wire = ok(null) }
    } else if (key === 'GET /api/graph') wire = ok({ nodes: [], edges: [] })
    else { s.unknown.push(key); return route.abort() }
    wire = JSON.parse(JSON.stringify(wire)); call.snapshot = wire
    const index = s.plans.findIndex(plan => plan.key === key && (!plan.keyword || plan.keyword === params.keyword))
    if (index >= 0) {
      const plan = s.plans.splice(index, 1)[0]; plan.request = request; plan.snapshot = wire
      if (plan.expectAbort) s.expectedAborts.add(request)
      await plan.promise
      if (plan.wire) wire = plan.wire
      if (plan.reply) reply = plan.reply
    }
    try { await route.fulfill(reply || { contentType: 'application/json', body: JSON.stringify(wire) }) }
    catch (error) { if (!s.closing && !(s.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED')) { s.errors.push(`Fulfill ${key}: ${error.message}`); throw error } }
  })
  s.hold = (key, options = {}) => { const plan = { ...deferred(), key, ...options }; s.plans.push(plan); s.held.push(plan); return plan }
  return s
}
function observe(page, s) {
  page.on('pageerror', error => s.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error' || /Unhandled error during execution/.test(message.text())) s.errors.push(message.text()) })
  page.on('requestfailed', request => {
    if (s.closing) return
    if (s.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') s.aborts.push({ url: request.url(), authorization: request.headers().authorization, error: request.failure().errorText })
    else s.errors.push(`Unexpected failed request ${request.url()}: ${request.failure()?.errorText}`)
  })
}
const search = page => page.locator('.knowledge-list .search-input input')
const card = (page, title) => page.locator('.card-title').filter({ hasText: new RegExp(`^${title}$`) }).waitFor()
const messages = page => page.evaluate(() => window.__listMessages)
async function menu(page, label) {
  const toggle = page.getByRole('button', { name: '打开导航菜单', exact: true })
  const mobile = await toggle.isVisible()
  if (mobile) await toggle.click()
  const region = page.locator(mobile ? '.el-drawer:visible' : '.aside')
  const target = region.getByRole('menuitem', { name: label, exact: true })
  page.__listMenuDiagnostics ||= []
  page.__listMenuDiagnostics.push({ label, mobile, globalVisibleMatches: await page.getByRole('menuitem', { name: label, exact: true }).filter({ visible: true }).count(), scopedMatches: await target.count() })
  await target.click()
}
async function chooseCategory(page, name) {
  await page.locator('.category-select').click()
  await page.getByRole('option', { name, exact: true }).click()
}
async function create(page) {
  await page.locator('.page-header').getByRole('button', { name: '新建知识', exact: true }).click()
  const dialog = page.locator('.el-dialog:visible')
  await dialog.locator('input').nth(0).fill('Created now')
  await dialog.locator('input').nth(1).fill('New category')
  await dialog.locator('textarea').fill('  raw create body\n精确文本  ')
  await dialog.getByRole('button', { name: '创建', exact: true }).click()
  await dialog.waitFor({ state: 'hidden' })
}
async function cancelled(page, plan, action) {
  assert.ok(plan.request, 'Captured exact in-flight Request before cancel action')
  // Consume rejection immediately so an action error is not hidden by context cleanup.
  const failure = page.waitForEvent('requestfailed', { predicate: request => request === plan.request }).then(request => ({ request }), error => ({ error }))
  await action()
  const completion = await failure
  if (completion.error) throw completion.error
  const request = completion.request
  assert.equal(request.failure()?.errorText, 'net::ERR_ABORTED')
  return request
}
const deleteCalls = s => s.requests.filter(call => call.key.startsWith('DELETE '))
const box = page => page.locator('.el-message-box:visible')
async function clickDelete(page, title) {
  await page.locator('article.card').filter({ has: page.getByText(title, { exact: true }) }).getByRole('button', { name: '删除', exact: true }).click()
}
async function confirm(page) {
  await box(page).getByRole('button', { name: /^(确定|OK)$/ }).click()
  await box(page).waitFor({ state: 'hidden' })
}
async function settled(page) {
  await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
  await page.waitForLoadState('networkidle')
}
async function pendingDelete(browser, name) {
  const context = await browser.newContext({ serviceWorkers: 'block', reducedMotion: 'reduce' })
  const s = await fixture(context), page = await context.newPage()
  page.setDefaultTimeout(10000)
  observe(page, s)
  s.records = s.records.slice(0, 14)
  const result = { name, contextClosed: false }
  const titles = () => page.locator('.knowledge-list .card-title').allTextContents()
  const activePage = () => page.locator('.el-pager [aria-current="true"]').innerText()
  try {
    await page.goto(base + '/knowledge')
    await card(page, 'Alpha 01')
    const gate = s.hold('DELETE /api/knowledge/1')
    await clickDelete(page, 'Alpha 01')
    await confirm(page)
    await until(() => gate.request, 'accepted deletion before response delivery')
    assert.equal(gate.request.headers().authorization, 'Bearer list-synthetic-A')
    assert.equal(s.records.length, 13)
    assert.ok(!s.records.some(row => row.id === 1))
    assert.equal(deleteCalls(s).length, 1)
    if (name === 'duplicate') {
      const again = page.locator('article.card').filter({ has: page.getByText('Alpha 01', { exact: true }) }).getByRole('button', { name: '删除', exact: true })
      result.before = { rows: await titles(), secondActionAvailable: await again.isVisible() && await again.isEnabled() }
      if (result.before.secondActionAvailable) {
        await again.click()
        await page.evaluate(() => new Promise(resolve => requestAnimationFrame(resolve)))
        result.secondDialog = await box(page).isVisible()
        if (result.secondDialog) await confirm(page)
      }
    } else {
      await page.locator('.el-pager .number').filter({ hasText: /^2$/ }).click()
      await card(page, 'Alpha 14')
      const second = s.requests.filter(call => call.key === 'GET /api/knowledge/page').at(-1)
      assert.equal(second.params.page, '2')
      assert.equal(second.snapshot.data.total, 13)
      assert.deepEqual(second.snapshot.data.list.map(row => row.id), [14])
      result.before = { activePage: await activePage(), rows: await titles(), total: second.snapshot.data.total }
      assert.deepEqual(result.before.rows, ['Alpha 14'])
      assert.equal(result.before.activePage, '2')
    }
    const since = s.requests.length
    const finished = page.waitForEvent('requestfinished', { predicate: request => request === gate.request })
    gate.resolve()
    await finished
    await settled(page)
    result.after = {
      activePage: await activePage(), rows: await titles(), deletes: deleteCalls(s),
      pageReads: s.requests.slice(since).filter(call => call.key === 'GET /api/knowledge/page').map(call => call.params.page), messages: await messages(page),
    }
    console.log('PENDING_DELETE ' + JSON.stringify(result))
    assert.deepEqual(s.unknown, []); assert.deepEqual(s.external, []); assert.deepEqual(s.errors, [])
    if (name === 'duplicate') {
      assert.equal(result.after.deletes.length, 1, 'confirming the same row while its receipt is held sent a second DELETE')
    } else {
      assert.equal(result.after.activePage, '2', 'late DELETE moved the user off an already confirmed valid second page')
      assert.deepEqual(result.after.rows, ['Alpha 14'])
    }
    console.log('PASS List pending DELETE ' + name)
    return result
  } finally {
    s.closing = true; s.held.forEach(plan => plan.resolve())
    await context.close()
    result.contextClosed = true
    await fs.writeFile(path.join(out, 'pending-delete-' + name + '.json'), JSON.stringify(result, null, 2))
  }
}
async function checkDelete(browser) {
  const context = await browser.newContext({ serviceWorkers: 'block', reducedMotion: 'reduce' })
  const s = await fixture(context), page = await context.newPage()
  page.setDefaultTimeout(10000)
  observe(page, s)
  const result = { checks: [], contextClosed: false }
  try {
    await page.goto(base + '/graph')
    await page.locator('.graph-header').waitFor()
    await menu(page, '知识库')
    await card(page, 'Alpha 01')
    await clickDelete(page, 'Alpha 01')
    await box(page).waitFor()
    await page.goBack()
    await page.waitForURL(base + '/graph')
    await page.locator('.graph-header').waitFor()
    assert.equal(await page.locator('.knowledge-list').count(), 0)
    if (await box(page).isVisible()) await confirm(page)
    await settled(page)
    console.log('DEPARTED_CONFIRM ' + JSON.stringify({ path: new URL(page.url()).pathname, calls: deleteCalls(s), targetPresent: s.records.some(row => row.id === 1) }))
    assert.equal(deleteCalls(s).length, 0, 'departed List confirmation sent a stale DELETE')
    assert.ok(s.records.some(row => row.id === 1))
    assert.deepEqual(await messages(page), [])
    result.checks.push('browser Back invalidates the pending List confirmation before DELETE')

    await menu(page, '知识库')
    await card(page, 'Alpha 01')
    for (const dismiss of ['cancel', 'escape', 'close']) {
      await clickDelete(page, 'Alpha 01')
      if (dismiss === 'cancel') await box(page).getByRole('button', { name: /^(取消|Cancel)$/ }).click()
      else if (dismiss === 'escape') await page.keyboard.press('Escape')
      else await box(page).locator('.el-message-box__headerbtn').click()
      await box(page).waitFor({ state: 'hidden' })
      await settled(page)
      assert.equal(deleteCalls(s).length, 0)
      assert.deepEqual(s.errors, [])
    }
    assert.deepEqual(await messages(page), [])
    result.checks.push('Cancel, Escape and close settle without an unhandled rejection or DELETE')

    const otherTab = await context.newPage()
    await otherTab.goto(base + '/fixture-identity-tab')
    const switchTo = suffix => otherTab.evaluate(suffix => localStorage.setItem('akb_token', 'list-synthetic-' + suffix), suffix)
    const beforeB = s.requests.length
    await switchTo('B')
    await card(page, 'Beta 91')
    await settled(page)
    assert.equal(await page.locator('.card-title').filter({ hasText: /^Alpha 01$/ }).count(), 0)
    assert.equal(await box(page).count(), 0)
    assert.equal(deleteCalls(s).length, 0)
    const sinceB = s.requests.slice(beforeB), readsForB = sinceB.filter(call => call.key.startsWith('GET /api/knowledge/'))
    assert.ok(sinceB.every(call => call.authorization === 'Bearer list-synthetic-B'), 'no A request after the other tab switched to B')
    assert.deepEqual(readsForB.map(call => call.key).sort(), ['GET /api/knowledge/categories', 'GET /api/knowledge/page'])
    assert.equal(readsForB.find(call => call.key === 'GET /api/knowledge/page').params.page, '1')
    result.checks.push('another tab switching to B replaces visible A rows with B page one and categories, without opening a deletion')
    await switchTo('A')
    await card(page, 'Alpha 01')
    await settled(page)
    await menu(page, '知识图谱')
    await menu(page, '知识库')
    await card(page, 'Alpha 01')
    await clickDelete(page, 'Alpha 01')
    await box(page).waitFor()
    await switchTo('B')
    await box(page).waitFor({ state: 'hidden' })
    await card(page, 'Beta 91')
    await settled(page)
    assert.equal(await box(page).count(), 0)
    assert.equal(deleteCalls(s).length, 0)
    assert.ok(s.records.some(row => row.id === 1))
    result.checks.push('switching identities with confirmation open closes the stale dialog and cannot send a DELETE under either identity')
    await switchTo('A')
    await card(page, 'Alpha 01')
    await settled(page)
    await otherTab.close()

    await menu(page, '知识图谱')
    await menu(page, '知识库')
    await card(page, 'Alpha 01')
    const held = s.hold('DELETE /api/knowledge/1')
    await clickDelete(page, 'Alpha 01')
    await confirm(page)
    await until(() => held.request, 'accepted A DELETE')
    assert.equal(deleteCalls(s).length, 1)
    assert.equal(held.request.headers().authorization, 'Bearer list-synthetic-A')
    assert.equal(s.records.some(row => row.id === 1), false)
    await menu(page, '知识图谱')
    await page.locator('.graph-header').waitFor()
    const since = s.requests.length, previousMessages = await messages(page)
    const finished = page.waitForEvent('requestfinished', { predicate: request => request === held.request })
    held.resolve()
    await finished
    await settled(page)
    assert.deepEqual(await messages(page), previousMessages)
    assert.equal(s.requests.slice(since).filter(call => ['GET /api/knowledge/page', 'GET /api/knowledge/categories'].includes(call.key)).length, 0)
    assert.equal(deleteCalls(s).length, 1)
    result.checks.push('legitimate DELETE commits once, but its late success produces no departed-page toast or list/category reads')

    s.records = Array.from({ length: 13 }, (_, i) => entry(i + 1, 'Alpha ' + String(i + 1).padStart(2, '0')))
    await menu(page, '知识库')
    await card(page, 'Alpha 01')
    await page.locator('.el-pager .number').filter({ hasText: /^2$/ }).click()
    await card(page, 'Alpha 13')
    s.failDeleteOnce = true
    await clickDelete(page, 'Alpha 13')
    await confirm(page)
    await page.locator('.el-message').filter({ hasText: 'Synthetic delete failed' }).waitFor()
    await card(page, 'Alpha 13')
    assert.ok(s.records.some(row => row.id === 13))
    assert.equal(deleteCalls(s).length, 2)
    const retry = s.requests.length
    await clickDelete(page, 'Alpha 13')
    await confirm(page)
    await card(page, 'Alpha 01')
    await settled(page)
    assert.deepEqual(s.requests.slice(retry).map(call => call.key).sort(), ['DELETE /api/knowledge/13', 'GET /api/knowledge/categories', 'GET /api/knowledge/page'])
    assert.equal(s.requests.slice(retry).find(call => call.key === 'GET /api/knowledge/page').params.page, '1')
    assert.equal(s.records.length, 12)
    assert.equal(s.records.some(row => row.id === 13), false)
    assert.equal((await messages(page)).filter(message => message.text === '已删除').length, 1)
    result.checks.push('failed current delete retains the row; an explicit retry removes page two’s sole row and refreshes page one and categories once')
    assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, [])
    console.log('PASS List delete controls: ' + result.checks.length + ' groups')
    return result
  } finally {
    s.closing = true
    s.held.forEach(plan => plan.resolve())
    result.calls = deleteCalls(s)
    result.errors = s.errors
    result.messages = await messages(page).catch(() => [])
    await context.close()
    result.contextClosed = true
    await fs.writeFile(path.join(out, 'delete-controls.json'), JSON.stringify(result, null, 2))
  }
}
async function scenario(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' }), s = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [], contextClosed: false }
  observe(page, s)
  const initialCategories = s.hold('GET /api/knowledge/categories', { expectAbort: true })
  try {
    await page.goto(`${base}/knowledge`); await card(page, 'Alpha 01'); await until(() => initialCategories.request, 'initial categories held')
    await cancelled(page, initialCategories, () => create(page))
    assert.deepEqual(initialCategories.snapshot.data, ['Existing']); initialCategories.resolve(); await page.waitForLoadState('networkidle')
    await chooseCategory(page, 'New category'); await card(page, 'Created now')
    assert.equal(s.posts.length, 1); assert.equal(s.posts[0].content, '  raw create body\n精确文本  ')
    result.checks.push('real create replaces held initial category snapshot; new category remains selectable with one immutable user POST')
    await page.screenshot({ path: path.join(out, `${device}-category-retained.png`), fullPage: true })

    await chooseCategory(page, 'Existing'); await search(page).fill(' Alpha '); await card(page, 'Alpha 01')
    await page.locator('.el-pager .number').filter({ hasText: /^2$/ }).click(); await card(page, 'Alpha 13')
    const latest = s.requests.filter(call => call.key === 'GET /api/knowledge/page').at(-1)
    assert.deepEqual(latest.params, { page: '2', size: '12', keyword: 'Alpha', category: 'Existing' })
    result.checks.push('real category/search use trimmed filters and reset to page one; real pager loads page two')

    const old = s.hold('GET /api/knowledge/page', { keyword: 'slow', expectAbort: true, wire: { code: 500, message: 'Old superseded search error' } })
    await search(page).fill('slow'); await until(() => old.request, 'old search started'); const before = await messages(page)
    await cancelled(page, old, () => search(page).fill('Alpha')); await card(page, 'Alpha 01'); old.resolve(); await page.waitForLoadState('networkidle')
    assert.deepEqual(await messages(page), before)
    result.checks.push('typing supersedes the exact old search Request; planned late 500 cannot toast over current results')

    s.records.push(entry(200, 'fail recovery'))
    const currentFailure = s.hold('GET /api/knowledge/page', { keyword: 'fail', wire: { code: 500, message: 'Current list failure' } })
    await search(page).fill('fail'); await until(() => currentFailure.request, 'current failure request'); currentFailure.resolve()
    await page.locator('.el-message').filter({ hasText: 'Current list failure' }).waitFor()
    await page.locator('.knowledge-list .empty').getByRole('button', { name: '重试', exact: true }).click(); await card(page, 'fail recovery')
    assert.equal(s.posts.length, 1)
    result.checks.push('current failure is visible and real retry restores results using GET without repeating create')

    const leave = s.hold('GET /api/knowledge/page', { keyword: 'leaving', expectAbort: true, wire: { code: 500, message: 'Old departed page error' } })
    await search(page).fill('leaving'); await until(() => leave.request, 'departure request'); const beforeLeave = await messages(page)
    await cancelled(page, leave, () => menu(page, '知识图谱')); await page.waitForURL(`${base}/graph`)
    leave.resolve(); await page.waitForLoadState('networkidle'); assert.deepEqual(await messages(page), beforeLeave)
    result.checks.push('real menu departure cancels the exact List GET before graph entry; no stale page error')
    await page.screenshot({ path: path.join(out, `${device}-left-list.png`), fullPage: true })

    await menu(page, '知识库'); await card(page, 'Alpha 01')
    const logout = s.hold('GET /api/knowledge/page', { keyword: 'logout', expectAbort: true, wire: { code: 401, message: 'Old logged-out page 401' } })
    await search(page).fill('logout'); await until(() => logout.request, 'logout request')
    const n = s.requests.length, errorsBefore = (await messages(page)).filter(m => m.error)
    await cancelled(page, logout, async () => { await page.getByRole('button', { name: '账户菜单', exact: true }).click(); await page.getByRole('menuitem', { name: '退出登录', exact: true }).click() })
    await page.waitForURL(`${base}/login`); logout.resolve(); await page.waitForLoadState('networkidle')
    assert.equal(s.requests.length, n); assert.deepEqual(s.requests.filter(call => !call.authorization), [])
    assert.deepEqual((await messages(page)).filter(m => m.error), errorsBefore); assert.equal(s.posts.length, 1)
    result.checks.push('real logout aborts owned page GET without anonymous follow-up, late auth error, or extra POST')

    assert.equal(s.aborts.length, 4); assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, [])
    return Object.assign(result, { requests: s.requests, posts: s.posts, aborts: s.aborts, messages: await messages(page), menuDiagnostics: page.__listMenuDiagnostics, errors: s.errors, external: s.external, unknown: s.unknown })
  } catch (error) { await page.screenshot({ path: path.join(out, `${device}-failure.png`), fullPage: true }).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: s.requests, posts: s.posts, aborts: s.aborts, messages: await messages(page).catch(() => []), errors: s.errors, external: s.external, unknown: s.unknown } }) }
  finally { s.closing = true; s.held.forEach(p => p.resolve()); await context.close(); result.contextClosed = true }
}
async function exportScenario(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block', acceptDownloads: true })
  const s = await fixture(context), page = await context.newPage(), downloads = [], downloadJobs = []
  const result = { name: 'export-' + device, viewport, checks: [], contextClosed: false }
  page.setDefaultTimeout(12000); observe(page, s)
  const clickExport = () => page.locator('.page-header').getByRole('button', { name: '导出', exact: true }).click()
  const jsonReply = code => ({ status: 200, contentType: 'application/json;charset=UTF-8', body: JSON.stringify({ code, message: `Synthetic export ${code}`, data: null }) })
  page.on('download', download => {
    const index = downloadJobs.length + 1
    downloadJobs.push((async () => {
      const filename = path.join(out, `${device}-export-${index}.md`)
      await download.saveAs(filename)
      const body = await fs.readFile(filename)
      downloads.push({ filename, suggested: download.suggestedFilename(), bytes: body.length, sha256: crypto.createHash('sha256').update(body).digest('hex') })
    })().catch(error => { s.errors.push('Download: ' + error.message) }))
  })
  try {
    await page.goto(base + '/knowledge'); await card(page, 'Alpha 01'); await settled(page)
    for (const code of [500, 503]) {
      s.exportReply = jsonReply(code); const before = await messages(page)
      await clickExport(); await settled(page); await Promise.all(downloadJobs)
      assert.equal(downloadJobs.length, 0, `JSON ${code} must not become a download`)
      assert.deepEqual((await messages(page)).slice(before.length), [{ text: `Synthetic export ${code}`, error: true }])
      result.checks.push(`current HTTP200 JSON ${code}: exactly one error, no download`)
    }
    await page.screenshot({ path: path.join(out, `${device}-export-error.png`), fullPage: true })
    const bodies = [
      '# 我的合成笔记 α\r\n\r\n```json\n{"code":500,"message":"这是笔记正文 🔖","data":null}\n```\r\n末行有两个空格  \n',
      '{"code":500,"message":"JSON-looking Markdown 正文","data":null}\r\n  ',
      '',
    ]
    for (const body of bodies) {
      s.exportReply = { status: 200, contentType: 'text/markdown;charset=UTF-8', body }
      const before = await messages(page), count = downloads.length
      const event = page.waitForEvent('download').then(download => ({ download }), error => ({ error }))
      await clickExport(); const completed = await event; if (completed.error) throw completed.error
      await Promise.all(downloadJobs); await settled(page)
      assert.equal(downloads.length, count + 1); assert.match(downloads.at(-1).suggested, /^knowledge-export-\d{4}-\d{2}-\d{2}\.md$/)
      assert.deepEqual(await fs.readFile(downloads.at(-1).filename), Buffer.from(body, 'utf8'))
      assert.deepEqual(await messages(page), before)
    }
    result.checks.push('three real downloads preserve UTF-8/JSON fence/JSON-looking Markdown/CRLF/trailing spaces/empty bytes')

    s.exportReply = { status: 200, contentType: 'text/markdown', body: 'Departed page private export' }
    const leaving = s.hold('GET /api/knowledge/export', { expectAbort: true })
    await clickExport(); await until(() => leaving.request, 'export before real menu departure'); const beforeLeave = await messages(page)
    await cancelled(page, leaving, () => menu(page, '知识图谱')); await page.waitForURL(base + '/graph')
    leaving.resolve(); await settled(page); await Promise.all(downloadJobs)
    assert.equal(downloads.length, 3); assert.deepEqual(await messages(page), beforeLeave)
    result.checks.push('same-auth real menu departure aborts exact export Request; planned old Markdown cannot download')

    await menu(page, '知识库'); await card(page, 'Alpha 01'); await settled(page)
    s.exportReply = jsonReply(401); s.exportLogin = true
    const old = s.hold('GET /api/knowledge/export', { expectAbort: true })
    await clickExport(); await until(() => old.request, 'old account export'); const beforeLogoutErrors = (await messages(page)).filter(message => message.error)
    await cancelled(page, old, async () => {
      await page.getByRole('button', { name: '账户菜单', exact: true }).click()
      await page.getByRole('menuitem', { name: '退出登录', exact: true }).click()
    })
    await page.waitForURL(base + '/login')
    await page.locator('input').nth(0).fill('export-B'); await page.locator('input').nth(1).fill('synthetic-password')
    await page.getByRole('button', { name: /^登\s*录$/ }).click()
    await page.waitForURL(base + '/knowledge'); await card(page, 'Beta 91')
    old.resolve(); await settled(page); await Promise.all(downloadJobs)
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), 'list-synthetic-B')
    assert.equal(downloads.length, 3); assert.deepEqual((await messages(page)).filter(message => message.error), beforeLogoutErrors)
    assert.ok(s.requests.filter(call => call.key === 'GET /api/knowledge/export').every(call => call.authorization))
    result.checks.push('real logout/login B aborts exact A export; planned old 401 cannot log B out, toast, or download')

    const currentBefore = (await messages(page)).filter(message => message.error)
    await clickExport(); await page.waitForURL(base + '/login'); await settled(page); await Promise.all(downloadJobs)
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), null); assert.equal(downloads.length, 3)
    assert.deepEqual((await messages(page)).filter(message => message.error).slice(currentBefore.length), [{ text: 'Synthetic export 401', error: true }])
    result.checks.push('current JSON 401 keeps normal login transition and exactly one error without downloading')
    await page.screenshot({ path: path.join(out, `${device}-export-current401.png`), fullPage: true })
    assert.equal(s.aborts.length, 2); assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, [])
    console.log(`PASS ${device} export: ${result.checks.length} groups, ${downloads.length} byte-exact downloads`)
    return result
  } catch (error) {
    await page.screenshot({ path: path.join(out, `${device}-export-failure.png`), fullPage: true }).catch(() => {})
    result.failure = error.stack; throw error
  } finally {
    s.closing = true; s.held.forEach(plan => plan.resolve()); await Promise.all(downloadJobs)
    Object.assign(result, { downloads, requests: s.requests, messages: await messages(page).catch(() => []), aborts: s.aborts, errors: s.errors, external: s.external, unknown: s.unknown })
    await context.close(); result.contextClosed = true
    await fs.writeFile(path.join(out, `${device}-export.json`), JSON.stringify(result, null, 2))
  }
}
async function warm(browser) {
  const context = await browser.newContext({ serviceWorkers: 'block' }), s = await fixture(context), page = await context.newPage(), proof = { purpose: 'independent server module compilation, not measured user-session warming', contextClosed: false }
  observe(page, s)
  try {
    await page.goto(`${base}/knowledge`); await card(page, 'Alpha 01'); await chooseCategory(page, 'Existing')
    await page.locator('.page-header').getByRole('button', { name: '新建知识', exact: true }).click(); await page.locator('.el-dialog:visible').getByRole('button', { name: '取消', exact: true }).click()
    // Full navigation commits this disposable compiler URL before first-use CSS optimization can reload it.
    await page.waitForLoadState('networkidle'); await page.goto(`${base}/graph`); await page.locator('.graph-header').waitFor(); await page.waitForLoadState('networkidle')
    await page.evaluate(() => document.querySelector('script[src*="/@vite/client"]') ? Promise.all([import('/src/views/auth/Login.vue'), import('/src/views/auth/Register.vue')]) : null)
    await page.waitForLoadState('networkidle')
    assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, [])
  } finally { s.closing = true; await context.close(); Object.assign(proof, { contextClosed: true, requests: s.requests, errors: s.errors, external: s.external, unknown: s.unknown }); await fs.writeFile(path.join(out, 'server-warmup.json'), JSON.stringify(proof, null, 2)) }
  return proof
}
async function main() {
  await fs.mkdir(out, { recursive: true }); const sources = {}
  for (const file of ['frontend/src/views/knowledge/List.vue', 'frontend/src/api/modules/knowledge.ts', 'frontend/src/api/request.ts', 'frontend/src/utils/auth.ts', 'scripts/verify-knowledge-list-lifecycle.cjs']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []; let serverWarmup
  try {
    serverWarmup = await warm(browser)
    const names = ['duplicate', 'current-page']
    const only = process.argv[2]
    if (only) assert.ok(only === 'export' || names.includes(only), 'Unknown List scenario')
    for (const name of only === 'export' ? [] : only ? [only] : names) results.push(await pendingDelete(browser, name))
    if (!only || only === 'export') {
      for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) results.push(await exportScenario(browser, device, viewport))
    }
    if (!only) {
      results.push(await checkDelete(browser))
      for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) {
        results.push(await scenario(browser, device, viewport)); console.log(`PASS ${device} six List read lifecycle groups`)
      }
    }
  }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, serverWarmup, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
