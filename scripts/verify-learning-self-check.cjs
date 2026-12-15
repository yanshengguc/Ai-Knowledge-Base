#!/usr/bin/env node
/**
 * Isolated browser smoke check. Start frontend Vite first, then run:
 *   node scripts/verify-learning-self-check.cjs
 * Optional: LEARNING_SMOKE_BASE_URL, PLAYWRIGHT_EXECUTABLE_PATH,
 * PLAYWRIGHT_OUTPUT_DIR and NODE_PATH (for a bundled Playwright installation).
 * All API calls are intercepted; no real credentials or backend are needed.
 */
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')

const baseUrl = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5178'
const nodes = [
  { id: 11, parentId: null, nodeIndex: 0, level: 1, title: 'JWT 认证', headingPath: 'JWT 认证', sourceChunkCount: 1 },
  { id: 12, parentId: null, nodeIndex: 1, level: 1, title: '资源授权', headingPath: '资源授权', sourceChunkCount: 1 },
  { id: 13, parentId: null, nodeIndex: 2, level: 1, title: '空目录', headingPath: '空目录', sourceChunkCount: 0 },
]
const ok = (data) => ({ code: 200, message: 'success', data })
const sourceText = { 11: 'JWT 验证身份。', 12: '资源归属需要单独校验。' }
const xssQuestion = '<img src=x onerror="window.__selfCheckXss=1"> 问题：JWT 校验能证明什么？'
const xssAnswer = '<script>window.__selfCheckXss=2</script> 参考解释：JWT 校验身份，资源授权仍需独立校验。'

function response(nodeId, question = `自查问题 ${nodeId}`, referenceAnswer = `参考解释 ${nodeId}`) {
  const node = nodes.find((value) => value.id === nodeId)
  assert.ok(node && nodeId !== 13, `cannot generate fixture question for ${nodeId}`)
  return {
    nodeId, fileId: 101, title: node.title, question, referenceAnswer,
    sources: [{ fileId: 101, chunkId: 1000 + nodeId, fileName: '认证与授权.md', chunkIndex: nodeId - 11, content: sourceText[nodeId] }],
  }
}

function deferred() {
  let release
  const promise = new Promise((resolve) => { release = resolve })
  return { promise, release }
}

async function installFixture(context) {
  const state = { responses: [], requests: [], unexpected: [], sourceRequests: 0 }
  await context.addInitScript(() => {
    localStorage.setItem('akb_token', 'local-smoke-fixture')
    localStorage.setItem('akb_username', 'smoke-fixture')
    localStorage.setItem('akb_lang', 'zh')
  })
  await context.route(/\/api\//, async (route) => {
    const apiPath = new URL(route.request().url()).pathname
    if (!apiPath.startsWith('/api/')) return route.continue()
    let data
    if (apiPath === '/api/user/me') data = { id: 1, username: 'smoke-fixture', admin: false }
    else if (apiPath === '/api/learning/records/status') data = { enabled: false, available: false }
    else if (apiPath === '/api/knowledge/1') data = { id: 1, title: '学习自查测试', content: '浏览器测试资料，全部数据均为本地 fixture。' }
    else if (apiPath === '/api/file/list/1') data = [{ id: 101, knowledgeId: 1, fileName: '认证与授权.md', fileType: 'text/markdown', status: 'SUCCESS' }]
    else if (apiPath === '/api/outline/file/101') data = { fileId: 101, fileName: '认证与授权.md', nodeCount: nodes.length, nodes }
    else if (/^\/api\/outline\/node\/\d+$/.test(apiPath)) {
      const id = Number(apiPath.split('/').pop())
      const node = nodes.find((value) => value.id === id)
      assert.ok(node, `unknown fixture node ${id}`)
      data = { ...node, fileId: 101, sourceChunks: id === 13 ? [] : [{ chunkId: 1000 + id, chunkIndex: id - 11, contentLength: 50, preview: sourceText[id] }] }
    } else if (apiPath === '/api/file/101/content') {
      state.sourceRequests += 1
      data = { id: 101, fileName: '认证与授权.md', fileType: 'text/markdown', content: `# JWT 认证\n\n${sourceText[11]}\n\n# 资源授权\n\n${sourceText[12]}` }
    } else if (apiPath === '/api/learning/self-check') {
      assert.equal(route.request().method(), 'POST')
      const body = route.request().postDataJSON()
      assert.deepEqual(Object.keys(body), ['nodeId'], 'request must only identify selected chapter')
      state.requests.push(body.nodeId)
      const next = state.responses.shift() || { data: response(body.nodeId) }
      if (next.wait) await next.wait
      if (next.error) {
        await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 503, message: next.error, data: null }) })
        return
      }
      data = next.data
    } else {
      state.unexpected.push(`${route.request().method()} ${apiPath}`)
      await route.fulfill({ status: 501, contentType: 'application/json', body: JSON.stringify({ code: 501, message: 'Unmocked fixture API', data: null }) })
      return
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

async function generate(page) {
  await page.locator('.chapter-self-check').getByRole('button', { name: /^(出一道自查题|换一道题|重试)$/, exact: true }).click()
}

async function assertAbsent(page, text) {
  assert.equal(await page.getByText(text, { exact: true }).count(), 0, `unexpected text: ${text}`)
}

async function closeTopDrawer(page) {
  await page.locator('.el-drawer:visible').last().locator('.el-drawer__close-btn').click()
}

async function main() {
  const browser = await chromium.launch({
    headless: true,
    ...(process.env.PLAYWRIGHT_EXECUTABLE_PATH ? { executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH } : {}),
  })
  try {
    const authContext = await browser.newContext()
    const authState = await installFixture(authContext)
    const authPage = await authContext.newPage()
    authPage.setDefaultTimeout(5000)
    await openChapter(authPage)
    authState.responses.push({ data: response(11, '旧账号已经生成的问题', '旧账号已经展开的解释') })
    await generate(authPage)
    await authPage.getByRole('button', { name: '查看参考解释', exact: true }).click()
    await authPage.getByText('旧账号已经展开的解释', { exact: true }).waitFor()
    const authTab = await authContext.newPage()
    await authTab.goto(`${baseUrl}/__fixture-account-switch`)
    await authTab.evaluate(() => localStorage.setItem('akb_token', 'new-self-check-user'))
    await authPage.getByText('旧账号已经生成的问题', { exact: true }).waitFor({ state: 'hidden' })
    await assertAbsent(authPage, '旧账号已经展开的解释')
    assert.equal(await authPage.locator('.chapter-self-check').getByRole('button', { name: '查看依据原文', exact: true }).count(), 0)
    assert.deepEqual(authState.requests, [11], 'account switch must not automatically generate a new question')
    authState.responses.push({ data: response(11, '新账号主动生成的问题', '新账号参考解释') })
    if (!await authPage.locator('.chapter-self-check').isVisible()) {
      await authPage.locator('.outline-btn').click()
      await selectChapter(authPage, 'JWT 认证')
    }
    await generate(authPage)
    await authPage.getByText('新账号主动生成的问题', { exact: true }).waitFor()
    assert.deepEqual(authState.unexpected, [])
    await authContext.close()
    console.log('PASS: switching account in another tab clears the old self-check and requires explicit generation')

    for (const outcome of ['success', 'failure']) {
      const pendingContext = await browser.newContext()
      const pendingState = await installFixture(pendingContext)
      const pendingPage = await pendingContext.newPage()
      pendingPage.setDefaultTimeout(5000)
      await openChapter(pendingPage)
      const authWait = deferred()
      pendingState.responses.push(outcome === 'success'
        ? { wait: authWait.promise, data: response(11, '旧身份迟到问题', '旧身份迟到解释') }
        : { wait: authWait.promise, error: '旧身份迟到失败' })
      const authRequest = pendingPage.waitForRequest(request => new URL(request.url()).pathname === '/api/learning/self-check')
      await generate(pendingPage)
      await authRequest
      // Same-tab storage writes emit no storage event: completion must check the real token too.
      await pendingPage.evaluate(() => localStorage.setItem('akb_token', 'changed-during-generation'))
      const authResponse = pendingPage.waitForResponse(reply => new URL(reply.url()).pathname === '/api/learning/self-check')
      authWait.release()
      await authResponse
      await pendingPage.locator('.chapter-self-check').getByRole('button', { name: '出一道自查题', exact: true }).waitFor()
      assert.equal(await pendingPage.locator('.self-check-question').count(), 0)
      assert.equal(await pendingPage.locator('.self-check-error').count(), 0)
      pendingState.responses.push({ data: response(11, '切换后可继续出题', '切换后的解释') })
      await generate(pendingPage)
      await pendingPage.getByText('切换后可继续出题', { exact: true }).waitFor()
      assert.deepEqual(pendingState.unexpected, [])
      await pendingContext.close()
      console.log(`PASS: token change rejects late ${outcome} and releases loading without displaying old content`)
    }

    const context = await browser.newContext({ viewport: { width: 1280, height: 900 } })
    const state = await installFixture(context)
    const page = await context.newPage()
    page.setDefaultTimeout(5000)
    const pageErrors = []
    page.on('pageerror', (error) => pageErrors.push(error.message))
    await openChapter(page)
    await page.getByRole('button', { name: '出一道自查题', exact: true }).waitFor({ state: 'visible' })
    console.log('PASS: chapter self-check entry is visible')

    state.responses.push({ data: response(11, xssQuestion, xssAnswer) })
    await generate(page)
    await page.getByText(xssQuestion, { exact: true }).waitFor({ state: 'visible' })
    await assertAbsent(page, xssAnswer)
    assert.equal(await page.locator('.op-detail img[src="x"]').count(), 0, 'question HTML must render as text')
    await page.getByRole('button', { name: '查看参考解释', exact: true }).click()
    await page.getByText(xssAnswer, { exact: true }).waitFor({ state: 'visible' })
    assert.equal(await page.evaluate(() => window.__selfCheckXss), undefined, 'HTML payload executed')
    await page.getByRole('button', { name: '收起参考解释', exact: true }).click()
    await assertAbsent(page, xssAnswer)
    console.log('PASS: reference answer stays hidden until revealed; model HTML is inert text')

    await page.getByRole('button', { name: '查看依据原文', exact: true }).click()
    await page.locator('.markdown-preview').waitFor({ state: 'visible' })
    assert.ok((await page.locator('.markdown-preview').innerText()).includes(sourceText[11]))
    assert.equal(state.sourceRequests, 1, 'source button must load the real file preview API')
    await closeTopDrawer(page)
    await page.locator('.markdown-preview').waitFor({ state: 'hidden' })
    console.log('PASS: source action opens the selected original file')

    await selectChapter(page, '空目录')
    await page.getByText(/^本节没有正文，请选择有内容的子章节。?$/).waitFor({ state: 'visible' })
    const emptyButton = page.getByRole('button', { name: '出一道自查题', exact: true })
    assert.ok(await emptyButton.count() === 0 || await emptyButton.isDisabled(), 'empty chapter must not generate')
    assert.deepEqual(state.requests, [11])
    console.log('PASS: empty chapters explain how to select usable material')

    await selectChapter(page, 'JWT 认证')
    state.responses.push({ error: '本地 fixture：生成暂时失败，请重试' })
    await generate(page)
    await page.locator('.op-detail').getByText('本地 fixture：生成暂时失败，请重试', { exact: true }).waitFor({ state: 'visible' })
    state.responses.push({ data: response(11, '重试成功问题', '重试成功参考解释') })
    await generate(page)
    await page.getByText('重试成功问题', { exact: true }).waitFor({ state: 'visible' })
    console.log('PASS: failed generation exposes an inline error and retries successfully')

    const switchWait = deferred()
    state.responses.push({ wait: switchWait.promise, data: response(11, '过期章节问题', '过期章节解释') })
    const switchRequest = page.waitForRequest((request) => new URL(request.url()).pathname === '/api/learning/self-check')
    await generate(page)
    await switchRequest
    await selectChapter(page, '资源授权')
    await page.getByRole('button', { name: '出一道自查题', exact: true }).waitFor({ state: 'visible' })
    const switchResponse = page.waitForResponse((reply) => new URL(reply.url()).pathname === '/api/learning/self-check')
    switchWait.release()
    await switchResponse
    await page.waitForTimeout(100)
    await assertAbsent(page, '过期章节问题')
    state.responses.push({ data: response(12, '新章节问题', '新章节解释') })
    await generate(page)
    await page.getByText('新章节问题', { exact: true }).waitFor({ state: 'visible' })
    assert.equal(state.requests.at(-1), 12)
    console.log('PASS: switching chapters ignores the previous in-flight response')

    const closeWait = deferred()
    state.responses.push({ wait: closeWait.promise, data: response(12, '关闭前过期问题', '关闭前过期解释') })
    const closeRequest = page.waitForRequest((request) => new URL(request.url()).pathname === '/api/learning/self-check')
    await generate(page)
    await closeRequest
    await closeTopDrawer(page)
    await page.locator('.op-node-label').first().waitFor({ state: 'hidden' })
    await page.locator('.outline-btn').click()
    await selectChapter(page, '资源授权')
    await page.getByRole('button', { name: '出一道自查题', exact: true }).waitFor({ state: 'visible' })
    const closeResponse = page.waitForResponse((reply) => new URL(reply.url()).pathname === '/api/learning/self-check')
    closeWait.release()
    await closeResponse
    await page.waitForTimeout(100)
    await assertAbsent(page, '关闭前过期问题')
    console.log('PASS: close and reopen starts fresh and ignores old responses')
    assert.deepEqual(state.unexpected, [], 'all API calls must remain mocked')
    assert.deepEqual(pageErrors, [], 'browser must not report script errors')

    const mobile = await browser.newContext({ viewport: { width: 375, height: 812 }, isMobile: true, hasTouch: true })
    const mobileState = await installFixture(mobile)
    const mobilePage = await mobile.newPage()
    mobilePage.setDefaultTimeout(5000)
    await openChapter(mobilePage)
    mobileState.responses.push({ data: response(11, `移动端长问题 ${'token'.repeat(80)}`, '移动端参考解释') })
    await generate(mobilePage)
    await mobilePage.getByRole('button', { name: '查看参考解释', exact: true }).waitFor({ state: 'visible' })
    const selfCheck = mobilePage.locator('.chapter-self-check')
    await selfCheck.scrollIntoViewIfNeeded()
    const fit = await selfCheck.evaluate((element) => {
      const rect = element.getBoundingClientRect()
      return { left: rect.left, right: rect.right, scrollWidth: element.scrollWidth, clientWidth: element.clientWidth, viewport: window.innerWidth }
    })
    assert.ok(fit.left >= -1 && fit.right <= fit.viewport + 1, `mobile card outside viewport: ${JSON.stringify(fit)}`)
    assert.ok(fit.scrollWidth <= fit.clientWidth + 1, `mobile card overflow: ${JSON.stringify(fit)}`)
    await mobilePage.getByRole('button', { name: '查看参考解释', exact: true }).click()
    await mobilePage.getByText('移动端参考解释', { exact: true }).waitFor({ state: 'visible' })
    const outputDir = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/output/playwright')
    await fs.mkdir(outputDir, { recursive: true })
    const screenshot = path.join(outputDir, 'learning-self-check-mobile.png')
    await mobilePage.screenshot({ path: screenshot, fullPage: true })
    assert.deepEqual(mobileState.unexpected, [])
    console.log(`PASS: mobile 375px layout fits; screenshot ${screenshot}`)
    console.log('PASS: learning self-check browser smoke scenarios (all API responses mocked)')
  } finally {
    await browser.close()
  }
}

main().catch((error) => {
  console.error(error.stack || error)
  process.exitCode = 1
})
