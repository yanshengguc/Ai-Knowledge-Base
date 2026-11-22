#!/usr/bin/env node
// Actual Chat/history/Markdown/CSS. Only the three authenticated GET responses are synthetic.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5232'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/chat-code-contrast')
const plain = 'ERROR Connection timeout ' + 'knowledge_boundary_'.repeat(42) + 'END_LOG\n\tindent <tag> & "quoted" 中文  \nretry_count = 3\n'
const javascript = 'const result = "中文";\n// keep syntax highlighting\nconsole.log(result, 3);\n'
const inline = 'request_timeout_ms'
const content = '请解释下面的代码。\n\n```text\n' + plain + '```\n\n配置键 `' + inline + '`。\n\n```javascript\n' + javascript + '```\n\nEND_CODE_MESSAGE'
const quoteText = '引用说明：' + 'long_reference_segment_'.repeat(16) + ' 保持容器内可读与换行。'
const table = '> ' + quoteText + '\n\n| ' + Array.from({ length: 18 }, (_, i) => `Column_${i + 1}`).join(' | ') + ' |\n| ' + Array(18).fill('---').join(' | ') + ' |\n| ' + Array.from({ length: 18 }, (_, i) => `Row1_${i + 1}`).join(' | ') + ' |\n| ' + Array.from({ length: 18 }, (_, i) => `Value_${i + 1}`).join(' | ') + ' |\n\nEND_TABLE'
const history = [{ role: 'user', content }, { role: 'assistant', content }, { role: 'user', content: table }, { role: 'assistant', content: table }]
const ok = data => ({ code: 200, message: 'success', data })
const sha = bytes => crypto.createHash('sha256').update(bytes).digest('hex')
function luminance(color) {
  const channels = color.match(/[\d.]+/g).slice(0, 3).map(Number).map(v => { v /= 255; return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 })
  return channels[0] * 0.2126 + channels[1] * 0.7152 + channels[2] * 0.0722
}
function contrast(sample) {
  const a = luminance(sample.color), b = luminance(sample.background)
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
}
async function codeStyles(row) {
  return row.locator('.msg-content').evaluate(content => {
    function sample(node) {
      const parent = node.parentElement, style = getComputedStyle(parent)
      let element = parent, background
      while (element) {
        const value = getComputedStyle(element).backgroundColor
        if (value !== 'rgba(0, 0, 0, 0)' && value !== 'transparent') { background = value; break }
        element = element.parentElement
      }
      return { text: node.nodeValue, className: parent.className, color: style.color, background }
    }
    return [...content.querySelectorAll('code')].map(code => {
      const walker = document.createTreeWalker(code, NodeFilter.SHOW_TEXT), text = []
      let node; while ((node = walker.nextNode())) if (node.nodeValue.trim()) text.push(sample(node))
      return { text: code.textContent, className: code.className, samples: text }
    })
  })
}
async function tableAndQuoteStyles(row) {
  return row.locator('.msg-content').evaluate(content => {
    function sampleElement(el) {
      if (!el) return null
      const style = getComputedStyle(el)
      let element = el, background
      while (element) {
        const value = getComputedStyle(element).backgroundColor
        if (value !== 'rgba(0, 0, 0, 0)' && value !== 'transparent') { background = value; break }
        element = element.parentElement
      }
      return { color: style.color, background }
    }
    const ths = [...content.querySelectorAll('th')].map(sampleElement)
    const oddTds = [...content.querySelectorAll('tbody tr:nth-child(odd) td')].map(sampleElement)
    const evenTds = [...content.querySelectorAll('tbody tr:nth-child(even) td')].map(sampleElement)
    const blockquotes = [...content.querySelectorAll('blockquote')].map(bq => ({
      style: sampleElement(bq),
      scrollWidth: bq.scrollWidth,
      clientWidth: bq.clientWidth
    }))
    return { ths, oddTds, evenTds, blockquotes }
  })
}
async function geometry(page) {
  return page.evaluate(() => {
    const list = document.querySelector('.message-list')
    return { viewport: document.documentElement.clientWidth, document: document.documentElement.scrollWidth, messageClient: list.clientWidth, messageWidth: list.scrollWidth, messageLeft: list.scrollLeft }
  })
}
async function localWheel(page, element) {
  await element.scrollIntoViewIfNeeded()
  const before = await element.evaluate(e => ({ client: e.clientWidth, width: e.scrollWidth, left: e.scrollLeft, overflow: getComputedStyle(e).overflowX }))
  assert.ok(before.width > before.client + 20, 'fixture must actually require horizontal scrolling')
  await element.hover(); await page.mouse.wheel(15000, 0)
  await page.waitForFunction(el => el.scrollLeft > 0, await element.elementHandle())
  const after = await element.evaluate(e => ({ client: e.clientWidth, width: e.scrollWidth, left: e.scrollLeft }))
  assert.ok(after.left > 0); assert.equal(before.overflow, 'auto')
  const layout = await geometry(page)
  assert.equal(layout.document, layout.viewport); assert.equal(layout.messageWidth, layout.messageClient); assert.equal(layout.messageLeft, 0)
  return { before, after, layout }
}
async function scenario(browser, theme, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block', colorScheme: 'light' })
  const result = { theme, device, viewport, checks: [], requests: [], errors: [], external: [], unknown: [], contextClosed: false }
  const check = async (name, body) => {
    try { await body(); result.checks.push({ name, passed: true }) }
    catch (error) { result.checks.push({ name, passed: false, error: error.stack }); console.error(`FAIL ${device}/${theme}: ${name}: ${error.message}`) }
  }
  await context.addInitScript(({ base, theme }) => {
    if (location.origin !== base) return
    localStorage.setItem('akb_token', 'contrast-synthetic'); localStorage.setItem('akb_lang', 'zh'); localStorage.setItem('aikb.ui.theme', theme)
  }, { base, theme })
  await context.routeWebSocket('**/*', socket => { if (new URL(socket.url()).origin !== base.replace('http:', 'ws:')) result.external.push(socket.url()) })
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url()), key = request.method() + ' ' + url.pathname
    if (url.origin !== base) { result.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/') && request.method() === 'GET') return route.continue()
    result.requests.push({ key, authorization: request.headers().authorization })
    let data
    if (key === 'GET /api/user/me') data = { id: 1, username: 'Synthetic code reader', admin: false }
    else if (key === 'GET /api/chat/history') data = history
    else if (key === 'GET /api/token-usage/summary') data = { chat: {}, embedding: {}, trend: [] }
    else { result.unknown.push(key); return route.abort() }
    await route.fulfill({ contentType: 'application/json', body: JSON.stringify(ok(data)) })
  })
  const page = await context.newPage(); page.setDefaultTimeout(12000)
  page.on('pageerror', error => result.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error' || /Unhandled error during execution/.test(message.text())) result.errors.push(message.text()) })
  page.on('requestfailed', request => result.errors.push(request.url() + ': ' + request.failure()?.errorText))
  try {
    await page.goto(base + '/chat'); await page.locator('.msg-row').nth(3).waitFor(); await page.waitForLoadState('networkidle')
    const user = page.locator('.msg-row.user').first(), assistant = page.locator('.msg-row.assistant').first()
    const userTableRow = page.locator('.msg-row.user').nth(1), assistantTableRow = page.locator('.msg-row.assistant').nth(1)

    result.userCode = await codeStyles(user); result.assistantCode = await codeStyles(assistant)
    result.userRatios = result.userCode.flatMap(code => code.samples.map(contrast))
    result.assistantRatios = result.assistantCode.flatMap(code => code.samples.map(contrast))

    result.userTableStyles = await tableAndQuoteStyles(userTableRow)
    result.assistantTableStyles = await tableAndQuoteStyles(assistantTableRow)

    await check('canonical code content survives Markdown rendering byte-for-byte', async () => {
      for (const row of [result.userCode, result.assistantCode]) {
        assert.equal(row.length, 3)
        for (const [index, expected] of [plain, inline, javascript].entries()) assert.deepEqual(Buffer.from(row[index].text), Buffer.from(expected))
      }
    })
    await check('user plain, inline and uncolored highlighted-code text contrast is readable', async () => {
      assert.ok(result.userRatios.length >= 3)
      assert.ok(Math.min(...result.userRatios) >= 4.5, `lowest actual text contrast ${Math.min(...result.userRatios).toFixed(3)} is below 4.5`)
    })
    await check('ordinary white user prose and assistant/highlight foregrounds remain normal', async () => {
      assert.equal(await user.locator('.msg-content p').first().evaluate(e => getComputedStyle(e).color), 'rgb(255, 255, 255)')
      assert.ok(Math.min(...result.assistantRatios) >= 4.5)
      const colored = codes => codes.flatMap(code => code.samples.filter(sample => /^hljs-/.test(sample.className)).map(({ text, className, color }) => ({ text, className, color })))
      assert.ok(colored(result.userCode).length >= 3)
      assert.deepEqual(colored(result.userCode), colored(result.assistantCode))
    })
    await user.locator('pre').first().scrollIntoViewIfNeeded()
    await page.screenshot({ path: path.join(out, `${device}-${theme}-user-code.png`), fullPage: true })
    await check('long user and assistant code scroll locally without widening the page', async () => {
      result.codeScroll = [await localWheel(page, user.locator('pre').first()), await localWheel(page, assistant.locator('pre').first())]
    })
    await check('existing table containment and mobile local scrolling remain intact', async () => {
      for (const rowEl of [userTableRow, assistantTableRow]) {
        const tbl = rowEl.locator('table')
        assert.equal(await tbl.locator('th').count(), 18)
        assert.equal(await tbl.locator('td').last().innerText(), 'Value_18')
        if (device === 'mobile') {
          await localWheel(page, tbl)
          const bq = rowEl.locator('blockquote')
          const bqInfo = await bq.evaluate(el => ({ scrollWidth: el.scrollWidth, clientWidth: el.clientWidth }))
          assert.ok(bqInfo.scrollWidth <= bqInfo.clientWidth + 1)
        } else {
          const dimensions = await geometry(page)
          assert.equal(dimensions.document, dimensions.viewport)
          assert.equal(dimensions.messageWidth, dimensions.messageClient)
          await localWheel(page, tbl)
        }
      }
      // Check contrasts for th, odd td, even td, blockquote
      for (const styles of [result.userTableStyles, result.assistantTableStyles]) {
        for (const th of styles.ths) assert.ok(contrast(th) >= 4.5, `TH contrast ${contrast(th).toFixed(3)} < 4.5`)
        for (const td of styles.oddTds) assert.ok(contrast(td) >= 4.5, `Odd TD contrast ${contrast(td).toFixed(3)} < 4.5`)
        for (const td of styles.evenTds) assert.ok(contrast(td) >= 4.5, `Even TD contrast ${contrast(td).toFixed(3)} < 4.5`)
        for (const bq of styles.blockquotes) {
          assert.ok(contrast(bq.style) >= 4.5, `Blockquote contrast ${contrast(bq.style).toFixed(3)} < 4.5`)
          assert.ok(bq.scrollWidth <= bq.clientWidth + 1, `Blockquote scrollWidth ${bq.scrollWidth} > clientWidth + 1 ${bq.clientWidth}`)
        }
      }
    })
    await check('system dark preference preserves the existing selected light theme and code colors', async () => {
      await page.emulateMedia({ colorScheme: 'dark' })
      assert.equal(await page.evaluate(() => matchMedia('(prefers-color-scheme: dark)').matches), true)
      assert.equal(await page.evaluate(() => document.documentElement.dataset.theme), theme)
      assert.equal(await page.evaluate(() => getComputedStyle(document.documentElement).colorScheme), 'light')
      assert.deepEqual(await codeStyles(user), result.userCode); assert.deepEqual(await codeStyles(assistant), result.assistantCode)
    })
    await check('strict synthetic authenticated GET boundary remains closed', async () => {
      assert.deepEqual(result.requests.map(r => r.key).sort(), ['GET /api/chat/history', 'GET /api/token-usage/summary', 'GET /api/user/me'])
      assert.ok(result.requests.every(r => r.authorization === 'Bearer contrast-synthetic'))
      assert.deepEqual(result.unknown, []); assert.deepEqual(result.external, []); assert.deepEqual(result.errors, [])
    })
  } catch (error) { result.setupFailure = error.stack; await page.screenshot({ path: path.join(out, `${device}-${theme}-setup-failure.png`), fullPage: true }).catch(() => {}) }
  finally { await context.close(); result.contextClosed = true }
  return result
}
async function main() {
  await fs.mkdir(out, { recursive: true }); const sources = {}
  for (const file of ['frontend/src/views/chat/Chat.vue', 'frontend/src/utils/markdown.ts', 'frontend/src/styles/global.scss', 'frontend/src/styles/tokens.scss', 'frontend/src/composables/useTheme.ts', 'scripts/verify-chat-code-contrast.cjs']) sources[file] = sha(await fs.readFile(path.join(__dirname, '..', file)))
  await fs.writeFile(path.join(out, 'fixtures.json'), JSON.stringify(history, null, 2))
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  try {
    for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) {
      for (const theme of ['paper', 'white', 'mist']) results.push(await scenario(browser, theme, device, viewport))
    }
  } finally {
    await browser.close()
    const checks = results.flatMap(result => result.checks), failed = checks.filter(check => !check.passed).length, setupFailures = results.filter(result => result.setupFailure).length
    const proof = { sources, results, total: checks.length, passed: checks.length - failed, failed, setupFailures, browserClosed: !browser.isConnected() }
    await fs.writeFile(path.join(out, 'results.json'), JSON.stringify(proof, null, 2))
    console.log(JSON.stringify({ total: proof.total, passed: proof.passed, failed, setupFailures, browserClosed: proof.browserClosed }))
    if (failed || setupFailures) process.exitCode = 1
  }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
