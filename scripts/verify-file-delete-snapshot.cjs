#!/usr/bin/env node
// One file-list mutation race plus a failed-delete ownership control. No real APIs.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5275'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/file-delete-snapshot-browser')
const ok = data => ({ code: 200, message: 'success', data })
const oldFile = { id: 101, knowledgeId: 1, fileName: 'visible-before-delete.md', fileType: 'text/markdown', status: 'SUCCESS' }
const noteFile = { id: 202, knowledgeId: 1, fileName: 'new-note.md', fileType: 'text/markdown', status: 'SUCCESS' }
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
async function until(check, label) {
  for (let n = 0; n < 400; n++) { if (check()) return; await sleep(20) }
  throw new Error(`Timed out: ${label}`)
}
async function run(browser, failDelete) {
  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1440, height: 1000 } })
  const state = { name: failDelete ? 'failed-delete-control' : 'successful-delete-old-snapshot', requests: [], aborts: [], external: [], unknown: [], errors: [], checks: [], fileGets: 0, posts: 0, deletes: 0, deleted: false }
  let releaseSnapshot
  const snapshotGate = new Promise(resolve => { releaseSnapshot = resolve })
  let heldRequest
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'file-race-fixture-A')
    localStorage.setItem('akb_lang', 'zh')
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    const call = { key: `${request.method()} ${url.pathname}`, authorization: request.headers().authorization || null }
    state.requests.push(call)
    let wire
    if (call.key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic', admin: false })
    else if (call.key === 'GET /api/knowledge/page') wire = ok({ list: [{ id: 1, title: 'Synthetic file race', category: 'fixture' }], total: 1, page: 1, size: 12 })
    else if (call.key === 'GET /api/knowledge/categories') wire = ok([])
    else if (call.key === 'GET /api/knowledge/1') wire = ok({ id: 1, title: 'Synthetic file race', content: '# Body' })
    else if (call.key === 'GET /api/file/list/1') {
      state.fileGets++
      // Capture immutable server snapshot before deletion; only the second read is held.
      const snapshot = state.posts ? (state.deleted ? [noteFile] : [oldFile, noteFile]) : [oldFile]
      call.snapshotIds = snapshot.map(file => file.id)
      wire = ok(JSON.parse(JSON.stringify(snapshot)))
      if (state.fileGets === 2) { heldRequest = request; await snapshotGate }
    } else if (call.key === 'POST /api/knowledge/1/note') {
      state.posts++
      call.body = request.postDataJSON()
      wire = ok(null)
    } else if (call.key === 'DELETE /api/file/101') {
      state.deletes++
      if (failDelete) wire = { code: 503, message: 'SYNTHETIC_DELETE_FAILED', data: null }
      else { state.deleted = true; wire = ok(null) }
    } else { state.unknown.push(call.key); return route.abort() }
    try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) }) }
    catch (error) { if (!request.failure()) state.errors.push(error.message) }
  })
  const page = await context.newPage()
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('requestfailed', request => state.aborts.push({ key: `${request.method()} ${new URL(request.url()).pathname}`, error: request.failure()?.errorText }))
  const check = (label, pass) => state.checks.push({ label, pass })
  const row = name => page.locator('.file-row').filter({ hasText: name })
  try {
    await page.goto(`${base}/knowledge`)
    await page.locator('.card-main').first().click()
    await row(oldFile.fileName).waitFor()
    await page.locator('.detail-header').getByRole('button', { name: '新建笔记', exact: true }).click()
    const dialog = page.locator('.el-dialog:visible')
    await dialog.locator('input').fill('new-note')
    await dialog.locator('textarea').fill('# Synthetic new note')
    await dialog.getByRole('button', { name: '创建并入库', exact: true }).click()
    await until(() => heldRequest, 'note-created event starts second list GET')
    await dialog.waitFor({ state: 'hidden' })
    check('real note submit starts held GET while existing file stays visible', state.posts === 1 && await row(oldFile.fileName).isVisible())
    await row(oldFile.fileName).locator('.delete-btn').click()
    await page.locator('.el-message-box').getByRole('button', { name: '确定', exact: true }).click()
    await until(() => state.deletes === 1, 'one synthetic file delete')
    if (!failDelete) await row(oldFile.fileName).waitFor({ state: 'hidden' })
    else await page.getByText('SYNTHETIC_DELETE_FAILED', { exact: true }).waitFor()
    state.beforeRelease = { visibleOld: await row(oldFile.fileName).isVisible(), fileGets: state.fileGets, heldGetFailed: heldRequest.failure()?.errorText || null }
    releaseSnapshot()
    await page.waitForTimeout(350)
    state.afterRelease = { visibleOld: await row(oldFile.fileName).isVisible(), visibleNote: await row(noteFile.fileName).isVisible(), fileGets: state.fileGets }
    if (failDelete) {
      check('failed delete keeps existing file before snapshot release', state.beforeRelease.visibleOld)
      check('failed delete does not cancel valid current list request', state.beforeRelease.heldGetFailed === null)
      check('valid note snapshot remains usable after failed delete', state.afterRelease.visibleOld && state.afterRelease.visibleNote && state.fileGets === 2)
    } else {
      check('successful delete immediately removes visible file', !state.beforeRelease.visibleOld && state.deleted)
      check('deleted file never reappears after pre-delete GET resolves', !state.afterRelease.visibleOld)
      check('new note remains represented by current list', state.afterRelease.visibleNote)
    }
    await page.screenshot({ path: path.join(out, `${state.name}.png`), fullPage: true })
  } catch (error) {
    state.error = error.message
    check('scenario completed', false)
  } finally {
    releaseSnapshot()
    await context.close()
    state.contextClosed = true
  }
  return state
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' })
  const results = []
  try { results.push(await run(browser, false)); results.push(await run(browser, true)) }
  finally {
    await browser.close()
    await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ base, results, browserClosed: !browser.isConnected() }, null, 2))
  }
  for (const result of results) console.log(result.name, JSON.stringify(result.checks), result.error || '')
  if (results.some(result => result.checks.some(check => !check.pass) || result.external.length || result.unknown.length || result.errors.length)) process.exitCode = 1
}
main().catch(error => { console.error(error); process.exitCode = 1 })
