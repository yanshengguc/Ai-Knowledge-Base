#!/usr/bin/env node
// Production router, full ElementPlus/ECharts, real pointer navigation; synthetic same-origin GETs only.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5198'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/graph-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const roots = [{ id: 1, title: 'Alpha knowledge', category: 'Study' }, { id: 2, title: 'Beta knowledge', category: 'Practice' }]
const files = id => [{ id: id === 1 ? 11 : 21, knowledgeId: id, fileName: id === 1 ? 'Source.md' : 'Other.md', fileType: 'md', status: 'SUCCESS' }]
const graph = { nodes: [{ id: 'k-1', type: 'knowledge', name: 'Alpha knowledge', group: 1, category: 'Study' }, { id: 'k-2', type: 'knowledge', name: 'Beta knowledge', group: 2, category: 'Practice' }, { id: 'f-11', type: 'file', name: 'Source.md', group: 1, status: 'SUCCESS', fileType: 'md' }, { id: 'f-21', type: 'file', name: 'Other.md', group: 2, status: 'SUCCESS', fileType: 'md' }], edges: [{ source: 'k-1', target: 'f-11', type: 'structure', weight: 1 }, { source: 'k-2', target: 'f-21', type: 'structure', weight: 1 }, { source: 'f-11', target: 'f-21', type: 'similar', weight: 0.6 }] }
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
async function until(check, label) { const deadline = Date.now() + 12000; while (!(await check())) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 20)) } }
async function fixture(context, graphData = graph) {
  const s = { requests: [], external: [], unknown: [], errors: [], plans: [], held: [], expectedAborts: new Set(), aborted: [], releaseAfterAbort: [], closing: false }
  await context.addInitScript(origin => {
    if (location.origin !== origin) return
    if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'graph-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
    window.__graphMessages = []
    new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) { if (node.matches('.el-message')) window.__graphMessages.push(node.textContent); for (const message of node.querySelectorAll('.el-message')) window.__graphMessages.push(message.textContent) } }).observe(document, { childList: true, subtree: true })
  }, base)
  await context.routeWebSocket('**/*', socket => {
    if (new URL(socket.url()).origin === base.replace('http:', 'ws:')) socket.connectToServer()
    else { s.external.push(socket.url()); socket.close() }
  })
  await context.route('**/*', async route => {
    const request = route.request(), url = new URL(request.url())
    if (url.origin !== base) { s.external.push(url.href); return route.abort() }
    if (!url.pathname.startsWith('/api/')) {
      if (url.pathname === '/fixture-identity-tab') return route.fulfill({ contentType: 'text/html', body: '<title>Fixture identity tab</title>' })
      return route.continue()
    }
    const key = `${request.method()} ${url.pathname}`; s.requests.push(key)
    let wire, plan
    if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic graph', admin: false })
    else if (key === 'GET /api/graph') {
      const isB = request.headers().authorization === 'Bearer graph-synthetic-B'
      wire = ok(isB ? { nodes: [{ id: 'k-91', type: 'knowledge', name: 'Beta graph 91', group: 91, category: 'B-Study' }], edges: [] } : graphData)
      plan = s.plans.shift(); if (plan) { plan.request = request; await plan.promise; wire = plan.wire }
    }
    else if (key === 'GET /api/knowledge/page') wire = ok({ list: roots, total: 2, page: 1, size: 12 })
    else if (key === 'GET /api/knowledge/categories') wire = ok(['Study', 'Practice'])
    else if (key === 'GET /api/knowledge') wire = ok(roots)
    else if (/^GET \/api\/file\/list\/[12]$/.test(key)) wire = ok(files(Number(url.pathname.slice(-1))))
    else if (/^GET \/api\/knowledge\/[12]$/.test(key)) wire = ok({ ...roots[Number(url.pathname.slice(-1)) - 1], content: '# Synthetic knowledge detail' })
    else if (key === 'GET /api/file/11/content') wire = ok({ id: 11, fileName: 'Source.md', fileType: 'md', content: '# Graph source\n\nOriginal graph file body.' })
    else { s.unknown.push(key); return route.abort() }
    try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) }) }
    catch (error) { if (s.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') s.releaseAfterAbort.push({ key, reason: request.failure().errorText }); else if (!s.closing) { s.errors.push(`Fulfill ${key}: ${error.message}`); throw error } }
    finally { if (plan) plan.handled = true }
  })
  s.hold = wire => { const p = { ...pending(), wire, handled: false, request: null }; s.plans.push(p); s.held.push(p); return p }
  s.expectAbort = p => { assert.ok(p.request, 'exact entered request'); s.expectedAborts.add(p.request) }
  return s
}
async function menu(page, name) {
  let item = page.locator('.aside .el-menu-item').filter({ hasText: new RegExp(`^${name}$`) })
  if (page.viewportSize().width <= 768) { await page.getByRole('button', { name: '打开导航菜单', exact: true }).click(); item = page.locator('.el-drawer:visible .el-menu-item').filter({ hasText: new RegExp(`^${name}$`) }) }
  await item.click()
}
const messages = page => page.evaluate(() => window.__graphMessages)
const refresh = page => page.locator('.graph-header').getByRole('button', { name: '刷新', exact: true }).click()
async function ready(page) { await page.locator('.graph-loading').waitFor({ state: 'hidden' }); await page.locator('.chart-container canvas').first().waitFor(); await until(async () => { const box = await page.locator('.chart-container').boundingBox(); return box && box.width > 100 && box.height > 100 }, 'visible chart dimensions') }
async function stableNodePoint(page, id, receipt) {
  await page.locator('.chart-container').scrollIntoViewIfNeeded()
  // Read the actual rendered-symbol transforms while force layout and resize settle.
  const sample = () => page.evaluate(async nodeId => {
    const entry = performance.getEntriesByType('resource').find(r => new URL(r.name).pathname.endsWith('/echarts_core.js'))
    if (!entry) throw new Error('Actual optimized ECharts module was not observed')
    const echarts = await import(entry.name), element = document.querySelector('.chart-container'), chart = echarts.getInstanceByDom(element)
    if (!chart) throw new Error('Actual chart instance missing')
    const series = chart.getModel().getSeriesByIndex(0), data = series.getData()
    let index = -1; for (let i = 0; i < data.count(); i++) if (data.getId(i) === nodeId) index = i
    if (index < 0) throw new Error(`Missing actual node ${nodeId}`)
    const graphic = data.getItemGraphicEl(index)
    if (!graphic) throw new Error(`Actual node graphic missing: ${nodeId}`)
    const local = graphic.transformCoordToGlobal(0, 0), layoutPixel = chart.convertToPixel({ seriesIndex: 0 }, data.getItemLayout(index)), rect = element.getBoundingClientRect()
    const x = rect.left + local[0], y = rect.top + local[1], hit = document.elementFromPoint(x, y)
    return { x, y, local, layoutPixel, width: rect.width, height: rect.height, chartWidth: chart.getWidth(), chartHeight: chart.getHeight(), inViewport: x > 0 && x < innerWidth && y > 0 && y < innerHeight, hitWithinChart: !!hit && element.contains(hit), hitTag: hit?.tagName, hitClass: typeof hit?.className === 'string' ? hit.className : '', selected: document.querySelector('.side-title')?.textContent || null }
  }, id)
  const deadline = Date.now() + 12000
  let point, previous, stable = 0
  while (Date.now() < deadline) {
    point = await sample(); receipt.samples.push(point)
    const same = previous && Math.hypot(point.x - previous.x, point.y - previous.y) < 0.5 && point.width === previous.width && point.height === previous.height && point.chartWidth === previous.chartWidth && point.chartHeight === previous.chartHeight
    stable = same && point.inViewport && point.hitWithinChart ? stable + 1 : 0
    if (stable >= 5) break
    previous = point; await new Promise(resolve => setTimeout(resolve, 80))
  }
  assert.ok(stable >= 5, 'actual symbol/viewport/DOM hit must stabilize before pointer input')
  assert.ok(point.local[0] >= 0 && point.local[0] <= point.width && point.local[1] >= 0 && point.local[1] <= point.height, 'node inside actual chart')
  return { point, sample }
}
async function clickNode(page, id, expectedName) {
  const receipt = { id, expectedName, samples: [], pointerClicks: 0 }
  page.__graphClicks.push(receipt)
  const { point, sample } = await stableNodePoint(page, id, receipt)
  receipt.before = point; await page.mouse.click(point.x, point.y); receipt.pointerClicks = 1; receipt.after = await sample()
  await page.locator('.side-title').filter({ hasText: new RegExp(`^${expectedName.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}$`) }).waitFor()
  receipt.selected = await page.locator('.side-title').innerText()
}
async function warmServerModules(browser) {
  // Separate context primes Vite's lazy module/CSS optimizer, then closes. Measured contexts remain fresh.
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, serviceWorkers: 'block' }), s = await fixture(context), page = await context.newPage()
  const receipt = { purpose: 'server module/CSS compilation only; not measured user history or first Vite compilation', visited: [], requests: [], external: [], unknown: [], errors: [], contextClosed: false }
  page.on('pageerror', error => s.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') s.errors.push(message.text()) })
  page.on('requestfailed', request => { if (!s.closing) s.errors.push(`Warmup request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try {
    for (const [route, selector] of [['/graph', '.graph-header'], ['/knowledge', '.knowledge-list .page-header'], ['/knowledge/1', '.detail-header'], ['/tree?knowledgeId=2', '.tree-page'], ['/graph', '.graph-header']]) {
      await page.goto(`${base}${route}`); await page.locator(selector).waitFor(); await page.waitForLoadState('networkidle'); receipt.visited.push(page.url())
    }
    // The final 401 scenario lazily imports Login. This imports its module only in the disposable compiler context.
    await page.evaluate(() => import('/src/views/auth/Login.vue')); await page.waitForLoadState('networkidle')
    assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, [])
    return receipt
  } finally {
    s.closing = true; await context.close(); receipt.contextClosed = true
    Object.assign(receipt, { requests: s.requests, external: s.external, unknown: s.unknown, errors: s.errors })
    await fs.writeFile(path.join(out, 'server-warmup.json'), JSON.stringify(receipt, null, 2))
  }
}
async function run(browser, device, viewport) {
  const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' }), s = await fixture(context), page = await context.newPage()
  const result = { device, viewport, checks: [], boundaries: ['ECharts loaded module/model layout read only for pointer coordinates', 'DOM refresh click under modal solely for independent-preview boundary'] }
  page.__graphClicks = []
  page.on('pageerror', error => s.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') s.errors.push(message.text()) })
  page.on('requestfailed', request => { if (s.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') s.aborted.push({ key: `${request.method()} ${new URL(request.url()).pathname}`, reason: request.failure().errorText }); else if (!s.closing) s.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try {
    const old = s.hold({ code: 500, message: 'OLD graph failure', data: null })
    await page.goto(`${base}/graph`); await until(() => old.request, 'initial unprewarmed graph GET'); await page.locator('.graph-loading').waitFor(); s.expectAbort(old)
    const before = (await messages(page)).length
    await menu(page, '知识库'); await page.waitForURL(`${base}/knowledge`); await page.locator('.card-title').filter({ hasText: /^Alpha knowledge$/ }).waitFor()
    await until(() => s.aborted.length === 1, 'exact old graph GET abort before response release')
    old.resolve(); await until(() => old.handled, 'release old failed response after abort')
    assert.equal((await messages(page)).length, before); assert.equal(page.url(), `${base}/knowledge`)
    await page.screenshot({ path: path.join(out, `${device}-left-pending-graph.png`), fullPage: true })
    result.checks.push('fresh browser context first visits graph; pending GET canceled by real desktop/mobile menu navigation; released old500 adds zero shared/component messages')

    await menu(page, '知识图谱'); await page.waitForURL(`${base}/graph`); await ready(page)
    await clickNode(page, 'f-11', 'Source.md'); assert.ok((await page.locator('.side-body').innerText()).includes('Study'))
    await page.locator('.side-actions').getByRole('button', { name: '查看原文', exact: true }).click()
    await page.locator('.el-drawer:visible .markdown-preview').filter({ hasText: 'Original graph file body.' }).waitFor()
    const graphCalls = s.requests.filter(x => x === 'GET /api/graph').length
    // Explicit controlled DOM boundary: the modal correctly prevents a normal pointer from hitting the background button.
    await page.evaluate(() => document.querySelector('.graph-header button').click())
    await until(() => s.requests.filter(x => x === 'GET /api/graph').length === graphCalls + 1, 'graph refresh under independent preview')
    await ready(page); assert.equal(await page.locator('.el-drawer:visible .markdown-preview').isVisible(), true)
    await page.screenshot({ path: path.join(out, `${device}-preview-retained.png`), fullPage: true })
    await page.locator('.el-drawer:visible .el-drawer__close-btn').click(); await page.locator('.el-drawer:visible').waitFor({ state: 'hidden' })
    await clickNode(page, 'f-11', 'Source.md'); await page.locator('.side-actions').getByRole('button', { name: '查看详情', exact: true }).click()
    await page.waitForURL(`${base}/knowledge/1`); await page.locator('.detail-header h2').filter({ hasText: /^Alpha knowledge$/ }).waitFor()
    result.checks.push('real ECharts file pointer opens correct original; preview survives controlled background refresh; file detail navigation retains group')

    await menu(page, '知识图谱'); await ready(page); await clickNode(page, 'k-2', 'Beta knowledge')
    await page.locator('.side-actions').getByRole('button', { name: '进入知识树', exact: true }).click()
    await page.waitForURL(`${base}/tree?knowledgeId=2`); await page.locator('.node-label').filter({ hasText: /^Other\.md$/ }).waitFor()
    assert.equal(await page.locator('.el-tree-node.is-current > .el-tree-node__content .node-label').innerText(), 'Beta knowledge')
    result.checks.push('real ECharts knowledge pointer and side action reach production Tree query with correct current node')

    await menu(page, '知识图谱'); await ready(page)
    const failure = s.hold({ code: 500, message: 'Current graph failure', data: null }); await refresh(page); await until(() => failure.request, 'current failed refresh'); assert.equal(await page.locator('.graph-header button').isDisabled(), true)
    failure.resolve(); await page.locator('.graph-empty').getByRole('button', { name: '重试', exact: true }).waitFor()
    assert.ok((await messages(page)).some(m => m.includes('Current graph failure'))); assert.ok((await messages(page)).some(m => m.includes('图谱加载失败')))
    await page.locator('.graph-empty').getByRole('button', { name: '重试', exact: true }).click(); await ready(page); await clickNode(page, 'k-1', 'Alpha knowledge')
    result.checks.push('current genuine failure keeps shared/Graph feedback and real retry recovers interactive graph')

    const empty = s.hold(ok({ nodes: [], edges: [] })); await refresh(page); await until(() => empty.request, 'empty graph refresh'); empty.resolve()
    await page.locator('.graph-empty').getByText('还没有知识条目,先去知识库创建一个吧', { exact: true }).waitFor()
    assert.equal(await page.locator('.graph-empty').getByRole('button', { name: '重试', exact: true }).count(), 0)
    await refresh(page); await ready(page); await clickNode(page, 'f-11', 'Source.md')
    await page.screenshot({ path: path.join(out, `${device}-recovered-graph.png`), fullPage: true })
    result.checks.push('true empty graph remains distinct from failure and explicit refresh restores real node selection')

    const otherTab = await context.newPage()
    await otherTab.goto(`${base}/fixture-identity-tab`)
    const graphCallsBeforeB = s.requests.filter(x => x === 'GET /api/graph').length
    await otherTab.evaluate(() => localStorage.setItem('akb_token', 'graph-synthetic-B'))
    await until(() => s.requests.filter(x => x === 'GET /api/graph').length === graphCallsBeforeB + 1, 'cross-tab B graph reload')
    await ready(page); await clickNode(page, 'k-91', 'Beta graph 91')
    await otherTab.evaluate(() => localStorage.setItem('akb_token', 'graph-synthetic-A'))
    await until(() => s.requests.filter(x => x === 'GET /api/graph').length === graphCallsBeforeB + 2, 'cross-tab A graph reload')
    await ready(page); await clickNode(page, 'k-1', 'Alpha knowledge')
    await otherTab.close()
    result.checks.push('cross-tab account switch automatically reloads new account graph and restores interactivity')

    const expired = s.hold({ code: 401, message: 'Current graph expired', data: null }), messageStart = (await messages(page)).length
    await refresh(page); await until(() => expired.request, 'current401 graph'); expired.resolve(); await page.waitForURL(`${base}/login`)
    assert.equal(await page.evaluate(() => localStorage.getItem('akb_token')), null)
    const added = (await messages(page)).slice(messageStart); assert.equal(added.length, 1); assert.ok(added[0].includes('Current graph expired'))
    assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, []); assert.equal(s.aborted.length, 1); assert.ok(s.requests.every(key => key.startsWith('GET ')))
    result.checks.push('current401 still clears token and follows production login navigation without extra graph error or anonymous reload')
    return { ...result, clicks: page.__graphClicks, requests: s.requests, aborted: s.aborted, releaseAfterAbort: s.releaseAfterAbort, external: s.external, unknown: s.unknown, errors: s.errors }
  } catch (error) { await page.screenshot({ path: path.join(out, `${device}-failure.png`), fullPage: true }).catch(() => {}); throw Object.assign(error, { evidence: { ...result, clicks: page.__graphClicks, requests: s.requests, aborted: s.aborted, external: s.external, unknown: s.unknown, errors: s.errors } }) }
  finally { s.closing = true; s.held.forEach(p => p.resolve()); await context.close() }
}
async function testTooltipNames(browser) {
  const names = [
    { id: 'k-1', prefix: 'Alpha knowledge', name: 'Alpha knowledge' },
    { id: 'k-2', prefix: 'C++', name: 'C++ <vector> · <em data-tooltip-fixture>containers</em>' },
    { id: 'f-21', prefix: 'Reference', name: 'Reference &amp; glossary.md' },
  ]
  const graphData = { ...graph, nodes: graph.nodes.map(n => ({ ...n, name: names.find(value => value.id === n.id)?.name ?? n.name })) }
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, serviceWorkers: 'block' })
  const s = await fixture(context, graphData), page = await context.newPage(), hovers = []
  page.on('pageerror', error => s.errors.push(error.message))
  page.on('console', message => { if (message.type() === 'error') s.errors.push(message.text()) })
  page.on('requestfailed', request => { if (!s.closing) s.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`) })
  try {
    await page.goto(`${base}/graph`); await ready(page)
    for (const { id, prefix, name } of names) {
      const receipt = { id, name, samples: [] }
      hovers.push(receipt)
      const { point } = await stableNodePoint(page, id, receipt)
      await page.mouse.move(point.x, point.y)
      // The HTML tooltip is a direct child of the chart root, separate from the canvas.
      const tip = page.locator('.chart-container > div').filter({ hasText: prefix })
      await tip.waitFor({ state: 'visible' })
      Object.assign(receipt, await tip.evaluate(el => ({
        text: el.innerText, html: el.innerHTML,
        parsedTags: Array.from(el.querySelectorAll('vector, em[data-tooltip-fixture]'), tag => tag.localName),
      })))
      await tip.screenshot({ path: path.join(out, `tooltip-${id}.png`) })
    }
    assert.equal(page.url(), `${base}/graph`)
    assert.equal(s.requests.filter(key => key === 'GET /api/graph').length, 1)
    assert.deepEqual(s.external, []); assert.deepEqual(s.unknown, []); assert.deepEqual(s.errors, [])
    assert.equal(hovers[0].text, names[0].name, 'ordinary tooltip')
    assert.deepEqual(hovers.map(({ text, parsedTags }) => ({ text, parsedTags })),
      names.map(({ name }) => ({ text: name, parsedTags: [] })), 'hovered titles and file names must be rendered literally')
    console.log('PASS literal knowledge and file names in hovered HTML tooltips')
  } finally {
    const receipt = { url: page.url(), graphData, hovers, requests: s.requests, external: s.external, unknown: s.unknown, errors: s.errors }
    s.closing = true; await context.close()
    await fs.writeFile(path.join(out, 'tooltip-hovers.json'), JSON.stringify(receipt, null, 2))
  }
}
async function main() {
  await fs.mkdir(out, { recursive: true })
  const sources = {}
  for (const file of ['frontend/src/views/knowledge/GraphPanel.vue', 'frontend/src/api/modules/graph.ts']) sources[file] = crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname, '..', file))).digest('hex')
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe' }), results = []
  let serverWarmup
  try {
    serverWarmup = await warmServerModules(browser)
    for (const [device, viewport] of [['desktop', { width: 1440, height: 900 }], ['mobile', { width: 375, height: 812 }]]) {
      results.push(await run(browser, device, viewport)); console.log(`PASS ${device} graph lifecycle browser checks`)
    }
    await testTooltipNames(browser)
  }
  finally { await browser.close(); await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({ sources, serverWarmup, results, browserClosed: !browser.isConnected() }, null, 2)) }
}
main().catch(async error => { console.error(error); await fs.mkdir(out, { recursive: true }); await fs.writeFile(path.join(out, 'failure.json'), JSON.stringify({ message: error.message, evidence: error.evidence }, null, 2)); process.exitCode = 1 })
