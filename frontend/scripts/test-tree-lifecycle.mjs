// Actual Tree SFC/model, Vue keyed remount + memory router, actual ElementPlus Store/Node and Axios.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, reactive, nextTick, onBeforeUnmount } from 'vue'
import { createRouter, createMemoryHistory } from 'vue-router'
import { AxiosHeaders, AxiosError, CanceledError } from 'axios'
import TreeStore from '../node_modules/element-plus/es/components/tree/src/model/tree-store.mjs'
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.TREE_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/tree-lifecycle'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', tree: 'src/views/knowledge/Tree.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(key => [key, path.join(out, `${key}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([key, value]) => [key, pathToFileURL(value).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge' }
for (const [name, relative] of Object.entries(paths)) {
  const before = process.env.TREE_LIFECYCLE_SOURCE_BEFORE
  const filename = before && ['tree', 'knowledge'].includes(name) ? path.join(before, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (name === 'tree') {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: 'actual-tree' })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: 'actual-tree', compilerOptions: { bindingMetadata: script.bindings } })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component=') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios', 'vue-router'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:(...a)=>globalThis.__treeFixture.routes.push(...a)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Collection=globalThis.__treeIcon,Document=Collection,Refresh=Collection,WarningFilled=Collection'
    if (dependency === './components/FilePreview.vue') return 'const FilePreview=globalThis.__treePreview'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const map = new Map(); return { getItem: key => map.get(key) ?? null, setItem: (key, v) => map.set(key, String(v)), removeItem: key => map.delete(key) } }
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
const roots = [{ id: 1, title: 'K1' }, { id: 2, title: 'K2' }]
const files = id => [{ id: id * 10, knowledgeId: id, fileName: `K${id}.md`, status: 'SUCCESS' }]
async function turn() { for (let i = 0; i < 40; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const at = node.parent.children.indexOf(node); if (at >= 0) node.parent.children.splice(at, 1); node.parent = null } }
const renderer = createRenderer({ createElement: type => ({ type, props: {}, children: [], parent: null }), insert(node, parent, anchor) { detach(node); const at = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(at < 0 ? parent.children.length : at, 0, node); node.parent = parent }, remove: detach, setElementText: (node, text) => { node.text = text; node.children = [] }, createText: text => ({ type: '#text', text, props: {}, children: [] }), setText: (node, text) => { node.text = text }, createComment: () => ({ type: '#comment', props: {}, children: [] }), setComment: () => {}, parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1], patchProp: (node, key, _old, value) => { node.props[key] = value } })
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
const Icon = defineComponent({ setup: () => () => null })
globalThis.__treeIcon = Icon
globalThis.__treePreview = defineComponent({ setup(_props, { expose }) { expose({ open(options) { globalThis.__treeFixture.preview = options; globalThis.__treeFixture.previewVisible = true } }); return () => null } })
// Only DOM/visual boundary replaced. The stores, nodes, lazy callbacks and key teardown are real.
const TreeUI = defineComponent({ props: ['load', 'nodeKey', 'props', 'lazy'], setup(props, { slots, expose }) {
  const t = globalThis.__treeFixture, id = t.stores.length
  const store = reactive(new TreeStore({ key: props.nodeKey, props: props.props, lazy: true, load: props.load, data: [] }))
  t.stores.push(store); store.initialize()
  expose({ getNode: key => store.getNode(key), setCurrentKey(key, expand) { t.focuses.push({ id, key }); store.setCurrentNodeKey(key, expand) } })
  onBeforeUnmount(() => t.removedStores.push(id))
  return () => h('div', { 'data-store': id }, store.root.childNodes.map(node => h('div', { 'data-key': node.key }, slots.default?.({ data: node.data }))))
} })
function descendants(node, all = []) { if (!node) return all; all.push(node); for (const child of node.children || []) descendants(child, all); return all }
let passed = 0, failed = 0
async function test(name, fn) { try { await fn(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
 const auth = await import(urls.auth), request = (await import(urls.request)).default, api = await import(urls.knowledge), Tree = (await import(urls.tree)).default
 async function fixture(query = {}) {
  globalThis.localStorage = memory(); auth.setToken('A')
  const t = { plans: new Map(), held: [], calls: [], messages: [], routes: [], stores: [], removedStores: [], focuses: [], preview: null, previewVisible: false }
  globalThis.__treeFixture = t; globalThis.ElMessage = { error: text => t.messages.push(['error', text]), warning: text => t.messages.push(['warning', text]) }
  request.defaults.adapter = async config => {
   assert.ok(config.method === 'get' && (config.url === '/knowledge' || /^\/file\/list\/[12]$/.test(config.url)), `Unexpected API ${config.method} ${config.url}`)
   t.calls.push(config); const plan = t.plans.get(config.url)?.shift()
   let data
   if (plan) { plan.config = config; data = await plan.promise; if (data === 'network') throw new AxiosError('Synthetic network', 'ERR_NETWORK', config); if (data === 'http401') throw new AxiosError('Synthetic HTTP401', 'ERR_BAD_REQUEST', config, null, { status: 401, config, data: {} }); if (data === 'cancel') throw new CanceledError('Synthetic current cancellation', config) }
   else data = ok(config.url === '/knowledge' ? roots : files(Number(config.url.slice(-1))))
   return { config, data, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
  }
  t.hold = url => { const plan = deferred(), queue = t.plans.get(url) || []; queue.push(plan); t.plans.set(url, queue); t.held.push(plan); return plan }
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/tree', component: Tree }, { path: '/knowledge/:id', component: SlotUI }] })
  await router.push({ path: '/tree', query }); await router.isReady(); t.router = router
  t.mount = async () => { const host = { type: 'root', children: [] }; const app = renderer.createApp(Tree); app.use(router); for (const [name, component] of Object.entries({ 'el-card': SlotUI, 'el-button': SlotUI, 'el-icon': SlotUI, 'el-tag': SlotUI, 'el-tree': TreeUI })) app.component(name, component); t.app = app; t.host = host; app.mount(host); t.state = app._instance.setupState; await turn() }
  t.refresh = async () => { const button = descendants(t.host).find(node => node.props?.onClick === t.state.refreshTree); assert.ok(button, 'actual template refresh handler'); button.props.onClick(); await turn() }
  t.unmount = () => { if (t.app) { t.app.unmount(); t.app = null } }
  t.end = async () => { t.unmount(); t.held.forEach(plan => plan.resolve(ok([]))); await turn(); delete globalThis.ElMessage; delete globalThis.__treeFixture }
  t.current = () => t.stores.at(-1)
  return t
 }
 for (const shape of ['business500', 'network', 'business401', 'http401', 'empty', 'success']) await test(`refresh keeps current B after old root A ${shape}`, async () => {
  const t = await fixture(), a = t.hold('/knowledge')
  try { await t.mount(); await t.refresh(); assert.equal(t.stores.length, 2); assert.deepEqual(t.removedStores, [0]); const before = t.messages.length; a.resolve(shape === 'business500' ? { code: 500, message: 'OLD root failure' } : shape === 'network' ? 'network' : shape === 'http401' ? 'http401' : shape === 'business401' ? {code:401,message:'OLD expired'} : ok(shape === 'empty' ? [] : [{ id: 1, title: 'Older K1' }])); await turn(); assert.equal(t.messages.length, before); assert.deepEqual(t.state.rootNodes.map(n => n.label), ['K1', 'K2']); assert.equal(t.state.rootLoaded, true); assert.deepEqual(t.current().root.childNodes.map(n => n.data.label), ['K1', 'K2']); assert.equal(a.config.signal?.aborted, true) } finally { await t.end() }
 })
 await test('stale root snapshot cannot corrupt current query/history K2 focus cache', async () => {
  const t = await fixture({ knowledgeId: '2' }), a = t.hold('/knowledge')
  try { await t.mount(); await t.refresh(); assert.equal(t.current().currentNode?.key, 'k-2'); a.resolve(ok([{ id: 1, title: 'Old K1' }])); await turn(); assert.deepEqual(t.messages, []); await t.router.push({ path: '/tree', query: { knowledgeId: '1' } }); await turn(); t.router.back(); await turn(); assert.equal(t.router.currentRoute.value.query.knowledgeId, '2'); assert.equal(t.current().currentNode?.key, 'k-2'); assert.deepEqual(t.state.rootNodes.map(n => n.key), ['k-1', 'k-2']) } finally { await t.end() }
 })
 await test('refresh cancels old child error without disturbing B or independent preview', async () => {
  const t = await fixture()
  try { await t.mount(); const old = t.hold('/file/list/1'); t.current().getNode('k-1').expand(); await turn(); t.state.onNodeClick({ type: 'file', fileId: 10, label: 'K1.md' }); await t.refresh(); old.resolve({ code: 500, message: 'OLD child failure' }); await turn(); assert.deepEqual(t.messages, []); assert.equal(t.previewVisible, true); assert.deepEqual(t.preview, { id: 10, fileName: 'K1.md' }); assert.equal(old.config.signal?.aborted, true); assert.deepEqual(t.current().root.childNodes.map(n => n.key), ['k-1', 'k-2']) } finally { await t.end() }
 })
 await test('current sibling child requests finish in reverse order under their own parents', async () => {
  const t = await fixture()
  try { await t.mount(); const a=t.hold('/file/list/1'),b=t.hold('/file/list/2'); t.current().getNode('k-1').expand();t.current().getNode('k-2').expand();await turn();await t.router.push({path:'/tree',query:{knowledgeId:'bad'}});await turn(); b.resolve(ok(files(2)));await turn();a.resolve(ok(files(1)));await turn(); assert.equal(t.current().getNode('k-1').childNodes[0].data.fileId,10);assert.equal(t.current().getNode('k-2').childNodes[0].data.fileId,20);assert.notEqual(a.config.signal,b.config.signal);assert.equal(a.config.signal?.aborted,false);assert.equal(b.config.signal?.aborted,false) } finally { await t.end() }
 })
 for (const child of [false,true]) await test(`current ${child?'child':'root'} failure has an error node and retry recovers`, async () => {
  const t=await fixture(), bad=!child?t.hold('/knowledge'):null
  try { await t.mount();let node;if(child){const p=t.hold('/file/list/1');node=t.current().getNode('k-1');node.expand();await turn();p.resolve({code:500,message:'Current failure'})}else bad.resolve({code:500,message:'Current failure'});await turn();const data=child?node.childNodes[0].data:t.current().root.childNodes[0].data;assert.equal(data.type,'error');assert.deepEqual(t.messages,[['error','Current failure'],['error','tree.loadFailed']]);t.state.retryNode(data);await turn();if(child)assert.equal(node.childNodes[0].data.fileId,10);else assert.equal(t.current().root.childNodes[0].key,'k-1') }finally{await t.end()}
 })
 for(const query of [{knowledgeId:'2'},{knowledgeId:['2','1']},{knowledgeId:'999'},{knowledgeId:'bad'},{}, {knowledgeId:'0'}]) await test(`current query ${JSON.stringify(query)} keeps valid selection/missing semantics`,async()=>{
  const t=await fixture(query);try{await t.mount();const value=Array.isArray(query.knowledgeId)?query.knowledgeId[0]:query.knowledgeId;if(value==='2'){assert.equal(t.current().currentNode?.key,'k-2');assert.equal(t.current().getNode('k-2').expanded,true)}else if(value==='999')assert.deepEqual(t.messages,[['warning','tree.knowledgeNotFound']]);else{assert.deepEqual(t.messages,[]);assert.equal(t.current().currentNode,null)}}finally{await t.end()}
 })
 await test('current empty root stays true empty instead of an error',async()=>{const t=await fixture(),p=t.hold('/knowledge');try{await t.mount();p.resolve(ok([]));await turn();assert.equal(t.state.rootLoaded,true);assert.deepEqual(t.current().root.childNodes,[]);assert.deepEqual(t.messages,[])}finally{await t.end()}})
 for(const change of ['same-token','new-token','clear','unmount']) await test(`${change} invalidates pending tree and ${['clear','unmount'].includes(change)?'makes no anonymous GET':'automatically reloads for the current account'}`,async()=>{
  const t=await fixture(),a=t.hold('/knowledge');try{await t.mount();const before=t.calls.length;const reload=['same-token','new-token'].includes(change)?t.hold('/knowledge'):null;if(change==='unmount')t.unmount();else if(change==='clear')auth.clearToken();else auth.setToken(change==='same-token'?'A':'B');await turn();assert.equal(a.config.signal?.aborted,true);if(change!=='unmount'){assert.deepEqual(t.state.rootNodes,[]);assert.equal(t.state.rootLoaded,false);assert.deepEqual(t.current().root.childNodes,[])}a.resolve(ok(roots));await turn();assert.deepEqual(t.messages,[]);if(['clear','unmount'].includes(change)){assert.equal(t.calls.length,before);assert.deepEqual(t.state.rootNodes,[]);assert.equal(t.state.rootLoaded,false);if(change==='clear'){await t.refresh();assert.equal(t.calls.length,before)}}else{assert.equal(t.calls.length,before+1);assert.equal(reload.config.headers.get('Authorization'),`Bearer ${change==='same-token'?'A':'B'}`);reload.resolve(ok([{id:91,title:'Reloaded K91'}]));await turn();assert.equal(t.state.rootLoaded,true);assert.deepEqual(t.state.rootNodes.map(n=>n.label),['Reloaded K91']);assert.deepEqual(t.current().root.childNodes.map(n=>n.data.label),['Reloaded K91'])}}finally{await t.end()}
 })

 await test('rapid A-B-A account switch aborts intermediate B tree request and renders only final A tree',async()=>{const t=await fixture();try{await t.mount();assert.equal(t.current().root.childNodes.length,2);const before=t.calls.length;auth.setToken('B');auth.setToken('A');await turn();assert.equal(t.calls.length,before+1);assert.deepEqual(t.state.rootNodes.map(n=>n.label),['K1', 'K2']);assert.deepEqual(t.messages,[])}finally{await t.end()}})
 await test('unmount cancels owned child without a late shared or component failure',async()=>{const t=await fixture();try{await t.mount();const a=t.hold('/file/list/1');t.current().getNode('k-1').expand();await turn();t.unmount();a.resolve({code:500,message:'Unmounted child error'});await turn();assert.deepEqual(t.messages,[]);assert.equal(a.config.signal?.aborted,true)}finally{await t.end()}})
 for(const shape of ['business401','http401'])await test(`current ${shape} retains shared expiry without anonymous reload`,async()=>{const t=await fixture(),a=t.hold('/knowledge');try{await t.mount();a.resolve(shape==='http401'?'http401':{code:401,message:'Current expired'});await turn();assert.equal(auth.getToken(),null);assert.deepEqual(t.routes,['/login']);assert.deepEqual(t.messages,[['error',shape==='http401'?'登录已过期,请重新登录':'Current expired']]);assert.deepEqual(t.state.rootNodes,[]);assert.equal(t.calls.length,1)}finally{await t.end()}})
 await test('already unwrapped root cannot commit after actual refresh while B remains pending',async()=>{const t=await fixture(),a=t.hold('/knowledge');let fired=false;const hook=request.interceptors.response.use(res=>{if(!fired){fired=true;t.state.refreshTree()}return res});try{await t.mount();const b=t.hold('/knowledge');a.resolve(ok([{id:1,title:'OLD unwrapped K1'}]));await turn();assert.equal(t.stores.length,2);assert.deepEqual(t.state.rootNodes,[]);assert.equal(t.state.rootLoaded,false);assert.deepEqual(t.messages,[]);b.resolve(ok(roots));await turn();assert.deepEqual(t.state.rootNodes.map(n=>n.key),['k-1','k-2'])}finally{request.interceptors.response.eject(hook);await t.end()}})
 await test('focus awaiting actual Vue nextTick cannot act after synchronous tree invalidation',async()=>{const t=await fixture({knowledgeId:'2'});try{await t.mount();t.focuses.length=0;const task=t.state.focusKnowledgeNode();t.state.refreshTree();await task;assert.deepEqual(t.focuses,[]);await turn();assert.equal(t.current().currentNode?.key,'k-2')}finally{await t.end()}})
 for(const change of ['auth','unmount'])await test(`already unwrapped root is ignored after ${change}`,async()=>{const t=await fixture(),a=t.hold('/knowledge');let b=null,fired=false;const hook=request.interceptors.response.use(res=>{if(!fired){fired=true;if(change==='auth'){b=t.hold('/knowledge');auth.setToken('A')}else t.unmount()}return res});try{await t.mount();a.resolve(ok(roots));await turn();assert.deepEqual(t.state.rootNodes,[]);assert.deepEqual(t.messages,[]);if(b){b.resolve(ok([{id:2,title:'Fresh K2'}]));await turn();assert.deepEqual(t.state.rootNodes.map(n=>n.label),['Fresh K2'])}}finally{request.interceptors.response.eject(hook);await t.end()}})
 for(const change of ['cancel','unnotified'])await test(`current child ${change} releases loading without pretending loaded-empty and can retry`,async()=>{const t=await fixture();try{await t.mount();const p=t.hold('/file/list/1'),node=t.current().getNode('k-1');node.expand();await turn();if(change==='unnotified')auth.beginAuthAttempt();p.resolve(change==='cancel'?'cancel':ok(files(1)));await turn();assert.equal(node.loading,false);assert.equal(node.loaded,false);assert.deepEqual(node.childNodes,[]);assert.deepEqual(t.messages,[]);node.expand();await turn();assert.equal(node.childNodes[0].data.fileId,10)}finally{await t.end()}})
 await test('optional signals preserve legacy consumers and do not leak into URL/body',async()=>{const t=await fixture(),a=t.hold('/knowledge'),ind=t.hold('/knowledge');try{await t.mount();const independent=api.getKnowledgeList2();await turn();await t.refresh();a.resolve(ok([]));ind.resolve(ok(roots));assert.deepEqual((await independent).data,roots);await turn();assert.equal(ind.config.signal,undefined);assert.equal(a.config.signal?.aborted,true);const data=await api.getFileList(2);assert.equal(data.data[0].id,20);assert.equal(t.calls.at(-1).url,'/file/list/2');assert.equal(t.calls.at(-1).data,undefined)}finally{await t.end()}})
 await test('normal file and knowledge clicks retain original preview and detail destination',async()=>{const t=await fixture();try{await t.mount();t.state.onNodeClick({type:'file',fileId:20,label:'K2.md'});assert.deepEqual(t.preview,{id:20,fileName:'K2.md'});t.state.onNodeClick({type:'knowledge',knowledgeId:2});await turn();assert.equal(t.router.currentRoute.value.path,'/knowledge/2')}finally{await t.end()}})
} finally { for(const filename of Object.values(entries))await rm(filename,{force:true});delete globalThis.localStorage;delete globalThis.__treeIcon;delete globalThis.__treePreview }
console.log(`RESULT ${passed} passed; ${failed} failed`)
if(failed)process.exitCode=1
