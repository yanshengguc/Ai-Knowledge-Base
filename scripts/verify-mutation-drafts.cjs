#!/usr/bin/env node
// Real project edit/note dialogs and Detail refresh, synthetic mutation endpoints only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5193'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/mutation-drafts-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
async function fixture(context) {
  const state = { requests: [], bodies: [], external: [], unknown: [], errors: [], held: [], puts: [], notes: [], files: [], persisted: { id: 1, title: 'Original knowledge', category: 'Initial category', content: 'Original content' }, backgroundFailure: false, failedRefreshes: 0, closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    localStorage.setItem('akb_token', 'mutation-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__mutationMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) {
      if (node.matches('.el-message')) window.__mutationMessages.push(node.textContent)
      for (const message of node.querySelectorAll('.el-message')) window.__mutationMessages.push(message.textContent)
    } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { state.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    assert.equal(url.origin, base)
    const key = `${request.method()} ${url.pathname}`
    state.requests.push(key)
    let wire
    if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic mutation', admin: false })
    else if (key === 'GET /api/knowledge/1') {
      if (state.backgroundFailure) { state.backgroundFailure = false; state.failedRefreshes++; wire = { code: 500, message: 'Synthetic background refresh failed', data: null } }
      else wire = ok({ ...state.persisted })
    } else if (key === 'GET /api/file/list/1') wire = ok([...state.files])
    else if (key === 'PUT /api/knowledge/1' || key === 'POST /api/knowledge/1/note') {
      const body = request.postDataJSON(), plan = (request.method() === 'PUT' ? state.puts : state.notes).shift()
      state.bodies.push({ key, body })
      if (plan) { plan.request = request; await plan.gate.promise }
      if (request.method() === 'PUT') state.persisted = { ...state.persisted, ...body, category: body.category ?? null }
      else state.files.push({ id: 700 + state.files.length, knowledgeId: 1, fileName: `${body.title}.md`, fileType: 'text/markdown', status: 'SUCCESS' })
      wire = ok(null)
    } else { state.unknown.push(key); return route.abort() }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) })
  })
  state.hold = kind => { const plan = { gate: pending(), request: null }; (kind === 'edit' ? state.puts : state.notes).push(plan); state.held.push(plan); return plan }
  return state
}
async function until(check, label) { const deadline = Date.now() + 8000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 15)) } }
const dialog = page => page.locator('.el-dialog:visible')
async function open(page, kind) { await page.locator('.detail-header').getByRole('button', { name: kind === 'edit' ? '编辑' : '新建笔记', exact: true }).click(); await dialog(page).waitFor() }
async function fields(page, kind, title, content) { await dialog(page).locator('input').first().fill(title); if (kind === 'edit') await dialog(page).locator('input').nth(1).fill(''); await dialog(page).locator('textarea').fill(content) }
async function save(page, kind) { await dialog(page).locator('.el-dialog__footer button').last().click() }
async function close(page) { await dialog(page).getByRole('button', { name: '取消', exact: true }).click(); await dialog(page).waitFor({ state: 'hidden' }) }
const messages = page => page.evaluate(() => window.__mutationMessages)
async function screenshot(page, name) { await page.locator('.el-message').last().waitFor({ state: 'hidden', timeout: 6000 }); await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true }) }
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context), page = await context.newPage(), result = { device, viewport, checks: [] }
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') state.errors.push(message.text()) })
  page.on('requestfailed', request => { if (!state.closing) state.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try {
    await page.goto(`${base}/knowledge/1`); await page.locator('.detail-header h2').waitFor()
    // Pre-render dialogs before any delayed request; lazy Vite optimization must finish first.
    await open(page, 'edit'); await close(page); await open(page, 'note'); await close(page)

    const first = state.hold('edit'), beforeEdit = (await messages(page)).length
    await open(page, 'edit'); await fields(page, 'edit', 'Edit first', '  Edit first body\nline  '); await save(page, 'edit')
    await until(() => first.request, 'first real PUT')
    assert.deepEqual(state.bodies[0].body, { title: 'Edit first', content: '  Edit first body\nline  ' })
    assert.equal(await dialog(page).locator('input').first().isEnabled(), true)
    await fields(page, 'edit', 'Edit second', '  Edit second body\nline  ')
    first.gate.resolve(); await page.locator('.detail-header h2').filter({ hasText: /^Edit first$/ }).waitFor()
    assert.equal(await dialog(page).count(), 1); assert.equal(await dialog(page).locator('input').first().inputValue(), 'Edit second')
    assert.equal(await dialog(page).locator('textarea').inputValue(), '  Edit second body\nline  ')
    assert.equal((await messages(page)).length, beforeEdit)
    await screenshot(page, `${device}-edit-new-draft-preserved`)
    await save(page, 'edit'); await dialog(page).waitFor({ state: 'hidden' }); await page.locator('.detail-header h2').filter({ hasText: /^Edit second$/ }).waitFor()
    result.checks.push('real PUT snapshot refreshes persisted heading without closing/toasting changed draft; explicit second save completes')

    const note = state.hold('note'), beforeNote = (await messages(page)).length
    await open(page, 'note'); await fields(page, 'note', '  First note  ', '  First note body\nline  '); await save(page, 'note')
    await until(() => note.request, 'first real note POST')
    await close(page); await open(page, 'note'); await fields(page, 'note', '  Second note  ', '  Second note body\nline  ')
    assert.equal(await dialog(page).locator('textarea').isEnabled(), true)
    note.gate.resolve(); await page.locator('.file-row').filter({ hasText: 'First note.md' }).waitFor()
    assert.equal(await dialog(page).count(), 1); assert.equal(await dialog(page).locator('input').first().inputValue(), '  Second note  ')
    assert.equal(await dialog(page).locator('textarea').inputValue(), '  Second note body\nline  ')
    assert.equal((await messages(page)).length, beforeNote)
    await screenshot(page, `${device}-note-reopened-draft-preserved`)
    await save(page, 'note'); await dialog(page).waitFor({ state: 'hidden' }); await page.locator('.file-row').filter({ hasText: 'Second note.md' }).waitFor()
    result.checks.push('real pending note POST survives cancel/reopen; raw new draft remains and explicit second creation refreshes files')

    const background = state.hold('edit')
    await open(page, 'edit'); await fields(page, 'edit', 'Edit third', 'Third submitted body'); await save(page, 'edit'); await until(() => background.request, 'third real PUT')
    await fields(page, 'edit', 'Edit fourth', 'Fourth unsaved body')
    state.backgroundFailure = true; background.gate.resolve(); await until(() => state.failedRefreshes === 1, 'failed background detail GET'); await page.waitForTimeout(100)
    assert.equal(await page.locator('.detail-error').count(), 0)
    assert.equal(await page.locator('.detail-header h2').innerText(), 'Edit second')
    assert.equal(await dialog(page).count(), 1); assert.equal(await dialog(page).locator('input').first().inputValue(), 'Edit fourth'); assert.equal(await dialog(page).locator('textarea').inputValue(), 'Fourth unsaved body')
    assert.equal(state.persisted.title, 'Edit third')
    assert.ok((await messages(page)).some(message => message.includes('Synthetic background refresh failed')))
    await screenshot(page, `${device}-background-failure-draft-preserved`)
    await save(page, 'edit'); await dialog(page).waitFor({ state: 'hidden' }); await page.locator('.detail-header h2').filter({ hasText: /^Edit fourth$/ }).waitFor()
    result.checks.push('actual saved background GET failure retains loaded detail/new draft and shared error; explicit new save recovers')

    const puts = state.bodies.filter(value => value.key.startsWith('PUT')), notes = state.bodies.filter(value => value.key.startsWith('POST'))
    assert.deepEqual(puts.map(value => value.body.title), ['Edit first', 'Edit second', 'Edit third', 'Edit fourth'])
    assert.deepEqual(notes.map(value => value.body), [{ title: 'First note', content: '  First note body\nline  ' }, { title: 'Second note', content: '  Second note body\nline  ' }])
    assert.equal(state.files.length, 2); assert.deepEqual(state.external, []); assert.deepEqual(state.unknown, []); assert.deepEqual(state.errors, [])
    await screenshot(page, `${device}-final-persisted-view`)
    return { ...result, requests: state.requests, mutationBodies: state.bodies, persisted: state.persisted, files: state.files, backgroundFailures: state.failedRefreshes, external: state.external, unknown: state.unknown, errors: state.errors }
  } catch (error) { await screenshot(page, `${device}-failure`).catch(() => {}); throw Object.assign(error, { evidence: { ...result, requests: state.requests, mutationBodies: state.bodies, persisted: state.persisted, external: state.external, unknown: state.unknown, errors: state.errors } }) }
  finally { state.closing = true; state.held.forEach(plan => plan.gate.resolve()); await context.close() }
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const file of ['frontend/src/views/knowledge/components/EditKnowledgeDialog.vue', 'frontend/src/views/knowledge/components/NoteCreateDialog.vue', 'frontend/src/views/knowledge/Detail.vue']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try { for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) { results.push(await run(browser, device, viewport)); console.log(`PASS ${device} mutation draft browser checks`) } }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
