#!/usr/bin/env node
'use strict'

// REAL local HTTP + browser acceptance, without request interception.
// Fixtures must already belong to an isolated account / knowledge prefixed aikb-live-.
// Required: LEARNING_LIVE_USERNAME, LEARNING_LIVE_PASSWORD,
// LEARNING_LIVE_KNOWLEDGE_ID, LEARNING_LIVE_FILE_ID, LEARNING_LIVE_NODE_ID.
// Alternatively AIKB_LIVE_FIXTURE_FILE may name this repository's ignored
// target/local-learning/fixture.json (test-only credentials; never printed).
// Optional: LEARNING_LIVE_BASE_URL (default http://127.0.0.1:5173),
// NODE_PATH, PLAYWRIGHT_EXECUTABLE_PATH, PLAYWRIGHT_OUTPUT_DIR.
// This script creates at most one learning record and deletes only that record.
// It never creates/deletes accounts, knowledge entries, files, or chapters.
// Guard checks: node scripts/verify-learning-live.cjs --self-test

const assert = require('node:assert/strict')

class SafeFailure extends Error {}
function requireThat(value, message) {
  if (!value) throw new SafeFailure(message)
}

function fixtureEnvironment(fixture, env) {
  requireThat(fixture && typeof fixture === 'object', 'Fixture must be a JSON object')
  return {
    ...env,
    LEARNING_LIVE_USERNAME: fixture.username,
    LEARNING_LIVE_PASSWORD: fixture.password,
    LEARNING_LIVE_KNOWLEDGE_ID: String(fixture.knowledgeId),
    LEARNING_LIVE_FILE_ID: String(fixture.fileId),
    LEARNING_LIVE_NODE_ID: String(fixture.nodeId),
    LEARNING_LIVE_BASE_URL: env.LEARNING_LIVE_BASE_URL || fixture.frontendUrl,
  }
}

function readConfig(env = process.env) {
  if (env.AIKB_LIVE_FIXTURE_FILE) {
    const path = require('node:path')
    const allowed = path.resolve(__dirname, '../target/local-learning/fixture.json')
    requireThat(path.resolve(env.AIKB_LIVE_FIXTURE_FILE).toLowerCase() === allowed.toLowerCase(), 'Only the designated local acceptance fixture file is allowed')
    let fixture
    try { fixture = JSON.parse(require('node:fs').readFileSync(allowed, 'utf8')) }
    catch { throw new SafeFailure('Local acceptance fixture file is unreadable or invalid') }
    env = fixtureEnvironment(fixture, env)
  }
  let url
  try { url = new URL(env.LEARNING_LIVE_BASE_URL || 'http://127.0.0.1:5173') }
  catch { throw new SafeFailure('Invalid local frontend URL') }
  requireThat(url.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname), 'Only loopback HTTP origins are allowed')
  requireThat(!url.username && !url.password && url.pathname === '/' && !url.search && !url.hash, 'Only a plain local origin is allowed')
  requireThat(/^aikb-live-[A-Za-z0-9_-]+$/.test(env.LEARNING_LIVE_USERNAME || ''), 'An isolated aikb-live- fixture account is required')
  requireThat(typeof env.LEARNING_LIVE_PASSWORD === 'string' && env.LEARNING_LIVE_PASSWORD.length > 0, 'Fixture password environment variable is required')
  const id = (name) => {
    const raw = env[name] || ''
    requireThat(/^\d+$/.test(raw) && Number.isSafeInteger(Number(raw)) && Number(raw) > 0, `Invalid ${name}`)
    return Number(raw)
  }
  return {
    baseUrl: url.origin, username: env.LEARNING_LIVE_USERNAME, password: env.LEARNING_LIVE_PASSWORD,
    knowledgeId: id('LEARNING_LIVE_KNOWLEDGE_ID'), fileId: id('LEARNING_LIVE_FILE_ID'), nodeId: id('LEARNING_LIVE_NODE_ID'),
  }
}

function confirmCreatedRecord(record, config, userId) {
  return !!record && Number.isSafeInteger(record.id) && record.id > 0
    && record.userId === userId && record.fileId === config.fileId && record.nodeId === config.nodeId
    && typeof record.question === 'string' && record.question.trim().length > 0
    && Array.isArray(record.sources) && record.sources.length > 0
    && record.sources.every((source) => source.fileId === config.fileId && typeof source.content === 'string' && source.content.length > 0)
}
function mayDelete(createdIds, id) {
  return Number.isSafeInteger(id) && id > 0 && createdIds.has(id)
}

function guardTests() {
  const { test } = require('node:test')
  const fixture = {
    LEARNING_LIVE_BASE_URL: 'http://127.0.0.1:5173',
    LEARNING_LIVE_USERNAME: 'aikb-live-guard', LEARNING_LIVE_PASSWORD: 'guard-only',
    LEARNING_LIVE_KNOWLEDGE_ID: '11', LEARNING_LIVE_FILE_ID: '12', LEARNING_LIVE_NODE_ID: '13',
  }
  test('remote origins are rejected before credentials can be sent', () => {
    for (const origin of ['https://example.com', 'http://127.0.0.1.example.com', 'ftp://localhost']) {
      assert.throws(() => readConfig({ ...fixture, LEARNING_LIVE_BASE_URL: origin }))
    }
  })
  test('URL credentials and extra URL components are rejected', () => {
    for (const origin of ['http://secret@localhost:5173', 'http://localhost:5173/?secret=x', 'http://localhost:5173/private']) {
      assert.throws(() => readConfig({ ...fixture, LEARNING_LIVE_BASE_URL: origin }))
    }
  })
  test('an existing personal account cannot run write acceptance', () => {
    assert.throws(() => readConfig({ ...fixture, LEARNING_LIVE_USERNAME: 'personal-user' }))
  })
  test('invalid fixture identifiers are rejected before any network operation', () => {
    for (const id of ['0', '-1', '1.5', '9007199254740993', 'anything']) {
      assert.throws(() => readConfig({ ...fixture, LEARNING_LIVE_NODE_ID: id }))
    }
  })
  test('approved local configuration retains exact fixture identifiers', () => {
    const config = readConfig(fixture)
    assert.equal(config.baseUrl, 'http://127.0.0.1:5173')
    assert.equal(config.knowledgeId, 11)
    assert.equal(config.fileId, 12)
    assert.equal(config.nodeId, 13)
  })
  test('a foreign or incomplete create response cannot authorize record cleanup', () => {
    const config = { fileId: 12, nodeId: 13 }
    const record = { id: 20, userId: 7, fileId: 12, nodeId: 13, question: 'Question', sources: [{ fileId: 12, content: 'Public fixture' }] }
    assert.equal(confirmCreatedRecord(record, config, 7), true)
    assert.equal(confirmCreatedRecord({ ...record, userId: 8 }, config, 7), false)
    assert.equal(confirmCreatedRecord({ ...record, fileId: 99 }, config, 7), false)
    assert.equal(confirmCreatedRecord({ ...record, nodeId: 99 }, config, 7), false)
    assert.equal(confirmCreatedRecord({ ...record, id: -1 }, config, 7), false)
    assert.equal(confirmCreatedRecord({ ...record, sources: [] }, config, 7), false)
  })
  test('cleanup is restricted to IDs confirmed as created during this run', () => {
    assert.equal(mayDelete(new Set([20]), 20), true)
    assert.equal(mayDelete(new Set([20]), 21), false)
    assert.equal(mayDelete(new Set([20]), '20'), false)
  })
  test('designated fixture maps only the root-provided test identity and IDs', () => {
    const env = fixtureEnvironment({ username: 'aikb-live-guard', password: 'guard-only', knowledgeId: 11, fileId: 12, nodeId: 13, frontendUrl: 'http://127.0.0.1:5173', recordIds: [999] }, {})
    assert.equal(env.LEARNING_LIVE_USERNAME, 'aikb-live-guard')
    assert.equal(env.LEARNING_LIVE_PASSWORD, 'guard-only')
    assert.equal(env.LEARNING_LIVE_KNOWLEDGE_ID, '11')
    assert.equal(env.LEARNING_LIVE_FILE_ID, '12')
    assert.equal(env.LEARNING_LIVE_NODE_ID, '13')
    assert.equal(env.LEARNING_LIVE_BASE_URL, 'http://127.0.0.1:5173')
    assert.equal(env.recordIds, undefined)
  })
  test('private or unrelated credential files cannot be loaded', () => {
    assert.throws(() => readConfig({ ...fixture, AIKB_LIVE_FIXTURE_FILE: 'src/main/resources/application-local.properties' }))
  })
}

async function main() {
  const config = readConfig()
  const { chromium } = require('playwright')
  const fs = require('node:fs/promises')
  const path = require('node:path')
  const { createHash } = require('node:crypto')
  let step = 'launch local browser'
  let token = null
  let userId = null
  let cleanupFailed = false
  let pageErrors = 0
  const createdIds = new Set()
  const browser = await chromium.launch({
    headless: true,
    ...(process.env.PLAYWRIGHT_EXECUTABLE_PATH ? { executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH } : {}),
  })

  async function request(apiPath, { method = 'GET', body, authenticate = true, success = true } = {}) {
    requireThat(/^\/api\//.test(apiPath), 'Only application API paths are allowed')
    const response = await fetch(`${config.baseUrl}${apiPath}`, {
      method, redirect: 'error', signal: AbortSignal.timeout(120000),
      headers: { ...(body ? { 'content-type': 'application/json' } : {}), ...(authenticate && token ? { Authorization: `Bearer ${token}` } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {}),
    })
    let result
    try { result = await response.json() }
    catch { throw new SafeFailure('Application API returned a non-JSON response') }
    if (success) requireThat(response.ok && result?.code === 200, `Application request failed (HTTP ${response.status}, code ${Number(result?.code) || 0})`)
    return { httpStatus: response.status, result }
  }

  async function readUiResponse(response) {
    let result
    try { result = await response.json() }
    catch { throw new SafeFailure('Browser API returned a non-JSON response') }
    requireThat(response.ok() && result?.code === 200, `Browser request failed (HTTP ${response.status()}, code ${Number(result?.code) || 0})`)
    return result.data
  }

  function matchingResponse(page, apiPath, method) {
    return page.waitForResponse((response) => new URL(response.url()).pathname === apiPath && response.request().method() === method, { timeout: 120000 })
  }

  let page
  let file
  let node
  async function openChapter() {
    await page.goto(`${config.baseUrl}/knowledge/${config.knowledgeId}`)
    const row = page.locator('.file-row').filter({ has: page.getByText(file.fileName, { exact: true }) })
    await row.first().waitFor({ state: 'visible' })
    requireThat(await row.count() === 1, 'Fixture file has no unique visible row')
    await row.locator('.outline-btn').click()
    const labels = page.locator('.op-node-label').filter({ hasText: new RegExp(`^${node.title.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) })
    await labels.first().waitFor({ state: 'visible' })
    requireThat(await labels.count() === 1, 'Fixture chapter has no unique visible label')
    await labels.click()
    await page.locator('.learning-record-practice').getByRole('button', { name: '开始记录作答', exact: true }).waitFor({ state: 'visible' })
    return page.locator('.learning-record-practice')
  }

  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 900 } })
    await context.addInitScript(() => localStorage.setItem('akb_lang', 'zh'))
    page = await context.newPage()
    page.setDefaultTimeout(15000)
    page.on('pageerror', () => { pageErrors += 1 })

    step = 'real UI login'
    await page.goto(`${config.baseUrl}/login`)
    await page.getByPlaceholder('用户名', { exact: true }).fill(config.username)
    await page.getByPlaceholder('密码', { exact: true }).fill(config.password)
    await page.getByRole('button', { name: '登 录', exact: true }).click()
    await page.waitForURL(`${config.baseUrl}/knowledge`)
    token = await page.evaluate(() => localStorage.getItem('akb_token'))
    requireThat(typeof token === 'string' && token.length > 0, 'UI login did not establish a session')
    const profile = (await request('/api/user/me')).result.data
    requireThat(profile?.username === config.username && Number.isSafeInteger(profile.id) && profile.id > 0, 'Session is not the isolated fixture account')
    userId = profile.id
    console.log('PASS: real UI login and server-confirmed fixture identity')

    step = 'confirm isolated fixture and records readiness'
    const status = (await request('/api/learning/records/status')).result.data
    requireThat(status?.enabled === true && status?.available === true, 'Learning records are not enabled and schema-ready')
    const knowledge = (await request(`/api/knowledge/${config.knowledgeId}`)).result.data
    requireThat(typeof knowledge?.title === 'string' && knowledge.title.startsWith('aikb-live-'), 'Knowledge is not an isolated acceptance fixture')
    const files = (await request(`/api/file/list/${config.knowledgeId}`)).result.data
    file = Array.isArray(files) && files.find((item) => item.id === config.fileId)
    requireThat(file && file.status === 'SUCCESS' && typeof file.fileName === 'string' && file.fileName.toLowerCase().endsWith('.md'), 'Fixture file is not a ready Markdown file')
    node = (await request(`/api/outline/node/${config.nodeId}`)).result.data
    requireThat(node?.fileId === config.fileId && typeof node.title === 'string' && Array.isArray(node.sourceChunks) && node.sourceChunks.length > 0, 'Fixture chapter has no owned source chunks')
    const unauthenticated = await request('/api/learning/records/status', { authenticate: false, success: false })
    requireThat(unauthenticated.httpStatus === 401 || unauthenticated.result?.code === 401, 'Anonymous learning records request was not rejected as unauthenticated')
    console.log('PASS: real feature readiness, owned chapter, and JWT rejection')

    step = 'create one real question through UI'
    let card = await openChapter()
    const createResponse = matchingResponse(page, '/api/learning/records', 'POST')
    await card.getByRole('button', { name: '开始记录作答', exact: true }).click()
    const record = await readUiResponse(await createResponse)
    requireThat(confirmCreatedRecord(record, config, userId), 'Created record identity could not be confirmed; cleanup is not authorized')
    createdIds.add(record.id)
    requireThat(record.answer === null && record.referenceRevealed === false && record.referenceAnswer === null && record.answeredAfterReveal === null, 'A new question exposed an answer or a reference too early')
    requireThat(record.sourceState === 'current' && record.sources.every((source) => source.hash === createHash('sha256').update(source.content, 'utf8').digest('hex')), 'Real source snapshot hashes do not match saved text')
    await card.locator('.record-question').waitFor({ state: 'visible' })
    requireThat((await card.locator('.record-question').innerText()) === record.question, 'UI question differs from the server record')
    requireThat(await card.locator('.record-reference').count() === 0, 'Reference is visible before reveal')
    console.log('PASS: real generation and persistence; explanation hidden; source hashes verified')

    step = 'save first raw answer through UI'
    const answer = '  我先根据章节正文独立作答。\nJWT 认证身份，资源授权还要校验归属。  '
    await card.getByRole('textbox', { name: '我的回答', exact: true }).fill(answer)
    const answerResponse = matchingResponse(page, `/api/learning/records/${record.id}/answer`, 'PUT')
    await card.getByRole('button', { name: '保存回答', exact: true }).click()
    const saved = await readUiResponse(await answerResponse)
    requireThat(saved.answer === answer && saved.answeredAfterReveal === false && saved.referenceAnswer === null, 'Saved first-answer text or reveal-order fact is incorrect')
    await card.locator('.record-saved-answer').waitFor({ state: 'visible' })
    requireThat(await card.locator('.record-saved-answer').textContent() === answer, 'UI did not retain the exact raw answer')
    const retry = (await request(`/api/learning/records/${record.id}/answer`, { method: 'PUT', body: { answer } })).result.data
    requireThat(retry.answer === answer && retry.answeredAt === saved.answeredAt, 'Same-answer retry changed the saved first answer')
    const conflict = await request(`/api/learning/records/${record.id}/answer`, { method: 'PUT', body: { answer: '替换首次回答' }, success: false })
    requireThat(conflict.result?.code !== 200, 'A different answer overwrote the first answer')
    const unchanged = (await request(`/api/learning/records/${record.id}`)).result.data
    requireThat(unchanged.answer === answer && unchanged.answeredAt === saved.answeredAt, 'First answer changed after a rejected overwrite')
    console.log('PASS: exact first answer saved; repeated save is idempotent; overwrite is rejected')

    step = 'reload history from real server'
    await page.reload()
    card = await openChapter()
    await card.getByRole('button', { name: '最近20次', exact: true }).click()
    const history = card.locator('.record-history-item').filter({ hasText: `记录 #${record.id}：` })
    await history.waitFor({ state: 'visible' })
    await history.click()
    await card.locator('.record-saved-answer').waitFor({ state: 'visible' })
    requireThat(await card.locator('.record-saved-answer').textContent() === answer, 'Reloaded history lost the raw first answer')
    requireThat(await card.locator('.record-reference').count() === 0, 'Reloaded history exposed an unrevealed reference')
    console.log('PASS: browser reload reads question and first answer back from real storage')

    step = 'reveal and persist explanation fact through UI'
    const revealResponse = matchingResponse(page, `/api/learning/records/${record.id}/reveal`, 'POST')
    await card.getByRole('button', { name: '查看本题解释', exact: true }).click()
    const revealed = await readUiResponse(await revealResponse)
    requireThat(revealed.referenceRevealed === true && typeof revealed.referenceAnswer === 'string' && revealed.referenceAnswer.trim().length > 0, 'Explanation reveal was not saved by the server')
    requireThat(revealed.answer === answer && revealed.answeredAfterReveal === false, 'Reveal changed the original first-answer fact')
    await card.locator('.record-reference').waitFor({ state: 'visible' })
    const reread = (await request(`/api/learning/records/${record.id}`)).result.data
    requireThat(reread.referenceRevealed === true && reread.referenceAnswer === revealed.referenceAnswer && reread.answer === answer, 'Explanation reveal did not survive a separate real HTTP read')
    const outputDir = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || path.join(__dirname, '../frontend/node_modules/.cache/output/playwright'))
    await fs.mkdir(outputDir, { recursive: true })
    await page.screenshot({ path: path.join(outputDir, 'learning-live-desktop.png'), fullPage: true })
    requireThat(pageErrors === 0, 'The real browser reported a script error')
    console.log('PASS: explanation reveal persisted without modifying the first answer; live UI screenshot saved')
  } catch (error) {
    // Never print untrusted HTTP bodies, Playwright call logs, credentials, or JWTs.
    console.error(`FAIL: ${step}${error instanceof SafeFailure ? `: ${error.message}` : ' (details suppressed to protect the local session)'}`)
    process.exitCode = 1
  } finally {
    for (const id of createdIds) {
      try {
        requireThat(mayDelete(createdIds, id), 'Record cleanup ownership guard rejected the ID')
        await request(`/api/learning/records/${id}`, { method: 'DELETE' })
        const deleted = await request(`/api/learning/records/${id}`, { success: false })
        requireThat(deleted.result?.code !== 200, 'Deleted acceptance record remained accessible')
        console.log('PASS: only this run’s newly created learning record was deleted')
      } catch { cleanupFailed = true }
    }
    await browser.close()
    if (cleanupFailed) {
      console.error('FAIL: acceptance record cleanup failed; isolated fixture owner must inspect it')
      process.exitCode = 1
    }
  }
  if (!process.exitCode) console.log('PASS: live HTTP + browser acceptance (no mocked API responses)')
}

if (require.main === module) {
  if (process.argv.includes('--self-test')) guardTests()
  else main().catch((error) => {
    console.error(`FAIL: ${error instanceof SafeFailure ? error.message : 'Live runner setup failed (details suppressed)'}`)
    process.exitCode = 1
  })
}
