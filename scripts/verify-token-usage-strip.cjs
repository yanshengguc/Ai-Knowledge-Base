#!/usr/bin/env node
// Real TokenUsageStrip + Chat + Layout + Router lifecycle verification. Synthetic same-origin APIs only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')

const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5196'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/token-usage-strip-browser')
const ok = data => ({ code: 200, message: 'success', data })
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

async function until(check, label) {
  const deadline = Date.now() + 8000
  while (!check()) {
    if (Date.now() > deadline) throw new Error(`Timed out: ${label}`)
    await sleep(15)
  }
}

async function fixture(context) {
  const state = {
    requests: [],
    anonymousSummaryRequests: [],
    external: [],
    unknown: [],
    errors: [],
    unhandledRejections: [],
    expectedAborts: new Set(),
    aborts: [],
    held: [],
    holdSummary: null,
    closing: false,
  }

  await context.addInitScript(origin => {
    window.__unhandledRejections = []
    window.addEventListener('unhandledrejection', event => {
      window.__unhandledRejections.push(String(event.reason))
    })
    if (location.origin !== origin) return
    localStorage.setItem('akb_lang', 'zh')
    if (!sessionStorage.getItem('__tokenStripSeeded')) {
      sessionStorage.setItem('__tokenStripSeeded', '1')
      if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'token-strip-A')
    }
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

    const authorization = request.headers().authorization || null
    const key = `${request.method()} ${url.pathname}`
    state.requests.push({ key, authorization })

    let wire
    let status = 200
    if (key === 'GET /api/user/me') {
      wire = ok({ id: authorization === 'Bearer token-strip-B' ? 2 : 1, username: authorization === 'Bearer token-strip-B' ? 'UserB' : 'UserA', admin: false })
    } else if (key === 'GET /api/chat/history') {
      wire = ok([])
    } else if (key === 'GET /api/knowledge/page') {
      wire = ok({ list: [], total: 0, page: 1, size: 12 })
    } else if (key === 'GET /api/knowledge/categories') {
      wire = ok([])
    } else if (key === 'GET /api/graph') {
      wire = ok({ nodes: [], edges: [] })
    } else if (key === 'GET /api/token-usage/summary') {
      if (!authorization) {
        state.anonymousSummaryRequests.push({ key, authorization })
        status = 401
        wire = { code: 401, message: 'Unauthorized', data: null }
      } else if (state.holdSummary) {
        const plan = state.holdSummary
        state.holdSummary = null
        plan.request = request
        state.expectedAborts.add(request)
        await plan.promise
        wire = ok({ chat: { todayTokens: 999, monthTokens: 999, monthCost: 0.99 }, embedding: { monthTokens: 0, monthCost: 0 }, trend: [] })
      } else if (authorization === 'Bearer token-strip-B') {
        wire = ok({ chat: { todayTokens: 456, monthTokens: 456, monthCost: 0.5678 }, embedding: { monthTokens: 0, monthCost: 0 }, trend: [] })
      } else {
        wire = ok({ chat: { todayTokens: 123, monthTokens: 123, monthCost: 0.1234 }, embedding: { monthTokens: 0, monthCost: 0 }, trend: [] })
      }
    } else {
      state.unknown.push(key)
      return route.abort()
    }

    try {
      await route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(wire) })
    } catch (error) {
      if (!state.closing && !state.expectedAborts.has(request) && !request.failure()) {
        state.errors.push(`Route fulfill: ${error.message}`)
        throw error
      }
    }
  })

  state.armHoldSummary = () => {
    const plan = pending()
    state.holdSummary = plan
    state.held.push(plan)
    return plan
  }
  return state
}

async function ensureStripExpanded(page) {
  const toggle = page.locator('.mobile-tools-toggle')
  if (await toggle.isVisible()) {
    const expanded = await toggle.getAttribute('aria-expanded')
    if (expanded !== 'true') await toggle.click()
  }
}

async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' })
  const state = await fixture(context)
  const page = await context.newPage()
  const result = { device, viewport, checks: [] }

  page.on('pageerror', error => state.errors.push(error.message))
  page.on('console', message => {
    if (message.type() === 'error') state.errors.push(message.text())
  })
  page.on('requestfailed', request => {
    const errorText = request.failure()?.errorText
    if (state.expectedAborts.has(request)) {
      const url = new URL(request.url())
      state.aborts.push({ key: `${request.method()} ${url.pathname}`, error: errorText })
      return
    }
    if (!state.closing) {
      state.errors.push(`Unexpected request failure: ${request.url()} ${errorText}`)
    }
  })

  try {
    // 1. Cross-tab Account A -> Account B switch
    await page.goto(`${base}/chat`)
    await page.locator('.input-area').waitFor()
    await ensureStripExpanded(page)

    const strip = page.locator('.token-strip')
    await strip.waitFor({ state: 'visible' })
    await until(async () => {
      const text = await strip.innerText().catch(() => '')
      return text.includes('123') && text.includes('0.12')
    }, 'Account A token usage visible').catch(async () => {
      const text = await strip.innerText()
      assert.ok(text.includes('123') && text.includes('0.12'), `Expected Account A usage in "${text}"`)
    })
    const textA = await strip.innerText()
    assert.ok(textA.includes('123') && textA.includes('0.12'), `Expected Account A usage in "${textA}"`)
    await page.screenshot({ path: path.join(out, `${device}-1-account-a.png`), fullPage: true })

    const switchTab = await context.newPage()
    await switchTab.goto(`${base}/fixture-identity-tab`)
    await switchTab.evaluate(() => localStorage.setItem('akb_token', 'token-strip-B'))
    await switchTab.close()

    await until(
      () => state.requests.some(r => r.key === 'GET /api/token-usage/summary' && r.authorization === 'Bearer token-strip-B'),
      'GET /api/token-usage/summary with Bearer token-strip-B',
    )
    await page.waitForFunction(() => {
      const el = document.querySelector('.token-strip')
      if (!el) return false
      const t = el.textContent || ''
      return t.includes('456') && t.includes('0.57')
    })
    const textB = await strip.innerText()
    assert.ok(!textB.includes('123'), `Account A usage leaked into Account B: "${textB}"`)
    await page.screenshot({ path: path.join(out, `${device}-2-switch-account-b.png`), fullPage: true })
    result.checks.push('cross-tab Account A -> Account B switch replaces usage with Bearer token-strip-B')

    // 2. Cross-tab logout
    const summaryCountBeforeLogout = state.requests.filter(r => r.key === 'GET /api/token-usage/summary').length
    const logoutTab = await context.newPage()
    await logoutTab.goto(`${base}/fixture-identity-tab`)
    await logoutTab.evaluate(() => localStorage.removeItem('akb_token'))
    await logoutTab.close()

    await strip.waitFor({ state: 'hidden' })
    await sleep(250)
    const summaryCountAfterLogout = state.requests.filter(r => r.key === 'GET /api/token-usage/summary').length
    assert.equal(summaryCountAfterLogout, summaryCountBeforeLogout, 'Cross-tab logout must not emit any new summary GET')
    assert.equal(state.anonymousSummaryRequests.length, 0, 'Cross-tab logout must emit zero anonymous summary GETs')
    await page.screenshot({ path: path.join(out, `${device}-3-crosstab-logout.png`), fullPage: true })
    result.checks.push('cross-tab logout hides .token-strip and emits zero anonymous GET /api/token-usage/summary')

    // 3. Route departure abort
    await page.evaluate(() => localStorage.setItem('akb_token', 'token-strip-A'))
    await page.goto(`${base}/knowledge`)
    await page.locator('.knowledge-list').waitFor()

    const heldSummary = state.armHoldSummary()
    if (device === 'mobile') {
      await page.getByRole('button', { name: '打开导航菜单', exact: true }).click()
      await page.locator('.el-drawer:visible .el-menu-item').filter({ hasText: '智能问答' }).click()
    } else {
      await page.locator('.aside .el-menu-item').filter({ hasText: '智能问答' }).click()
    }
    await page.waitForURL(`${base}/chat`)
    await until(() => heldSummary.request, 'held GET /api/token-usage/summary')

    if (device === 'mobile') {
      await page.getByRole('button', { name: '打开导航菜单', exact: true }).click()
      await page.locator('.el-drawer:visible .el-menu-item').filter({ hasText: '知识库' }).click()
    } else {
      await page.locator('.aside .el-menu-item').filter({ hasText: '知识库' }).click()
    }
    await page.waitForURL(`${base}/knowledge`)
    await until(
      () => state.aborts.some(x => x.key === 'GET /api/token-usage/summary' && x.error === 'net::ERR_ABORTED'),
      'aborted GET /api/token-usage/summary on route departure',
    )
    heldSummary.resolve()
    await sleep(200)
    await page.screenshot({ path: path.join(out, `${device}-4-departure-abort.png`), fullPage: true })
    result.checks.push('route departure from /chat aborts in-flight GET /api/token-usage/summary with net::ERR_ABORTED')

    state.unhandledRejections = await page.evaluate(() => window.__unhandledRejections)
    assert.deepEqual(state.unhandledRejections, [])
    assert.deepEqual(state.anonymousSummaryRequests, [])
    assert.deepEqual(state.external, [])
    assert.deepEqual(state.unknown, [])
    assert.deepEqual(state.errors, [])
    return {
      ...result,
      requests: state.requests,
      aborts: state.aborts,
      anonymousSummaryRequests: state.anonymousSummaryRequests,
      external: state.external,
      unknown: state.unknown,
      errors: state.errors,
    }
  } catch (error) {
    await page.screenshot({ path: path.join(out, `${device}-failure.png`), fullPage: true }).catch(() => {})
    throw Object.assign(error, {
      evidence: {
        ...result,
        requests: state.requests,
        aborts: state.aborts,
        anonymousSummaryRequests: state.anonymousSummaryRequests,
        external: state.external,
        unknown: state.unknown,
        errors: state.errors,
      },
    })
  } finally {
    state.closing = true
    state.held.forEach(plan => plan.resolve())
    await context.close()
  }
}

async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const file of ['frontend/src/api/modules/tokenUsage.ts', 'frontend/src/views/chat/components/TokenUsageStrip.vue']) {
    sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  }
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
  })
  const results = []
  try {
    for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) {
      results.push(await run(browser, device, viewport))
      console.log(`PASS ${device} token usage strip browser checks`)
    }
  } finally {
    await browser.close()
    await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ base, sources, results, browserClosed: !browser.isConnected() }, null, 2))
  }
}

main().catch(async error => {
  console.error(error)
  await fs.mkdir(out, { recursive: true })
  await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2))
  process.exitCode = 1
})
