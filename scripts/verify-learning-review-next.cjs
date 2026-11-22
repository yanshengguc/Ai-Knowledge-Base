#!/usr/bin/env node
// Real Vue page with controlled HTTP fixtures. All /api requests are intercepted.
const assert = require('node:assert/strict')
const { chromium } = require('playwright')
const baseUrl = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5174'
assert.match(baseUrl, /^http:\/\/127\.0\.0\.1:\d+$/)
const ok = data => ({ code: 200, message: 'success', data })
const deferred = () => {
  let release
  const promise = new Promise(resolve => { release = resolve })
  return { promise, release }
}

async function fixture(browser, { recordPatch = () => ({}), prepareAnswer = true, cryptoMode = 'native', failEditorStatus = false, selectFirst = true, beforeOpen } = {}) {
  const context = await browser.newContext({ serviceWorkers: 'block' })
  const state = { due: [501, 502], attempts: new Map(), reads: [], completed: [], unexpected: [], failSave: false, failList: false, waitList: null,
    statusReads: 0, failEditorStatus, editorAvailable: true, waitEditorStatus: null }
  const replies = new Map()
  state.hold = (key, body, status = 200) => {
    const held = { gate: deferred(), body, status }
    replies.set(key, held)
    return held
  }
  beforeOpen?.(state)
  const item = id => ({ recordId: id, knowledgeId: 1, fileId: 101, fileName: '学习资料.md', title: `章节${id}`,
    question: `练习题${id}`, lastAnsweredAt: '2026-10-06T08:00:00', dueAt: '2026-10-07T08:00:00' })
  const record = id => ({ id, userId: 1, fileId: 101, nodeId: id, title: `章节${id}`, question: `练习题${id}`,
    answer: `旧答案${id}`, referenceRevealed: true, referenceAnswer: `解释${id}`, answeredAfterReveal: false,
    answeredAt: '2026-10-06T08:00:00', createdAt: '2026-10-06T07:00:00', sourceState: 'current', criteriaState: 'legacy', criteria: null,
    sources: [{ fileId: 101, chunkId: id, chunkIndex: 0, fileName: '学习资料.md', content: `原文${id}`, hash: 'fixture' }], ...recordPatch(id) })
  await context.addInitScript(() => {
    localStorage.setItem('akb_token', 'review-next-fixture')
    localStorage.setItem('akb_lang', 'zh')
  })
  if (cryptoMode !== 'native') await context.addInitScript(mode => {
    Object.defineProperty(crypto, 'randomUUID', { value: undefined })
    if (mode === 'unavailable') Object.defineProperty(crypto, 'getRandomValues', { value: undefined })
  }, cryptoMode)
  await context.routeWebSocket('**/*', socket => {
    if (new URL(socket.url()).origin !== baseUrl.replace('http:', 'ws:')) state.unexpected.push(socket.url())
  })
  await context.route('**/*', async route => {
    const url = new URL(route.request().url())
    const endpoint = url.pathname
    const method = route.request().method()
    if (url.origin !== baseUrl || (!endpoint.startsWith('/api/') && method !== 'GET')) {
      state.unexpected.push(method + ' ' + url.href)
      return route.abort()
    }
    if (!endpoint.startsWith('/api/')) return route.continue()
    const key = method + ' ' + endpoint
    const match = endpoint.match(/^\/api\/learning\/records\/(501|502)(\/attempts)?$/)
    let response
    if (key === 'GET /api/user/me') response = ok({ id: 1, username: 'fixture', admin: false })
    else if (key === 'GET /api/graph') response = ok({ nodes: [], edges: [] })
    else if (key === 'GET /api/learning/records/attempts/status') {
      state.statusReads += 1
      // The first status request belongs to the review page; later ones belong to its editor.
      if (state.statusReads === 1) response = ok(true)
      else {
        const wait = state.waitEditorStatus
        state.waitEditorStatus = null
        if (wait) await wait.promise
        response = state.failEditorStatus ? { code: 503, message: 'fixture editor status failure', data: null } : ok(state.editorAvailable)
      }
    }
    else if (key === 'GET /api/learning/feedback/status') response = ok(false)
    else if (key === 'GET /api/learning/feedback/history/status') response = ok({ enabled: false, available: false })
    else if (key === 'GET /api/learning/review') {
      const wait = state.waitList
      state.waitList = null
      if (wait) await wait.promise
      response = state.failList ? { code: 503, message: 'fixture list failure', data: null } : ok(state.due.map(item))
    } else if (key === 'POST /api/learning/records/502/reveal') {
      response = ok({ ...record(502), referenceRevealed: true })
    } else if (match && (method === 'GET' || (match[2] && method === 'POST'))) {
      const id = Number(match[1])
      if (!match[2]) { state.reads.push(id); response = ok(record(id)) }
      else if (route.request().method() === 'GET') response = ok(state.attempts.get(id) || [])
      else {
        if (state.failSave) response = { code: 503, message: 'fixture save failure', data: null }
        else {
          const body = route.request().postDataJSON()
          const attempt = { id: id + 1000, recordId: id, ...body, answeredAfterReveal: true, answeredAt: '2026-10-08T10:00:00' }
          state.attempts.set(id, [attempt])
          state.due = state.due.filter(value => value !== id)
          response = ok(attempt)
        }
      }
    } else {
      state.unexpected.push(key)
      response = { code: 503, message: 'unexpected fixture request', data: null }
    }
    const held = replies.get(key)
    const body = JSON.stringify(held?.body ?? response)
    if (held) { replies.delete(key); held.request = route.request(); await held.gate.promise }
    try {
      await route.fulfill({ status: held?.status ?? 200, contentType: 'application/json', body })
      state.completed.push({ key, code: JSON.parse(body).code })
    }
    catch (error) {
      if (!held || held.request.failure()?.errorText !== 'net::ERR_ABORTED') throw error
    }
  })
  const page = await context.newPage()
  page.setDefaultTimeout(4000)
  await page.goto(`${baseUrl}/review`)
  if (!selectFirst) { await page.locator('.review-page').waitFor(); return { context, page, state } }
  try { await page.locator('.review-list-item').first().click() }
  catch (error) {
    console.error('Fixture page:', (await page.locator('body').innerText()).slice(0, 1800), 'Unexpected:', state.unexpected)
    throw error
  }
  if (prepareAnswer) {
    await page.getByRole('button', { name: '再答一次', exact: true }).click()
    await page.getByRole('textbox', { name: '我的再次回答', exact: true }).fill('自己的复述')
  }
  return { context, page, state }
}

async function save(page) { await page.getByRole('button', { name: '保存再次回答', exact: true }).click() }
async function waitFor(check) {
  for (let i = 0; i < 80; i++) {
    if (await check()) return
    await new Promise(resolve => setTimeout(resolve, 50))
  }
  throw new Error('Expected browser state did not arrive')
}

async function checkReadError(browser, code, depart, { httpStatus = 200, child = false } = {}) {
  const { context, page, state } = await fixture(browser, { prepareAnswer: false })
  const message = `synthetic review ${child ? 'child attempts ' : ''}${depart ? 'departed' : 'current'} ${code}`
  const endpoint = child ? '/api/learning/records/501/attempts' : '/api/learning/review'
  let held
  try {
    await page.locator('.review-question').waitFor()
    if (child) {
      await page.locator('.answer-attempts').getByRole('button', { name: '刷新再次回答', exact: true }).waitFor()
      await waitFor(() => state.completed.some(r => r.key === 'GET ' + endpoint))
      assert.deepEqual(state.completed.filter(r => r.key.startsWith('GET /api/learning/')).map(r => [r.key, r.code]), [
        ['GET /api/learning/records/attempts/status', 200], ['GET /api/learning/review', 200],
        ['GET /api/learning/records/501', 200], ['GET /api/learning/records/attempts/status', 200],
        ['GET /api/learning/records/501/attempts', 200],
      ])
    }
    // Track only this document and this XHR, including cancellation before any body arrives.
    await page.evaluate(endpoint => {
      const trace = window.reviewTrace = { messages: [], xhr: null }
      const seen = new WeakSet()
      new MutationObserver(() => document.querySelectorAll('.el-message').forEach(node => {
        if (!seen.has(node)) { seen.add(node); trace.messages.push(node.textContent.trim()) }
      })).observe(document, { subtree: true, childList: true })
      const open = XMLHttpRequest.prototype.open
      XMLHttpRequest.prototype.open = function (method, url, ...rest) {
        open.call(this, method, url, ...rest)
        if (method.toUpperCase() === 'GET' && new URL(url, location.href).pathname === endpoint) {
          this.addEventListener('loadend', () => {
            const reply = { status: this.status, body: this.responseText }
            requestAnimationFrame(() => { trace.xhr = reply })
          }, { once: true })
        }
      }
    }, endpoint)
    held = state.hold('GET ' + endpoint, { code, message, data: null }, httpStatus)
    await page.getByRole('button', { name: child ? '刷新再次回答' : '刷新到期题目', exact: true }).click()
    await waitFor(() => !!held.request)
    assert.equal(held.request.headers().authorization, 'Bearer review-next-fixture')
    if (depart) {
      const graphReply = page.waitForResponse(r => r.url() === baseUrl + '/api/graph' && r.request().method() === 'GET')
      await page.locator('.aside').getByRole('menuitem', { name: '知识图谱', exact: true }).click()
      await page.waitForURL(baseUrl + '/graph')
      assert.deepEqual(await (await graphReply).json(), ok({ nodes: [], edges: [] }))
      await page.locator('.graph-empty').getByText('还没有知识条目,先去知识库创建一个吧', { exact: true }).waitFor()
      assert.equal(await page.locator('.review-page').count(), 0)
      if (child) assert.equal(await page.locator('.answer-attempts').count(), 0)
    }
    const before = await page.evaluate(() => ({ path: location.pathname, messages: [...window.reviewTrace.messages], token: localStorage.getItem('akb_token') }))
    assert.equal(before.path, depart ? '/graph' : '/review')
    assert.equal(before.token, 'review-next-fixture')
    assert.deepEqual(before.messages, [])
    held.gate.release()
    await page.waitForFunction(() => window.reviewTrace?.xhr)
    // Login may load a route chunk. Wait for the SPA navigation before reading the final URL.
    if (code === 401 && !await page.evaluate(() => localStorage.getItem('akb_token'))) await page.waitForURL(baseUrl + '/login')
    await page.waitForLoadState('networkidle')
    const after = await page.evaluate(() => ({ path: location.pathname, ...window.reviewTrace, token: localStorage.getItem('akb_token') }))
    const failure = held.request.failure()?.errorText || null
    console.log('REVIEW_READ_RECEIPT ' + JSON.stringify({ code, depart, endpoint, before, after, failure, unexpected: state.unexpected }))
    assert.deepEqual(state.unexpected, [])
    if (depart) {
      assert.equal(after.messages.includes(message), false, 'departed read error appeared on the new page: ' + endpoint)
      assert.equal(after.path, '/graph')
      assert.equal(after.token, before.token)
      assert.equal(failure, 'net::ERR_ABORTED', 'leaving Review must cancel the pending GET: ' + endpoint)
    } else {
      assert.equal(failure, null)
      assert.equal(JSON.parse(after.xhr.body).code, code)
      assert.ok(after.messages.includes(httpStatus === 401 ? '登录已过期,请重新登录' : message))
      if (code === 401) { assert.equal(after.path, '/login'); assert.equal(after.token, null) }
      else {
        await page.locator('.review-page [role=alert]').filter({ hasText: message }).waitFor()
        assert.equal(after.path, '/review')
        assert.equal(after.token, before.token)
      }
    }
  } finally { held?.gate.release(); await context.close() }
}

async function releaseReply(held) {
  held.gate.release()
  const response = await held.request.response()
  if (response) await response.finished()
  return held.request.failure()?.errorText ?? null
}

async function checkStatusDeparture(browser) {
  let pending
  const { context, page, state } = await fixture(browser, { selectFirst: false, beforeOpen(state) {
    pending = state.hold('GET /api/learning/records/attempts/status', { code: 401, message: 'old status', data: null })
  } })
  try {
    await waitFor(() => !!pending.request)
    await page.locator('.aside').getByRole('menuitem', { name: '知识图谱', exact: true }).click()
    await page.locator('.graph-empty').waitFor()
    assert.equal(await releaseReply(pending), 'net::ERR_ABORTED', 'departed Review must cancel its pending status GET')
    assert.equal(new URL(page.url()).pathname, '/graph')
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), 'review-next-fixture')
    assert.deepEqual(state.unexpected, [])
  } finally { pending.gate.release(); await context.close() }
}

async function checkDetailReplacement(browser) {
  const { context, page, state } = await fixture(browser, { prepareAnswer: false, recordPatch: () => ({ referenceRevealed: false }) })
  const pending = []
  const hold = (key, body) => { const reply = state.hold(key, body); pending.push(reply); return reply }
  const choose = id => page.locator('.review-list-item').filter({ hasText: '章节' + id }).click()
  try {
    await page.locator('.review-question').waitFor()
    const list = hold('GET /api/learning/review')
    await page.getByRole('button', { name: '刷新到期题目', exact: true }).click()
    await waitFor(() => !!list.request)
    const first = hold('GET /api/learning/records/501', { code: 503, message: 'obsolete first detail', data: null })
    const second = hold('GET /api/learning/records/502')
    await choose(501); await waitFor(() => !!first.request)
    await choose(502); await waitFor(() => !!second.request)
    assert.equal(await releaseReply(first), 'net::ERR_ABORTED', 'changing the selected record must abort its previous detail GET')
    assert.equal(await releaseReply(list), null, 'changing records must leave the queue GET alive')
    await page.locator('.review-detail').getByText('正在加载题目…', { exact: true }).waitFor()
    assert.equal(await page.locator('.review-detail [role=alert]').count(), 0)
    assert.equal(await releaseReply(second), null)
    await page.locator('.review-question').filter({ hasText: '练习题502' }).waitFor()
    // Revealing an explanation persists a fact. The accepted POST must outlive a record switch.
    const reveal = hold('POST /api/learning/records/502/reveal')
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    await waitFor(() => !!reveal.request)
    await choose(501); await page.locator('.review-question').filter({ hasText: '练习题501' }).waitFor()
    assert.equal(await releaseReply(reveal), null)
    assert.equal(await page.locator('.review-explanation').count(), 0)
    assert.deepEqual(state.unexpected, [])
  } finally { pending.forEach(reply => reply.gate.release()); await context.close() }
}

async function checkAuthReset(browser) {
  const { context, page, state } = await fixture(browser, { prepareAnswer: false })
  const list = state.hold('GET /api/learning/review', { code: 401, message: 'old session queue', data: null })
  try {
    await page.locator('.review-question').waitFor()
    await page.getByRole('button', { name: '刷新到期题目', exact: true }).click()
    await waitFor(() => !!list.request)
    const tab = await context.newPage()
    await tab.goto(baseUrl + '/fixture-account-tab')
    const reloaded = page.waitForRequest(req => req.url() === baseUrl + '/api/learning/review' && req.headers().authorization === 'Bearer review-next-fixture-B')
    await tab.evaluate(() => localStorage.setItem('akb_token', 'review-next-fixture-B'))
    await reloaded
    assert.equal(await releaseReply(list), 'net::ERR_ABORTED', 'resetting the page session must cancel its old queue')
    await page.locator('.review-list-item').first().waitFor()
    assert.equal(await page.locator('.review-question').count(), 0)
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), 'review-next-fixture-B')
    assert.deepEqual(state.unexpected, [])
  } finally { list.gate.release(); await context.close() }
}

async function checkStorageClear(browser, restore) {
  const { context, page, state } = await fixture(browser, { prepareAnswer: false })
  const message = 'superseded queue after storage clear'
  const list = state.hold('GET /api/learning/review', { code: 401, message, data: null })
  try {
    await page.locator('.review-question').filter({ hasText: '练习题501' }).waitFor()
    await page.getByRole('button', { name: '刷新到期题目', exact: true }).click()
    await waitFor(() => !!list.request)
    assert.equal(list.request.headers().authorization, 'Bearer review-next-fixture')
    const tab = await context.newPage()
    await tab.route('**/storage-fixture', route => route.fulfill({ contentType: 'text/html', body: '<title>Storage fixture</title>' }))
    await tab.goto(baseUrl + '/storage-fixture')
    await page.evaluate(() => {
      window.storageKeys = []
      window.addEventListener('storage', event => {
        if (event.storageArea === localStorage) window.storageKeys.push(event.key)
      })
    })
    await tab.evaluate(restore => {
      localStorage.clear()
      if (restore) localStorage.setItem('akb_token', 'review-next-fixture')
    }, restore)
    await page.waitForFunction(restore => window.storageKeys.includes(null)
      && (!restore || window.storageKeys.includes('akb_token')), restore)
    const selected = await page.locator('.review-question').allTextContents()
    const failure = await releaseReply(list)
    await page.waitForLoadState('networkidle')
    const receipt = { restore, selected, failure, path: new URL(page.url()).pathname,
      token: await page.evaluate(() => localStorage.getItem('akb_token')),
      staleMessages: await page.locator('.el-message').filter({ hasText: message }).count() }
    console.log('STORAGE_CLEAR ' + JSON.stringify(receipt))
    assert.deepEqual(state.unexpected, [])
    return receipt
  } finally { list.gate.release(); await context.close() }
}

async function checkStorageBoundary(browser) {
  const receipts = []
  for (const restore of [false, true]) receipts.push(await checkStorageClear(browser, restore))
  for (const { restore, selected, failure, path, token, staleMessages } of receipts) {
    assert.equal(failure, 'net::ERR_ABORTED', 'clear must abort the old queue before its 401')
    assert.deepEqual(selected, [], 'old selection must be gone before the obsolete reply')
    assert.equal(path, '/review')
    assert.equal(token, restore ? 'review-next-fixture' : null)
    assert.equal(staleMessages, 0)
  }
}

async function checkUnrelatedStorage(browser) {
  const { context, page, state } = await fixture(browser, { prepareAnswer: false })
  try {
    await page.locator('.review-question').filter({ hasText: '练习题501' }).waitFor()
    await page.evaluate(() => {
      window.storageNoise = []
      window.addEventListener('storage', event => window.storageNoise.push(
        [event.storageArea === localStorage ? 'local' : 'session', event.key]))
      // A same-origin iframe shares sessionStorage with this tab and emits native storage events.
      const iframe = document.body.appendChild(document.createElement('iframe'))
      iframe.contentWindow.sessionStorage.setItem('akb_token', 'session-only')
      iframe.contentWindow.sessionStorage.clear()
      iframe.contentWindow.localStorage.setItem('unrelated-fixture-key', 'changed')
    })
    await page.waitForFunction(() => [['session', 'akb_token'], ['session', null], ['local', 'unrelated-fixture-key']]
      .every(([area, key]) => window.storageNoise.some(([a, k]) => a === area && k === key)))
    assert.deepEqual(await page.locator('.review-question').allTextContents(), ['练习题501'])
    assert.deepEqual(state.unexpected, [])
  } finally { await context.close() }
}

async function checkEditorReadAndSave(browser) {
  const { context, page, state } = await fixture(browser, { prepareAnswer: false, failEditorStatus: true })
  const pending = []
  const hold = (key, body) => { const reply = state.hold(key, body); pending.push(reply); return reply }
  const editor = page.locator('.answer-attempts')
  const choose = id => page.locator('.review-list-item').filter({ hasText: '章节' + id }).click()
  const refresh = editor.getByRole('button', { name: '刷新再次回答', exact: true })
  const answer = editor.getByRole('textbox', { name: '我的再次回答', exact: true })
  try {
    await editor.getByRole('alert').filter({ hasText: 'fixture editor status failure' }).waitFor()
    state.failEditorStatus = false
    const oldStatus = hold('GET /api/learning/records/attempts/status', { code: 401, message: 'obsolete editor status', data: null })
    await editor.getByRole('button', { name: '重试', exact: true }).click()
    await waitFor(() => !!oldStatus.request)
    await choose(502)
    await page.locator('.review-question').filter({ hasText: '练习题502' }).waitFor()
    await refresh.waitFor()
    assert.equal(await releaseReply(oldStatus), 'net::ERR_ABORTED', 'old editor status retry must not log out the new record')
    await editor.getByRole('button', { name: '再答一次', exact: true }).click()
    const raw = '  保存 502 的原始答案  '
    await answer.fill(raw)
    const post = hold('POST /api/learning/records/502/attempts')
    await save(page); await waitFor(() => !!post.request)
    const sent = post.request.postDataJSON()
    assert.equal(sent.answer, raw); assert.match(sent.requestId, /^[0-9a-f-]{36}$/i)
    await choose(501)
    await page.locator('.review-question').filter({ hasText: '练习题501' }).waitFor()
    await editor.getByRole('button', { name: '再答一次', exact: true }).click()
    await answer.fill('  新题当前草稿  ')
    const history = hold('GET /api/learning/records/501/attempts')
    await refresh.click(); await waitFor(() => !!history.request)
    assert.equal(await releaseReply(post), null, 'explicitly saved POST must finish after switching record')
    assert.equal(state.attempts.get(502)[0].requestId, sent.requestId)
    assert.equal(await refresh.isDisabled(), true, 'old acknowledgement cannot release the newer history GET')
    assert.equal(await releaseReply(history), null)
    await waitFor(() => refresh.isEnabled())
    assert.equal(await answer.inputValue(), '  新题当前草稿  ')
    assert.deepEqual(state.unexpected, [])
  } finally { pending.forEach(reply => reply.gate.release()); await context.close() }
}

async function main() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH })
  try {
    const mode = process.argv[2] || 'all'
    assert.ok(['all', 'existing', 'current-errors', 'departed-503', 'departed-401', 'status-leave', 'switch-detail', 'auth-reset', 'storage-boundary', 'storage-noise', 'child-departed-401', 'child-read-write'].includes(mode))
    if (mode === 'all' || mode === 'current-errors') {
      for (const code of [503, 401]) await checkReadError(browser, code, false)
      await checkReadError(browser, 401, false, { httpStatus: 401 })
      console.log('PASS: current Review queue errors keep global 503/401 behavior')
    }
    for (const code of [503, 401]) {
      if (mode === 'all' || mode === 'departed-' + code) await checkReadError(browser, code, true)
    }
    if (mode === 'all' || mode === 'child-departed-401') {
      await checkReadError(browser, 401, true, { child: true })
      console.log('PASS: child history GET aborted on departure')
    }
    for (const [name, check] of [['status-leave', checkStatusDeparture], ['switch-detail', checkDetailReplacement], ['auth-reset', checkAuthReset], ['storage-boundary', checkStorageBoundary], ['storage-noise', checkUnrelatedStorage], ['child-read-write', checkEditorReadAndSave]]) {
      if (mode === 'all' || mode === name) { await check(browser); console.log('PASS: ' + name) }
    }
    if (mode !== 'all' && mode !== 'existing') return
    const first = await fixture(browser)
    const { page, state } = first
    assert.equal(await page.getByRole('button', { name: '下一道到期题', exact: true }).count(), 0, 'cannot advance before confirmed save')
    const wait = deferred()
    state.waitList = wait
    await save(page)
    const next = page.getByRole('button', { name: '下一道到期题', exact: true })
    await next.waitFor()
    assert.equal(await next.isDisabled(), true, 'queue must finish refreshing first')
    assert.equal(await page.locator('.review-old-answer').count(), 0)
    wait.release()
    await waitFor(() => next.isEnabled())
    assert.match(await page.locator('.review-question').innerText(), /501/, 'save keeps current question for comparison')
    await page.getByRole('button', { name: '查看旧答案', exact: true }).click()
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    await next.click()
    await waitFor(async () => (await page.locator('.review-question').innerText()).includes('502'))
    assert.deepEqual(state.reads, [501, 502], 'advance selects first remaining server-ordered question')
    assert.equal(await page.locator('.review-old-answer').count(), 0, 'next question hides old answer')
    assert.equal(await page.locator('.review-explanation').count(), 0, 'next question hides revealed explanation')
    assert.equal(await next.count(), 0, 'next question has not been answered this session')
    await page.getByRole('button', { name: '再答一次', exact: true }).click()
    await page.getByRole('textbox', { name: '我的再次回答', exact: true }).fill('第二题复述')
    await save(page)
    await page.getByText('当前没有其他到期题，可以继续对照本题。', { exact: true }).waitFor()
    assert.match(await page.locator('.review-question').innerText(), /502/, 'last question stays available for comparison')
    assert.equal(await next.isDisabled(), true)
    assert.deepEqual(state.unexpected, [])
    await first.context.close()
    console.log('PASS sequential review: confirmed save, delayed queue, source comparison, next hidden answers, final question retained')

    const failedSave = await fixture(browser)
    failedSave.state.failSave = true
    await save(failedSave.page)
    await failedSave.page.locator('.attempt-error').waitFor()
    assert.equal(await failedSave.page.getByRole('button', { name: '下一道到期题', exact: true }).count(), 0)
    assert.equal(await failedSave.page.getByRole('textbox', { name: '我的再次回答', exact: true }).inputValue(), '自己的复述')
    assert.deepEqual(failedSave.state.unexpected, [])
    await failedSave.context.close()
    console.log('PASS failed save: no advance and original draft preserved')

    const failedList = await fixture(browser)
    failedList.state.failList = true
    await save(failedList.page)
    await failedList.page.getByText('fixture list failure', { exact: true }).first().waitFor()
    const blockedNext = failedList.page.getByRole('button', { name: '下一道到期题', exact: true })
    assert.equal(await blockedNext.isDisabled(), true)
    assert.equal(await failedList.page.getByText('当前没有其他到期题，可以继续对照本题。', { exact: true }).count(), 0, 'refresh failure is not a completed queue')
    failedList.state.failList = false
    await failedList.page.getByRole('button', { name: '刷新到期题目', exact: true }).click()
    await waitFor(() => blockedNext.isEnabled())
    await blockedNext.click()
    await waitFor(async () => (await failedList.page.locator('.review-question').innerText()).includes('502'))
    assert.deepEqual(failedList.state.unexpected, [])
    await failedList.context.close()
    console.log('PASS failed queue refresh: advance blocked until successful retry')

    const httpCrypto = await fixture(browser, { cryptoMode: 'http' })
    await save(httpCrypto.page)
    await waitFor(() => httpCrypto.state.attempts.has(501))
    const httpAttempt = httpCrypto.state.attempts.get(501)[0]
    assert.match(httpAttempt.requestId, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i)
    assert.equal(httpAttempt.answer, '自己的复述')
    assert.deepEqual(httpCrypto.state.unexpected, [])
    await httpCrypto.context.close()
    console.log('PASS HTTP crypto: no randomUUID API, secure v4 request ID and exact reanswer saved')

    const noCrypto = await fixture(browser, { cryptoMode: 'unavailable' })
    await save(noCrypto.page)
    await noCrypto.page.getByText('无法准备本次作答，请保留内容并重试。', { exact: true }).waitFor()
    assert.equal(noCrypto.state.attempts.size, 0)
    assert.equal(await noCrypto.page.getByRole('textbox', { name: '我的再次回答', exact: true }).inputValue(), '自己的复述')
    await noCrypto.context.close()
    console.log('PASS unavailable crypto: no submission and exact draft preserved')

    const retryStatus = await fixture(browser, { prepareAnswer: false, failEditorStatus: true })
    const editor = retryStatus.page.locator('.answer-attempts')
    const retry = editor.getByRole('button', { name: '重试', exact: true })
    await editor.getByText('fixture editor status failure', { exact: true }).waitFor()
    await retry.waitFor()
    await retry.click()
    await waitFor(() => Promise.resolve(retryStatus.state.statusReads === 3))
    await retry.waitFor()
    assert.equal(await editor.getByRole('button', { name: '再答一次', exact: true }).count(), 0, 'failed retry must not enable writing')
    retryStatus.state.failEditorStatus = false
    const statusWait = deferred()
    retryStatus.state.waitEditorStatus = statusWait
    await retry.click()
    await waitFor(() => Promise.resolve(retryStatus.state.statusReads === 4))
    assert.equal(await retry.count(), 0, 'retry is unavailable while initialization is in flight')
    statusWait.release()
    await editor.getByRole('button', { name: '再答一次', exact: true }).waitFor()
    assert.equal(await editor.locator('[role="alert"]').count(), 0, 'successful retry clears the old error')
    assert.deepEqual(retryStatus.state.reads, [501], 'retry must keep the current question without reloading its detail')
    await editor.getByRole('button', { name: '再答一次', exact: true }).click()
    await editor.getByRole('textbox', { name: '我的再次回答', exact: true }).fill('恢复后继续复述')
    await save(retryStatus.page)
    await waitFor(() => Promise.resolve(retryStatus.state.attempts.has(501)))
    assert.equal(retryStatus.state.attempts.get(501)[0].answer, '恢复后继续复述')
    assert.deepEqual(retryStatus.state.unexpected, [])
    await retryStatus.context.close()
    console.log('PASS editor status retry: repeated failure, in-flight guard, recovery and save without leaving the question')

    const disabledStatus = await fixture(browser, { prepareAnswer: false, failEditorStatus: true })
    const disabledEditor = disabledStatus.page.locator('.answer-attempts')
    const disabledRetry = disabledEditor.getByRole('button', { name: '重试', exact: true })
    await disabledRetry.waitFor()
    disabledStatus.state.failEditorStatus = false
    disabledStatus.state.editorAvailable = false
    await disabledRetry.click()
    await disabledRetry.waitFor()
    assert.equal(await disabledEditor.getByRole('button', { name: '再答一次', exact: true }).count(), 0, 'status false must keep the editor unavailable')
    assert.equal(await disabledEditor.locator('[role="alert"]').count(), 0, 'status false is not a transport error')
    disabledStatus.state.editorAvailable = true
    await disabledRetry.click()
    await disabledEditor.getByRole('button', { name: '再答一次', exact: true }).waitFor()
    assert.deepEqual(disabledStatus.state.reads, [501])
    assert.equal(disabledStatus.state.attempts.size, 0, 'status retries never submit an answer')
    assert.deepEqual(disabledStatus.state.unexpected, [])
    await disabledStatus.context.close()
    console.log('PASS editor disabled status: false stays unavailable and can be checked again after recovery')
  } finally { await browser.close(); console.log('BROWSER_CLOSED', !browser.isConnected()) }
}
module.exports = { fixture }
if (require.main === module) main().catch(error => { console.error(error.stack || error); process.exitCode = 1 })
