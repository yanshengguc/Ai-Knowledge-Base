#!/usr/bin/env node
// Real ElementPlus + production router/UI. Only strict same-origin synthetic GETs are fulfilled.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const crypto = require('node:crypto')
const { chromium } = require('playwright')
const base = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5196'
assert.match(base, /^http:\/\/127\.0\.0\.1:\d+$/)
const out = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/tree-lifecycle-browser')
const ok = data => ({ code: 200, message: 'success', data })
const roots = [{ id: 1, title: 'K1' }, { id: 2, title: 'K2' }]
const files = id => [{ id: id * 10, knowledgeId: id, fileName: `K${id}.md`, status: 'SUCCESS' }]
const pending = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
async function until(check, label) { const deadline = Date.now() + 10000; while (!check()) { if (Date.now() > deadline) throw new Error(`Timed out: ${label}`); await new Promise(r => setTimeout(r, 20)) } }
async function fixture(context) {
 const s = { requests: [], external: [], unknown: [], errors: [], expectedAborts: new Set(), aborted: [], releaseAfterAbort: [], plans: new Map(), held: [], closing: false }
 await context.addInitScript(origin => {
  if (location.origin !== origin) return
  if (!localStorage.getItem('akb_token')) localStorage.setItem('akb_token', 'tree-synthetic-A'); localStorage.setItem('akb_lang', 'zh')
  window.__treeMessages = []
  new MutationObserver(records => { for (const record of records) for (const node of record.addedNodes) if (node.nodeType === 1) { if (node.matches('.el-message')) window.__treeMessages.push(node.textContent); for (const message of node.querySelectorAll('.el-message')) window.__treeMessages.push(message.textContent) } }).observe(document, { childList: true, subtree: true })
 }, base)
 await context.route('**/*', async route => {
  const request = route.request(), url = new URL(request.url())
  if (url.origin !== base) { s.external.push(url.href); return route.abort() }
  if (!url.pathname.startsWith('/api/')) {
  if (url.pathname === '/fixture-identity-tab') return route.fulfill({ contentType: 'text/html', body: '<title>Fixture identity tab</title>' })
  return route.continue()
}
  const key = `${request.method()} ${url.pathname}`; s.requests.push(key)
  let wire
  if (key === 'GET /api/user/me') wire = ok({ id: 1, username: 'Synthetic tree', admin: false })
  else if (key === 'GET /api/knowledge') wire = ok(request.headers().authorization === 'Bearer tree-synthetic-B' ? [{ id: 91, title: 'Beta K91' }] : roots)
  else if (/^GET \/api\/file\/list\/[12]$/.test(key)) wire = ok(files(Number(url.pathname.slice(-1))))
  else if (/^GET \/api\/file\/(10|20)\/content$/.test(key)) wire = ok({ id: Number(url.pathname.split('/')[3]), fileName: url.pathname.includes('/10/') ? 'K1.md' : 'K2.md', content: '# Tree original\n\nCurrent tree file body.', fileType: 'md' })
  else if (key === 'GET /api/knowledge/page') wire = ok({ list: roots, total: 2, page: 1, size: 12 })
  else if (key === 'GET /api/knowledge/categories') wire = ok([])
  else if (/^GET \/api\/knowledge\/[12]$/.test(key)) wire = ok({ ...roots[Number(url.pathname.slice(-1)) - 1], content: '# Current knowledge' })
  else { s.unknown.push(key); return route.abort() }
  const plan = s.plans.get(key)?.shift()
  if (plan) { plan.request = request; await plan.promise; wire = plan.wire }
  try { await route.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) }) }
  catch (error) { if (s.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') s.releaseAfterAbort.push({ key, reason: request.failure().errorText }); else if (!s.closing) { s.errors.push(`Fulfill ${key}: ${error.message}`); throw error } }
 })
 s.hold = (key, wire) => { const p = { ...pending(), wire, key }, queue = s.plans.get(key) || []; queue.push(p); s.plans.set(key, queue); s.held.push(p); return p }
 s.expectAbort = p => { assert.ok(p.request, 'register exact entered Request before cancel'); s.expectedAborts.add(p.request) }
 return s
}
const refresh = page => page.getByRole('button', { name: '刷新树', exact: true }).click()
const node = (page, label) => page.locator('.el-tree-node').filter({ has: page.locator('.node-label', { hasText: new RegExp(`^${label}$`) }) }).first()
const currentLabel = page => page.locator('.el-tree-node.is-current > .el-tree-node__content .node-label').innerText()
const messages = page => page.evaluate(() => window.__treeMessages)
const expand = (page, label) => node(page, label).locator(':scope > .el-tree-node__content .el-tree-node__expand-icon').click()
async function query(page, knowledgeId) {
 // Controlled navigation boundary only: production router/history, not component internals.
 await page.evaluate(async id => { const { default: router } = await import('/src/router/index.ts'); await router.push({ path: '/tree', query: id == null ? {} : { knowledgeId: String(id) } }) }, knowledgeId)
}
async function menu(page, name) {
 let item = page.locator('.aside .el-menu-item').filter({ hasText: name })
 if (page.viewportSize().width <= 768) { await page.getByRole('button', { name: '打开导航菜单', exact: true }).click(); item = page.locator('.el-drawer:visible .el-menu-item').filter({ hasText: name }) }
 const receipt={branch:page.viewportSize().width<=768?'mobile drawer':'desktop aside',text:(await item.innerText()).trim(),before:page.url()};await item.click();receipt.after=page.url();return receipt
}
async function run(browser, device, viewport) {
 const context = await browser.newContext({ viewport, reducedMotion: 'reduce', serviceWorkers: 'block' }), s = await fixture(context), page = await context.newPage()
 const result = { device, viewport, checks: [], navigations: [], queryHistoryBoundary: 'production router.push between same /tree component; browser Back restores prior query' }
 page.on('framenavigated',frame=>{if(frame===page.mainFrame())result.navigations.push(frame.url())});
 page.on('pageerror', error => s.errors.push(error.message))
 page.on('console', message => { if (message.type() === 'error') s.errors.push(message.text()) })
 page.on('requestfailed', request => { if (s.expectedAborts.has(request) && request.failure()?.errorText === 'net::ERR_ABORTED') s.aborted.push({ key: `${request.method()} ${new URL(request.url()).pathname}`, reason: request.failure().errorText }); else if (!s.closing) s.errors.push(`Unexpected request failure ${request.url()}: ${request.failure()?.errorText}`) })
 try {
  // Warm real lazy navigation targets before any pending ownership assertions.
  await page.goto(`${base}/knowledge`);await page.locator('.card-title',{hasText:'K1'}).waitFor();
  await page.goto(`${base}/knowledge/1`);await page.locator('.detail').waitFor();
  const a = s.hold('GET /api/knowledge', ok([{ id: 1, title: 'Old K1' }]))
  await page.goto(`${base}/tree?knowledgeId=2`); await until(() => a.request, 'initial root A'); s.expectAbort(a)
  await refresh(page); await page.locator('.node-label', { hasText: /^K2\.md$/ }).waitFor(); assert.equal(await currentLabel(page), 'K2')
  const before = (await messages(page)).length; a.resolve(); await until(() => s.aborted.length === 1, 'root A actual abort'); await page.waitForTimeout(100)
  assert.equal((await messages(page)).length, before); assert.equal(await currentLabel(page), 'K2')
  await query(page, 1); await page.locator('.node-label', { hasText: /^K1\.md$/ }).waitFor(); assert.equal(await currentLabel(page), 'K1')
  await page.goBack(); await page.waitForURL('**/tree?knowledgeId=2'); await page.waitForTimeout(120); assert.equal(await currentLabel(page), 'K2'); assert.equal((await messages(page)).length, before)
  await page.screenshot({ path: path.join(out, `${device}-current-tree-history.png`), fullPage: true })
  result.checks.push('actual keyed refresh cancels older root snapshot; new K2 focus and production query Back history use current cache without notFound')

  const oldError = s.hold('GET /api/knowledge', { code: 500, message: 'OLD root failure' }); await refresh(page); await until(() => oldError.request, 'pending old root error'); s.expectAbort(oldError)
  await refresh(page); await page.locator('.node-label', { hasText: /^K2\.md$/ }).waitFor(); const beforeError = (await messages(page)).length; oldError.resolve(); await until(() => s.aborted.length === 2, 'old root failure canceled'); await page.waitForTimeout(100); assert.equal((await messages(page)).length, beforeError)
  result.checks.push('new root remains valid after older held business500; no old shared/component message is added')

  const child = s.hold('GET /api/file/list/1', { code: 500, message: 'OLD child failure' }); await expand(page, 'K1'); await until(() => child.request, 'old K1 child pending'); s.expectAbort(child)
  await refresh(page); await page.locator('.node-label', { hasText: /^K2\.md$/ }).waitFor(); const beforeChild = (await messages(page)).length; child.resolve(); await until(() => s.aborted.length === 3, 'old child canceled'); await page.waitForTimeout(100); assert.equal((await messages(page)).length, beforeChild)
  await page.locator('.node-label', { hasText: /^K2\.md$/ }).click(); await page.locator('.el-drawer:visible .markdown-preview').waitFor()
  // Drawer is modal: explicitly dispatch the real button DOM event for this sibling boundary.
  const rootsBeforePreviewRefresh=s.requests.filter(key=>key==='GET /api/knowledge').length,childrenBeforePreviewRefresh=s.requests.filter(key=>key==='GET /api/file/list/2').length;await page.evaluate(()=>document.querySelector('.tree-toolbar button').click());await until(()=>s.requests.filter(key=>key==='GET /api/knowledge').length===rootsBeforePreviewRefresh+1,'controlled DOM refresh under modal');await until(()=>s.requests.filter(key=>key==='GET /api/file/list/2').length===childrenBeforePreviewRefresh+1,'new root completed and current K2 expanded');await page.locator('.node-label',{hasText:/^K2\.md$/}).waitFor();assert.equal(await currentLabel(page),'K2');assert.equal(await page.locator('.el-drawer:visible .markdown-preview').isVisible(), true)
  await page.screenshot({ path: path.join(out, `${device}-preview-survives-refresh.png`), fullPage: true })
  await page.locator('.el-drawer:visible .el-drawer__close-btn').click(); await page.locator('.el-drawer:visible').waitFor({ state: 'hidden' })
  result.checks.push('old child GET canceled on refresh; real file preview opens and survives controlled real-button DOM refresh while modal blocks pointer access')

  await query(page, null); await refresh(page); await node(page, 'K1').waitFor()
  const p1=s.hold('GET /api/file/list/1',ok(files(1))),p2=s.hold('GET /api/file/list/2',ok(files(2)))
  await expand(page,'K1'); await expand(page,'K2'); await until(()=>p1.request&&p2.request,'two independent child requests');p2.resolve();await page.locator('.node-label',{hasText:/^K2\.md$/}).waitFor();assert.equal(await page.locator('.node-label',{hasText:/^K1\.md$/}).count(),0);p1.resolve();await page.locator('.node-label',{hasText:/^K1\.md$/}).waitFor()
  result.checks.push('current K1/K2 lazy children may run concurrently and settle in reverse order under the correct parents')

  const badRoot=s.hold('GET /api/knowledge',{code:500,message:'Current root failure'});await refresh(page);await until(()=>badRoot.request,'current root failure');badRoot.resolve();await page.locator('.error-node').waitFor();await page.locator('.error-node').getByRole('button',{name:'重试',exact:true}).click();await node(page,'K1').waitFor()
  const badChild=s.hold('GET /api/file/list/1',{code:500,message:'Current child failure'});await expand(page,'K1');await until(()=>badChild.request,'current child failure');badChild.resolve();await page.locator('.error-node').waitFor();await page.locator('.error-node').getByRole('button',{name:'重试',exact:true}).click();await page.locator('.node-label',{hasText:/^K1\.md$/}).waitFor()
  const empty=s.hold('GET /api/knowledge',ok([]));await refresh(page);await until(()=>empty.request,'current empty');empty.resolve();await page.locator('.el-tree__empty-text').waitFor();await refresh(page);await node(page,'K1').waitFor()
  await query(page,999);await page.waitForTimeout(100);assert.ok((await messages(page)).some(text=>text.includes('未找到对应的知识条目')));await query(page,null)
  await page.screenshot({path:path.join(out,`${device}-current-recovery.png`),fullPage:true})
  result.checks.push('current root and child errors retain visible retry; true empty and genuinely missing query preserve original feedback')
      const otherTab = await context.newPage()
      await otherTab.goto(`${base}/fixture-identity-tab`)
      await otherTab.evaluate(() => localStorage.setItem('akb_token', 'tree-synthetic-B'))
      await node(page, 'Beta K91').waitFor()
      assert.equal(await page.locator('.node-label', { hasText: /^K1$/ }).count(), 0)
      await otherTab.evaluate(() => localStorage.setItem('akb_token', 'tree-synthetic-A'))
      await node(page, 'K1').waitFor()
      await otherTab.close()
      result.checks.push('cross-tab account switch automatically reloads new account knowledge tree')

  const leaving=s.hold('GET /api/knowledge',ok([]));await refresh(page);await until(()=>leaving.request,'leaving root');s.expectAbort(leaving);const beforeLeave=(await messages(page)).length
  result.menuNavigation=await menu(page,'知识库');await page.waitForURL('**/knowledge');leaving.resolve();await until(()=>s.aborted.length===4,'unmount root canceled');await page.waitForTimeout(100);assert.equal((await messages(page)).length,beforeLeave)
  await page.goBack();await page.waitForURL('**/tree');await node(page,'K1').waitFor();await node(page,'K1').locator(':scope > .el-tree-node__content .node-label').click();await page.waitForURL('**/knowledge/1');await page.locator('.detail').waitFor()
  result.checks.push('real menu/history unmount cancels old root without a late message; normal knowledge node still navigates to its detail')
  assert.equal(s.expectedAborts.size,4);assert.equal(s.aborted.length,4);assert.deepEqual(s.external,[]);assert.deepEqual(s.unknown,[]);assert.deepEqual(s.errors,[])
  return {...result,requests:s.requests,aborted:s.aborted,releaseAfterAbort:s.releaseAfterAbort,external:s.external,unknown:s.unknown,errors:s.errors}
 } catch(error) { await page.screenshot({path:path.join(out,`${device}-failure.png`),fullPage:true}).catch(()=>{});throw Object.assign(error,{evidence:{...result,requests:s.requests,aborted:s.aborted,external:s.external,unknown:s.unknown,errors:s.errors}}) }
 finally { s.closing=true;s.held.forEach(p=>p.resolve());await context.close() }
}
async function main(){await fs.mkdir(out,{recursive:true});const sources={};for(const file of ['frontend/src/views/knowledge/Tree.vue','frontend/src/api/modules/knowledge.ts'])sources[file]=crypto.createHash('sha256').update(await fs.readFile(path.join(__dirname,'..',file))).digest('hex');const browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH||'C:/Program Files/Google/Chrome/Application/chrome.exe'}),results=[];try{for(const[device,viewport]of[['desktop',{width:1440,height:900}],['mobile',{width:375,height:812}]]){results.push(await run(browser,device,viewport));console.log(`PASS ${device} tree lifecycle browser checks`)}}finally{await browser.close();await fs.writeFile(path.join(out,'results.json'),JSON.stringify({sources,results,browserClosed:!browser.isConnected()},null,2))}}
main().catch(async error=>{console.error(error);await fs.mkdir(out,{recursive:true});await fs.writeFile(path.join(out,'failure.json'),JSON.stringify({message:error.message,evidence:error.evidence},null,2));process.exitCode=1})
