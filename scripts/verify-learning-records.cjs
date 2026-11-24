#!/usr/bin/env node
/** Browser smoke checks with isolated API fixtures, never a real backend.
 * Start frontend Vite on 127.0.0.1:5178. Optional environment variables:
 * LEARNING_SMOKE_BASE_URL, NODE_PATH, PLAYWRIGHT_EXECUTABLE_PATH,
 * PLAYWRIGHT_OUTPUT_DIR (defaults to ignored frontend/node_modules cache).
 */
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')
const baseUrl = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5178'
assert.match(baseUrl, /^http:\/\/127\.0\.0\.1:\d+$/)
const isolatedContext = (browser, options) => browser.newContext({ ...options, serviceWorkers: 'block' })
const nodes = [
  { id: 11, parentId: null, nodeIndex: 0, level: 1, title: 'JWT 认证', sourceChunkCount: 1 },
  { id: 12, parentId: null, nodeIndex: 1, level: 1, title: '资源授权', sourceChunkCount: 1 },
]
const ok = (data) => ({ code: 200, message: 'success', data })
const reference = 'JWT 只验证身份，资源归属需要独立授权。'
const savedAnswer = '  我认为 JWT 验证身份。\n授权还要查资源归属。  '

function pending() {
  let release
  const promise = new Promise((resolve) => { release = resolve })
  return { promise, release }
}

function record(id, userId = 1, nodeId = 11) {
  return {
    id, userId, nodeId, fileId: 101, title: nodes.find((node) => node.id === nodeId).title,
    question: `学习记录问题 ${id}`, answer: null, referenceRevealed: false, answeredAfterReveal: null,
    referenceAnswer: reference,
    sources: [{ fileId: 101, chunkId: 1000 + nodeId, chunkIndex: 0, content: 'JWT 验证身份。', hash: 'fixture-content-hash', fileName: '认证与授权.md' }],
    sourceState: 'current', createdAt: '2026-10-07T08:00:00', answeredAt: null,
  }
}

function wire(value) {
  return { ...value, referenceAnswer: value.referenceRevealed ? value.referenceAnswer : null }
}

async function fixture(context, enabled = true) {
  const state = { enabled, available: true, attemptsEnabled: false, nextId: 501, records: new Map(), unexpected: [], operations: [], errors: {}, waits: {}, responses: [], listGates: [] }
  await context.addInitScript(() => {
    if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'record-smoke-user-1')
    localStorage.setItem('akb_lang', 'zh')
  })
  await context.routeWebSocket('**/*', socket => {
    // These checks need no live socket, including Vite HMR.
    if (new URL(socket.url()).origin !== baseUrl.replace('http:', 'ws:')) state.unexpected.push(socket.url())
  })
  await context.route('**/*', async (route) => {
    const url = new URL(route.request().url())
    const apiPath = url.pathname
    const method = route.request().method()
    if (url.origin !== baseUrl || (!apiPath.startsWith('/api/') && method !== 'GET')) {
      state.unexpected.push(`${method} ${url.href}`)
      return route.abort()
    }
    if (!apiPath.startsWith('/api/')) return route.continue()
    const key = `${method} ${apiPath}`
    const read = state.heldRead
    if (read && method === 'GET' && apiPath + url.search === read.target) {
      state.heldRead = null
      read.request = route.request()
      read.captured.release(read.body)
      await read.promise
      return route.fulfill({ contentType: 'application/json', body: read.body })
    }
    const userId = Number((route.request().headers().authorization || '').match(/user-(\d+)/)?.[1] || 1)
    let data
    let operation
    let recordId
    if (apiPath === '/api/learning/records' && method === 'POST') operation = 'create'
    else if (apiPath === '/api/learning/records' && method === 'GET') operation = 'list'
    else if (/^PUT \/api\/learning\/records\/\d+\/answer$/.test(key)) operation = 'save'
    else if (/^POST \/api\/learning\/records\/\d+\/reveal$/.test(key)) operation = 'reveal'
    else if (/^(GET|DELETE) \/api\/learning\/records\/\d+$/.test(key)) operation = method === 'DELETE' ? 'delete' : 'get'
    if (operation) {
      recordId = Number(apiPath.split('/').find((segment) => /^\d+$/.test(segment)))
      state.operations.push({ operation, userId, recordId })
      if (operation === 'list') {
        assert.equal(url.searchParams.get('fileId'), '101')
        const records = [...state.records.values()].filter(value => value.userId === userId && value.fileId === 101)
        data = records.sort((a, b) => b.id - a.id).slice(0, 20).map(wire)
        const error = state.errors.list
        delete state.errors.list
        const body = JSON.stringify(error ? { code: error.code || 503, message: error.message, data: null } : ok(data))
        const gate = state.listGates.shift()
        if (gate) {
          gate.request = route.request()
          gate.captured.release(body)
          await gate.promise
        }
        return route.fulfill({ contentType: 'application/json', headers: gate ? { 'x-fixture-reply': gate.name } : {}, body })
      }
      const wait = state.waits[operation]
      delete state.waits[operation]
      if (wait) await wait
      const error = state.errors[operation]
      delete state.errors[operation]
      if (error) {
        await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: error.code || 503, message: error.message, data: null }) })
        return
      }
    }
    if (key === 'GET /api/user/me') data = { id: userId, username: `record-smoke-user-${userId}`, admin: false }
    else if (key === 'GET /api/graph') data = { nodes: [], edges: [] }
    else if (key === 'GET /api/knowledge/1') data = { id: 1, title: '学习记录浏览器测试', content: '本地 fixture 资料。' }
    else if (key === 'GET /api/file/list/1') data = [{ id: 101, knowledgeId: 1, fileName: '认证与授权.md', fileType: 'text/markdown', status: 'SUCCESS' }]
    else if (key === 'GET /api/outline/file/101') data = { fileId: 101, nodeCount: nodes.length, nodes }
    else if (/^GET \/api\/outline\/node\/(11|12)$/.test(key)) {
      const node = nodes.find((value) => value.id === Number(apiPath.split('/').pop()))
      assert.ok(node)
      data = { ...node, fileId: 101, sourceChunks: [{ chunkId: 1000 + node.id, chunkIndex: 0, contentLength: 50, preview: 'JWT 验证身份。' }] }
    } else if (key === 'GET /api/learning/records/attempts/status') data = state.attemptsEnabled
    else if (key === 'GET /api/learning/feedback/status') data = false
    else if (/^(GET|POST) \/api\/learning\/records\/\d+\/attempts$/.test(key)) {
      const id = Number(apiPath.split('/').at(-2))
      assert.ok(state.attemptsEnabled && state.records.get(`${userId}:${id}`)?.answer, 'attempts need an enabled, owned, answered record')
      if (method === 'POST') {
        const submission = route.request().postDataJSON()
        state.operations.push({ operation: 'attempt', userId, recordId: id, submission })
        return route.fulfill({ json: { code: 503, message: '再次回答未确认 fixture', data: null } })
      }
      data = []
    }
    else if (key === 'GET /api/learning/records/status') data = { enabled: state.enabled, available: state.enabled && state.available }
    else if (operation === 'create') {
      const body = route.request().postDataJSON()
      assert.deepEqual(Object.keys(body), ['nodeId'])
      const created = record(state.nextId++, userId, body.nodeId)
      state.records.set(`${userId}:${created.id}`, created)
      data = wire(created)
    } else if (operation) {
      const value = state.records.get(`${userId}:${recordId}`)
      if (!value) {
        await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 404, message: '没有访问此记录的权限', data: null }) })
        return
      }
      if (operation === 'save') {
        const { answer } = route.request().postDataJSON()
        if (value.answer !== null && value.answer !== answer) {
          await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 409, message: '首次回答不能覆盖', data: null }) })
          return
        }
        if (value.answer === null) {
          value.answer = answer
          value.answeredAfterReveal = value.referenceRevealed
          value.answeredAt = '2026-10-07T08:03:00'
        }
      } else if (operation === 'reveal') value.referenceRevealed = true
      else if (operation === 'delete') state.records.delete(`${userId}:${recordId}`)
      data = operation === 'delete' ? null : wire(value)
    } else if (key === 'GET /api/file/101/content') data = { id: 101, fileName: '认证与授权.md', fileType: 'text/markdown', content: '# JWT 认证\n\nJWT 验证身份。' }
    else {
      state.unexpected.push(`${method} ${apiPath}`)
      await route.fulfill({ status: 501, contentType: 'application/json', body: JSON.stringify({ code: 501, message: 'Unmocked API', data: null }) })
      return
    }
    if (operation) state.responses.push({ operation, data })
    if (operation === 'delete' && state.deleteReply) {
      const gate = state.deleteReply
      state.deleteReply = null
      const body = JSON.stringify(ok(data))
      gate.captured.release(body)
      await gate.promise
      return route.fulfill({ contentType: 'application/json', headers: { 'x-fixture-reply': gate.name }, body })
    }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(ok(data)) })
  })
  return state
}

async function openChapter(page, title = 'JWT 认证') {
  await page.goto(`${baseUrl}/knowledge/1`)
  await page.locator('.outline-btn').click()
  await selectChapter(page, title)
}
async function selectChapter(page, title) {
  await page.locator('.op-node-label').filter({ hasText: title }).click()
  await page.locator('.op-detail-title').filter({ hasText: title }).waitFor({ state: 'visible' })
}
const panel = (page) => page.locator('.learning-record-practice')
const input = (page) => panel(page).getByRole('textbox', { name: '我的回答', exact: true })
const button = (page, name) => panel(page).getByRole('button', { name, exact: true })
async function showHistory(page) {
  if (await button(page, '最近20次').getAttribute('aria-expanded') !== 'true') await button(page, '最近20次').click()
  else await button(page, '刷新记录').click()
}
async function loadRecord(page, id) {
  await showHistory(page)
  await panel(page).getByRole('button', { name: new RegExp(`记录 #${id}：`) }).click()
  await panel(page).getByText(`记录 #${id}`, { exact: true }).waitFor({ state: 'visible' })
}
async function absent(page, text) { assert.equal(await panel(page).getByText(text, { exact: true }).count(), 0, `unexpected text: ${text}`) }

function holdList(state, name) {
  const gate = { name, ...pending(), captured: pending() }
  state.listGates.push(gate)
  return gate
}

function capturedBody(gate) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`Fixture did not capture response: ${gate.name}`)), 10000)
    gate.captured.promise.then(body => { clearTimeout(timer); resolve(body) })
  })
}

// Axios handles the XHR loadend event and Vue flushes its DOM changes in microtasks.
// Observe each tagged response on the next frame before asserting the absence of a row.
async function observeReplies(page) {
  await page.addInitScript(() => {
    window.fixtureReplyBodies = new Map()
    const send = XMLHttpRequest.prototype.send
    XMLHttpRequest.prototype.send = function (...args) {
      this.addEventListener('loadend', () => {
        const tag = this.getResponseHeader('x-fixture-reply')
        if (tag) requestAnimationFrame(() => window.fixtureReplyBodies.set(tag, this.responseText))
      }, { once: true })
      return send.apply(this, args)
    }
  })
}

async function deliver(page, gate) {
  gate.release()
  const delivered = await page.waitForFunction(tag => window.fixtureReplyBodies.get(tag), gate.name)
  assert.equal(await delivered.jsonValue(), await capturedBody(gate), 'the browser received the frozen response bytes')
  await delivered.dispose()
}

async function settleDiscardedList(page, gate) {
  gate.release()
  if (await gate.request.response()) {
    await deliver(page, gate)
  } else {
    assert.equal(gate.request.failure()?.errorText, 'net::ERR_ABORTED')
    await nextFrame(page)
  }
}

const historyRow = (page, id) => panel(page).getByRole('button', { name: new RegExp(`记录 #${id}：`) })
const countOp = (state, op) => state.operations.filter(entry => entry.operation === op).length
const draftValue = (page, id) => page.evaluate(id => sessionStorage.getItem(`aikb.learning.draft.v1:1:${id}`), id)
async function confirmDelete(page, cancel = false) {
  await button(page, '删除学习记录').click()
  const box = page.locator('.el-message-box')
  await box.getByRole('button', { name: cancel ? /^(取消|Cancel)$/ : /^(确定|OK)$/ }).click()
  await box.waitFor({ state: 'hidden' })
}

const firstKey = id => `aikb.learning.draft.v1:1:${id}`
const attemptKey = (id, owner = 1) => `aikb.learning.reanswer.v1:${owner}:${id}`
const stored = (page, key) => page.evaluate(key => sessionStorage.getItem(key), key)
const put = (page, key, value) => page.evaluate(([k, v]) => sessionStorage.setItem(k, v), [key, value])
const attemptInput = page => panel(page).getByRole('textbox', { name: '我的再次回答', exact: true })
const nextFrame = page => page.evaluate(() => new Promise(resolve => requestAnimationFrame(resolve)))
async function editAgain(page, id, text) {
  await loadRecord(page, id)
  await button(page, '再答一次').click()
  await attemptInput(page).fill(text)
}

async function checkDeletedDrafts(browser) {
  const context = await isolatedContext(browser)
  const state = await fixture(context)
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  state.attemptsEnabled = true
  for (const id of [801, 802, 804, 806]) {
    state.records.set(`1:${id}`, { ...record(id), answer: '已保存的首次回答', answeredAfterReveal: false })
  }
  state.records.set('1:803', record(803, 1, 12))
  state.records.set('1:805', record(805))
  await observeReplies(page)
  await openChapter(page)
  const raw = '  再次回答原文\n精确保留 📝  '
  const controls = [[attemptKey(899), '{"draft":"其他题","pending":null}'], [attemptKey(801, 2), '{"draft":"其他用户","pending":null}']]
  for (const [key, value] of controls) await put(page, key, value)
  await editAgain(page, 801, raw)
  const before = await stored(page, attemptKey(801))
  assert.deepEqual(JSON.parse(before), { draft: raw, pending: null })
  await selectChapter(page, '资源授权')
  await loadRecord(page, 801)
  assert.equal(await attemptInput(page).inputValue(), raw, 'normal chapter navigation restores the reanswer')
  await confirmDelete(page)
  await panel(page).locator('.answer-attempts').waitFor({ state: 'detached' })
  await nextFrame(page)
  const after = await stored(page, attemptKey(801))
  const proof = { before, after, storedRecord: state.records.has('1:801'), mountedEditors: await panel(page).locator('.answer-attempts').count(), deletes: countOp(state, 'delete') }
  console.log('REANSWER_DELETE ' + JSON.stringify(proof))
  assert.equal(proof.storedRecord, false)
  assert.equal(proof.deletes, 1)
  assert.equal(after, null, 'deleted record kept its reanswer text after the editor unmounted')
  for (const [key, value] of controls) assert.equal(await stored(page, key), value)
  console.log('PASS: deletion removes the unmounted editor draft while ordinary navigation and other owner/record keys survive')

  await editAgain(page, 802, raw)
  await button(page, '保存再次回答').click()
  await panel(page).getByRole('alert').filter({ hasText: '再次回答未确认 fixture' }).waitFor()
  const frozen = await stored(page, attemptKey(802))
  const [post] = state.operations.filter(entry => entry.operation === 'attempt')
  assert.equal(post.recordId, 802)
  assert.match(post.submission.requestId, /^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i)
  assert.deepEqual(JSON.parse(frozen), { draft: raw, pending: { requestId: post.submission.requestId, answer: raw } })
  assert.equal(post.submission.answer, raw)
  const deletes = countOp(state, 'delete')
  await confirmDelete(page, true)
  assert.equal(countOp(state, 'delete'), deletes)
  assert.equal(await stored(page, attemptKey(802)), frozen)
  state.errors.delete = { message: '删除未完成 fixture' }
  await confirmDelete(page)
  await panel(page).getByRole('alert').filter({ hasText: '删除未完成 fixture' }).waitFor()
  assert.equal(await stored(page, attemptKey(802)), frozen)
  assert.equal(await attemptInput(page).isDisabled(), true)
  assert.equal(await attemptInput(page).inputValue(), raw)
  assert.ok(state.records.has('1:802'))
  await confirmDelete(page)
  await panel(page).locator('.answer-attempts').waitFor({ state: 'detached' })
  await nextFrame(page)
  assert.equal(await stored(page, attemptKey(802)), null)
  assert.equal(countOp(state, 'delete'), deletes + 2)
  assert.equal(countOp(state, 'attempt'), 1)
  console.log('PASS: pending UUID and exact answer survive cancel/failure and disappear on confirmed delete without a repeated POST')

  // The server accepts A, but the old component unmounts before delivery.
  await editAgain(page, 804, raw)
  await put(page, firstKey(804), 'A 首答键')
  const late = state.deleteReply = { name: 'accepted-delete', ...pending(), captured: pending() }
  await confirmDelete(page)
  await capturedBody(late)
  assert.equal(state.records.has('1:804'), false)
  await selectChapter(page, 'JWT 认证')
  await loadRecord(page, 803)
  await input(page).fill('新章节的 B 草稿')
  assert.equal(JSON.parse(await stored(page, attemptKey(804))).draft, raw)
  const operations = state.operations.length
  await deliver(page, late)
  assert.equal(await stored(page, firstKey(804)), null)
  assert.equal(await stored(page, attemptKey(804)), null)
  assert.equal(await input(page).inputValue(), '新章节的 B 草稿')
  assert.equal(await stored(page, firstKey(803)), '新章节的 B 草稿')
  assert.equal(state.operations.length, operations, 'old receipt must not drive new list or record requests')
  console.log('PASS: a late accepted delete clears only the departed record keys and preserves the new chapter and draft')

  // No attempts child for an unanswered record. Reject only its first-key removal.
  state.attemptsEnabled = false
  await loadRecord(page, 805)
  assert.equal(await panel(page).locator('.answer-attempts').count(), 0)
  await input(page).fill('受限的首次草稿')
  await put(page, attemptKey(805), before)
  await page.evaluate(blocked => {
    const remove = Storage.prototype.removeItem
    Storage.prototype.removeItem = function (key) {
      if (this === sessionStorage && key === blocked) throw new Error('Synthetic removal blocked')
      return remove.call(this, key)
    }
  }, firstKey(805))
  const noEditorDeletes = countOp(state, 'delete')
  await confirmDelete(page)
  await input(page).waitFor({ state: 'detached' })
  await nextFrame(page)
  assert.equal(state.records.has('1:805'), false)
  assert.equal(await stored(page, firstKey(805)), '受限的首次草稿')
  assert.equal(await stored(page, attemptKey(805)), null)
  assert.equal(countOp(state, 'delete'), noEditorDeletes + 1)
  assert.equal(await panel(page).locator('.record-error[role=alert]').count(), 0)
  console.log('PASS: a blocked first-key removal cannot undo deletion or skip the orphan reanswer key')

  // A wire success rejected by the auth interceptor is not a confirmed delete in this session.
  state.attemptsEnabled = true
  await editAgain(page, 806, raw)
  await put(page, firstKey(806), '未确认的 A 首答键')
  const switched = state.deleteReply = { name: 'changed-auth-delete', ...pending(), captured: pending() }
  await confirmDelete(page)
  await capturedBody(switched)
  await page.evaluate(() => localStorage.setItem('akb_token', 'record-smoke-user-2'))
  await deliver(page, switched)
  assert.equal(await stored(page, attemptKey(806)), before)
  assert.equal(await stored(page, firstKey(806)), '未确认的 A 首答键')
  assert.equal(countOp(state, 'attempt'), 1)
  for (const [key, value] of controls) assert.equal(await stored(page, key), value)
  assert.deepEqual(state.unexpected, [])
  await context.close()
  console.log('PASS: auth-rejected delete response preserves original owner keys')
}

async function checkDeleteHistory(browser) {
  const context = await isolatedContext(browser)
  const state = await fixture(context)
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  await observeReplies(page)
  await openChapter(page)
  state.records.set('1:701', record(701))
  state.records.set('1:702', record(702))
  await loadRecord(page, 702)
  const otherDraft = '  另一份草稿\n原样保留。  '
  await input(page).fill(otherDraft)
  await loadRecord(page, 701)
  await input(page).fill('要删除的草稿')
  await button(page, '未作答').click()
  const before = countOp(state, 'list')
  const stale = holdList(state, 'before-delete')
  await showHistory(page)
  const snapshot = await capturedBody(stale)
  assert.deepEqual(JSON.parse(snapshot).data.map(row => row.id), [702, 701])
  const fresh = holdList(state, 'after-delete')
  await confirmDelete(page)
  await input(page).waitFor({ state: 'hidden' })
  assert.deepEqual([...state.records.keys()], ['1:702'])
  assert.equal(await draftValue(page, 701), null)
  assert.equal(await draftValue(page, 702), otherDraft)
  assert.equal(await historyRow(page, 701).count(), 0, 'confirmed deletion removes the row before releasing the old response')
  await settleDiscardedList(page, stale)
  const rows = await panel(page).locator('.record-history-item').allInnerTexts()
  console.log('HISTORY_DELETE_SNAPSHOT ' + JSON.stringify({ snapshot: JSON.parse(snapshot), remaining: [...state.records.keys()], rows }))
  assert.equal(await historyRow(page, 701).count(), 0, 'deleted row #701 reappeared after the old history snapshot was rendered')
  assert.equal(await historyRow(page, 702).count(), 1)
  assert.equal(await button(page, '刷新记录').isDisabled(), true, 'old finally must not end the replacement read')
  await panel(page).getByText('正在加载最近记录…').waitFor()
  await deliver(page, fresh)
  assert.equal(countOp(state, 'list') - before, 2, 'one explicit refresh and exactly one replacement')
  assert.equal(countOp(state, 'delete'), 1)
  assert.equal(await button(page, '未作答').getAttribute('aria-pressed'), 'true')
  await historyRow(page, 702).click()
  assert.equal(await input(page).inputValue(), otherDraft)
  console.log('PASS: stale success cannot restore a deleted row or finish the replacement GET; survivor and its draft remain')

  // First-ever history read in this instance: no cached rows, but the file still has #702.
  await openChapter(page)
  await button(page, '开始记录作答').click()
  await input(page).waitFor()
  const oldFailure = holdList(state, 'first-read-error')
  state.errors.list = { message: '过期历史读取失败 fixture' }
  await showHistory(page)
  await capturedBody(oldFailure)
  const firstFresh = holdList(state, 'first-read-replacement')
  await confirmDelete(page)
  await input(page).waitFor({ state: 'hidden' })
  await panel(page).getByText('正在加载最近记录…').waitFor()
  assert.equal(await panel(page).getByText('本文件还没有学习记录。').count(), 0)
  await deliver(page, firstFresh)
  await historyRow(page, 702).waitFor()
  await settleDiscardedList(page, oldFailure)
  assert.equal(await panel(page).locator('.record-history [role=alert]').count(), 0)
  assert.equal(await button(page, '刷新记录').isEnabled(), true)
  console.log('PASS: pending first history read is replaced and its late failure cannot hide a surviving record')

  // A canceled or rejected delete must leave the pending history read valid.
  await historyRow(page, 702).click()
  await input(page).waitFor()
  for (const [witness, cancel] of [[711, true], [712, false]]) {
    state.records.set(`1:${witness}`, record(witness))
    const live = holdList(state, `preserve-${witness}`)
    const deletes = countOp(state, 'delete'), lists = countOp(state, 'list')
    await showHistory(page)
    await capturedBody(live)
    assert.equal(await historyRow(page, witness).count(), 0)
    if (!cancel) state.errors.delete = { message: '删除失败 fixture' }
    await confirmDelete(page, cancel)
    if (!cancel) await panel(page).getByRole('alert').filter({ hasText: '删除失败 fixture' }).waitFor()
    await deliver(page, live)
    await historyRow(page, witness).waitFor()
    assert.equal(countOp(state, 'list'), lists + 1)
    assert.equal(countOp(state, 'delete'), deletes + (cancel ? 0 : 1))
    assert.equal(await input(page).inputValue(), otherDraft)
    assert.equal(await draftValue(page, 702), otherDraft)
    assert.ok(state.records.has('1:702'))
  }
  console.log('PASS: cancellation and DELETE failure preserve the detail, draft and live history response')

  const closed = holdList(state, 'closed-history')
  const closedCount = countOp(state, 'list')
  await showHistory(page)
  await capturedBody(closed)
  await button(page, '最近20次').click()
  await confirmDelete(page)
  await input(page).waitFor({ state: 'hidden' })
  await settleDiscardedList(page, closed)
  assert.equal(countOp(state, 'list'), closedCount + 1, 'collapsed history issues no replacement read')
  const reopened = holdList(state, 'reopened-history')
  await showHistory(page)
  await capturedBody(reopened)
  assert.equal(await historyRow(page, 702).count(), 0, 'collapsed snapshot must not reappear from cache when reopening')
  await deliver(page, reopened)
  await historyRow(page, 711).waitFor()
  assert.equal(await button(page, '刷新记录').isEnabled(), true)
  assert.deepEqual(state.unexpected, [])
  await context.close()
  console.log('PASS: collapsing history discards the old snapshot; reopening shows the remaining records')
}

async function checkOutlineStorageClear(browser) {
  const context = await isolatedContext(browser)
  const gate = pending()
  try {
    const state = await fixture(context)
    state.attemptsEnabled = true
    state.records.set('1:801', { ...record(801), answer: 'Owned saved first answer', answeredAfterReveal: false })
    const page = await context.newPage()
    await openChapter(page)
    const raw = '  大纲同题草稿  '
    await editAgain(page, 801, raw)
    const listRead = holdList(state, 'parent-list-before-storage-clear')
    await button(page, '刷新记录').click()
    await capturedBody(listRead)
    const editor = page.locator('.answer-attempts')
    const message = 'obsolete outline editor after storage clear'
    const target = baseUrl + '/api/learning/records/801/attempts'
    const captured = pending()
    await page.route(target, async route => {
      assert.equal(route.request().method(), 'GET')
      assert.equal(route.request().headers().authorization, 'Bearer record-smoke-user-1')
      captured.release(route.request())
      await gate.promise
      try { await route.fulfill({ json: { code: 401, message, data: null } }) }
      catch (error) { if (route.request().failure()?.errorText !== 'net::ERR_ABORTED') throw error }
    }, { times: 1 })
    await editor.getByRole('button', { name: '刷新再次回答', exact: true }).click()
    const request = await captured.promise
    const tab = await context.newPage()
    await tab.route('**/storage-fixture', route => route.fulfill({ contentType: 'text/html', body: '<title>Storage fixture</title>' }))
    await tab.goto(baseUrl + '/storage-fixture')
    await page.evaluate(() => {
      window.storageKeys = []
      window.addEventListener('storage', event => {
        if (event.storageArea === localStorage) window.storageKeys.push(event.key)
      })
    })
    await tab.evaluate(() => {
      localStorage.clear()
      localStorage.setItem('akb_token', 'record-smoke-user-1')
    })
    await page.waitForFunction(() => window.storageKeys.includes(null) && window.storageKeys.includes('akb_token'))
    const selected = await panel(page).locator('.record-question').allTextContents()
    listRead.release()
    await listRead.request.response()
    gate.release()
    const response = await request.response()
    if (response) await response.finished()
    await page.waitForLoadState('networkidle')
    const failure = request.failure()?.errorText ?? null
    const path = new URL(page.url()).pathname
    const token = await page.evaluate(() => localStorage.getItem('akb_token'))
    const staleMessages = await page.locator('.el-message').filter({ hasText: message }).count()
    console.log('OUTLINE_STORAGE_CLEAR ' + JSON.stringify({ selected, failure, path, token, staleMessages }))
    assert.equal(failure, 'net::ERR_ABORTED', 'clear must abort previous outline history before its 401')
    assert.equal(listRead.request.failure()?.errorText, 'net::ERR_ABORTED', 'clear must abort the parent list for the old session')
    assert.deepEqual(selected, [], 'the old record must be unselected before its history returns')
    assert.equal(path, '/knowledge/1')
    assert.equal(token, 'record-smoke-user-1')
    assert.equal(staleMessages, 0)
    if (!await panel(page).isVisible()) {
      await page.locator('.outline-btn').click()
      await selectChapter(page, 'JWT 认证')
    }
    await loadRecord(page, 801)
    assert.equal(await attemptInput(page).inputValue(), raw, 'the new owned selection recovers its exact draft')
    const statusReads = []
    page.on('request', request => {
      if (request.url() === baseUrl + '/api/learning/records/status') statusReads.push(request.headers().authorization)
    })
    await tab.evaluate(() => localStorage.clear())
    await page.waitForFunction(() => window.storageKeys.filter(key => key === null).length === 2)
    await tab.evaluate(() => {
      localStorage.setItem('idle-fixture', 'value')
      localStorage.clear()
    })
    await page.waitForFunction(() => window.storageKeys.filter(key => key === null).length === 3)
    await page.waitForLoadState('networkidle')
    assert.equal(await panel(page).locator('.record-question').count(), 0)
    assert.deepEqual(statusReads, [], 'signed-out and already idle clear events must not fetch protected status')
    assert.deepEqual(state.unexpected, [])
    console.log('PASS: cross-tab clear cancels outline history, resets selection and preserves the owned draft')
  } finally { gate.release(); await context.close() }
}

async function checkConcurrentPracticeReads(browser) {
  const context = await isolatedContext(browser), state = await fixture(context)
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  const detail = { name: 'current-detail', target: '/api/learning/records/701',
    body: JSON.stringify(ok(wire(record(701)))), captured: pending(), ...pending() }
  try {
    await observeReplies(page)
    state.records.set('1:701', record(701))
    await openChapter(page); await showHistory(page); await historyRow(page, 701).waitFor()
    state.records.set('1:702', record(702))
    const list = holdList(state, 'current-list')
    await button(page, '刷新记录').click(); await capturedBody(list)
    state.heldRead = detail
    await historyRow(page, 701).click(); await capturedBody(detail)
    await deliver(page, list)
    await historyRow(page, 702).waitFor()
    assert.equal(await panel(page).getAttribute('aria-busy'), 'true', 'finishing the list must not finish the detail')
    detail.release()
    await input(page).waitFor()
    assert.equal(await panel(page).getAttribute('aria-busy'), 'false')
    assert.deepEqual(state.unexpected, [])
    console.log('PASS: the current list publishes a new row while a separate detail read remains busy')
  } finally { detail.release(); await context.close() }
}

async function checkPracticeRead(browser, kind, code, depart) {
  const context = await isolatedContext(browser), state = await fixture(context)
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  const api = [], message = `synthetic chapter ${kind} ${depart ? 'departed' : 'current'} ${code}`
  const target = { history: '/api/learning/records?fileId=101', status: '/api/learning/records/status', detail: '/api/learning/records/701' }[kind]
  page.on('request', request => { const url = new URL(request.url()); if (url.pathname.startsWith('/api/')) api.push(`${request.method()} ${url.pathname}${url.search}`) })
  state.records.set('1:701', record(701))
  let gate
  try {
    if (kind === 'status') {
      await page.goto(`${baseUrl}/knowledge/1`)
      await page.locator('.outline-btn').click()
    } else {
      await openChapter(page); await showHistory(page); await historyRow(page, 701).waitFor()
    }
    assert.equal(await page.locator('.answer-attempts').count(), 0)
    await page.evaluate(target => {
      const trace = window.chapterTrace = { xhr: null, messages: [] }, seen = new WeakSet()
      new MutationObserver(() => document.querySelectorAll('.el-message').forEach(el => {
        if (!seen.has(el)) { seen.add(el); trace.messages.push(el.textContent.trim()) }
      })).observe(document, { childList: true, subtree: true })
      const open = XMLHttpRequest.prototype.open
      XMLHttpRequest.prototype.open = function (method, url, ...args) {
        open.call(this, method, url, ...args)
        if (method.toUpperCase() === 'GET' && new URL(url, location.href).href === location.origin + target) {
          this.addEventListener('loadend', () => {
            const reply = { status: this.status, body: this.responseText }
            requestAnimationFrame(() => { trace.xhr = reply })
          }, { once: true })
        }
      }
    }, target)
    gate = state.heldRead = { name: kind, target, body: JSON.stringify({ code, message, data: null }), captured: pending(), ...pending() }
    if (kind === 'status') await selectChapter(page, 'JWT 认证')
    else if (kind === 'detail') await historyRow(page, 701).click()
    else await button(page, '刷新记录').click()
    const body = await capturedBody(gate)
    assert.deepEqual(JSON.parse(body), { code, message, data: null })
    assert.equal(gate.request.url(), baseUrl + target)
    assert.equal(gate.request.headers().authorization, 'Bearer record-smoke-user-1')
    assert.equal(await page.locator('.answer-attempts').count(), 0)
    if (kind !== 'history') assert.equal(await panel(page).getAttribute('aria-busy'), 'true')
    if (depart) {
      // The chapter drawer is modal. Use its close control before clicking the normal SPA menu.
      await page.getByRole('button', { name: '关闭章节学习', exact: true }).click()
      await panel(page).waitFor({ state: 'detached' })
      const graphResponse = page.waitForResponse(r => r.url() === baseUrl + '/api/graph' && r.request().method() === 'GET')
      await page.locator('.aside').getByRole('menuitem', { name: '知识图谱', exact: true }).click()
      await page.waitForURL(baseUrl + '/graph')
      assert.deepEqual(await (await graphResponse).json(), ok({ nodes: [], edges: [] }))
      await page.locator('.graph-empty').getByText('还没有知识条目,先去知识库创建一个吧', { exact: true }).waitFor()
    }
    const snapshot = () => page.evaluate(() => ({ path: location.pathname, token: localStorage.getItem('akb_token'), ...window.chapterTrace }))
    const before = await snapshot()
    assert.equal(before.token, 'record-smoke-user-1')
    assert.equal(before.path, depart ? '/graph' : '/knowledge/1')
    assert.deepEqual(before.messages, [])
    gate.release()
    await page.waitForFunction(() => window.chapterTrace?.xhr)
    if (code === 401 && !await page.evaluate(() => localStorage.getItem('akb_token'))) await page.waitForURL(baseUrl + '/login')
    const after = await snapshot(), requestFailure = gate.request.failure()?.errorText || null
    console.log('PRACTICE_READ_RECEIPT ' + JSON.stringify({ kind, code, depart, target, body, requestFailure, api, before, after, unexpected: state.unexpected }))
    assert.deepEqual(state.unexpected, [])
    assert.ok(api.every(key => key.startsWith('GET ') && !key.includes('/attempts')), 'parent-only reads')
    assert.equal(api.filter(key => key === 'GET ' + target).length, kind === 'history' ? 2 : 1)
    if (after.xhr.status === 200) assert.equal(after.xhr.body, body)
    else assert.equal(requestFailure, 'net::ERR_ABORTED')
    if (depart) {
      assert.equal(after.messages.includes(message), false, `departed chapter ${kind} error appeared on the graph`)
      assert.equal(after.path, '/graph'); assert.equal(after.token, before.token)
      assert.equal(requestFailure, 'net::ERR_ABORTED', 'the abandoned parent read must be canceled')
    } else {
      assert.equal(after.xhr.status, 200); assert.ok(after.messages.includes(message))
      if (code === 401) { assert.equal(after.path, '/login'); assert.equal(after.token, null) }
      else {
        if (kind === 'status') {
          await button(page, '重试').click()
          await button(page, '开始记录作答').waitFor()
        }
        else await panel(page).getByRole('alert').filter({ hasText: message }).waitFor()
        assert.equal(after.token, before.token)
      }
    }
  } finally { gate?.release(); await context.close() }
}

async function checkDeleteConfirmAndHistoryReset(browser) {
  const context = await isolatedContext(browser, { viewport: { width: 1280, height: 900 } })
  const state = await fixture(context)
  const page = await context.newPage()
  page.setDefaultTimeout(10000)
  const browserErrors = []
  page.on('pageerror', (error) => browserErrors.push(error.message))
  try {
    await openChapter(page)
    await button(page, '开始记录作答').click()
    await input(page).waitFor({ state: 'visible' })
    await button(page, '删除学习记录').click()
    const box = page.locator('.el-message-box')
    await box.waitFor({ state: 'visible' })
    await page.locator('.study-drawer .op-close').dispatchEvent('click')
    await page.locator('.study-drawer').waitFor({ state: 'hidden' })
    await box.waitFor({ state: 'hidden' })
    assert.equal(countOp(state, 'delete'), 0)
    assert.deepEqual(browserErrors, [])
    console.log('PASS: closing outline drawer unmounts panel and closes owned delete confirmation')

    await page.locator('.outline-btn').click()
    await selectChapter(page, 'JWT 认证')
    await loadRecord(page, 501)
    await button(page, '删除学习记录').click()
    await box.waitFor({ state: 'visible' })
    await page.evaluate(() => {
      const token = localStorage.getItem('akb_token')
      localStorage.clear()
      if (token) localStorage.setItem('akb_token', token)
      window.dispatchEvent(new StorageEvent('storage', { key: null, storageArea: localStorage }))
    })
    await box.waitFor({ state: 'hidden' })
    assert.equal(countOp(state, 'delete'), 0)
    assert.deepEqual(browserErrors, [])
    console.log('PASS: cross-tab clear + same-token restore closes owned delete confirmation')

    if (!await panel(page).isVisible()) {
      await page.locator('.outline-btn').click()
      await selectChapter(page, 'JWT 认证')
    }
    await showHistory(page)
    assert.equal(await button(page, '最近20次').getAttribute('aria-expanded'), 'true')
    await historyRow(page, 501).waitFor({ state: 'visible' })
    await selectChapter(page, '资源授权')
    assert.equal(await button(page, '最近20次').getAttribute('aria-expanded'), 'false')
    assert.equal(await panel(page).getByText('本文件还没有学习记录。', { exact: true }).count(), 0)
    assert.deepEqual(state.unexpected, [])
    assert.deepEqual(browserErrors, [])
    console.log('PASS: switching chapters resets historyOpen and avoids false empty-history text')
  } finally {
    await context.close()
  }
}

async function main() {
  const browser = await chromium.launch({ headless: true, ...(process.env.PLAYWRIGHT_EXECUTABLE_PATH ? { executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH } : {}) })
  try {
    const only = process.argv[2]
    if (only) {
      const match = /^(history|status|detail)-(departed|current)-(503|401)$/.exec(only)
      assert.ok(match, 'unknown chapter read case')
      await checkPracticeRead(browser, match[1], Number(match[3]), match[2] === 'departed')
      return
    }
    await checkOutlineStorageClear(browser)
    await checkConcurrentPracticeReads(browser)
    await checkDeletedDrafts(browser)
    await checkDeleteHistory(browser)
    await checkDeleteConfirmAndHistoryReset(browser)
    const failedHistoryContext = await isolatedContext(browser)
    const failedHistory = await fixture(failedHistoryContext)
    const failedHistoryPage = await failedHistoryContext.newPage()
    failedHistoryPage.setDefaultTimeout(5000)
    await openChapter(failedHistoryPage)
    failedHistory.errors.list = { message: '最近记录加载失败 fixture' }
    await showHistory(failedHistoryPage)
    const historyError = panel(failedHistoryPage).getByRole('alert').filter({ hasText: '最近记录加载失败 fixture' })
    const historyEmpty = panel(failedHistoryPage).getByText('本文件还没有学习记录。', { exact: true })
    await historyError.waitFor()
    assert.equal(await historyEmpty.count(), 0, 'failed history load must not claim that saved records are absent')
    await button(failedHistoryPage, '刷新记录').click()
    await historyEmpty.waitFor()
    assert.equal(await historyError.count(), 0, 'successful empty response must clear the earlier history error')

    failedHistory.records.set('1:777', record(777))
    await loadRecord(failedHistoryPage, 777)
    const unsavedDraft = '  刷新历史失败时保留这份草稿。\n继续学习。  '
    await input(failedHistoryPage).fill(unsavedDraft)
    failedHistory.errors.list = { message: '最近记录加载失败 fixture' }
    await button(failedHistoryPage, '刷新记录').click()
    await historyError.waitFor()
    assert.equal(await input(failedHistoryPage).inputValue(), unsavedDraft, 'history errors must not clear the current answer draft')
    assert.equal(await historyEmpty.count(), 0)
    assert.equal(await panel(failedHistoryPage).locator('.record-history-item').count(), 1, 'last confirmed history remains accessible')
    await button(failedHistoryPage, '刷新记录').click()
    await historyError.waitFor({ state: 'hidden' })
    assert.equal(await input(failedHistoryPage).inputValue(), unsavedDraft)
    assert.equal(failedHistory.records.get('1:777').answer, null, 'history retries must not submit the draft')
    assert.equal(failedHistory.operations.filter(entry => entry.operation === 'create').length, 0, 'history retries must not generate questions')
    assert.deepEqual(failedHistory.unexpected, [])
    await failedHistoryContext.close()
    console.log('PASS: failed history is not an empty library; retry clears errors and preserves the current draft and known records')

    const context = await isolatedContext(browser, { viewport: { width: 1280, height: 900 } })
    const state = await fixture(context)
    const page = await context.newPage()
    page.setDefaultTimeout(5000)
    const browserErrors = []
    page.on('pageerror', (error) => browserErrors.push(error.message))
    await openChapter(page)
    await page.getByRole('button', { name: '开始记录作答', exact: true }).waitFor({ state: 'visible' })
    console.log('PASS: learning records entry visible')

    const createWait = pending()
    state.waits.create = createWait.promise
    const createRequest = page.waitForRequest((request) => new URL(request.url()).pathname === '/api/learning/records' && request.method() === 'POST')
    await button(page, '开始记录作答').click()
    await createRequest
    assert.equal(await input(page).count(), 0, 'answer input must wait for server-saved question')
    createWait.release()
    await input(page).waitFor({ state: 'visible' })
    assert.equal(state.responses.find((entry) => entry.operation === 'create').data.referenceAnswer, null)
    await absent(page, reference)
    console.log('PASS: answer input appears only after saved question; explanation absent from response')

    await input(page).fill(savedAnswer)
    state.errors.save = { message: '保存失败 fixture' }
    await button(page, '保存回答').click()
    await panel(page).getByRole('alert').filter({ hasText: '保存失败 fixture' }).waitFor({ state: 'visible' })
    assert.equal(await input(page).inputValue(), savedAnswer)
    assert.equal(await panel(page).locator('.record-saved-answer').count(), 0)
    state.errors.save = { code: 409, message: '首次回答不能覆盖 fixture' }
    await button(page, '保存回答').click()
    await panel(page).getByRole('alert').filter({ hasText: '首次回答不能覆盖 fixture' }).waitFor({ state: 'visible' })
    assert.equal(await input(page).inputValue(), savedAnswer)
    await button(page, '保存回答').click()
    await panel(page).locator('.record-saved-answer').waitFor({ state: 'visible' })
    assert.equal(await panel(page).locator('.record-saved-answer').textContent(), savedAnswer)
    assert.equal(await input(page).count(), 0, 'saved first answer is immutable in UI')
    assert.equal(await button(page, '保存回答').count(), 0)
    await panel(page).getByText('保存前未请求查看本题解释', { exact: true }).waitFor({ state: 'visible' })
    console.log('PASS: failure and overwrite conflict preserve draft; saved raw first answer is immutable')

    state.records.get('1:501').sourceState = 'changed'
    await openChapter(page)
    await loadRecord(page, 501)
    assert.equal(await panel(page).locator('.record-saved-answer').textContent(), savedAnswer)
    await panel(page).getByText(/^资料已更新，显示出题时依据/).waitFor({ state: 'visible' })
    await absent(page, reference)
    state.errors.reveal = { message: '查看解释失败 fixture' }
    await button(page, '查看本题解释').click()
    await panel(page).getByRole('alert').filter({ hasText: '查看解释失败 fixture' }).waitFor({ state: 'visible' })
    await absent(page, reference)
    await button(page, '查看本题解释').click()
    await panel(page).getByText(reference, { exact: true }).waitFor({ state: 'visible' })
    await panel(page).getByText('保存前未请求查看本题解释', { exact: true }).waitFor({ state: 'visible' })
    console.log('PASS: reload recovers saved answer; changed-source warning; failed reveal stays hidden')

    await button(page, '开始记录作答').click()
    await panel(page).getByText('记录 #502', { exact: true }).waitFor({ state: 'visible' })
    await input(page).fill('用户1尚未保存的草稿')
    await selectChapter(page, '资源授权')
    await loadRecord(page, 502)
    assert.equal(await input(page).inputValue(), '用户1尚未保存的草稿', 'switching section must restore only confirmed owned draft')
    await openChapter(page)
    await loadRecord(page, 502)
    assert.equal(await input(page).inputValue(), '用户1尚未保存的草稿', 'reload must restore draft in same tab')
    await button(page, '查看本题解释').click()
    await panel(page).getByText(reference, { exact: true }).waitFor({ state: 'visible' })
    assert.equal(await input(page).inputValue(), '用户1尚未保存的草稿')
    await button(page, '保存回答').click()
    await panel(page).getByText('保存前已请求查看本题解释', { exact: true }).waitFor({ state: 'visible' })
    assert.equal(await page.evaluate(() => sessionStorage.getItem('aikb.learning.draft.v1:1:502')), null)
    console.log('PASS: owned drafts restore after section switch and reload; explanation request recorded honestly')

    const owner2 = record(502, 2)
    state.records.set('2:502', owner2)
    await page.evaluate(() => {
      sessionStorage.setItem('aikb.learning.draft.v1:1:502', '禁止泄漏的用户1草稿')
      localStorage.setItem('akb_token', 'record-smoke-user-2')
    })
    await openChapter(page)
    await loadRecord(page, 502)
    assert.equal(await input(page).inputValue(), '', 'another account must not restore previous owner draft')
    await input(page).fill('用户2的草稿')
    state.errors.get = { code: 404, message: '没有访问此记录的权限 fixture' }
    await loadRecord(page, 502).catch(() => {})
    await panel(page).getByRole('alert').filter({ hasText: '没有访问此记录的权限 fixture' }).waitFor({ state: 'visible' })
    assert.equal(await input(page).count(), 0, 'denied owned GET must not reveal local draft')
    console.log('PASS: draft keys use server user and record IDs; denied GET cannot reveal draft')

    await loadRecord(page, 502)
    assert.equal(await input(page).inputValue(), '用户2的草稿')
    const ordinaryLists = countOp(state, 'list'), ordinaryDeletes = countOp(state, 'delete')
    await confirmDelete(page)
    await input(page).waitFor({ state: 'hidden' })
    assert.equal(state.records.has('2:502'), false)
    assert.equal(countOp(state, 'list'), ordinaryLists, 'ordinary delete needs no extra history GET')
    assert.equal(countOp(state, 'delete'), ordinaryDeletes + 1)
    assert.equal(await page.evaluate(() => sessionStorage.getItem('aikb.learning.draft.v1:2:502')), null)
    console.log('PASS: deletion removes saved record and local draft')

    const delayedCreate = pending()
    state.waits.create = delayedCreate.promise
    const delayedRequest = page.waitForRequest((request) => new URL(request.url()).pathname === '/api/learning/records' && request.method() === 'POST')
    await button(page, '开始记录作答').click()
    await delayedRequest
    await selectChapter(page, '资源授权')
    await button(page, '开始记录作答').waitFor({ state: 'visible' })
    const delayedResponse = page.waitForResponse((reply) => new URL(reply.url()).pathname === '/api/learning/records' && reply.request().method() === 'POST')
    delayedCreate.release()
    await delayedResponse
    await page.waitForTimeout(100)
    assert.equal(await input(page).count(), 0, 'old chapter response must not populate current chapter')
    console.log('PASS: in-flight create response is isolated on chapter switch')

    const accountWait = pending()
    state.waits.get = accountWait.promise
    await showHistory(page)
    const accountRequest = page.waitForRequest((request) => new URL(request.url()).pathname === '/api/learning/records/503')
    await panel(page).getByRole('button', { name: /记录 #503：/ }).click()
    await accountRequest
    await page.evaluate(() => localStorage.setItem('akb_token', 'record-smoke-user-1'))
    const accountResponse = page.waitForResponse((reply) => new URL(reply.url()).pathname === '/api/learning/records/503')
    accountWait.release()
    await accountResponse
    await page.waitForTimeout(100)
    assert.equal(await input(page).count(), 0, 'response belonging to previous token must not restore a draft')
    await absent(page, '学习记录问题 503')
    console.log('PASS: changing account token while GET is in flight rejects old account data')
    assert.deepEqual(state.unexpected, [])
    assert.deepEqual(browserErrors, [])

    const accountContext = await isolatedContext(browser)
    const accountState = await fixture(accountContext)
    accountState.records.set('2:501', record(501, 2))
    const accountPage = await accountContext.newPage()
    await openChapter(accountPage)
    await button(accountPage, '开始记录作答').click()
    await input(accountPage).waitFor({ state: 'visible' })
    await input(accountPage).fill('另一标签页切换账户时不应继续显示的草稿')
    const switchTab = await accountContext.newPage()
    await switchTab.goto(`${baseUrl}/__fixture-account-switch`)
    await switchTab.evaluate(() => localStorage.setItem('akb_token', 'record-smoke-user-2'))
    await input(accountPage).waitFor({ state: 'hidden', timeout: 3000 })
    if (!await panel(accountPage).isVisible()) {
      await accountPage.locator('.outline-btn').click()
      await selectChapter(accountPage, 'JWT 认证')
    }
    await button(accountPage, '开始记录作答').waitFor({ state: 'visible' })
    await loadRecord(accountPage, 501)
    assert.equal(await input(accountPage).inputValue(), '', 'storage identity changes must not keep prior owner draft visible')
    assert.deepEqual(accountState.unexpected, [])
    console.log('PASS: account change in another browser tab immediately clears previous owner draft')

    const disabledContext = await isolatedContext(browser)
    const disabled = await fixture(disabledContext, false)
    const disabledPage = await disabledContext.newPage()
    await openChapter(disabledPage)
    await panel(disabledPage).getByText('学习记录暂未启用，可继续使用章节自查。', { exact: true }).waitFor({ state: 'visible' })
    assert.equal(await input(disabledPage).count(), 0)
    assert.equal(await button(disabledPage, '开始记录作答').count(), 0)
    await disabledPage.getByRole('button', { name: '出一道自查题', exact: true }).waitFor({ state: 'visible' })
    assert.deepEqual(disabled.unexpected, [])
    console.log('PASS: disabled records fall back to existing chapter self-check')

    const unavailableContext = await isolatedContext(browser)
    const unavailable = await fixture(unavailableContext)
    unavailable.available = false
    const unavailablePage = await unavailableContext.newPage()
    await openChapter(unavailablePage)
    await panel(unavailablePage).getByText('学习记录暂时不可用，可继续使用章节自查。', { exact: true }).waitFor({ state: 'visible' })
    assert.equal(await input(unavailablePage).count(), 0)
    assert.equal(await button(unavailablePage, '开始记录作答').count(), 0)
    assert.deepEqual(unavailable.unexpected, [])
    console.log('PASS: unavailable persistence never accepts an answer')

    const storageContext = await isolatedContext(browser)
    const storage = await fixture(storageContext)
    await storageContext.addInitScript(() => {
      Object.defineProperty(window, 'sessionStorage', { get() { throw new Error('fixture storage unavailable') } })
    })
    const storagePage = await storageContext.newPage()
    await openChapter(storagePage)
    await button(storagePage, '开始记录作答').click()
    await input(storagePage).waitFor({ state: 'visible' })
    await panel(storagePage).getByText('本机草稿暂存不可用，请及时保存回答。', { exact: true }).waitFor({ state: 'visible' })
    await input(storagePage).fill('不能暂存草稿时仍可明确保存回答。')
    await button(storagePage, '保存回答').click()
    await panel(storagePage).locator('.record-saved-answer').waitFor({ state: 'visible' })
    assert.equal(storage.records.get('1:501').answer, '不能暂存草稿时仍可明确保存回答。')
    assert.deepEqual(storage.unexpected, [])
    console.log('PASS: blocked local storage shows warning and still permits explicit server save')

    const mobileContext = await isolatedContext(browser, { viewport: { width: 375, height: 812 }, isMobile: true, hasTouch: true })
    const mobile = await fixture(mobileContext)
    const mobilePage = await mobileContext.newPage()
    await openChapter(mobilePage)
    await button(mobilePage, '开始记录作答').click()
    await input(mobilePage).waitFor({ state: 'visible' })
    await input(mobilePage).fill('JWT 用于确认身份；还需要根据当前用户检查资源归属。')
    await panel(mobilePage).scrollIntoViewIfNeeded()
    const fit = await panel(mobilePage).evaluate((element) => {
      const bounds = element.getBoundingClientRect()
      return { left: bounds.left, right: bounds.right, width: window.innerWidth, scrollWidth: element.scrollWidth, clientWidth: element.clientWidth }
    })
    assert.ok(fit.left >= -1 && fit.right <= fit.width + 1 && fit.scrollWidth <= fit.clientWidth + 1, `mobile overflow: ${JSON.stringify(fit)}`)
    const outputDir = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/output/playwright')
    await fs.mkdir(outputDir, { recursive: true })
    const screenshot = path.join(outputDir, 'learning-records-mobile.png')
    await mobilePage.screenshot({ path: screenshot, fullPage: true })
    assert.deepEqual(mobile.unexpected, [])
    console.log(`PASS: 375px mobile records layout fits; screenshot ${screenshot}`)
    for (const code of [503, 401]) {
      await checkPracticeRead(browser, 'history', code, false)
      await checkPracticeRead(browser, 'history', code, true)
    }
    await checkPracticeRead(browser, 'status', 503, false)
    await checkPracticeRead(browser, 'status', 503, true)
    await checkPracticeRead(browser, 'detail', 401, false)
    await checkPracticeRead(browser, 'detail', 401, true)
    console.log('PASS: learning records browser smoke scenarios (all APIs mocked)')
  } finally { await browser.close(); console.log('BROWSER_CLOSED', !browser.isConnected()) }
}
main().catch((error) => { console.error(error.stack || error); process.exitCode = 1 })
