import assert from 'node:assert/strict'
import { readFile,writeFile,mkdir,rm } from 'node:fs/promises'
import { pathToFileURL,fileURLToPath } from 'node:url'
import path from 'node:path'
import ts from 'typescript'
import { parse, compileScript } from '@vue/compiler-sfc'
import { createRenderer,defineComponent,h,ref,nextTick } from 'vue'
const root=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'..')
const dir=path.join(root,'node_modules/.cache/file-index-retry');await mkdir(dir,{recursive:true})
const entry=path.join(dir,`retry-${process.pid}.mjs`)
const source=await readFile(path.join(root,'src/views/knowledge/components/useFileIndexRetry.ts'),'utf8')
await writeFile(entry,ts.transpileModule(source,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}}).outputText)
const {useFileIndexRetry}=await import(pathToFileURL(entry).href)
// Compile the actual Detail script-setup, replacing only imported app/service boundaries.
// Its real loadDetail/loadFileList/watch lifecycle executes unchanged under Vue.
const detailEntry=path.join(dir,`detail-${process.pid}.mjs`)
const descriptor=parse(await readFile(path.join(root,'src/views/knowledge/Detail.vue'),'utf8')).descriptor
let detailSource=compileScript(descriptor,{id:'actual-detail-retry-test'}).content
const boundaryImports={
  '@/stores/user': 'const useUserStore=()=>globalThis.__detailFixture.user',
  'vue-router': 'const useRoute=()=>globalThis.__detailFixture.route; const useRouter=()=>({push:()=>{}})',
  '@element-plus/icons-vue': 'const ArrowLeft=null,Edit=null,EditPen=null',
  '@/api/modules/knowledge': 'const getFileList=(...args)=>globalThis.__detailFixture.getFileList(...args); const getKnowledgeDetail=(...args)=>globalThis.__detailFixture.getKnowledgeDetail(...args)',
  'vue-i18n': 'const useI18n=()=>({t:key=>key})',
  '@/utils/markdown': 'const renderMarkdown=value=>value',
  '@/composables/useTextSelection': 'const useTextSelection=()=>({clearSelection:()=>{}})',
  '@/utils/auth': 'const getAuthContext=()=>({token:globalThis.__detailFixture.user.token,session:1}); const isAuthContextCurrent=ctx=>ctx.token===globalThis.__detailFixture.user.token; const onAuthChange=()=>()=>{}',
}
detailSource=detailSource.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm,(line,name)=>{
  if(boundaryImports[name])return boundaryImports[name]
  if(name.endsWith('.vue'))return `const ${line.match(/^import\s+(\w+)/)[1]}={}`
  return line
})
await writeFile(detailEntry,ts.transpileModule(detailSource,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}}).outputText)
const ActualDetail=(await import(pathToFileURL(detailEntry).href)).default
ActualDetail.render=()=>h('div')
// Render the actual FileListPanel template and event wiring; only external UI/API boundaries are stubs.
const panelEntry=path.join(dir,`panel-${process.pid}.mjs`)
globalThis.__indexRetryHook=useFileIndexRetry
globalThis.__panelStub=defineComponent({setup:(_,ctx)=>()=>h('span',null,ctx.slots.default?.())})
let panelSource=compileScript(parse(await readFile(path.join(root,'src/views/knowledge/components/FileListPanel.vue'),'utf8')).descriptor,{id:'actual-panel-recovery-test',inlineTemplate:true}).content
panelSource=panelSource.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm,(line,name)=>{
 if(name==='@/stores/user')return 'const useUserStore=()=>globalThis.__panelFixture.user'
 if(name==='@/utils/auth')return /^import\s+type\b/.test(line)?'':'const getAuthContext=()=>({token:globalThis.__panelFixture.user.token,session:1}); const isAuthContextCurrent=ctx=>ctx.token===globalThis.__panelFixture.user.token; const onAuthChange=()=>()=>{}'
 if(name==='vue-i18n')return 'const useI18n=()=>({t:key=>key})'
 if(name==='@element-plus/icons-vue')return 'const Delete=null,List=null,View=null'
 if(name==='@/api/modules/knowledge')return 'const deleteFile=()=>Promise.resolve({}); const getFileById=(...args)=>globalThis.__panelFixture.get(...args); const retryFileIndex=(...args)=>globalThis.__panelFixture.post(...args)'
 if(name==='./useFileIndexRetry')return 'const useFileIndexRetry=globalThis.__indexRetryHook'
 if(name.endsWith('.vue'))return `const ${line.match(/^import\s+(\w+)/)[1]}=globalThis.__panelStub`
 return line
})
await writeFile(panelEntry,ts.transpileModule(panelSource,{compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext}}).outputText)
const ActualPanel=(await import(pathToFileURL(panelEntry).href)).default
const renderer=createRenderer({createElement:type=>({type,children:[]}),insert:(node,parent)=>parent.children.push(node),remove:()=>{},setElementText:(node,text)=>node.text=text,createText:text=>({text}),setText:()=>{},createComment:()=>({}),setComment:()=>{},parentNode:()=>null,nextSibling:()=>null,patchProp:(node,key,old,value)=>node[key]=value})
const turn=async()=>{await new Promise(r=>setTimeout(r,8));await nextTick()}
const deferred=()=>{let resolve,reject;const promise=new Promise((a,b)=>{resolve=a;reject=b});return {promise,resolve,reject}}
const file={id:7,knowledgeId:10,status:'FAILED',indexRetryAllowed:true}
function mount(api={}) {let logic;const scope=ref('account-a:10');const calls=[];let refreshed=0;const app=renderer.createApp(defineComponent({setup(){logic=useFileIndexRetry({scope:()=>scope.value,post:async id=>{calls.push(['post',id]);return api.post?api.post(id):{...file,status:'PROCESSING'}},get:async id=>{calls.push(['get',id]);return api.get?api.get(id):{...file,status:'SUCCESS'}},refresh:()=>refreshed++,intervalMs:1,maxPolls:3});return()=>h('button',{onClick:()=>logic.retry(file)},'retry')}}));const host={children:[]};app.mount(host);return {logic,scope,calls,app,click:()=>host.children[0].onClick(),refreshed:()=>refreshed}}
async function mountDetail(api) {
  globalThis.__detailFixture={user:{token:'account-a'},route:{params:{id:'10'}},getKnowledgeDetail:async()=>({data:{id:10,title:'fixture'}}),getFileList:api}
  const app=renderer.createApp(ActualDetail);app.mount({children:[]});await turn()
  return {app,state:app._instance.setupState}
}
function mountPanel(allowed) {
 const calls=[];globalThis.__panelFixture={user:{token:'account-a'},post:async id=>{calls.push(['post',id]);return {data:{...file,status:'SUCCESS'}}},get:async id=>{calls.push(['get',id]);return {data:{...file,status:'SUCCESS'}}}}
 const app=renderer.createApp(ActualPanel,{files:[{...file,fileName:'plain.txt',status:'PROCESSING',indexRetryAllowed:allowed}],knowledgeId:10})
 for(const name of ['el-button','el-tag','el-empty'])app.component(name,defineComponent({inheritAttrs:false,setup:(_,ctx)=>()=>h(name==='el-button'?'button':'span',{...ctx.attrs},ctx.slots.default?.())}))
 const host={children:[]};app.mount(host)
 function nodes(node){return [node,...(node.children??[]).flatMap(nodes)]}
 return {app,calls,buttons:()=>nodes(host).filter(n=>n.type==='button')}
}
let failed=0;async function test(name,body){try{await body();console.log('PASS '+name)}catch(e){failed++;console.error('FAIL '+name+': '+e.message)}}
try {
 await test('eligible PROCESSING can explicitly recover using the live hook',async()=>{const t=mount();try{await t.logic.retry({...file,status:'PROCESSING',indexRetryAllowed:true});assert.equal(t.calls.filter(c=>c[0]==='post').length,1)}finally{t.app.unmount()}})
 await test('GET recovery eligibility refreshes list and pauses without another POST',async()=>{const t=mount({get:()=>({...file,status:'PROCESSING',indexRetryAllowed:true})});try{await t.click();assert.equal(t.logic.states.value[7]?.paused,true);assert.ok(t.refreshed()>=2);assert.equal(t.calls.filter(c=>c[0]==='post').length,1)}finally{t.app.unmount()}})
 await test('actual Panel PROCESSING recovery button invokes one POST',async()=>{const t=mountPanel(true);try{const button=t.buttons().find(b=>b['aria-label']==='upload.recoverIndex');assert.ok(button,'real PROCESSING recovery button must render');assert.ok(!button.disabled);button.onClick();await turn();assert.equal(t.calls.filter(c=>c[0]==='post').length,1)}finally{t.app.unmount()}})
 await test('actual Panel unqualified PROCESSING cannot submit recovery',async()=>{const t=mountPanel(false);try{const button=t.buttons().find(b=>b['aria-label']==='upload.recoverIndex');assert.ok(button);assert.equal(button.disabled,true);button.onClick();await turn();assert.deepEqual(t.calls,[])}finally{t.app.unmount()}})
 await test('paused eligibility allows exactly one explicit recovery and ignores old run',async()=>{const pending=deferred();let posts=0;const t=mount({post:()=>++posts===1?Promise.reject(new Error('unknown')):pending.promise,get:()=>({...file,status:'PROCESSING',indexRetryAllowed:true})});try{await t.click();assert.equal(t.logic.states.value[7].paused,true);const recover=t.logic.retry({...file,status:'PROCESSING',indexRetryAllowed:true});await t.logic.retry({...file,status:'PROCESSING',indexRetryAllowed:true});assert.equal(posts,2);pending.resolve({...file,status:'SUCCESS'});await recover;assert.equal(t.logic.states.value[7].busy,false)}finally{t.app.unmount()}})
 await test('actual Detail preserves newest SUCCESS when old PROCESSING list resolves last',async()=>{
   const a=deferred(),b=deferred();let calls=0
   const t=await mountDetail(async()=>++calls===1?{data:[file]}:calls===2?a.promise:b.promise)
   try {const old=t.state.loadFileList(),latest=t.state.loadFileList();b.resolve({data:[{...file,status:'SUCCESS'}]});await latest;assert.equal(t.state.fileList[0].status,'SUCCESS');a.resolve({data:[{...file,status:'PROCESSING'}]});await old;assert.equal(t.state.fileList[0].status,'SUCCESS');assert.equal(t.state.fileListLoadFailed,false)}finally{t.app.unmount()}
 })
 await test('actual Detail rejects an old list failure after latest SUCCESS',async()=>{
   const a=deferred(),b=deferred();let calls=0
   const t=await mountDetail(async()=>++calls===1?{data:[file]}:calls===2?a.promise:b.promise)
   try {const old=t.state.loadFileList(),latest=t.state.loadFileList();b.resolve({data:[{...file,status:'SUCCESS'}]});await latest;a.reject(new Error('old network failure'));await old;assert.equal(t.state.fileList[0]?.status,'SUCCESS');assert.equal(t.state.fileListLoadFailed,false)}finally{t.app.unmount()}
 })
 await test('click posts once, polls same file and refreshes terminal status',async()=>{const t=mount();try{await t.click();await turn();assert.deepEqual(t.calls,[['post',7],['get',7]]);assert.ok(t.refreshed()>0);assert.equal(t.logic.states.value[7].busy,false)}finally{t.app.unmount()}})
 await test('double clicks cannot enqueue twice while POST is pending',async()=>{const pending=deferred();const t=mount({post:()=>pending.promise});try{const first=t.click();await t.click();assert.equal(t.calls.filter(c=>c[0]==='post').length,1);pending.resolve({...file,status:'PROCESSING'});await first;await turn()}finally{t.app.unmount()}})
 await test('unknown POST outcome performs only GET and manual requery never POSTs',async()=>{const t=mount({post:()=>Promise.reject(new Error('timeout')),get:()=>Promise.reject(new Error('offline'))});try{await t.click();for(let i=0;i<15&&!t.logic.states.value[7]?.paused;i++)await turn();assert.equal(t.calls.filter(c=>c[0]==='post').length,1);assert.equal(t.logic.states.value[7]?.paused,true);await t.logic.requery(7);assert.equal(t.calls.filter(c=>c[0]==='post').length,1)}finally{t.app.unmount()}})
 await test('unmount rejects late POST and prevents further polling or refresh',async()=>{const pending=deferred();const t=mount({post:()=>pending.promise});const first=t.click();t.app.unmount();pending.resolve({...file,status:'PROCESSING'});await first;await turn();assert.equal(t.calls.length,1);assert.equal(t.refreshed(),0)})
 await test('account or knowledge switch rejects late results and clears busy state',async()=>{for(const next of ['account-b:10','account-a:11']){const pending=deferred();const t=mount({post:()=>pending.promise});try{const first=t.click();t.scope.value=next;await nextTick();pending.resolve({...file,status:'SUCCESS'});await first;await turn();assert.equal(t.calls.length,1);assert.equal(t.refreshed(),0);assert.deepEqual(t.logic.states.value,{})}finally{t.app.unmount()}}})
 await test('ineligible failures cannot POST even through the live click handler logic',async()=>{const t=mount();try{await t.logic.retry({...file,indexRetryAllowed:false});assert.deepEqual(t.calls,[])}finally{t.app.unmount()}})
 await test('late GET after scope switch cannot refresh a different account',async()=>{const pending=deferred();const t=mount({get:()=>pending.promise});try{const first=t.click();await nextTick();assert.deepEqual(t.calls,[['post',7],['get',7]]);const before=t.refreshed();t.scope.value='account-b:11';await nextTick();pending.resolve({...file,status:'SUCCESS'});await first;assert.equal(t.refreshed(),before);assert.deepEqual(t.logic.states.value,{})}finally{t.app.unmount()}})
 await test('poll limit pauses rather than claiming success or retrying POST',async()=>{const t=mount({get:()=>({...file,status:'PROCESSING',indexRetryAllowed:false})});try{await t.click();for(let i=0;i<5;i++)await turn();assert.equal(t.logic.states.value[7]?.paused,true);assert.equal(t.calls.filter(c=>c[0]==='post').length,1);assert.equal(t.calls.filter(c=>c[0]==='get').length,3)}finally{t.app.unmount()}})
} finally {await rm(entry,{force:true});await rm(detailEntry,{force:true});await rm(panelEntry,{force:true});delete globalThis.__detailFixture;delete globalThis.__panelFixture;delete globalThis.__panelStub;delete globalThis.__indexRetryHook}
if(failed)process.exitCode=1
