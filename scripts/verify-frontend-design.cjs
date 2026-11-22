#!/usr/bin/env node
/** Browser smoke checks with isolated API fixtures, never a real backend.
 * Start the isolated scratch Vite runner on 127.0.0.1:5189. Optional environment variables:
 * LEARNING_SMOKE_BASE_URL, NODE_PATH, PLAYWRIGHT_EXECUTABLE_PATH,
 * PLAYWRIGHT_OUTPUT_DIR (defaults to ignored frontend/node_modules cache).
 */
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')
const baseUrl = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5189'
assert.match(baseUrl, /^http:\/\/127\.0\.0\.1:\d+$/)
const out=path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/frontend-design')
const nodes = [
  { id: 11, parentId: null, nodeIndex: 0, level: 1, title: 'JWT 认证', sourceChunkCount: 1 },
  { id: 12, parentId: null, nodeIndex: 1, level: 1, title: '资源授权', sourceChunkCount: 1 },
]
const ok = (data) => ({ code: 200, message: 'success', data })
const reference = 'JWT 只验证身份，资源归属需要独立授权。'
const savedAnswer = '  我认为 JWT 验证身份。\n授权还要查资源归属。  '

function pending() {
  let release
  const promise = new Promise((resolve) => { release = resolve })
  return { promise, release }
}

function record(id, userId = 1, nodeId = 11) {
  return {
    id, userId, nodeId, fileId: 101, title: nodes.find((node) => node.id === nodeId).title,
    question: `学习记录问题 ${id}`, answer: null, referenceRevealed: false, answeredAfterReveal: null,
    referenceAnswer: reference,
    sources: [{ fileId: 101, chunkId: 1000 + nodeId, chunkIndex: 0, content: 'JWT 验证身份。', hash: 'fixture-content-hash', fileName: '认证与授权.md' }],
    sourceState: 'current', createdAt: '2026-10-07T08:00:00', answeredAt: null,
  }
}

function wire(value) {
  return { ...value, referenceAnswer: value.referenceRevealed ? value.referenceAnswer : null }
}

async function fixture(context, enabled = true, options = {}) {
  const state = { admin:false, empty:false, noSources:false, detailError:false, fileError:false, selfChecks:0, requests:[], external:[], enabled, extraFiles:false, retryPosts:0, fileGets:0, attemptBodies:[], attempts:[], available: true, nextId: 501, records: new Map(), unexpected: [], operations: [], errors: {}, waits: {}, responses: [] }
  await context.addInitScript((options) => {
    if(options.anonymous)localStorage.removeItem('akb_token');else if(!localStorage.getItem('akb_token'))localStorage.setItem('akb_token','record-smoke-user-1')
    localStorage.setItem('akb_lang','zh')
    if(options.seedTheme!==undefined)localStorage.setItem('aikb.ui.theme',options.seedTheme)
    const read=Storage.prototype.getItem,write=Storage.prototype.setItem
    if(options.failRead)Storage.prototype.getItem=function(key){if(key==='aikb.ui.theme')throw new DOMException('Fixture denies theme read','SecurityError');return read.call(this,key)}
    if(options.failWrite)Storage.prototype.setItem=function(key,value){if(key==='aikb.ui.theme')throw new DOMException('Fixture denies theme write','QuotaExceededError');return write.call(this,key,value)}
  }, options)
  await context.route('**/*', route=>{const url=new URL(route.request().url());if(url.origin===baseUrl||url.protocol==='data:')return route.continue();state.external.push(url.href);return route.abort()})
  await context.route(/\/api\//, async (route) => {
    const apiUrl = new URL(route.request().url())
    if (apiUrl.origin !== baseUrl) {
      state.external.push(apiUrl.href)
      return route.abort()
    }
    const apiPath = apiUrl.pathname
    if (!apiPath.startsWith('/api/')) return route.continue()
    const method = route.request().method()
    state.requests.push(method+' '+apiPath)
    const userId = Number((route.request().headers().authorization || '').match(/user-(\d+)/)?.[1] || 1)
    let data
    let operation
    let recordId
    if (apiPath === '/api/learning/records' && method === 'POST') operation = 'create'
    else if (apiPath === '/api/learning/records' && method === 'GET') operation = 'list'
    else if (/\/records\/\d+\/answer$/.test(apiPath)) operation = 'save'
    else if (/\/records\/\d+\/reveal$/.test(apiPath)) operation = 'reveal'
    else if (/\/records\/\d+$/.test(apiPath)) operation = method === 'DELETE' ? 'delete' : 'get'
    if (operation) {
      recordId = Number(apiPath.split('/').find((segment) => /^\d+$/.test(segment)))
      state.operations.push({ operation, userId, recordId })
      const wait = state.waits[operation]
      delete state.waits[operation]
      if (wait) await wait
      const error = state.errors[operation]
      delete state.errors[operation]
      if (error) {
        await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: error.code || 503, message: error.message, data: null }) })
        return
      }
    }
    if(apiPath==='/api/knowledge')data=[];else if(apiPath==='/api/knowledge/tree')data=[];else if(apiPath==='/api/file/102/retry-index'){state.retryPosts++;await route.fulfill({contentType:'application/json',body:JSON.stringify({code:503,message:'索引受理结果未确认',data:null})});return}
    else if(apiPath==='/api/file/102'){state.fileGets++;if(state.fileWait)await state.fileWait;data={id:102,status:'PROCESSING',indexRetryAllowed:true}}
    else if(apiPath==='/api/knowledge/1' && state.detailError){await route.fulfill({contentType:'application/json',body:JSON.stringify({code:403,message:'没有访问此知识的权限',data:null})});return}
    else if (/^\/api\/learning\/records\/\d+\/attempts$/.test(apiPath)) {if(method==='GET')data=state.attempts;else {const body=route.request().postDataJSON();state.attemptBodies.push(body);if(state.attemptBodies.length===1){await route.fulfill({contentType:'application/json',body:JSON.stringify({code:503,message:'保存结果未确认，请重试',data:null})});return;}data={id:901,recordId:501,requestId:body.requestId,answer:body.answer,answeredAfterReveal:false,answeredAt:'2026-10-30T12:00:00'};state.attempts.push(data)}}
    else if(apiPath==='/api/learning/self-check'){state.selfChecks++;if(state.selfWait)await state.selfWait;data={nodeId:11,fileId:101,question:'为什么身份验证不能代替资源授权？',referenceAnswer:reference,sources:[{fileId:101,chunkId:1011,chunkIndex:0,content:'JWT 验证身份。',fileName:'认证与授权.md'}]}}
    else if (apiPath === '/api/user/me') data = { id: userId, username: `record-smoke-user-${userId}`, admin: state.admin }
    else if (apiPath === '/api/knowledge/1') data = state.detailError ? null : { id: 1, title: '认证与授权 · 合成测试资料', content: state.empty ? '' : '# 知识正文\n\n认证解决“你是谁”，授权解决“你能访问什么”。JWT 可以携带身份声明，但签名验证通过不代表用户可以访问任意资源。\n\n访问笔记、知识库与学习记录时，还需要检查当前用户是否拥有目标资料。把身份与资源归属分开，才能避免越权访问。\n\n本地合成测试资料。这里是知识条目正文；附件来源切片在章节学习中单独呈现。' }
    else if (apiPath === '/api/file/list/1' && state.fileError) {await route.fulfill({contentType:'application/json',body:JSON.stringify({code:503,message:'资料加载失败',data:null})});return}
    else if (apiPath === '/api/file/list/1') data = [{ id: 101, knowledgeId: 1, fileName: '认证与授权.md', fileType: 'text/markdown', status: 'SUCCESS' }].concat(state.extraFiles ? [{id:102,knowledgeId:1,fileName:'认证协议补充材料与访问控制案例.pdf',fileType:'application/pdf',status:'FAILED',indexRetryAllowed:true,errorMsg:'索引未完成，已保存切片仍保留，可稍后手动重试。'},{id:103,knowledgeId:1,fileName:'资源权限课堂材料.pdf',fileType:'application/pdf',status:'PROCESSING',indexRetryAllowed:false,indexRetryReason:'当前任务仍在处理中，请稍后查询。'},{id:104,knowledgeId:1,fileName:'访问控制补充材料.pdf',fileType:'application/pdf',status:'PROCESSING',indexRetryAllowed:true}] : [])
    else if (apiPath === '/api/outline/file/101') data = { fileId: 101, nodeCount: nodes.length, nodes }
    else if (/^\/api\/outline\/node\/\d+$/.test(apiPath)) {
      const node = nodes.find((value) => value.id === Number(apiPath.split('/').pop()))
      assert.ok(node)
      data = { ...node, fileId: 101, sourceChunks: state.noSources ? [] : [{ chunkId: 1000 + node.id, chunkIndex: 0, contentLength: 50, preview: 'JWT 验证身份。这只是来源切片，不是附件全文。' }] }
    } else if (apiPath === '/api/learning/feedback/status' || apiPath === '/api/learning/feedback/history/status') data = false
    else if (apiPath === '/api/learning/records/attempts/status') data = true // This fixture covers the original record workflow.
    else if (apiPath === '/api/learning/records/status') data = { enabled: state.enabled, available: state.enabled && state.available }
    else if (operation === 'create') {
      const body = route.request().postDataJSON()
      assert.deepEqual(Object.keys(body), ['nodeId'])
      const created = record(state.nextId++, userId, body.nodeId)
      state.records.set(`${userId}:${created.id}`, created)
      data = wire(created)
    } else if (apiPath === '/api/learning/records' && method === 'GET') {
      assert.equal(new URL(route.request().url()).searchParams.get('fileId'), '101')
      data = [...state.records.values()].filter((value) => value.userId === userId).sort((a, b) => b.id - a.id).slice(0, 20).map(wire)
    } else if (operation) {
      const value = state.records.get(`${userId}:${recordId}`)
      if (!value) {
        await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 404, message: '没有访问此记录的权限', data: null }) })
        return
      }
      if (operation === 'save') {
        const { answer } = route.request().postDataJSON()
        if (value.answer !== null && value.answer !== answer) {
          await route.fulfill({ contentType: 'application/json', body: JSON.stringify({ code: 409, message: '首次回答不能覆盖', data: null }) })
          return
        }
        if (value.answer === null) {
          value.answer = answer
          value.answeredAfterReveal = value.referenceRevealed
          value.answeredAt = '2026-10-07T08:03:00'
        }
      } else if (operation === 'reveal') value.referenceRevealed = true
      else if (operation === 'delete') state.records.delete(`${userId}:${recordId}`)
      data = operation === 'delete' ? null : wire(value)
    } else if (apiPath === '/api/file/101/content') data = { id: 101, fileName: '认证与授权.md', fileType: 'text/markdown', content: '# JWT 认证\n\nJWT 验证身份。' }
    else {
      state.unexpected.push(`${method} ${apiPath}`)
      await route.fulfill({ status: 501, contentType: 'application/json', body: JSON.stringify({ code: 501, message: 'Unmocked API', data: null }) })
      return
    }
    if (operation) state.responses.push({ operation, data })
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
async function contrast(page){return page.evaluate(()=>{
 const rgb=s=>{const n=s.match(/[\d.]+/g);return n?[+n[0],+n[1],+n[2],n[3]===undefined?1:+n[3]]:[0,0,0,0]};
 const merge=(a,b)=>[0,1,2].map(i=>a[i]*a[3]+b[i]*(1-a[3])).concat(1);
 function bg(e){if(!e)return [255,255,255,1];const c=rgb(getComputedStyle(e).backgroundColor);return c[3]>=1?c:merge(c,bg(e.parentElement));}
 function lum(c){return c.slice(0,3).map(v=>{v/=255;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4)}).reduce((s,v,i)=>s+v*[.2126,.7152,.0722][i],0)}
 const bad=[];let min=99,count=0;for(const e of document.querySelectorAll('body *')){if(!e.getClientRects().length||getComputedStyle(e).visibility==='hidden'||! [...e.childNodes].some(n=>n.nodeType===3&&n.textContent.trim()))continue;const st=getComputedStyle(e);if(['STYLE','SCRIPT','TITLE'].includes(e.tagName))continue;const c=rgb(e.tagName.toLowerCase()==='text'?st.fill:st.color);const b=bg(e);const f=merge(c,b);const l1=lum(f),l2=lum(b),r=(Math.max(l1,l2)+.05)/(Math.min(l1,l2)+.05);count++;min=Math.min(min,r);if(r<4.5-.01)bad.push({text:e.textContent.trim().slice(0,45),ratio:+r.toFixed(2),color:st.color,bg:b});}return {min:+min.toFixed(2),count,bad};});}
async function layoutEvidence(page){
 const measured=await page.evaluate(()=>({overflow:document.documentElement.scrollWidth>innerWidth,targets:[...document.querySelectorAll('.op-layout-switch button,.outline-btn,.detail-header button,.op-directory-toggle,.appearance-trigger')].filter(e=>e.getClientRects().length).map(e=>{const b=e.getBoundingClientRect();return {text:e.textContent.trim(),width:b.width,height:b.height}}).filter(b=>b.width<43.9||b.height<43.9),brandIcons:document.querySelectorAll('.logo svg,.mobile-brand svg').length,bodySizes:[...document.querySelectorAll('.detail-content p,.op-chunk-preview,.record-question,.record-saved-answer,.self-check-answer p')].filter(e=>e.getClientRects().length).map(e=>parseFloat(getComputedStyle(e).fontSize))}));
 measured.contrast=await contrast(page);assert.equal(measured.overflow,false);assert.deepEqual(measured.targets,[]);assert.equal(measured.brandIcons,0);assert(measured.bodySizes.every(n=>n>=(page.viewportSize().width<=768?16:14)));assert.deepEqual(measured.contrast.bad,[],JSON.stringify(measured.contrast.bad));return measured;
}

const palettes={paper:{name:'暖纸',bg:'rgb(245, 243, 238)',surface:'rgb(252, 251, 247)',nav:'rgb(239, 238, 232)',primary:'rgb(49, 75, 115)'},white:{name:'清爽白',bg:'rgb(246, 248, 251)',surface:'rgb(255, 255, 255)',nav:'rgb(238, 242, 246)',primary:'rgb(49, 90, 148)'},mist:{name:'浅雾绿',bg:'rgb(241, 245, 241)',surface:'rgb(251, 253, 249)',nav:'rgb(232, 239, 230)',primary:'rgb(53, 99, 73)'}}
async function chooseTheme(page,id,keyboard=false){
 const local=page.locator('.study-drawer:visible .appearance-trigger');const trigger=await local.count()?local:page.locator('.header .appearance-trigger');await trigger.click();const item=page.getByRole('menuitem',{name:palettes[id].name,exact:true});await item.waitFor();assert.equal(await page.locator('.appearance-popover:visible').getByRole('menuitem').count(),3);assert.deepEqual((await contrast(page)).bad,[]);const box=await item.boundingBox();assert(box.width>=44&&box.height>=44);if(keyboard){await item.focus();await page.keyboard.press('Enter')}else await item.click();await item.waitFor({state:'hidden'});assert.equal(await page.evaluate(()=>document.documentElement.dataset.theme),id)
}
async function bg(page,selector){return page.locator(selector).first().evaluate(e=>getComputedStyle(e).backgroundColor)}

const results=[]
const study=p=>p.locator('.learning-record-practice')
const oneoff=p=>p.locator('.chapter-self-check')
async function mode(page,name){await page.getByRole('button',{name,exact:true}).click()}
async function shot(page,name){await page.locator('.el-message').first().waitFor({state:'hidden'});await page.screenshot({path:path.join(out,name+'.png')});await page.screenshot({path:path.join(out,name+'-full.png'),fullPage:true})}
async function main(){await fs.mkdir(out,{recursive:true});const browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH||'C:/Program Files/Google/Chrome/Application/chrome.exe'});try{

for(const contract of ['appearance-entry','knowledge-navigation']) {
 const row={device:'desktop',mode:contract,checks:[],failures:[],errors:[],httpAttempts:[]};const context=await browser.newContext({viewport:{width:1440,height:900},reducedMotion:'reduce'});const state=await fixture(context);const page=await context.newPage();page.on('pageerror',e=>row.errors.push(e.message));try{
  await page.goto(baseUrl+'/knowledge/1');await page.locator('.detail-content').waitFor();
  if(contract==='appearance-entry')assert.equal(await page.getByRole('button',{name:'外观',exact:true}).count(),1,'Header应提供可访问的外观选择入口');
  else assert.equal(await page.locator('.aside .el-menu-item.is-active').filter({hasText:'知识库'}).count(),1,'详情路径应高亮知识库导航');
  assert.deepEqual(state.unexpected,[]);row.checks.push(contract);
 }catch(e){row.failures.push(e.stack||e.message)}finally{await context.close();results.push(row);console.log(contract+': '+(row.failures.length?row.failures.join('\n'):'PASS'))}
}

for(const [device,width] of [['desktop',1440],['mobile',375],['medium',1024]]){const row={device,mode:'reading/focus',viewport:{width,height:device==='mobile'?812:900},checks:[],failures:[],errors:[],httpAttempts:[]};const context=await browser.newContext({viewport:row.viewport,reducedMotion:'reduce'});const state=await fixture(context);state.extraFiles=true;const page=await context.newPage();page.setDefaultTimeout(5000);page.on('pageerror',e=>row.errors.push(e.message));page.on('console',m=>{if(m.type()==='error')row.errors.push(m.text())});try{
 await page.goto(baseUrl+'/knowledge/1');await page.locator('.detail-content').waitFor();assert.equal(await page.getByRole('menuitem',{name:'管理端',exact:true}).count(),0);row.detail=await layoutEvidence(page);await shot(page,device+'-detail');if(device==='mobile'){await page.getByRole('button',{name:'打开导航菜单',exact:true}).click();assert.equal(await page.locator('.logo:visible svg').count(),0);await page.keyboard.press('Escape');}const fileGate=pending();state.fileWait=fileGate.promise;const retryResponse=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/file/102/retry-index');await page.locator('.file-row').filter({hasText:'认证协议补充材料'}).getByRole('button',{name:'重试索引',exact:true}).click();await retryResponse;assert.equal(state.retryPosts,1);await page.locator('.outline-btn').click();await selectChapter(page,'JWT 认证');await shot(page,device+'-chapter-before-mode');
 assert.equal(await page.getByRole('button',{name:'专注作答',exact:true}).count(),1,'章节工作区应允许进入专注作答模式');
 assert.equal(await page.getByRole('button',{name:'阅读工作台',exact:true}).getAttribute('aria-pressed'),'true');
 assert.equal(state.selfChecks,0);assert.equal(state.operations.filter(x=>x.operation==='create').length,0);row.reading=await layoutEvidence(page);await shot(page,device+'-reading');
 await mode(page,'专注作答');assert.equal(await page.getByRole('button',{name:'专注作答',exact:true}).getAttribute('aria-pressed'),'true');row.focusLayout=await layoutEvidence(page);await shot(page,device+'-focus');await mode(page,'阅读工作台');
 const recordPanel=study(page),selfPanel=oneoff(page);await recordPanel.getByRole('button',{name:'开始记录作答',exact:true}).click();const answer=recordPanel.getByRole('textbox',{name:'我的回答',exact:true});await answer.fill('  模式切换必须保留这份原答草稿。\n资源归属要独立检查。  ');const draft=await answer.inputValue();const selfGate=pending();state.selfWait=selfGate.promise;await selfPanel.getByRole('button',{name:'出一道自查题',exact:true}).click();await selfPanel.getByRole('status').waitFor();await mode(page,'专注作答');await mode(page,'阅读工作台');selfGate.release();await selfPanel.locator('.self-check-question').waitFor();assert.equal(await selfPanel.locator('.self-check-answer').count(),0);await selfPanel.getByRole('button',{name:'查看参考解释',exact:true}).click();await selfPanel.locator('.self-check-answer').waitFor();
 await mode(page,'专注作答');await mode(page,'阅读工作台');assert.equal(await answer.inputValue(),draft);assert.equal(await selfPanel.locator('.self-check-answer').count(),1);assert.equal(state.selfChecks,1);assert.equal(state.operations.filter(x=>x.operation==='create').length,1);await chooseTheme(page,'white');assert.equal(await answer.inputValue(),draft);assert.equal(await selfPanel.locator('.self-check-answer').count(),1);row.checks.push('theme-retains-draft-and-oneoff-explanation');row.checks.push('same-instance-draft-and-oneoff-explanation');
 const gate=pending();state.waits.save=gate.promise;await recordPanel.getByRole('button',{name:'保存回答',exact:true}).click();await page.waitForFunction(()=>document.querySelector('.learning-record-practice')?.getAttribute('aria-busy')==='true');await mode(page,'专注作答');await mode(page,'阅读工作台');await chooseTheme(page,'mist');gate.release();await recordPanel.locator('.record-saved-answer').waitFor();assert.equal(await recordPanel.locator('.record-saved-answer').innerText(),draft);assert.equal(await answer.count(),0);assert.equal(state.operations.filter(x=>x.operation==='save').length,1);await mode(page,'专注作答');await shot(page,device+'-focus-active');await mode(page,'阅读工作台');await shot(page,device+'-reading-active');assert.equal(await recordPanel.locator('.record-saved-answer').innerText(),draft);row.checks.push('in-flight-save-survives-mode-and-first-answer-remains-immutable');
 await recordPanel.getByRole('button',{name:'查看本题解释',exact:true}).click();await recordPanel.locator('.record-reference').waitFor();await mode(page,'专注作答');await mode(page,'阅读工作台');assert.equal(await recordPanel.locator('.record-reference').count(),1);row.checks.push('persisted-record-explanation-kept-separate');
 const attempts=recordPanel.locator('.answer-attempts');await attempts.getByRole('button',{name:'再答一次',exact:true}).click();const second=attempts.getByRole('textbox',{name:'我的再次回答',exact:true});await second.fill('  第二次回答保留独立请求与完整内容。  ');await attempts.getByRole('button',{name:'保存再次回答',exact:true}).click();await attempts.getByRole('button',{name:'重试保存本次回答',exact:true}).waitFor();assert(await second.isDisabled());const frozen=await second.inputValue();await chooseTheme(page,'paper');await mode(page,'专注作答');await mode(page,'阅读工作台');assert.equal(await second.inputValue(),frozen);assert(await second.isDisabled());assert.equal(state.attemptBodies.length,1);await attempts.getByRole('button',{name:'重试保存本次回答',exact:true}).click();await attempts.locator('.attempt-list').waitFor();assert.deepEqual(state.attemptBodies[0],state.attemptBodies[1]);assert.equal(await recordPanel.locator('.record-saved-answer').innerText(),draft);row.checks.push('pending-reanswer-keeps-exact-id-and-payload-through-mode');
 const order=await page.locator('.op-study-area').evaluateAll(areas=>areas.map(a=>a.dataset.area));assert.deepEqual(order,['source','learning']);await mode(page,'专注作答');assert.deepEqual(await page.locator('.op-study-area').evaluateAll(areas=>areas.map(a=>a.dataset.area)),['learning','source']);assert.equal(await page.locator('.op-workbench').evaluate(e=>e.scrollWidth<=e.clientWidth+1),true);assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);row.checks.push('dom-order-matches-reading-and-focus-without-overflow');
 await page.getByRole('button',{name:'阅读工作台',exact:true}).focus();await page.keyboard.press('Tab');row.focus=await page.evaluate(()=>({outline:getComputedStyle(document.activeElement).outlineStyle,boxShadow:getComputedStyle(document.activeElement).boxShadow}));assert(row.focus.outline!=='none'||row.focus.boxShadow!=='none');row.checks.push('keyboard-focus');assert.equal(state.retryPosts,1);fileGate.release();row.checks.push('file-unknown-post-not-repeated-through-mode');await page.locator('.op-chunk').first().click();await page.locator('.markdown-preview').waitFor();assert.match(await page.locator('.markdown-preview').innerText(),/JWT/);await page.locator('.el-drawer__close-btn:visible').last().click();row.checks.push('actual-source-preview-remains-accessible');
 row.httpAttempts=state.requests;row.externalAttempts=state.external;assert.deepEqual(state.unexpected,[]);assert.deepEqual(state.external,[]);assert.deepEqual(row.errors,[]);
}catch(e){row.failures.push(e.stack||e.message)}finally{await context.close();results.push(row);console.log(device+': '+(row.failures.length?row.failures.join('\n'):'PASS'))}}

for(const kind of ['empty-knowledge','knowledge-failure','file-failure','empty-sources','records-off','admin-english','compact-900']){
 const row={device:'desktop',mode:kind,checks:[],failures:[],errors:[],httpAttempts:[]};row.viewport={width:kind==='compact-900'?900:1440,height:900};const context=await browser.newContext({viewport:row.viewport,reducedMotion:'reduce'});const state=await fixture(context);state.empty=kind==='empty-knowledge';state.detailError=kind==='knowledge-failure';state.fileError=kind==='file-failure';state.noSources=kind==='empty-sources';state.enabled=kind!=='records-off';state.admin=kind==='admin-english';const page=await context.newPage();page.setDefaultTimeout(5000);page.on('pageerror',e=>row.errors.push(e.message));page.on('console',m=>{if(m.type()==='error')row.errors.push(m.text())});
 try{await page.goto(baseUrl+'/knowledge/1');if(kind==='knowledge-failure'){await page.locator('.detail-error').waitFor();assert.equal(await page.locator('.detail-content').count(),0);assert.equal(await page.locator('.detail-error').getByRole('button',{name:'重试',exact:true}).count(),1)}
 else if(kind==='empty-knowledge'){await page.locator('.detail-content').waitFor();assert.equal(await page.locator('.detail-content').innerText(),'暂无内容');assert.equal(await page.locator('.outline-btn').count(),1)}
 else if(kind==='file-failure'){await page.getByText('文档列表加载失败',{exact:true}).waitFor();state.fileError=false;await page.locator('.file-empty-state').getByRole('button',{name:'重试',exact:true}).click();await page.locator('.outline-btn').waitFor()}
 else if(kind==='compact-900'){await openChapter(page);row.reading=await layoutEvidence(page);await mode(page,'专注作答');row.focusLayout=await layoutEvidence(page);await mode(page,'阅读工作台')}
 else if(kind==='admin-english'){await page.getByRole('menuitem',{name:'管理端',exact:true}).waitFor();await page.getByRole('button',{name:'切换语言',exact:true}).click();await page.getByRole('menuitem',{name:'English',exact:true}).click();await page.getByText('Knowledge content',{exact:true}).waitFor();await page.locator('.outline-btn').click();await page.locator('.op-node-label').first().click();await page.getByRole('button',{name:'Focus on answering',exact:true}).click();assert.equal(await page.getByRole('button',{name:'Focus on answering',exact:true}).getAttribute('aria-pressed'),'true')}
 else{await openChapter(page);if(kind==='empty-sources'){assert.equal(await oneoff(page).getByRole('button').count(),0);assert.equal(await study(page).getByRole('button',{name:'开始记录作答',exact:true}).count(),0);await page.locator('.op-area-source .el-empty').waitFor()}else await study(page).getByText('学习记录暂未启用，可继续使用章节自查。',{exact:true}).waitFor();await mode(page,'专注作答');await mode(page,'阅读工作台');assert.equal(state.selfChecks,0);assert.equal(state.operations.filter(x=>x.operation==='create').length,0)}
 await shot(page,kind);row.layout=await layoutEvidence(page);row.httpAttempts=state.requests;row.externalAttempts=state.external;assert.deepEqual(state.unexpected,[]);assert.deepEqual(state.external,[]);assert.deepEqual(row.errors,[]);row.checks.push(kind);
 }catch(e){row.failures.push(e.stack||e.message)}finally{await context.close();results.push(row);console.log(kind+': '+(row.failures.length?row.failures.join('\n'):'PASS'))}
}
for(const [id,palette] of Object.entries(palettes))for(const [device,width,height] of [['desktop',1440,900],['mobile',375,812],['medium',1024,900]]){
 const row={device,mode:'theme-'+id,viewport:{width,height},checks:[],failures:[],errors:[],httpAttempts:[]};const context=await browser.newContext({viewport:row.viewport,reducedMotion:'reduce'});const state=await fixture(context);const page=await context.newPage();page.setDefaultTimeout(5000);page.on('pageerror',e=>row.errors.push(e.message));page.on('console',m=>{if(m.type()==='error')row.errors.push(m.text())});try{
  await page.goto(baseUrl+'/knowledge/1');await page.locator('.outline-btn').waitFor();const initialRequests=state.requests.length;await chooseTheme(page,id,id==='white');assert.equal(state.requests.length,initialRequests,'appearance selection must not call an API');assert.equal(await bg(page,'body'),palette.bg);assert.equal(await bg(page,'.aside'),palette.nav);assert.equal(await bg(page,'.detail-content'),palette.surface);assert.equal(await page.evaluate(()=>localStorage.getItem('aikb.ui.theme')),id);row.detail=await layoutEvidence(page);await shot(page,id+'-'+device+'-detail');
  await page.locator('.header .appearance-trigger').click();assert.equal(await bg(page,'.appearance-popover:visible'),palette.surface);assert.equal(await page.getByRole('menuitem',{name:palette.name,exact:true}).getAttribute('aria-current'),'true');await shot(page,id+'-'+device+'-appearance');await page.keyboard.press('Escape');
  if(device==='mobile'){await page.getByRole('button',{name:'打开导航菜单',exact:true}).click();await page.locator('.el-drawer:visible .logo').waitFor();assert.equal(await bg(page,'.el-drawer:visible'),palette.surface);await page.keyboard.press('Escape')}
  await page.locator('.outline-btn').click();await selectChapter(page,'JWT 认证');row.reading=await layoutEvidence(page);assert.equal(await bg(page,'.op-area-source'),palette.surface);assert.equal(await bg(page,'.op-area-learning .el-button--primary'),palette.primary);await shot(page,id+'-'+device+'-reading');await mode(page,'专注作答');row.focusLayout=await layoutEvidence(page);await shot(page,id+'-'+device+'-focus');
  await page.locator('.op-chunk').first().click();await page.locator('.markdown-preview').waitFor();row.previewSurface=await bg(page,'.el-drawer:visible');assert.equal(row.previewSurface,palette.surface);await page.locator('.el-drawer__close-btn:visible').last().click();
  const shapes=results.filter(r=>r.mode?.startsWith('theme-')&&r.device===device&&r.detail);if(shapes.length)assert.deepEqual(row.detail.bodySizes,shapes[0].detail.bodySizes,'theme must not change typography');row.checks.push('global-navigation-content-controls-teleports-mobile-menu','theme-key-only-no-api','same-typography-reading-focus');row.httpAttempts=state.requests;row.externalAttempts=state.external;assert.deepEqual(state.unexpected,[]);assert.deepEqual(state.external,[]);assert.deepEqual(row.errors,[]);
 }catch(e){row.failures.push(e.stack||e.message)}finally{await context.close();results.push(row);console.log(row.mode+' '+device+': '+(row.failures.length?row.failures.join('\n'):'PASS'))}
}
for(const pref of ['refresh','invalid','read-failure','write-failure','login-paper','login-white','login-mist','other-navigation','shared-entry']){
 const row={device:'desktop',mode:'preference-'+pref,checks:[],failures:[],errors:[],httpAttempts:[]};const context=await browser.newContext({viewport:{width:1440,height:900},reducedMotion:'reduce'});const options={};if(pref==='invalid')options.seedTheme='unexpected-dark-theme';if(pref==='read-failure'){options.seedTheme='white';options.failRead=true}if(pref==='write-failure')options.failWrite=true;if(pref.startsWith('login-')){options.anonymous=true;options.seedTheme=pref.slice(6)}const state=await fixture(context,true,options);const page=await context.newPage();page.setDefaultTimeout(5000);page.on('pageerror',e=>row.errors.push(e.message));page.on('console',m=>{if(m.type()==='error')row.errors.push(m.text())});try{
  if(pref.startsWith('login-')){await page.goto(baseUrl+'/login');await page.locator('.auth-card').waitFor();assert.equal(await bg(page,'.auth-card'),palettes[options.seedTheme].surface);assert.equal(await bg(page,'.auth-btn'),palettes[options.seedTheme].primary);assert.equal(state.requests.length,0);assert.deepEqual((await contrast(page)).bad,[]);await shot(page,pref)}
  else{await page.goto(baseUrl+'/knowledge/1');await page.locator('.outline-btn').waitFor();assert.equal(await bg(page,'body'),palettes.paper.bg);if(pref==='refresh'){await chooseTheme(page,'white');await page.reload();await page.locator('.outline-btn').waitFor();assert.equal(await bg(page,'body'),palettes.white.bg);assert.equal(await page.evaluate(()=>localStorage.getItem('aikb.ui.theme')),'white')}
   else if(pref==='write-failure'){await chooseTheme(page,'mist');assert.equal(await bg(page,'body'),palettes.mist.bg);assert.equal(await page.evaluate(()=>localStorage.getItem('aikb.ui.theme')),null);await page.reload();await page.locator('.outline-btn').waitFor();assert.equal(await bg(page,'body'),palettes.paper.bg)}
   else if(pref==='shared-entry'){
     await openChapter(page);await study(page).getByRole('button',{name:'开始记录作答',exact:true}).waitFor();const before=state.requests.length;await chooseTheme(page,'mist');assert.equal(state.requests.length,before);await page.locator('.study-drawer .op-close').click();await page.locator('.study-drawer').waitFor({state:'hidden'});await page.locator('.header .appearance-trigger').click();assert.equal(await page.getByRole('menuitem',{name:'浅雾绿',exact:true}).getAttribute('aria-current'),'true');await shot(page,'shared-parent-appearance');await page.getByRole('menuitem',{name:'清爽白',exact:true}).click();await page.locator('.outline-btn').click();await selectChapter(page,'JWT 认证');await page.locator('.study-drawer .appearance-trigger').click();assert.equal(await page.getByRole('menuitem',{name:'清爽白',exact:true}).getAttribute('aria-current'),'true');await shot(page,'shared-chapter-appearance');await page.keyboard.press('Escape')
   }
   else if(pref==='read-failure'){await chooseTheme(page,'mist');assert.equal(await bg(page,'body'),palettes.mist.bg)}
   else if(pref==='other-navigation'){await page.goto(baseUrl+'/tree');await page.locator('.aside .el-menu-item.is-active').filter({hasText:'知识树'}).waitFor()}
  }
  row.checks.push(pref);row.httpAttempts=state.requests;row.externalAttempts=state.external;assert.deepEqual(state.unexpected,[]);assert.deepEqual(state.external,[]);assert.deepEqual(row.errors,[])
 }catch(e){row.failures.push(e.stack||e.message)}finally{await context.close();results.push(row);console.log(row.mode+': '+(row.failures.length?row.failures.join('\n'):'PASS'))}
}

}finally{await browser.close()}const source={};for(const name of ['frontend/src/layouts/Layout.vue','frontend/src/styles/tokens.scss','frontend/src/styles/global.scss','frontend/src/views/knowledge/Detail.vue','frontend/src/views/knowledge/components/FileListPanel.vue','frontend/src/views/knowledge/components/OutlinePanel.vue','frontend/src/locales/zh.ts','frontend/src/locales/en.ts','scripts/verify-frontend-design.cjs','frontend/src/main.ts','frontend/src/composables/useTheme.ts','frontend/src/components/AppearanceMenu.vue'])source[name]=require('node:crypto').createHash('sha256').update(await fs.readFile(path.resolve(__dirname,'..',name))).digest('hex');const report={passed:results.every(r=>!r.failures.length),browserClosed:true,serverStarted:false,source,results};await fs.writeFile(path.join(out,'results.json'),JSON.stringify(report,null,2));if(!report.passed)process.exitCode=1}
main().catch(e=>{console.error(e);process.exitCode=1})



