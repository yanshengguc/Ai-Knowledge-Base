#!/usr/bin/env node
// Real Vue with all APIs intercepted. No provider, production, or personal data.
const assert=require('node:assert/strict');const {chromium}=require('playwright');
const {fixture}=require('./verify-learning-review-next.cjs');
const ok=data=>({code:200,message:'success',data});
const source='身份验证不等于资源授权。要核对资源归属。';
const patch=id=>({criteriaState:'available',criteria:[{point:'区分身份与资源授权',chunkId:id,quote:'身份验证不等于资源授权。'}],sources:[{fileId:101,chunkId:id,chunkIndex:0,fileName:'授权资料.md',hash:'fixture',content:source}]});
const feedback=id=>({recordId:id,userId:1,model:'fixture-model',promptVersion:'learning-feedback-v2',sourceState:'current',overall:'acceptable',summary:'原答与资料一致。',followUp:'',items:[{criterionIndex:1,point:'区分身份与资源授权',chunkId:id,status:'supported',answerQuote:'旧答案'+id,sourceQuote:'身份验证不等于资源授权。',reason:'对应资料。'}]});
const saved=(id,state='SUCCEEDED')=>({recordId:id,userId:1,requestId:'11111111-1111-4111-8111-111111111111',state,questioned:false,createdAt:'2026-10-09T09:00:00',completedAt:state==='SUCCEEDED'?'2026-10-09T09:00:01':null,feedback:state==='SUCCEEDED'?feedback(id):null});
const deferred=()=>{let release;const promise=new Promise(resolve=>{release=resolve});return{promise,release}};
async function until(check){for(let i=0;i<100;i++){if(await check())return;await new Promise(r=>setTimeout(r,30))}throw Error('Expected fixture state did not arrive')}
async function setup(browser){
 const item=await fixture(browser,{recordPatch:patch,prepareAnswer:false});const state={rows:new Map(),posts:0,puts:0,reads:0,completed:{GET:0,POST:0,PUT:0},failGet:false,failPut:false,lostPost:false,noCommit:false,waitGet:null,waitPost:null,waitPut:null,available:true,unexpected:[]};
 await item.context.route(/\/api\/learning\/(?:feedback\/(?:history\/)?status|records\/\d+\/feedback)/,async route=>{
  const req=route.request(),url=new URL(req.url()),m=url.pathname.match(/\/records\/(\d+)\/feedback\/saved(\/questioned)?$/);let data;
  if(url.pathname==='/api/learning/feedback/status')data=true;
  else if(url.pathname==='/api/learning/feedback/history/status')data={enabled:true,available:state.available};
  else if(m){const id=Number(m[1]);
   if(req.method()==='GET'){state.reads++;data=state.rows.get(id)||null;if(state.waitGet){const p=state.waitGet;state.waitGet=null;await p;}if(state.failGet){await route.fulfill({contentType:'application/json',body:JSON.stringify({code:503,message:'状态查询失败',data:null})});return;}}
   else if(req.method()==='POST'){state.posts++;const body=req.postDataJSON();assert.deepEqual(Object.keys(body),['requestId']);assert.match(body.requestId,/^[0-9a-f-]{36}$/i);if(state.waitPost){const p=state.waitPost;state.waitPost=null;await p;}data=state.rows.get(id)||saved(id);if(!state.noCommit)state.rows.set(id,data);if(state.lostPost){await route.fulfill({contentType:'application/json',body:JSON.stringify({code:503,message:'响应未确认',data:null})});return;}}
   else if(m[2]&&req.method()==='PUT'){state.puts++;if(state.waitPut){const p=state.waitPut;state.waitPut=null;await p;}if(state.failPut){await route.fulfill({contentType:'application/json',body:JSON.stringify({code:503,message:'标记未保存',data:null})});return;}data={...state.rows.get(id),questioned:req.postDataJSON().questioned};state.rows.set(id,data);}
   else throw Error('Unexpected method');
  }else{state.unexpected.push(url.pathname);throw Error('Legacy preview must not generate in saved mode');}
  await route.fulfill({contentType:'application/json',body:JSON.stringify(ok(data))});
  if(m)state.completed[req.method()]++;
 });
 return {...item,history:state};
}
const button=(p,name)=>p.getByRole('button',{name,exact:true});
async function open(p){await button(p,'查看本题解释').click();await p.locator('.learning-feedback').waitFor();}
async function main(){const browser=await chromium.launch({headless:true,executablePath:process.env.PLAYWRIGHT_EXECUTABLE_PATH});try{
 const good=await setup(browser);await open(good.page);await button(good.page,'生成并保存反馈').click();await good.page.locator('.feedback-result').waitFor();assert.equal(good.history.posts,1);
 good.history.failPut=true;await button(good.page,'我对此反馈有疑问').click();await good.page.locator('.learning-feedback .feedback-error').filter({hasText:'标记未保存'}).waitFor();assert.equal(await button(good.page,'我对此反馈有疑问').getAttribute('aria-pressed'),'false');
 good.history.failPut=false;await button(good.page,'我对此反馈有疑问').click();await button(good.page,'已标记有疑问').waitFor();assert.equal(good.history.rows.get(501).questioned,true);
 await button(good.page,'收起本题解释').click();await open(good.page);await good.page.locator('.feedback-result').waitFor();await button(good.page,'已标记有疑问').waitFor();assert.equal(good.history.posts,1);
 await good.page.reload();await good.page.locator('.review-list-item').first().click();await open(good.page);await good.page.locator('.feedback-result').waitFor();assert.equal(good.history.posts,1);assert.equal(await good.page.locator('.feedback-items blockquote').first().innerText(),'旧答案501');await good.page.setViewportSize({width:375,height:900});assert.ok(await good.page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));assert.deepEqual(good.history.unexpected,[]);await good.context.close();console.log('PASS durable feedback / confirmed objection / close and refresh use GET / exact quotes / 375px');
 for(const status of ['PENDING','UNKNOWN','FAILED']){const pending=await setup(browser);pending.history.rows.set(501,saved(501,status));await open(pending.page);await button(pending.page,'刷新反馈状态').waitFor();assert.equal(await button(pending.page,'生成并保存反馈').count(),0);await button(pending.page,'刷新反馈状态').click();assert.equal(pending.history.posts,0);await pending.context.close();console.log('PASS '+status+' only reads status; no regeneration');}
 const lost=await setup(browser);lost.history.lostPost=true;await open(lost.page);await button(lost.page,'生成并保存反馈').click();await lost.page.locator('.learning-feedback .feedback-error').filter({hasText:'响应未确认'}).waitFor();assert.equal(await button(lost.page,'生成并保存反馈').count(),0);await button(lost.page,'刷新反馈状态').click();await lost.page.locator('.feedback-result').waitFor();assert.equal(lost.history.posts,1);await lost.context.close();console.log('PASS lost POST response reads existing saved result without another POST');
 const missing=await setup(browser);missing.history.available=false;await open(missing.page);await missing.page.getByText('反馈保存暂不可用，原答仍保留。',{exact:true}).waitFor();assert.equal(await button(missing.page,'生成并保存反馈').count(),0);assert.equal(missing.history.posts,0);await missing.context.close();console.log('PASS missing history storage cannot generate but retains parent answer');
 const unread=await setup(browser);unread.history.failGet=true;await open(unread.page);await unread.page.locator('.learning-feedback .feedback-error').filter({hasText:'状态查询失败'}).waitFor();assert.equal(await button(unread.page,'生成并保存反馈').count(),0);assert.equal(unread.history.posts,0);unread.history.failGet=false;await button(unread.page,'刷新反馈状态').click();await button(unread.page,'生成并保存反馈').waitFor();await unread.context.close();console.log('PASS failed initial GET blocks generation until confirmed read');
 const malformed=await setup(browser);const broken=saved(501);broken.feedback.items[0].answerQuote='伪造的原答';malformed.history.rows.set(501,broken);await open(malformed.page);await malformed.page.locator('.learning-feedback .feedback-error').waitFor();assert.equal(await malformed.page.locator('.feedback-result').count(),0);assert.equal(await button(malformed.page,'生成并保存反馈').count(),0);assert.equal(malformed.history.posts,0);await malformed.context.close();console.log('PASS invalid saved quotes neither display nor enable another generation');
 const absent=await setup(browser);absent.history.lostPost=true;absent.history.noCommit=true;await open(absent.page);await button(absent.page,'生成并保存反馈').click();await absent.page.locator('.learning-feedback .feedback-error').waitFor();await absent.page.reload();await absent.page.locator('.review-list-item').first().click();await open(absent.page);await button(absent.page,'刷新反馈状态').waitFor();await button(absent.page,'刷新反馈状态').click();assert.equal(await button(absent.page,'生成并保存反馈').count(),0);assert.equal(absent.history.posts,1);await absent.context.close();console.log('PASS unknown POST followed by null GET after reload preserves pending request; no repeat POST');
 const noStorage=await setup(browser);noStorage.history.lostPost=true;noStorage.history.noCommit=true;
 await noStorage.page.evaluate(()=>{
  const original=Storage.prototype.setItem;
  Storage.prototype.setItem=function(key,value){
   if(this===window.sessionStorage&&key.startsWith('aikb.learning.feedback.pending.v1:'))throw new DOMException('Fixture quota exceeded','QuotaExceededError');
   return original.call(this,key,value);
  };
 });
 await open(noStorage.page);await button(noStorage.page,'生成并保存反馈').click();
 await noStorage.page.locator('.learning-feedback .feedback-error').filter({hasText:'响应未确认'}).waitFor();
 assert.equal(await noStorage.page.evaluate(()=>sessionStorage.getItem('aikb.learning.feedback.pending.v1:1:501')),null,'fixture must leave no durable browser key');
 for(let query=0;query<2;query++){
  const response=noStorage.page.waitForResponse(r=>new URL(r.url()).pathname==='/api/learning/records/501/feedback/saved'&&r.request().method()==='GET');
  await button(noStorage.page,'刷新反馈状态').click();await response;
  await until(()=>button(noStorage.page,'刷新反馈状态').isEnabled());
  assert.equal(await button(noStorage.page,'生成并保存反馈').count(),0,'null GET must retain the in-memory pending request when storage writes fail');
 }
 assert.equal(noStorage.history.posts,1);assert.deepEqual(noStorage.history.unexpected,[]);
 noStorage.history.rows.set(501,saved(501));await button(noStorage.page,'刷新反馈状态').click();
 await noStorage.page.locator('.feedback-result').waitFor();assert.equal(noStorage.history.posts,1);
 await noStorage.context.close();console.log('PASS failed sessionStorage write + unknown POST + repeated null GET retain in-memory guard; late saved result read without regeneration');
 for(const method of ['GET','POST','PUT'])for(const change of ['question','token']){
  const late=await setup(browser),wait=deferred();
  if(method==='GET'){late.history.rows.set(501,saved(501));late.history.waitGet=wait.promise;await open(late.page);await until(()=>late.history.reads===1);}
  else{if(method==='PUT')late.history.rows.set(501,saved(501));await open(late.page);await (method==='PUT'?late.page.locator('.feedback-result'):button(late.page,'生成并保存反馈')).waitFor();late.history[method==='POST'?'waitPost':'waitPut']=wait.promise;await button(late.page,method==='POST'?'生成并保存反馈':'我对此反馈有疑问').click();await until(()=>method==='POST'?late.history.posts===1:late.history.puts===1);}
  const prior=late.history.completed[method];
  if(change==='question'){await late.page.locator('.review-list-item').nth(1).click();await open(late.page);await button(late.page,'生成并保存反馈').waitFor();}
  else{if(method==='GET')late.history.rows.delete(501);await late.page.evaluate(()=>{
   window.feedbackSessionChanged=false;
   window.addEventListener('storage',event=>{if(event.storageArea===localStorage&&event.key==='akb_token'&&event.newValue==='changed-token-fixture')window.feedbackSessionChanged=true;});
  });
  const sibling=await late.context.newPage();await sibling.goto(new URL('/__feedback-session-switch',late.page.url()).href);
  await sibling.evaluate(()=>localStorage.setItem('akb_token','changed-token-fixture'));
  await late.page.waitForFunction(()=>window.feedbackSessionChanged);
  await late.page.locator('.review-question').waitFor({state:'hidden'});
  await late.page.locator('.review-list-item').first().waitFor();await sibling.close();
  await late.page.locator('.review-list-item').first().click();await open(late.page);await until(()=>late.history.reads>=2);await (method==='PUT'?late.page.locator('.feedback-result'):button(late.page,method==='GET'?'生成并保存反馈':'刷新反馈状态')).waitFor();}
  wait.release();await until(()=>late.history.completed[method]>prior);await late.page.waitForTimeout(100);
  if(method==='PUT'&&change==='token')assert.equal(await button(late.page,'我对此反馈有疑问').getAttribute('aria-pressed'),'false');
  else assert.equal(await late.page.locator('.feedback-result').count(),0,'Late result cannot populate another identity/question');
  if(change==='question')assert.match(await late.page.locator('.review-question').innerText(),/502/);
  assert.equal(late.history.posts,method==='POST'?1:0);assert.deepEqual(late.history.unexpected,[]);await late.context.close();console.log('PASS late '+method+' after '+change+' change cannot overwrite active feedback or regenerate');
 }
}finally{await browser.close()}}
main().catch(e=>{console.error(e.stack||e);process.exitCode=1});
