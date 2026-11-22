#!/usr/bin/env node
// Real Register.vue + User Store + Axios + Router lifecycle verification. Synthetic same-origin APIs only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')

const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5191'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/register-lifecycle-browser')
const ok = (data = null) => ({ code: 200, message: 'success', data })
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
    registerPosts: 0,
    external: [],
    unknown: [],
    errors: [],
    unhandledRejections: [],
    expectedAborts: new Set(),
    aborts: [],
    held: [],
    holdRegister: null,
    closing: false,
  }

  await context.addInitScript(origin => {
    window.__unhandledRejections = []
    window.addEventListener('unhandledrejection', event => {
      window.__unhandledRejections.push(String(event.reason))
    })
    if (location.origin !== origin) return
    localStorage.setItem('akb_lang', 'zh')
    localStorage.removeItem('akb_token')
    window.__registerMessages = []
    new MutationObserver(records => {
      for (const record of records) {
        for (const node of record.addedNodes) {
          if (node.nodeType === 1) {
            if (node.matches('.el-message')) window.__registerMessages.push(node.textContent)
            for (const msg of node.querySelectorAll('.el-message')) window.__registerMessages.push(msg.textContent)
          }
        }
      }
    }).observe(document, { childList: true, subtree: true })
  }, base)

  await context.route('**/*', async route => {
    const request = route.request()
    const url = new URL(request.url())
    if (url.origin !== base) {
      state.external.push(url.href)
      return route.abort()
    }
    if (!url.pathname.startsWith('/api/')) {
      return route.continue()
    }

    const method = request.method()
    const key = `${method} ${url.pathname}`
    if (key === 'POST /api/user/register') {
      const body = request.postDataJSON()
      state.requests.push({ key, body })
      state.registerPosts += 1
      if (state.holdRegister) {
        const plan = state.holdRegister
        state.holdRegister = null
        plan.request = request
        plan.body = body
        if (plan.expectAbort) state.expectedAborts.add(request)
        await plan.promise
      }
      try {
        await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ok(null)) })
      } catch (error) {
        if (!state.closing && !state.expectedAborts.has(request) && !request.failure()) {
          state.errors.push(`Route fulfill: ${error.message}`)
          throw error
        }
      }
      return
    }

    state.unknown.push(key)
    return route.abort()
  })

  state.armHoldRegister = ({ expectAbort = false } = {}) => {
    const plan = pending()
    plan.expectAbort = expectAbort
    state.holdRegister = plan
    state.held.push(plan)
    return plan
  }

  return state
}

async function screenshot(page, name) {
  const msgs = page.locator('.el-message')
  if (await msgs.count()) {
    await msgs.last().waitFor({ state: 'hidden', timeout: 6000 }).catch(() => {})
  }
  await page.screenshot({ path: path.join(out, `${name}.png`), fullPage: true })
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
    // Warm /register and /login lazy route chunks before holding HTTP requests.
    await page.goto(`${base}/register`)
    await page.getByPlaceholder('用户名', { exact: true }).waitFor()
    await page.locator('.auth-footer a').click()
    await page.waitForURL(`${base}/login`)
    await page.locator('.auth-footer a').click()
    await page.waitForURL(`${base}/register`)

    // 1. Validation failure -> zero unhandledRejection / zero pageerror / zero POST
    await page.locator('.auth-btn').click()
    await page.locator('.el-form-item__error').filter({ hasText: '请输入用户名' }).waitFor()
    assert.equal(state.registerPosts, 0)
    assert.deepEqual(await page.evaluate(() => window.__unhandledRejections), [])
    assert.deepEqual(state.errors, [])

    await page.getByPlaceholder('用户名', { exact: true }).fill('alice')
    await page.getByPlaceholder('密码', { exact: true }).fill('secret123')
    await page.getByPlaceholder('确认密码', { exact: true }).fill('mismatch')
    await page.locator('.auth-btn').click()
    await page.locator('.el-form-item__error').filter({ hasText: '两次密码不一致' }).waitFor()
    assert.equal(state.registerPosts, 0)
    assert.deepEqual(await page.evaluate(() => window.__unhandledRejections), [])
    assert.deepEqual(state.errors, [])
    await screenshot(page, `${device}-1-validation-errors`)
    result.checks.push('empty and mismatched validation failures emit zero POST, zero unhandledRejection, and zero pageerror')

    // 2. Duplicate submit guard & happy path
    const happyGate = state.armHoldRegister()
    await page.getByPlaceholder('确认密码', { exact: true }).fill('secret123')
    await page.locator('.auth-btn').click()
    await page.getByPlaceholder('确认密码', { exact: true }).press('Enter')
    await until(() => happyGate.request, 'held POST /api/user/register')
    await page.getByPlaceholder('确认密码', { exact: true }).press('Enter')
    await sleep(50)
    assert.equal(state.registerPosts, 1, 'duplicate submit must send only ONE POST /api/user/register')
    assert.equal(happyGate.body.username, 'alice')
    assert.equal(happyGate.body.password, 'secret123')
    assert.equal('nickname' in happyGate.body, false, 'blank nickname must be omitted')

    happyGate.resolve()
    await page.waitForURL(`${base}/login`)
    await until(async () => {
      const msgs = await page.evaluate(() => window.__registerMessages)
      return msgs.some(m => m.includes('注册成功,请登录'))
    }, '注册成功,请登录 toast')
    assert.equal(state.registerPosts, 1)
    await screenshot(page, `${device}-2-happy-login`)
    result.checks.push('duplicate submit sends exactly ONE POST /api/user/register, shows 注册成功,请登录, and navigates to /login')

    // 3. Departure abort
    await page.locator('.auth-footer a').click()
    await page.waitForURL(`${base}/register`)
    await page.getByPlaceholder('用户名', { exact: true }).fill('bob')
    await page.getByPlaceholder('密码', { exact: true }).fill('secret123')
    await page.getByPlaceholder('确认密码', { exact: true }).fill('secret123')

    const msgsBeforeAbort = await page.evaluate(() => window.__registerMessages.length)
    const abortGate = state.armHoldRegister({ expectAbort: true })
    await page.locator('.auth-btn').click()
    await until(() => abortGate.request, 'held departure POST /api/user/register')

    const abortedEvent = page.waitForEvent('requestfailed', { predicate: req => req === abortGate.request })
    await page.locator('.auth-footer a').click()
    const failedReq = await abortedEvent
    assert.equal(failedReq.failure()?.errorText, 'net::ERR_ABORTED')
    await page.waitForURL(`${base}/login`)
    abortGate.resolve()
    await sleep(150)

    assert.equal(new URL(page.url()).pathname, '/login')
    const newMsgs = await page.evaluate(n => window.__registerMessages.slice(n), msgsBeforeAbort)
    assert.equal(newMsgs.filter(m => m.includes('注册成功,请登录')).length, 0, 'aborted register must not show success toast')
    assert.ok(state.aborts.some(a => a.key === 'POST /api/user/register' && a.error === 'net::ERR_ABORTED'))
    await screenshot(page, `${device}-3-departure-abort`)
    result.checks.push('navigating to /login mid-register aborts POST /api/user/register with net::ERR_ABORTED and emits zero success toast')

    state.unhandledRejections = await page.evaluate(() => window.__unhandledRejections)
    assert.deepEqual(state.unhandledRejections, [])
    assert.deepEqual(state.external, [])
    assert.deepEqual(state.unknown, [])
    assert.deepEqual(state.errors, [])

    return {
      ...result,
      requests: state.requests,
      registerPosts: state.registerPosts,
      aborts: state.aborts,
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
        registerPosts: state.registerPosts,
        aborts: state.aborts,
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
  for (const file of ['frontend/src/api/modules/user.ts', 'frontend/src/stores/user.ts', 'frontend/src/views/auth/Register.vue']) {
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
      console.log(`PASS ${device} register lifecycle browser checks`)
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
