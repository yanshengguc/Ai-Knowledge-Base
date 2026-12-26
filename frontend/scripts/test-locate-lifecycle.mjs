// Actual locate script/template, auth/request/API/highlight; real Vue and Axios.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick } from 'vue'
import { AxiosError, AxiosHeaders, CanceledError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.LOCATE_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/locate-lifecycle'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', highlight: 'src/utils/highlight.ts', selection: 'src/composables/useTextSelection.ts', panel: 'src/features/locate/KnowledgeLocatePanel.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge', '@/utils/highlight': 'highlight' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = process.env.LOCATE_LIFECYCLE_SOURCE_BEFORE && ['panel', 'knowledge'].includes(name) ? path.join(process.env.LOCATE_LIFECYCLE_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (name === 'panel') {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: 'actual-locate' })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: 'actual-locate', compilerOptions: { bindingMetadata: script.bindings } })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:(...a)=>globalThis.__locateFixture.routes.push(...a)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Loading={render:()=>null},View={render:()=>null}'
    if (dependency.endsWith('FilePreview.vue')) return 'const FilePreview=globalThis.__locatePreview'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const map = new Map(); return { getItem: k => map.get(k) ?? null, setItem: (k, v) => map.set(k, String(v)), removeItem: k => map.delete(k) } }
globalThis.localStorage = memory()
globalThis.__locatePreview = defineComponent({ setup(_props, { expose }) { expose({ open: options => { globalThis.__locateFixture.previewOpens.push(options); globalThis.__locateFixture.previewVisible = true } }); return () => null } })
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
const hit = label => ({ fileId: label === 'B' ? 202 : 101, fileName: `${label}.md`, chunkIndex: 0, content: `${label} original body`, score: 1 })
async function turn() { for (let i = 0; i < 35; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const index = node.parent.children.indexOf(node); if (index >= 0) node.parent.children.splice(index, 1); node.parent = null } }
const renderer = createRenderer({ createElement: type => ({ type, children: [], props: {}, parent: null }), insert(node, parent, anchor) { detach(node); const index = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(index < 0 ? parent.children.length : index, 0, node); node.parent = parent }, remove: detach, setElementText: (node, text) => { node.text = text; node.children = [] }, createText: text => ({ type: '#text', text, children: [], props: {} }), setText: (node, text) => { node.text = text }, createComment: text => ({ type: '#comment', text, children: [], props: {} }), setComment: () => {}, parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1], patchProp: (node, key, _old, value) => { node.props[key] = value } })
const Dialog = defineComponent({ props: ['modelValue'], setup: (props, { slots }) => () => h('div', { 'data-visible': props.modelValue }, slots.default?.()) })
const Slot = defineComponent({ setup: (_props, { attrs, slots }) => () => h('span', attrs, slots.default?.()) })
function instances(vnode, all = []) { if (!vnode) return all; if (vnode.component) { all.push(vnode.component); instances(vnode.component.subTree, all) } if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, all)); return all }
let passed = 0, failed = 0
async function test(name, body) { try { await body(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, api = await import(urls.knowledge), { splitByQuery } = await import(urls.highlight), { useTextSelection } = await import(urls.selection), Panel = (await import(urls.panel)).default
  function fixture() {
    globalThis.localStorage = memory(); auth.setToken('A')
    const t = { calls: [], messages: [], routes: [], previewOpens: [], previewVisible: false, held: [], queues: new Map() }
    globalThis.__locateFixture = t
    globalThis.ElMessage = { error: text => t.messages.push(['error', text]), warning: text => t.messages.push(['warning', text]) }
    request.defaults.adapter = async config => {
      assert.equal(config.url, '/retrieval/locate'); assert.equal(config.method, 'post')
      const body = JSON.parse(config.data); t.calls.push({ body, config })
      const plan = t.queues.get(body.query)?.shift()
      let data
      if (plan) { plan.config = config; data = await plan.promise } else data = ok([hit(body.query)])
      return { config, data, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    const app = renderer.createApp(Panel)
    for (const [name, component] of Object.entries({ 'el-dialog': Dialog, 'el-icon': Slot, 'el-tag': Slot, 'el-button': Slot })) app.component(name, component)
    app.mount({ type: 'root', children: [] }); t.state = app._instance.setupState
    let alive = true
    t.unmount = () => { if (alive) { app.unmount(); alive = false } }
    t.close = () => { const dialog = instances(app._instance.subTree).find(instance => instance.type === Dialog); assert.ok(dialog); dialog.emit('update:modelValue', false) }
    t.hold = query => { const plan = deferred(), queue = t.queues.get(query) || []; queue.push(plan); t.queues.set(query, queue); t.held.push(plan); return plan }
    t.end = async () => { t.unmount(); t.held.forEach(plan => plan.resolve(ok([]))); await turn(); delete globalThis.ElMessage; delete globalThis.__locateFixture }
    return t
  }
  await test('pending A closes through actual model binding and B POST starts before A settles', async () => {
    const t = fixture(), a = t.hold('A'), b = t.hold('B')
    try { const old = t.state.locate('  A  '); await turn(); t.close(); const latest = t.state.locate('B'); await turn(); assert.deepEqual(t.calls.map(call => call.body), [{ query: 'A' }, { query: 'B' }]); assert.equal(t.state.visible, true); assert.equal(t.state.loading, true); a.resolve(ok([])); await old; assert.equal(t.state.loading, true); assert.equal(t.state.query, 'B'); assert.deepEqual(t.messages, []); b.resolve(ok([hit('B')])); await latest; assert.deepEqual(t.state.hits, [hit('B')]); assert.equal(t.state.loading, false) } finally { await t.end() }
  })
  for (const change of ['close', 'unmount']) await test(`${change} rejects old empty-result warning and stops owned request`, async () => {
    const t = fixture(), a = t.hold('A')
    try { const task = t.state.locate('A'); await turn(); if (change === 'close') t.close(); else t.unmount(); a.resolve(ok([])); await task; assert.deepEqual(t.messages, []); assert.equal(t.state.loading, false); assert.equal(a.config.signal?.aborted, true); if (change === 'unmount') { await t.state.locate('C'); assert.equal(t.calls.length, 1) } } finally { await t.end() }
  })
  for (const shape of ['success', 'empty', 'business500', 'network', 'http401']) await test(`old ${shape} cannot close, overwrite or finish B`, async () => {
    const t = fixture(), a = t.hold('A'), b = t.hold('B')
    try {
      const old = t.state.locate('A'); await turn(); t.close(); const latest = t.state.locate('B'); await turn()
      if (shape === 'network') a.reject(new AxiosError('old network', 'ERR_NETWORK', a.config))
      else if (shape === 'http401') a.reject(new AxiosError('old 401', 'ERR_BAD_REQUEST', a.config, null, { config: a.config, status: 401, data: {}, headers: new AxiosHeaders(), statusText: 'Unauthorized' }))
      else a.resolve(shape === 'success' ? ok([hit('A')]) : shape === 'empty' ? ok([]) : { code: 500, message: 'old failure' })
      await old; assert.equal(t.state.visible, true); assert.equal(t.state.loading, true); assert.equal(t.state.query, 'B'); assert.deepEqual(t.state.hits, []); assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, []); assert.equal(auth.getToken(), 'A')
      b.resolve(ok([hit('B')])); await latest; assert.deepEqual(t.state.hits, [hit('B')]); assert.notEqual(a.config.signal, b.config.signal); assert.equal(a.config.signal?.aborted, true)
    } finally { await t.end() }
  })
  for (const payload of ['success', 'empty']) await test(`already unwrapped A ${payload} cannot affect B between shared handler and component continuation`, async () => {
    const t = fixture(), a = t.hold('A'), b = t.hold('B'); let switched = false, latest
    const interceptor = request.interceptors.response.use(result => { if (!switched) { switched = true; t.close(); latest = t.state.locate('B') } return result })
    try { const old = t.state.locate('A'); await turn(); a.resolve(ok(payload === 'success' ? [hit('A')] : [])); await old; assert.equal(t.state.query, 'B'); assert.equal(t.state.visible, true); assert.equal(t.state.loading, true); assert.deepEqual(t.state.hits, []); assert.deepEqual(t.messages, []); b.resolve(ok([hit('B')])); await latest; assert.deepEqual(t.state.hits, [hit('B')]) } finally { request.interceptors.response.eject(interceptor); await t.end() }
  })
  await test('same query reopen keeps newer completed results when older request settles last', async () => {
    const t = fixture(), first = t.hold('A'), second = t.hold('A')
    try { const old = t.state.locate('A'); await turn(); t.close(); const latest = t.state.locate('A'); await turn(); second.resolve(ok([hit('B')])); await latest; first.resolve(ok([hit('A')])); await old; assert.deepEqual(t.state.hits, [hit('B')]); assert.equal(t.state.visible, true); assert.equal(t.state.loading, false); assert.notEqual(first.config.signal, second.config.signal) } finally { await t.end() }
  })
  await test('current duplicate/blank calls do not stack or interrupt the active query', async () => {
    const t = fixture(), a = t.hold('A')
    try { const task = t.state.locate('A'); await t.state.locate('B'); await t.state.locate('  '); await turn(); assert.equal(t.calls.length, 1); assert.equal(t.state.query, 'A'); a.resolve(ok([hit('A')])); await task; assert.equal(t.state.visible, true) } finally { await t.end() }
  })
  await test('current hit uses real snippet splitting and forwards original preview fields; result close leaves sibling preview open', async () => {
    const t = fixture()
    try { await t.state.locate(' B '); const selected = t.state.hits[0]; assert.ok(t.state.segments('B original body').some(part => part.hit && part.text === 'B')); t.state.viewOriginal(selected); assert.deepEqual(t.previewOpens, [{ id: 202, fileName: 'B.md', locate: { content: 'B original body', query: 'B' } }]); t.close(); assert.equal(t.previewVisible, true); t.state.viewOriginal(selected); assert.equal(t.previewOpens.length, 1); assert.equal(t.state.query, ''); assert.deepEqual(t.state.hits, []) } finally { await t.end() }
  })
  await test('old hit cannot pair its content with newer completed query or open while loading', async () => {
    const t = fixture(), b = t.hold('B')
    try { await t.state.locate('A'); const oldHit = t.state.hits[0]; t.close(); const task = t.state.locate('B'); await turn(); t.state.viewOriginal(oldHit); b.resolve(ok([hit('B')])); await task; t.state.viewOriginal(oldHit); assert.deepEqual(t.previewOpens, []) } finally { await t.end() }
  })
  await test('current empty response closes and warns once without opening preview', async () => {
    const t = fixture(), a = t.hold('A')
    try { const task = t.state.locate('A'); await turn(); a.resolve(ok([])); await task; assert.equal(t.state.visible, false); assert.equal(t.state.loading, false); assert.deepEqual(t.messages, [['warning', 'locate.notFound']]); assert.deepEqual(t.previewOpens, []) } finally { await t.end() }
  })
  for (const shape of ['business500', 'network', 'business401', 'http401', 'cancel']) await test(`current ${shape} retains shared error/auth semantics and never hangs`, async () => {
    const t = fixture(), a = t.hold('A')
    try {
      const task = t.state.locate('A'); await turn()
      if (shape === 'network') a.reject(new AxiosError('current network', 'ERR_NETWORK', a.config))
      else if (shape === 'http401') a.reject(new AxiosError('current 401', 'ERR_BAD_REQUEST', a.config, null, { config: a.config, status: 401, data: {}, headers: new AxiosHeaders(), statusText: 'Unauthorized' }))
      else if (shape === 'cancel') a.reject(new CanceledError('current cancel', a.config))
      else a.resolve({ code: shape === 'business401' ? 401 : 500, message: 'current failure' })
      await task; assert.equal(t.state.loading, false); assert.equal(t.state.visible, false); assert.equal(t.messages.length, shape === 'cancel' ? 0 : 1); assert.equal(t.messages.some(item => item[0] === 'warning'), false); assert.equal(auth.getToken(), shape.endsWith('401') ? null : 'A'); assert.deepEqual(t.routes, shape.endsWith('401') ? ['/login'] : [])
    } finally { await t.end() }
  })
  for (const token of ['A', 'B']) await test(`explicit ${token === 'A' ? 'same-token' : 'new account'} auth change immediately clears pending and loaded results`, async () => {
    const t = fixture(), a = t.hold('A')
    try { const task = t.state.locate('A'); await turn(); auth.setToken(token); assert.equal(t.state.visible, false); assert.equal(t.state.loading, false); assert.equal(t.state.query, ''); a.resolve(ok([hit('A')])); await task; assert.deepEqual(t.messages, []); await t.state.locate('B'); const selected = t.state.hits[0]; auth.setToken(token); assert.deepEqual(t.state.hits, []); t.state.viewOriginal(selected); assert.deepEqual(t.previewOpens, []) } finally { await t.end() }
  })
  await test('unnotified auth attempt generation change closes on settlement without hung spinner', async () => {
    const t = fixture(), a = t.hold('A')
    try { const task = t.state.locate('A'); await turn(); auth.beginAuthAttempt(); a.resolve(ok([hit('A')])); await task; assert.equal(t.state.loading, false); assert.equal(t.state.visible, false); assert.deepEqual(t.messages, []); assert.equal(t.state.query, '') } finally { await t.end() }
  })
  await test('legacy one/two argument API and separate consumer remain independent of owned cancellation', async () => {
    const t = fixture(), own = t.hold('A'), other = t.hold('other')
    try { const task = t.state.locate('A'); const separate = api.locateChunks('other', 3); await turn(); t.close(); own.resolve(ok([])); other.resolve(ok([hit('other')])); const result = await separate; await task; assert.equal(result.data[0].fileName, 'other.md'); assert.deepEqual(t.calls[1].body, { query: 'other', topK: 3 }); assert.equal(t.calls[1].config.signal, undefined); assert.equal(t.calls[0].config.signal?.aborted, true); await api.locateChunks('compat'); assert.deepEqual(t.calls[2].body, { query: 'compat' }); assert.equal(auth.getToken(), 'A'); assert.deepEqual(t.messages, []) } finally { await t.end() }
  })
  await test('locateOnMap passes race guard, closes dialog, and pushes /graph?focus=f-{fileId}', async () => {
    const t = fixture(), b = t.hold('B')
    try {
      await t.state.locate('A')
      const staleHit = t.state.hits[0]
      t.close()
      const task = t.state.locate('B')
      await turn()
      // Rejected while loading or with stale hit
      t.state.locateOnMap(staleHit)
      assert.deepEqual(t.routes, [])
      assert.equal(t.state.visible, true)

      b.resolve(ok([hit('B')]))
      await task
      t.state.locateOnMap(staleHit)
      assert.deepEqual(t.routes, [])
      assert.equal(t.state.visible, true)

      const currentHit = t.state.hits[0]
      t.state.locateOnMap(currentHit)
      assert.equal(t.state.visible, false, 'locateOnMap must close locate panel')
      assert.deepEqual(t.routes, [{ path: '/graph', query: { focus: 'f-202' } }])
    } finally { await t.end() }
  })
  await test('splitByQuery maps Unicode case-expansion (e.g. İ -> i\\u0307) accurately without shifting indices', async () => {
    const cases = [
      ['İ hello world', 'hello', [{ text: 'İ ', hit: false }, { text: 'hello', hit: true }, { text: ' world', hit: false }]],
      ['İ foo İ bar', 'bar', [{ text: 'İ foo İ ', hit: false }, { text: 'bar', hit: true }]],
      ['İstanbul', 'i\u0307', [{ text: 'İ', hit: true }, { text: 'stanbul', hit: false }]],
    ]
    for (const [input, query, expected] of cases) {
      const segs = splitByQuery(input, query)
      assert.deepEqual(segs, expected)
      assert.equal(segs.map(s => s.text).join(''), input)
    }
  })
  await test('useTextSelection cancels pending deferred evaluate timer on unmount and still evaluates while mounted', async () => {
    const prevDoc = globalThis.document, prevWin = globalThis.window
    const docListeners = new Map(), winListeners = new Map()
    let isWithinCalls = 0
    globalThis.document = {
      addEventListener: (ev, fn) => { if (!docListeners.has(ev)) docListeners.set(ev, new Set()); docListeners.get(ev).add(fn) },
      removeEventListener: (ev, fn) => docListeners.get(ev)?.delete(fn),
    }
    globalThis.window = {
      addEventListener: (ev, fn) => { if (!winListeners.has(ev)) winListeners.set(ev, new Set()); winListeners.get(ev).add(fn) },
      removeEventListener: (ev, fn) => winListeners.get(ev)?.delete(fn),
      setTimeout: globalThis.setTimeout,
      clearTimeout: globalThis.clearTimeout,
      getSelection: () => ({
        isCollapsed: false,
        rangeCount: 1,
        toString: () => 'selected text',
        getRangeAt: () => ({
          startContainer: {},
          endContainer: {},
          getBoundingClientRect: () => ({ left: 10, top: 20, width: 50, height: 14, bottom: 34 }),
        }),
      }),
    }
    const Host = defineComponent({
      setup() {
        return useTextSelection({ isWithin: () => { isWithinCalls++; return true } })
      },
      render: () => null,
    })
    try {
      const app1 = renderer.createApp(Host)
      app1.mount({ type: 'root', children: [] })
      for (const fn of docListeners.get('mouseup') ?? []) fn()
      await new Promise(r => setTimeout(r, 20))
      assert.equal(isWithinCalls, 2)
      assert.equal(app1._instance.setupState.visible, true)
      app1.unmount()

      isWithinCalls = 0
      const app2 = renderer.createApp(Host)
      app2.mount({ type: 'root', children: [] })
      for (const fn of docListeners.get('mouseup') ?? []) fn()
      app2.unmount()
      await new Promise(r => setTimeout(r, 20))
      assert.equal(isWithinCalls, 0)
    } finally {
      if (prevDoc === undefined) delete globalThis.document; else globalThis.document = prevDoc
      if (prevWin === undefined) delete globalThis.window; else globalThis.window = prevWin
    }
  })
} finally { for (const entry of Object.values(entries)) await rm(entry, { force: true }); delete globalThis.localStorage; delete globalThis.__locatePreview }
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
