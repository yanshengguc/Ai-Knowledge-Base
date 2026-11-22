#!/usr/bin/env node
// Real Vue page, controlled HTTP only; no real model or backend requests.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')
const { fixture } = require('./verify-learning-review-next.cjs')
const ok = data => ({ code: 200, message: 'success', data })
const patch = id => ({ criteriaState: 'available', criteria: [{ point: '区分身份与资源授权', chunkId: id, quote: '身份验证不等于资源授权。' }],
  sources: [{ fileId: 101, chunkId: id, chunkIndex: 0, fileName: '授权资料.md', hash: 'fixture', content: '身份验证不等于资源授权。要核对资源归属。' }] })
const feedback = id => ({ recordId: id, userId: 1, model: 'fixture-model', promptVersion: 'learning-feedback-v1', sourceState: 'current',
  overall: 'acceptable', summary: '这份首次回答与资料一致。', followUp: '',
  items: [{ criterionIndex: 1, point: '区分身份与资源授权', chunkId: id, status: 'supported', answerQuote: `旧答案${id}`,
    sourceQuote: '身份验证不等于资源授权。', reason: '原答与本题资料相符。' }] })
const deferred = () => { let release; const promise = new Promise(resolve => { release = resolve }); return { promise, release } }
async function setup(browser, options = {}) {
  const instance = await fixture(browser, { prepareAnswer: false, recordPatch: options.legacy ? () => ({}) : patch })
  const state = { posts: 0, completed: 0, status: 0, wait: null, enabled: true, malformed: false, fail: false }
  await instance.context.route(/\/api\/learning\/(?:feedback\/status|records\/\d+\/feedback)$/, async route => {
    let response
    if (route.request().method() === 'GET') { state.status++; response = ok(state.enabled) }
    else {
      state.posts++
      const id = Number(new URL(route.request().url()).pathname.split('/')[4])
      const wait = state.wait; state.wait = null
      if (wait) await wait.promise
      const data = feedback(id)
      if (state.malformed) data.items[0].answerQuote = '并不存在的用户原话'
      response = state.fail ? { code: 503, message: 'fixture feedback failure', data: null } : ok(data)
    }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(response) })
    if (route.request().method() === 'POST') state.completed++
  })
  return { ...instance, feedbackState: state }
}
// R24: real Review entry, actual Axios error handling, only HTTP boundary held.
async function checkOwnedReads(browser) {
  const rows = [], base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5174'
  const output = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/output/feedback-reads')
  await fs.mkdir(output, { recursive: true })
  const status = '/api/learning/feedback/status', history = '/api/learning/feedback/history/status', saved = '/api/learning/records/501/feedback/saved'
  const until = async check => { for (let i = 0; i < 160; i++) { if (await check()) return; await new Promise(r => setTimeout(r, 25)) } throw Error('Expected owned feedback read state') }
  for (const [name, target, code, action] of [
    ['status-depart', status, 401, 'depart'], ['history-depart', history, 401, 'depart'], ['saved-depart', saved, 500, 'depart'],
    ['current-status', status, 401, 'current'], ['current-saved', saved, 500, 'current'],
    ['native-clear-restore', saved, 401, 'clear'], ['storage-noise', saved, 200, 'noise'], ['close-reopen', saved, 200, 'close'],
  ]) {
    const row = { name, checks: [], errors: [], unknown: [], external: [], requests: [], contextClosed: false }
    let item, held, closing = false, completed = false
    const gate = deferred(), message = 'R24 synthetic ' + name
    try {
      item = await fixture(browser, { prepareAnswer: false, recordPatch: patch })
      const { page, context } = item
      page.on('pageerror', error => row.errors.push(error.message))
      page.on('console', event => { if (event.type() === 'error') row.errors.push(event.text()) })
      await context.route(/\/api\/learning\/(?:feedback\/(?:history\/)?status|records\/501\/feedback\/saved)$/, async route => {
        const req = route.request(), url = new URL(req.url())
        if (url.origin !== base) { row.external.push(url.href); return route.abort() }
        row.requests.push(req.method() + ' ' + url.pathname)
        if (req.method() !== 'GET') { row.unknown.push(req.method() + ' ' + url.pathname); return route.abort() }
        let body = ok(url.pathname === status ? true : url.pathname === history ? { enabled: true, available: true } : null)
        if (url.pathname === target && !held) { held = req; await gate.promise; body = code === 200 ? body : { code, message, data: null } }
        try { await route.fulfill({ json: body }) }
        catch (error) { if (!closing && req.failure()?.errorText !== 'net::ERR_ABORTED') row.errors.push(error.message) }
        finally { if (req === held) completed = true }
      })
      await page.evaluate(() => {
        window.feedbackTrace = []
        const seen = new WeakSet()
        new MutationObserver(() => document.querySelectorAll('.el-message').forEach(node => {
          if (!seen.has(node)) { seen.add(node); window.feedbackTrace.push(node.textContent) }
        })).observe(document, { subtree: true, childList: true })
      })
      await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
      await until(() => !!held)
      row.checks.push('normal eligible Review child entered target GET')
      if (action === 'depart') {
        await page.locator('.aside').getByRole('menuitem', { name: '知识图谱', exact: true }).click()
        await page.waitForURL(base + '/graph'); await page.locator('.graph-page').waitFor()
        assert.equal(await page.locator('.learning-feedback').count(), 0)
      } else if (action === 'clear') {
        const sibling = await context.newPage(); await sibling.goto(base + '/__r24-storage')
        await page.evaluate(() => {
          window.feedbackNativeClear = false
          window.addEventListener('storage', event => { if (event.key === null && event.storageArea === localStorage) window.feedbackNativeClear = true })
        })
        await sibling.evaluate(() => { localStorage.clear(); localStorage.setItem('akb_token', 'review-next-fixture'); localStorage.setItem('akb_lang', 'zh') })
        await page.waitForFunction(() => window.feedbackNativeClear)
        await sibling.close()
      } else if (action === 'noise') {
        await page.evaluate(() => {
          window.feedbackNoise = []
          window.addEventListener('storage', event => window.feedbackNoise.push([event.storageArea === localStorage ? 'local' : 'session', event.key]))
          const child = document.body.appendChild(document.createElement('iframe'))
          child.contentWindow.sessionStorage.setItem('akb_token', 'session-only'); child.contentWindow.sessionStorage.clear()
          child.contentWindow.localStorage.setItem('r24-unrelated', 'changed')
        })
        await page.waitForFunction(() => [['session', 'akb_token'], ['session', null], ['local', 'r24-unrelated']].every(([area, key]) => window.feedbackNoise.some(([a, k]) => a === area && k === key)))
      } else if (action === 'close') {
        await page.getByRole('button', { name: '收起本题解释', exact: true }).click()
        await page.locator('.learning-feedback').waitFor({ state: 'hidden' })
        await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
        await page.getByRole('button', { name: '生成并保存反馈', exact: true }).waitFor()
      }
      gate.release(); await until(() => completed); await page.waitForTimeout(150)
      row.after = await page.evaluate(() => ({ path: location.pathname, token: localStorage.getItem('akb_token'), messages: window.feedbackTrace }))
      row.aborted = held.failure()?.errorText ?? null
      if (action === 'depart' || action === 'clear' || action === 'close') {
        assert.equal(row.after.token, 'review-next-fixture'); assert.equal(row.after.path, action === 'depart' ? '/graph' : '/review')
        assert.deepEqual(row.after.messages, []); assert.equal(row.aborted, 'net::ERR_ABORTED')
      } else if (action === 'current' && code === 401) {
        await page.waitForURL(base + '/login'); assert.equal(row.after.token, null); assert.ok(row.after.messages.some(m => m.includes(message)))
      } else if (action === 'current') {
        await page.locator('.learning-feedback .feedback-error').filter({ hasText: message }).waitFor()
        assert.equal(row.after.token, 'review-next-fixture'); assert.ok(row.after.messages.some(m => m.includes(message)))
      } else {
        await page.getByRole('button', { name: '生成并保存反馈', exact: true }).waitFor()
        assert.equal(row.aborted, null); assert.deepEqual(row.after.messages, [])
      }
      assert.deepEqual(row.errors, []); assert.deepEqual(row.unknown, []); assert.deepEqual(row.external, []); assert.deepEqual(item.state.unexpected, [])
      assert.ok(row.requests.every(key => key.startsWith('GET ')))
      row.checks.push('controlled old/current response has expected auth, messages and cancellation; zero writes')
      row.passed = true
    } catch (error) { row.passed = false; row.failure = error.stack || error.message }
    finally {
      closing = true; gate.release()
      if (item) { await item.page.screenshot({ path: path.join(output, name + '.png'), fullPage: true }).catch(() => {}); await item.context.close(); row.contextClosed = true }
      rows.push(row); console.log((row.passed ? 'PASS ' : 'FAIL ') + 'R24 ' + name + (row.failure ? ': ' + row.failure : ''))
    }
  }
  await fs.writeFile(path.join(output, 'feedback-read-results.json'), JSON.stringify({ total: rows.length, passed: rows.filter(r => r.passed).length, results: rows }, null, 2))
  assert.ok(rows.every(row => row.passed), 'owned feedback read scenarios must all pass')
}
async function main() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH })
  try {
    if (process.argv[2] !== 'existing') await checkOwnedReads(browser)
    if (process.argv[2] === 'reads') return
    const good = await setup(browser)
    const { page, feedbackState: state } = good
    assert.equal(await page.locator('.learning-feedback').count(), 0)
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    const generate = page.getByRole('button', { name: '生成反馈', exact: true })
    await generate.waitFor()
    assert.equal(state.posts, 0, 'opening explanation never auto-generates feedback')
    const wait = deferred(); state.wait = wait
    await generate.click()
    await page.getByRole('button', { name: '正在生成…', exact: true }).waitFor()
    assert.equal(state.posts, 1)
    wait.release()
    await page.locator('.feedback-result').waitFor()
    assert.equal(await page.locator('.feedback-items blockquote').first().innerText(), '旧答案501')
    assert.equal(await page.locator('.feedback-items blockquote').nth(1).innerText(), '身份验证不等于资源授权。')
    assert.equal(await page.locator('.feedback-follow-up').count(), 0, 'empty follow-up is valid')
    await page.getByRole('button', { name: '我对此反馈有疑问', exact: true }).click()
    assert.equal(await page.getByRole('button', { name: '已标记有疑问', exact: true }).getAttribute('aria-pressed'), 'true')
    assert.equal(await generate.count(), 0, 'no automatic or duplicate regeneration on successful response')
    await page.setViewportSize({ width: 375, height: 900 })
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true)
    const output = path.resolve('frontend/node_modules/.cache/output/playwright')
    await fs.mkdir(output, { recursive: true })
    await page.screenshot({ path: path.join(output, 'learning-feedback-mobile.png'), fullPage: true })
    await page.getByRole('button', { name: '收起本题解释', exact: true }).click()
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    await generate.waitFor()
    assert.equal(await page.locator('.feedback-result').count(), 0, 'ephemeral result is honestly cleared on closing panel')
    assert.equal(state.posts, 1)
    assert.deepEqual(good.state.unexpected, [])
    await good.context.close()
    console.log('PASS explicit first-answer feedback, exact quotes, no automatic call, local objection, close reset, 375px')

    for (const mode of ['fail', 'malformed']) {
      const attempt = await setup(browser)
      attempt.feedbackState[mode] = true
      await attempt.page.getByRole('button', { name: '查看本题解释', exact: true }).click()
      await attempt.page.getByRole('button', { name: '生成反馈', exact: true }).click()
      await attempt.page.locator('.learning-feedback .feedback-error').waitFor()
      assert.equal(await attempt.page.locator('.feedback-result').count(), 0)
      await attempt.page.getByRole('button', { name: '查看旧答案', exact: true }).click()
      assert.equal(await attempt.page.locator('.review-old-answer').innerText(), '旧答案501')
      assert.equal(attempt.feedbackState.posts, 1)
      assert.deepEqual(attempt.state.unexpected, [])
      await attempt.context.close()
      console.log(`PASS ${mode}: cannot show invalid feedback or replace original answer`)
    }
    const late = await setup(browser)
    await late.page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    const waitLate = deferred(); late.feedbackState.wait = waitLate
    await late.page.getByRole('button', { name: '生成反馈', exact: true }).click()
    await late.page.locator('.review-list-item').nth(1).click()
    waitLate.release()
    await late.page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    await late.page.getByRole('button', { name: '生成反馈', exact: true }).waitFor()
    assert.equal(await late.page.locator('.feedback-result').count(), 0, 'late previous-question response is rejected')
    assert.deepEqual(late.state.unexpected, [])
    await late.context.close()
    console.log('PASS question switch rejects late response')

    const identity = await setup(browser)
    await identity.page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    const identityWait = deferred(); identity.feedbackState.wait = identityWait
    await identity.page.getByRole('button', { name: '生成反馈', exact: true }).click()
    await identity.page.getByRole('button', { name: '正在生成…', exact: true }).waitFor()
    await identity.page.evaluate(() => {
      localStorage.setItem('akb_token', 'another-account-fixture')
      window.dispatchEvent(new StorageEvent('storage', { key: 'akb_token', newValue: 'another-account-fixture' }))
    })
    identityWait.release()
    for (let step = 0; step < 80 && !identity.feedbackState.completed; step++) await new Promise(resolve => setTimeout(resolve, 50))
    assert.equal(identity.feedbackState.completed, 1, 'test must finish delivering the old-token response')
    await identity.page.waitForTimeout(100)
    assert.equal(await identity.page.locator('.feedback-result').count(), 0, 'old-token feedback must not enter the new session')
    assert.deepEqual(identity.state.unexpected, [])
    await identity.context.close()
    console.log('PASS account token change rejects completed late response')

    for (const legacy of [false, true]) {
      const disabled = await setup(browser, { legacy })
      disabled.feedbackState.enabled = false
      await disabled.page.getByRole('button', { name: '查看本题解释', exact: true }).click()
      await disabled.page.locator('.review-explanation').waitFor()
      await disabled.page.waitForTimeout(250)
      assert.equal(await disabled.page.getByRole('button', { name: '生成反馈', exact: true }).count(), 0)
      assert.equal(disabled.feedbackState.posts, 0)
      assert.deepEqual(disabled.state.unexpected, [])
      await disabled.context.close()
      console.log(`PASS ${legacy ? 'legacy' : 'disabled'}: no feedback generation`)
    }
  } finally { await browser.close(); console.log('BROWSER_CLOSED', !browser.isConnected()) }
}
main().catch(error => { console.error(error.stack || error); process.exitCode = 1 })
