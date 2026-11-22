#!/usr/bin/env node
// Real project FileList/selection-locate entrances, synthetic HTTP, actual Axios aborts.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5192'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/file-preview-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const names = { 101: 'A-original.md', 202: 'B-current.md', 303: 'Unsupported.pdf' }
const body = id => id === 101 ? [
  '# A original', 'Unique located phrase.', '**Normal Markdown** content.',
  '```js\nconst answer = 42\n```', '```unregistered\n<b>literal</b>\n```',
  '<p onclick="window.__previewUnsafe = true">Safe content</p>',
  '<a href="javascript:void(0)">Unsafe link</a>',
].join('\n\n') : '# B current\n\nB current original.'
const content = id => ok({ id, fileName: names[id], fileType: id === 303 ? 'application/pdf' : 'text/markdown', content: id === 303 ? null : body(id) })
async function fixture(context) {
  const state = { requests: [], external: [], unknown: [], errors: [], aborted: [], releaseAfterAbort: [], queues: new Map(), held: [], expectedAbort: new Set(), active: new Map(), missingLocate: false, closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'preview-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__previewMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) {
      if (node.matches('.el-message')) window.__previewMessages.push(node.textContent)
      for (const message of node.querySelectorAll('.el-message')) window.__previewMessages.push(message.textContent)
    } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    assert.equal(url.origin, base)
    const key = `${request.method()} ${url.pathname}`
    state.requests.push(key)
    let data
    if (key === 'GET /api/user/me') data = ok({ id: 1, username: 'Synthetic preview', admin: false })
    else if (key === 'GET /api/graph') data = ok({ nodes: [], edges: [] })
    else if (key === 'GET /api/knowledge') data = ok([{ id: 1, title: 'Preview synthetic knowledge' }])
    else if (key === 'GET /api/knowledge/page') data = ok({ list: [{ id: 1, title: 'Preview synthetic knowledge', category: 'fixture' }], total: 1, page: 1, size: 12 })
    else if (key === 'GET /api/knowledge/categories') data = ok([])
    else if (key === 'GET /api/knowledge/1') data = ok({ id: 1, title: 'Preview synthetic knowledge', content: '# Knowledge source\n\nUnique located phrase.\n\nSelect the first paragraph to locate its original.' })
    else if (key === 'GET /api/file/list/1') data = ok([101, 202, 303].map(id => ({ id, knowledgeId: 1, fileName: names[id], fileType: id === 303 ? 'application/pdf' : 'text/markdown', status: 'SUCCESS' })))
    else if (key === 'POST /api/retrieval/locate') data = ok([{ fileId: 101, fileName: names[101], chunkId: 1001, chunkIndex: 0, score: 1, content: state.missingLocate ? 'Absent <img src=x onerror=alert(1)> snippet' : 'Unique located phrase.' }])
    else if (/^GET \/api\/file\/(101|202|303)\/content$/.test(key)) {
      const id = Number(url.pathname.split('/')[3]), plan = state.queues.get(id)?.shift()
      if (plan) {
        plan.request = request; state.active.set(request, plan)
        if (plan.gate) await plan.gate.promise
        data = plan.data
      } else data = content(id)
      try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(data) }) }
      catch (error) {
        const aborted = state.expectedAbort.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED'
        if (aborted) state.releaseAfterAbort.push({ url: url.pathname, message: error.message })
        else if (!state.closing) { state.errors.push(`Route fulfill: ${error.message}`); throw error }
      }
      return
    } else { state.unknown.push(key); return route.abort() }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(data) })
  })
  state.plan = (id, data, hold = true) => {
    const plan = { data, gate: hold ? pending() : null, request: null }; const queue = state.queues.get(id) || []
    queue.push(plan); state.queues.set(id, queue); state.held.push(plan); return plan
  }
  state.expectAbort = plan => { assert.ok(plan.request, 'held request must have entered real route'); state.expectedAbort.add(plan.request) }
  return state
}
async function until(check, label) { const deadline = Date.now() + 8000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 15)) } }
const drawer = page => page.locator('.el-drawer:visible').filter({ has: page.locator('.fp-header') })
async function open(page, id) { await page.locator('.file-row').filter({ hasText: names[id] }).locator('.preview-btn').click(); await drawer(page).waitFor() }
async function close(page, escape = false) { if (escape) await page.keyboard.press('Escape'); else await drawer(page).locator('.el-drawer__close-btn').click(); await drawer(page).waitFor({ state: 'hidden' }) }
async function screenshot(page, name) { await page.locator('.el-message').last().waitFor({ state: 'hidden', timeout: 6000 }); await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true }) }
const messages = page => page.evaluate(() => window.__previewMessages)
// This browser smoke runs against Vite dev. Production chunk reachability is measured from the build manifest.
async function coldPreview(page, state) {
  const rendererRequests = []
  page.on('request', req => {
    const url = new URL(req.url())
    if (url.origin === base && url.pathname === '/src/utils/markdown.ts') rendererRequests.push(url.pathname)
  })
  await page.goto(base + '/graph')
  await page.locator('.graph-empty').waitFor()
  assert.deepEqual(rendererRequests, [], 'cold graph eagerly loaded the Markdown renderer')
  await page.goto(base + '/tree?knowledgeId=1')
  const treeFile = id => page.locator('.tree-node').getByText(names[id], { exact: true })
  await treeFile(101).waitFor()
  assert.deepEqual(rendererRequests, [], 'cold tree eagerly loaded the Markdown renderer')
  await treeFile(303).click()
  await drawer(page).locator('.el-empty').waitFor()
  await close(page)
  state.plan(202, ok({ ...content(202).data, content: '' }), false)
  const emptyResponse = page.waitForResponse(response => response.url() === base + '/api/file/202/content')
  await treeFile(202).click()
  assert.equal((await (await emptyResponse).json()).data.content, '')
  await drawer(page).locator('.markdown-preview:empty').waitFor({ state: 'attached' })
  assert.deepEqual(rendererRequests, [], 'empty and unsupported previews must not load the renderer')
  await close(page)
  const get = state.plan(101, content(101))
  await treeFile(101).click()
  await until(() => get.request, 'first nonempty preview GET')
  assert.deepEqual(rendererRequests, [], 'null, empty or pending content loaded the renderer')
  get.gate.resolve()
  const article = drawer(page).locator('.markdown-preview')
  await article.locator('code.hljs.language-js .hljs-keyword').filter({ hasText: 'const' }).waitFor()
  assert.ok(rendererRequests.length > 0, 'first nonempty preview must load the real renderer')
  const plain = article.locator('code.language-unregistered')
  assert.equal((await plain.innerText()).trim(), '<b>literal</b>')
  assert.equal(await plain.locator('b').count(), 0)
  await article.getByText('Safe content', { exact: true }).waitFor()
  assert.equal(await article.locator('[onclick]').count(), 0)
  assert.equal(await article.getByText('Unsafe link', { exact: true }).getAttribute('href'), null)
  await close(page)
  return rendererRequests.slice()
}
async function locate(page) {
  await page.locator('.detail-content p').first().evaluate(element => element.scrollIntoView({ block: 'center', behavior: 'instant' }))
  await page.waitForTimeout(100) // Complete scrolling before the app's selectionchange/mouseup listeners run.
  await page.evaluate(() => {
    const paragraph = document.querySelector('.detail-content p'), range = document.createRange(); range.selectNodeContents(paragraph)
    const selection = getSelection(); selection.removeAllRanges(); selection.addRange(range)
    document.dispatchEvent(new MouseEvent('mouseup', { bubbles: true }))
  })
  const button = page.locator('.selection-locate-btn')
  await button.waitFor(); await page.waitForTimeout(50)
  const rectangle = await button.boundingBox()
  assert.ok(rectangle && rectangle.y >= 0 && rectangle.y + rectangle.height <= page.viewportSize().height)
  // Locator.click may auto-scroll, which intentionally hides this particular floating control.
  await page.mouse.click(rectangle.x + rectangle.width / 2, rectangle.y + rectangle.height / 2)
  await page.locator('.locate-item').getByRole('button', { name: '查看原文', exact: true }).click()
}
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', request => {
    if (state.expectedAbort.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') state.aborted.push(new URL(request.url()).pathname)
    else if (!state.closing) state.errors.push(`Unexpected request failure: ${request.url()} ${request.failure()?.errorText}`)
  })
  try {
    result.coldRendererRequests = await coldPreview(page, state)
    result.checks.push('cold graph/tree, unsupported, empty and pending body defer renderer; first nonempty body highlights, escapes and sanitizes')
    // Warm list/detail/locate modules before delayed responses; Vite may reload on initial optimization.
    await page.goto(`${base}/knowledge/1`); await page.locator('.file-row').first().waitFor()
    await page.goto(`${base}/knowledge`); await page.locator('.card-main').click(); await page.locator('.file-row').first().waitFor()
    const a = state.plan(101, { code: 500, message: 'obsolete A server error' }), b = state.plan(202, content(202))
    const beforeClose = (await messages(page)).length
    await open(page, 101); await until(() => a.request, 'held A request'); state.expectAbort(a); await close(page)
    await until(() => state.aborted.length === 1, 'A aborted by real close')
    await open(page, 202); await until(() => b.request, 'held B request'); a.gate.resolve(); await page.waitForTimeout(100)
    assert.equal(await drawer(page).locator('.fp-state .is-loading').count(), 1)
    assert.equal((await messages(page)).length, beforeClose)
    b.gate.resolve(); await drawer(page).locator('.markdown-preview').filter({ hasText: 'B current original.' }).waitFor()
    await screenshot(page, `${device}-B-preserved`); await close(page)
    result.checks.push('real close aborts old error; opening B keeps loading/body and no shared/component toast')

    const oldSame = state.plan(101, { code: 401, message: 'obsolete same-file unauthorized' })
    await open(page, 101); await until(() => oldSame.request, 'same-file old request'); state.expectAbort(oldSame); await close(page, true)
    await until(() => state.aborted.length === 2, 'Escape aborts old request')
    await open(page, 101); oldSame.gate.resolve(); await drawer(page).locator('.markdown-preview').filter({ hasText: 'Unique located phrase.' }).waitFor()
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), 'preview-synthetic-A')
    assert.equal((await messages(page)).length, beforeClose); await close(page)
    result.checks.push('Escape then same-file reopen ignores cancelled old 401 and preserves current content/auth')

    const leaving = state.plan(101, { code: 500, message: 'obsolete after route leave' })
    await open(page, 101); await until(() => leaving.request, 'pending before route leave'); state.expectAbort(leaving)
    await page.goBack(); await page.waitForURL(`${base}/knowledge`)
    await until(() => state.aborted.length === 3, 'route unmount aborts preview')
    leaving.gate.resolve(); await page.waitForTimeout(100); assert.equal((await messages(page)).length, beforeClose)
    assert.equal(await drawer(page).count(), 0); result.checks.push('real history navigation unmount aborts request without late failure UI')

    await page.locator('.card-main').click(); await page.locator('.file-row').first().waitFor()
    state.plan(101, { code: 500, message: 'Current preview error' }, false)
    const beforeCurrent = (await messages(page)).length
    await open(page, 101); await drawer(page).getByRole('button', { name: '重试', exact: true }).waitFor()
    assert.equal((await messages(page)).length - beforeCurrent, 2)
    await drawer(page).getByRole('button', { name: '重试', exact: true }).click()
    await drawer(page).locator('.markdown-preview strong').filter({ hasText: 'Normal Markdown' }).waitFor()
    await screenshot(page, `${device}-retry-recovered`); await close(page)
    result.checks.push('current actual wire failure remains visible; real retry restores Markdown')

    await open(page, 303); await drawer(page).locator('.el-empty').filter({ hasText: '该格式暂不支持在线预览' }).waitFor()
    await screenshot(page, `${device}-unsupported`); await close(page)
    result.checks.push('current null content retains unsupported state')

    await locate(page)
    await drawer(page).locator('.fp-locate-highlight').filter({ hasText: 'Unique located phrase.' }).waitFor()
    assert.equal(await drawer(page).locator('.fp-locate-banner').count(), 0)
    await screenshot(page, `${device}-locate-highlight`); await close(page)
    await page.locator('.el-dialog__headerbtn:visible').click()
    result.checks.push('real selected-text locate entrance highlights original text')

    state.missingLocate = true; await locate(page)
    await drawer(page).locator('.fp-locate-banner').waitFor()
    assert.match(await drawer(page).locator('.fp-locate-snippet').innerText(), /<img src=x onerror=alert\(1\)>/)
    assert.equal(await drawer(page).locator('.fp-locate-banner img').count(), 0)
    await screenshot(page, `${device}-locate-fallback`); await close(page)
    result.checks.push('unmatched locate preserves escaped snippet fallback')
    assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    return { ...result, requests: state.requests, expectedAbortedRequests: state.aborted, releaseAfterAbort: state.releaseAfterAbort, external: state.external, unknown: state.unknown, errors: state.errors }
  } catch (error) { await screenshot(page, `${device}-failure`).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, expectedAbortedRequests: state.aborted, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.held.forEach(plan => plan.gate?.resolve()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const file of ['frontend/src/views/knowledge/components/FilePreview.vue', 'frontend/scripts/test-file-preview.mjs', 'scripts/verify-file-preview.cjs', 'frontend/src/api/modules/knowledge.ts']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} file preview browser checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
