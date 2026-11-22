#!/usr/bin/env node
// Real ElementPlus ElMessageBox + FileListPanel + Detail + Router lifecycle verification. Synthetic same-origin APIs only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')

const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5275'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/file-delete-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const alpha = { id: 101, knowledgeId: 1, fileName: 'alpha.md', fileType: 'text/markdown', status: 'SUCCESS' }
const beta = { id: 102, knowledgeId: 1, fileName: 'beta.md', fileType: 'text/markdown', status: 'SUCCESS' }
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

async function until(check, label) {
  for (let n = 0; n < 400; n++) {
    if (check()) return
    await sleep(20)
  }
  throw new Error(`Timed out: ${label}`)
}

async function run(browser) {
  const context = await browser.newContext({ serviceWorkers: 'block', viewport: { width: 1440, height: 1000 } })
  let release503
  const delete503Gate = new Promise(resolve => { release503 = resolve })
  const state = {
    requests: [],
    aborts: [],
    external: [],
    unknown: [],
    errors: [],
    unhandledRejections: [],
    checks: [],
    deletes: { 101: 0, 102: 0 },
    delete101Entered: 0,
    alphaDeleted: false,
    betaDeleted: false,
    closing: false,
  }

  await context.addInitScript(origin => {
    window.__unhandledRejections = []
    window.addEventListener('unhandledrejection', event => {
      window.__unhandledRejections.push(String(event.reason))
    })
    if (location.origin !== origin) return
    if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'file-delete-A')
    localStorage.setItem('akb_lang', 'zh')
  }, base)

  await context.route('**/*', async route => {
    const request = route.request()
    const url = new URL(request.url())
    if (url.origin !== base) {
      state.external.push(url.href)
      return route.abort()
    }
    if (!url.pathname.startsWith('/api/')) {
      if (url.pathname === '/fixture-identity-tab') {
        return route.fulfill({ contentType: 'text/html', body: '<title>Fixture identity tab</title>' })
      }
      return route.continue()
    }
    const call = { key: `${request.method()} ${url.pathname}`, authorization: request.headers().authorization || null }
    state.requests.push(call)
    let wire
    if (call.key === 'GET /api/user/me') {
      wire = ok({ id: 1, username: 'Synthetic', admin: false })
    } else if (call.key === 'GET /api/knowledge/page') {
      wire = ok({ list: [{ id: 1, title: 'Synthetic file delete lifecycle', category: 'fixture' }], total: 1, page: 1, size: 12 })
    } else if (call.key === 'GET /api/knowledge/categories') {
      wire = ok([])
    } else if (call.key === 'GET /api/knowledge/1') {
      wire = ok({ id: 1, title: 'Synthetic file delete lifecycle', content: '# Body' })
    } else if (call.key === 'GET /api/file/list/1') {
      const files = []
      if (!state.alphaDeleted) files.push(alpha)
      if (!state.betaDeleted) files.push(beta)
      wire = ok(files)
    } else if (call.key === 'DELETE /api/file/101') {
      state.delete101Entered += 1
      if (state.delete101Entered === 1) {
        await delete503Gate
        state.deletes[101] += 1
        wire = { code: 503, message: 'SYNTHETIC_DELETE_FAILED', data: null }
      } else {
        state.deletes[101] += 1
        state.alphaDeleted = true
        wire = ok(null)
      }
    } else if (call.key === 'DELETE /api/file/102') {
      state.deletes[102] += 1
      state.betaDeleted = true
      wire = ok(null)
    } else {
      state.unknown.push(call.key)
      return route.abort()
    }
    try {
      await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) })
    } catch (error) {
      if (!state.closing && !request.failure()) state.errors.push(error.message)
    }
  })

  const page = await context.newPage()
  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => {
    if (message.type() === 'error') state.errors.push(message.text())
  })
  page.on('requestfailed', request => {
    if (!state.closing) {
      state.aborts.push({ key: `${request.method()} ${new URL(request.url()).pathname}`, error: request.failure()?.errorText })
    }
  })

  const check = (label, pass) => state.checks.push({ label, pass })
  const row = name => page.locator('.file-row').filter({ hasText: name })
  const box = () => page.locator('.el-message-box:visible')

  try {
    // 1. Cancel / Escape / Close zero-error check
    await page.goto(`${base}/knowledge`)
    await page.locator('.card-main').first().click()
    await row('alpha.md').waitFor()
    await row('beta.md').waitFor()

    await row('alpha.md').locator('.delete-btn').click()
    await box().waitFor()
    await box().getByRole('button', { name: '取消', exact: true }).click()
    await box().waitFor({ state: 'hidden' })

    await row('alpha.md').locator('.delete-btn').click()
    await box().waitFor()
    await page.keyboard.press('Escape')
    await box().waitFor({ state: 'hidden' })

    await row('alpha.md').locator('.delete-btn').click()
    await box().waitFor()
    await box().locator('.el-message-box__headerbtn').click()
    await box().waitFor({ state: 'hidden' })

    await page.waitForTimeout(100)
    state.unhandledRejections = await page.evaluate(() => window.__unhandledRejections)
    check(
      'cancel/escape/close leaves zero unhandled rejections, zero errors, and zero DELETEs',
      state.unhandledRejections.length === 0 && state.errors.length === 0 && state.delete101Entered === 0 && state.deletes[101] === 0,
    )
    await page.screenshot({ path: path.join(out, 'scenario1-cancel-zero-errors.png'), fullPage: true })

    // 2. Duplicate click while DELETE pending & 503 failure retry
    await row('alpha.md').locator('.delete-btn').click()
    await box().waitFor()
    await box().getByRole('button', { name: '确定', exact: true }).click()
    await box().waitFor({ state: 'hidden' })
    await until(() => state.delete101Entered === 1, 'first DELETE /api/file/101 entered')

    const disabledWhilePending = await row('alpha.md').locator('.delete-btn').isDisabled()
    await row('alpha.md').locator('.delete-btn').evaluate(el => el.click())
    await page.waitForTimeout(80)
    check(
      'delete button disabled while DELETE /api/file/101 is pending and duplicate click is blocked',
      disabledWhilePending && state.delete101Entered === 1,
    )

    release503()
    await page.getByText('SYNTHETIC_DELETE_FAILED', { exact: true }).waitFor()
    const visibleAfter503 = await row('alpha.md').isVisible()
    const enabledAfter503 = !(await row('alpha.md').locator('.delete-btn').isDisabled())
    check('503 failure shows error toast, keeps alpha.md visible, and re-enables delete button', visibleAfter503 && enabledAfter503 && !state.alphaDeleted)

    await row('alpha.md').locator('.delete-btn').click()
    await box().waitFor()
    await box().getByRole('button', { name: '确定', exact: true }).click()
    await box().waitFor({ state: 'hidden' })
    await row('alpha.md').waitFor({ state: 'hidden' })
    check(
      'retry delete succeeds, removes alpha.md, and totals exactly 2 DELETE /api/file/101 calls',
      state.deletes[101] === 2 && state.alphaDeleted && !(await row('alpha.md').isVisible()),
    )
    await page.screenshot({ path: path.join(out, 'scenario2-pending-503-retry.png'), fullPage: true })

    // 3. Browser Back while confirmation open
    await row('beta.md').waitFor()
    await row('beta.md').locator('.delete-btn').click()
    await box().waitFor()
    await page.goBack()
    await page.waitForURL(`${base}/knowledge`)
    await box().waitFor({ state: 'hidden' })
    await page.waitForTimeout(100)
    check('browser Back while confirmation open closes dialog automatically with zero DELETE /api/file/102', state.deletes[102] === 0 && !state.betaDeleted)
    await page.screenshot({ path: path.join(out, 'scenario3-back-closes-dialog.png'), fullPage: true })

    // 4. Cross-tab account switch while confirmation open
    await page.locator('.card-main').first().click()
    await row('beta.md').waitFor()
    await row('beta.md').locator('.delete-btn').click()
    await box().waitFor()

    const otherTab = await context.newPage()
    await otherTab.goto(`${base}/fixture-identity-tab`)
    await otherTab.evaluate(() => localStorage.setItem('akb_token', 'file-delete-B'))
    await box().waitFor({ state: 'hidden' })
    await page.waitForTimeout(150)
    await otherTab.close()

    check(
      'cross-tab account switch while confirmation open closes dialog automatically and does not delete beta.md',
      state.deletes[102] === 0 && !state.betaDeleted && (await row('beta.md').isVisible()),
    )
    await page.screenshot({ path: path.join(out, 'scenario4-crosstab-closes-dialog.png'), fullPage: true })

    state.unhandledRejections = await page.evaluate(() => window.__unhandledRejections)
    check('zero unhandled rejections across all scenarios', state.unhandledRejections.length === 0)
  } catch (error) {
    state.error = error.message
    check('scenario completed', false)
    await page.screenshot({ path: path.join(out, 'failure.png'), fullPage: true }).catch(() => {})
  } finally {
    state.closing = true
    release503()
    await context.close()
    state.contextClosed = true
  }
  return state
}

async function main() {
  await fs.mkdir(out, { recursive: true })
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
  })
  let result
  try {
    result = await run(browser)
  } finally {
    await browser.close()
    await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ base, result, browserClosed: !browser.isConnected() }, null, 2))
  }
  console.log('file-delete-lifecycle', JSON.stringify(result.checks), result.error || '')
  if (
    result.checks.some(c => !c.pass) ||
    result.unhandledRejections.length ||
    result.external.length ||
    result.unknown.length ||
    result.errors.length
  ) {
    process.exitCode = 1
  }
}

main().catch(error => {
  console.error(error)
  process.exitCode = 1
})
