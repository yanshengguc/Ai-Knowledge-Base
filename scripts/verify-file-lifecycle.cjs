#!/usr/bin/env node
// Browser integration of real file panels with synthetic same-origin APIs only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || process.env.FILE_LIFECYCLE_BASE_URL || 'http://127.0.0.1:5190'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/file-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const attachment = id => ({ id, knowledgeId: 1, fileName: id === 101 ? 'A-original.md' : 'B-current.md', fileType: 'text/markdown', status: 'SUCCESS' })
const chapter = id => ({ id: id * 10, fileId: id, parentId: null, nodeIndex: 0, level: 1, title: id === 101 ? 'A old chapter' : 'B current chapter', headingPath: 'synthetic heading', sourceChunkCount: 1 })
async function fixture(context) {
  const state = { requests: [], external: [], unexpected: [], errors: [], messages: [], rebuilds: 0, uploads: 0, gets: 0, nodeGets: 0, rebuildGate: null, uploadGate: null, getGate: null, nodeGate: null, closed: false, releases: [] }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'synthetic-lifecycle-user')
    localStorage.setItem('akb_lang', 'zh')
    localStorage.setItem('aikb.ui.theme', 'paper')
    window.__lifecycleMessages = []
    new MutationObserver(records => {
      for (const record of records) for (const added of record.addedNodes) if (added.nodeType === 1) {
        if (added.matches('.el-message')) window.__lifecycleMessages.push(added.textContent)
        for (const message of added.querySelectorAll('.el-message')) window.__lifecycleMessages.push(message.textContent)
      }
    }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const url = new URL(route.request().url()), method = route.request().method()
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    // API handler has its own origin precondition, even if route registrations change.
    assert.equal(url.origin, base)
    const endpoint = `${method} ${url.pathname}`
    state.requests.push(endpoint)
    let data
    if (endpoint === 'GET /api/user/me') data = { id: 1, username: 'Synthetic lifecycle', admin: false }
    else if (endpoint === 'GET /api/knowledge/1') data = { id: 1, title: 'Lifecycle synthetic knowledge', category: 'fixture', content: '# Synthetic content\n\nNo production API is available in this browser.' }
    else if (endpoint === 'GET /api/file/list/1') data = [attachment(101), attachment(202)]
    else if (endpoint === 'GET /api/knowledge/categories') data = []
    else if (endpoint === 'GET /api/knowledge/page') data = { list: [], total: 0, page: 1, size: 12 }
    else if (endpoint === 'GET /api/outline/file/101' || endpoint === 'GET /api/outline/file/202') { const id = Number(url.pathname.split('/').pop()); data = { fileId: id, nodeCount: 1, nodes: [chapter(id)] } }
    else if (endpoint === 'GET /api/outline/node/1010' || endpoint === 'GET /api/outline/node/2020') {
      const id = Number(url.pathname.split('/').pop()) / 10
      if (id === 101 && state.nodeGate) {
        const gate = state.nodeGate
        state.nodeGets++
        await gate.promise
        if (gate.aborted || state.closed) return
      }
      data = { ...chapter(id), sourceChunks: [{ chunkId: id * 100, chunkIndex: 0, contentLength: 32, preview: id === 101 ? 'A old source' : 'B current source' }] }
    }
    else if (endpoint === 'POST /api/outline/file/101/rebuild') { state.rebuilds++; if (state.rebuildGate) await state.rebuildGate.promise; data = 1 }
    else if (endpoint === 'POST /api/file/upload/1') { state.uploads++; if (state.uploadGate) await state.uploadGate.promise; data = { id: 301, knowledgeId: 1, fileName: 'synthetic-upload.md', status: 'PROCESSING' } }
    else if (endpoint === 'GET /api/file/301') {
      state.gets++
      if (state.getGate) {
        const gate = state.getGate
        await gate.promise
        if (gate.aborted || state.closed) return
      }
      data = { id: 301, knowledgeId: 1, fileName: 'synthetic-upload.md', status: 'PROCESSING' }
    }
    else if (endpoint === 'GET /api/file/202/content') data = { id: 202, fileName: 'B-current.md', fileType: 'text/markdown', content: '# B current chapter\n\nB current original.' }
    else if (endpoint === 'GET /api/learning/records/status') data = { enabled: false, available: false }
    else if (['GET /api/learning/feedback/status', 'GET /api/learning/feedback/history/status', 'GET /api/learning/records/attempts/status'].includes(endpoint)) data = false
    else { state.unexpected.push(endpoint); return route.abort() }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(ok(data)) })
  })
  state.gate = name => { const gate = deferred(); state[name] = gate; state.releases.push(gate.resolve); return gate }
  return state
}
async function waitFor(check, label) {
  const deadline = Date.now() + 8000
  while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 20)) }
}
async function shot(page, name) { await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true }) }
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  const abortedNodeRequests = []
  const abortedFileRequests = []
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', req => {
    const pathname = new URL(req.url()).pathname
    if (pathname === '/api/outline/node/1010') {
      abortedNodeRequests.push(req.failure()?.errorText || 'failed')
    } else if (pathname === '/api/file/301') {
      abortedFileRequests.push(req.failure()?.errorText || 'failed')
    }
  })
  try {
    // Load both lazy routes before holding requests; Vite may reload on first dependency optimization.
    await page.goto(`${base}/knowledge`)
    await page.locator('.knowledge-list .empty').waitFor()
    await page.goto(`${base}/knowledge/1`)
    await page.locator('.file-row').filter({ hasText: 'A-original.md' }).locator('.outline-btn').click()
    await page.locator('.op-node-label').filter({ hasText: 'A old chapter' }).waitFor()
    const rebuild = state.gate('rebuildGate')
    await page.getByRole('button', { name: '重建大纲', exact: true }).click()
    await page.locator('.el-message-box').getByRole('button', { name: '确定', exact: true }).click()
    await waitFor(() => state.rebuilds === 1, 'one synthetic rebuild POST')
    await page.locator('.study-drawer .op-close').click()
    await page.locator('.study-drawer').waitFor({ state: 'hidden' })
    await page.locator('.file-row').filter({ hasText: 'B-current.md' }).locator('.outline-btn').click()
    await page.locator('.op-node-label').filter({ hasText: 'B current chapter' }).click()
    await page.locator('.op-detail-title').filter({ hasText: 'B current chapter' }).waitFor()
    const treesBefore = state.requests.filter(x => x.startsWith('GET /api/outline/file/')).length
    const completed = page.waitForResponse(r => new URL(r.url()).pathname === '/api/outline/file/101/rebuild')
    rebuild.resolve(); await completed
    await page.waitForTimeout(150) // Allow late continuation and Vue rendering to settle.
    assert.equal(await page.locator('.op-node-label').filter({ hasText: 'A old chapter' }).count(), 0)
    assert.equal(await page.locator('.op-detail-title').filter({ hasText: 'B current chapter' }).count(), 1)
    assert.equal(state.requests.filter(x => x.startsWith('GET /api/outline/file/')).length, treesBefore)
    assert.equal(state.rebuilds, 1)
    assert.equal((await page.evaluate(() => window.__lifecycleMessages)).filter(x => x.includes('已重建')).length, 0)
    await shot(page, `${device}-B-preserved`)
    result.checks.push('late A rebuild preserves B tree/title/selected chapter, no extra tree GET or success message')
    await page.locator('.op-chunk').click()
    await page.locator('.markdown-preview').filter({ hasText: 'B current original.' }).waitFor()
    await shot(page, `${device}-B-original`)
    await page.locator('.el-drawer__close-btn:visible').last().click()
    await page.locator('.study-drawer .op-close').click()
    await page.locator('.study-drawer').waitFor({ state: 'hidden' })
    result.checks.push('current B source preview remains usable')

    await page.locator('.file-row').filter({ hasText: 'A-original.md' }).locator('.outline-btn').click()
    await page.locator('.op-node-label').filter({ hasText: 'A old chapter' }).waitFor()
    await page.getByRole('button', { name: '重建大纲', exact: true }).click()
    await page.locator('.el-message-box').waitFor({ state: 'visible' })
    await page.evaluate(() => {
      const token = localStorage.getItem('akb_token')
      localStorage.clear()
      if (token) localStorage.setItem('akb_token', token)
      localStorage.setItem('akb_lang', 'zh')
      localStorage.setItem('aikb.ui.theme', 'paper')
      window.dispatchEvent(new StorageEvent('storage', { key: null, storageArea: localStorage }))
    })
    await page.locator('.el-message-box').waitFor({ state: 'hidden' })
    await page.locator('.study-drawer').waitFor({ state: 'hidden' })
    assert.equal(state.rebuilds, 1)
    assert.deepEqual(state.errors, [])
    await shot(page, `${device}-clear-same-token`)
    result.checks.push('cross-tab localStorage.clear with same-token restore closes rebuild confirm and outline drawer')

    const msgsBeforeAbort = (await page.evaluate(() => window.__lifecycleMessages)).length
    const nodeGate = state.gate('nodeGate')
    await page.locator('.file-row').filter({ hasText: 'A-original.md' }).locator('.outline-btn').click()
    await page.locator('.op-node-label').filter({ hasText: 'A old chapter' }).click()
    await waitFor(() => state.nodeGets === 1, 'one gated node detail GET')
    await page.locator('.study-drawer .op-close').click()
    await page.locator('.study-drawer').waitFor({ state: 'hidden' })
    await waitFor(() => abortedNodeRequests.length === 1, 'aborted in-flight node detail GET')
    nodeGate.aborted = true
    nodeGate.resolve()
    state.nodeGate = null
    await page.waitForTimeout(100)
    assert.equal((await page.evaluate(() => window.__lifecycleMessages)).length, msgsBeforeAbort)
    assert.deepEqual(state.errors, [])
    await shot(page, `${device}-aborted-node-detail`)
    result.checks.push('closing drawer aborts in-flight node detail GET without error toast')

    const upload = state.gate('uploadGate')
    await page.locator('input[type=file]').setInputFiles({ name: 'synthetic-upload.md', mimeType: 'text/markdown', buffer: Buffer.from('# Synthetic upload only') })
    await page.getByRole('button', { name: '上传并处理', exact: true }).click()
    await waitFor(() => state.uploads === 1, 'one synthetic upload POST')
    await page.locator('.detail-header').getByRole('button', { name: '返回', exact: true }).click()
    await page.waitForURL(`${base}/knowledge`)
    const accepted = page.waitForResponse(r => new URL(r.url()).pathname === '/api/file/upload/1')
    upload.resolve(); await accepted; await page.waitForTimeout(2300)
    assert.equal(state.gets, 0)
    assert.equal((await page.evaluate(() => window.__lifecycleMessages)).filter(x => x.includes('上传成功') || x.includes('文档处理完成')).length, 0)
    await shot(page, `${device}-left-upload`)
    result.checks.push('late accepted upload after real navigation starts no GET and emits no upload success')

    state.uploadGate = null
    await page.goto(`${base}/knowledge/1`)
    const get = state.gate('getGate')
    await page.locator('input[type=file]').setInputFiles({ name: 'synthetic-upload.md', mimeType: 'text/markdown', buffer: Buffer.from('# Second synthetic upload') })
    await page.getByRole('button', { name: '上传并处理', exact: true }).click()
    await waitFor(() => state.gets === 1, 'first processing GET')
    const msgsBeforeAbortPoll = (await page.evaluate(() => window.__lifecycleMessages)).length
    await page.locator('.detail-header').getByRole('button', { name: '返回', exact: true }).click()
    await page.waitForURL(`${base}/knowledge`)
    await waitFor(() => abortedFileRequests.length === 1, 'aborted in-flight file poll GET on navigation')
    get.aborted = true
    get.resolve()
    state.getGate = null
    await page.waitForTimeout(2300)
    assert.equal(state.gets, 1)
    assert.equal(state.uploads, 2)
    assert.equal((await page.evaluate(() => window.__lifecycleMessages)).length, msgsBeforeAbortPoll)
    assert.deepEqual(state.errors, [])
    await shot(page, `${device}-left-poll`)
    result.checks.push('in-flight PROCESSING response after real navigation starts no next GET')

    await page.goto(`${base}/knowledge/1`)
    const clearPollGate = state.gate('getGate')
    await page.locator('input[type=file]').setInputFiles({ name: 'synthetic-upload.md', mimeType: 'text/markdown', buffer: Buffer.from('# Third synthetic upload') })
    await page.getByRole('button', { name: '上传并处理', exact: true }).click()
    await page.locator('.file-status').waitFor({ state: 'visible' })
    await waitFor(() => state.gets === 2, 'second processing GET')
    const msgsBeforeClearPoll = (await page.evaluate(() => window.__lifecycleMessages)).length
    await page.evaluate(() => {
      const token = localStorage.getItem('akb_token')
      localStorage.clear()
      if (token) localStorage.setItem('akb_token', token)
      localStorage.setItem('akb_lang', 'zh')
      localStorage.setItem('aikb.ui.theme', 'paper')
      window.dispatchEvent(new StorageEvent('storage', { key: null, storageArea: localStorage }))
    })
    await waitFor(() => abortedFileRequests.length === 2, 'aborted in-flight file poll GET on cross-tab clear-same-token')
    await page.locator('.file-status').waitFor({ state: 'hidden' })
    clearPollGate.aborted = true
    clearPollGate.resolve()
    state.getGate = null
    await page.waitForTimeout(2300)
    assert.equal(state.gets, 2)
    assert.equal(state.uploads, 3)
    assert.equal((await page.evaluate(() => window.__lifecycleMessages)).length, msgsBeforeClearPoll)
    assert.deepEqual(state.errors, [])
    await shot(page, `${device}-clear-same-token-poll`)
    result.checks.push('cross-tab localStorage.clear with same-token restore aborts in-flight file poll GET and clears status')
    assert.deepEqual(state.external, []); assert.deepEqual(state.unexpected, []); assert.deepEqual(state.errors, [])
    return { ...result, requests: state.requests, rebuilds: state.rebuilds, uploads: state.uploads, fileGets: state.gets, external: state.external, unexpected: state.unexpected, errors: state.errors }
  } catch (error) {
    await shot(page, `${device}-failure`).catch(() => {})
    throw Object.assign(error, { evidence: { ...result, requests: state.requests, external: state.external, unexpected: state.unexpected, errors: state.errors } })
  } finally { state.closed = true; state.releases.forEach(release => release()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const name of ['OutlinePanel.vue', 'FileUploadPanel.vue']) sources[name] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '../frontend/src/views/knowledge/components', name))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' })
  const results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} file lifecycle browser checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
