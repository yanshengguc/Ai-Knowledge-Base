// Actual GraphPanel script/template and Vue/auth/request/API. Only HTTP and chart DOM are boundaries.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick, reactive, watch } from 'vue'
import { AxiosHeaders, AxiosError, CanceledError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.GRAPH_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/graph-lifecycle'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', graph: 'src/api/modules/graph.ts', Panel: 'src/views/knowledge/GraphPanel.vue', theme: 'src/composables/useTheme.ts' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/graph': 'graph', '@/composables/useTheme': 'theme' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = ['Panel', 'graph'].includes(name) && process.env.GRAPH_LIFECYCLE_SOURCE_BEFORE ? path.join(process.env.GRAPH_LIFECYCLE_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: `actual-graph-${name}` })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: `actual-graph-${name}`, compilerOptions: { bindingMetadata: script.bindings } })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:path=>{globalThis.__graphFixture.routes.push(path);return Promise.resolve()}}'
    if (dependency === 'vue-router') return 'const useRouter=()=>({push:path=>{globalThis.__graphFixture.routes.push(path);return Promise.resolve()}})'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Collection={render:()=>null},Document={render:()=>null},Loading={render:()=>null},Refresh={render:()=>null},View={render:()=>null}'
    if (dependency === 'echarts/core') return 'const echarts=globalThis.__graphGraphics'
    if (dependency === 'echarts/charts') return 'const GraphChart={}'
    if (dependency === 'echarts/components') return 'const TooltipComponent={},LegendComponent={}'
    if (dependency === 'echarts/renderers') return 'const CanvasRenderer={}'
    if (dependency === './components/FilePreview.vue') return 'const FilePreview=globalThis.__graphPreview'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const m = new Map(); return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) } }
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
const empty = { nodes: [], edges: [] }
const data = name => ({ nodes: [{ id: 'k-1', type: 'knowledge', name, group: 1, category: 'Study' }, { id: 'f-11', type: 'file', name: 'Source.md', group: 1, status: 'SUCCESS', fileType: 'text/markdown' }], edges: [{ source: 'k-1', target: 'f-11', type: 'structure', weight: 1 }] })
async function turn() { for (let i = 0; i < 50; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const i = node.parent.children.indexOf(node); if (i >= 0) node.parent.children.splice(i, 1); node.parent = null } }
const renderer = createRenderer({
  createElement: type => ({ type, children: [], props: {}, style: {}, parent: null }),
  insert(node, parent, anchor) { detach(node); const i = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(i < 0 ? parent.children.length : i, 0, node); node.parent = parent },
  remove: detach, setElementText: (node, text) => { node.text = text; node.children = [] }, createText: text => ({ type: '#text', text, children: [], props: {} }), setText: (node, text) => { node.text = text },
  createComment: text => ({ type: '#comment', text, children: [], props: {} }), setComment: () => {}, parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1], patchProp: (node, key, _old, value) => { node.props[key] = value },
})
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, [slots.header?.(), slots.default?.()]) })
globalThis.__graphPreview = defineComponent({ setup: (_props, { expose }) => { expose({ open: file => globalThis.__graphFixture.previews.push(file) }); return () => h('div') } })
globalThis.__graphGraphics = {
  use() {}, init(element) { const s = globalThis.__graphFixture; const chart = { element, initDisplay: element.style?.display ?? '', optionDisplays: [], options: [], handlers: new Map(), disposed: false, resizes: 0, setOption(option) { assert.equal(this.disposed, false); this.optionDisplays.push(element.style?.display ?? ''); this.options.push(option) }, on(event, fn) { this.handlers.set(event, fn) }, resize() { assert.equal(this.disposed, false); this.resizes++ }, dispose() { this.disposed = true } }; s.charts.push(chart); return chart },
}
globalThis.ResizeObserver = class { constructor(fn) { this.fn = fn; this.disconnected = false; globalThis.__graphFixture.observers.push(this) } observe(el) { this.element = el } disconnect() { this.disconnected = true } }
globalThis.document = { documentElement: { dataset: {} } }
const s = { calls: [], messages: [], routes: [], held: [], queue: [], charts: [], observers: [], listeners: new Set(), previews: [], mounts: [], postHook: null }
globalThis.__graphFixture = s
globalThis.window = { addEventListener: (event, fn) => globalThis.__graphFixture.listeners.add(fn), removeEventListener: (event, fn) => globalThis.__graphFixture.listeners.delete(fn) }
let passed = 0, failed = 0
async function test(name, body) { try { await body(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, graphApi = await import(urls.graph), Graph = (await import(urls.Panel)).default, themeMod = await import(urls.theme)
  function fixture() {
    const s = { calls: [], messages: [], routes: [], held: [], queue: [], charts: [], observers: [], listeners: new Set(), previews: [], mounts: [], postHook: null }
    globalThis.__graphFixture = s
    globalThis.localStorage = memory(); auth.setToken('A')
    themeMod.useTheme().selectTheme('paper')
    globalThis.ElMessage = { success: v => s.messages.push(['success', v]), error: v => s.messages.push(['error', v]) }
    request.defaults.adapter = async config => {
      assert.equal(config.url, '/graph'); assert.equal(config.method, 'get')
      s.calls.push(config)
      const plan = s.queue.shift(); if (plan) plan.config = config
      const wire = plan ? await plan.promise : ok(data('Current graph'))
      if (wire.kind === 'cancel') throw new CanceledError('Synthetic canceled', config)
      if (wire.kind === 'network' || wire.kind === 'timeout') throw new AxiosError('Synthetic connection failure', wire.kind === 'timeout' ? 'ECONNABORTED' : 'ERR_NETWORK', config)
      if (wire.httpStatus) throw new AxiosError('Synthetic HTTP failure', 'ERR_BAD_RESPONSE', config, {}, { config, status: wire.httpStatus, data: { message: 'Synthetic HTTP failure' }, headers: new AxiosHeaders() })
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    const hook = request.interceptors.response.use(value => { s.postHook?.(value); return value })
    s.hold = () => { const p = deferred(); s.held.push(p); s.queue.push(p); return p }
    s.mount = (props = {}) => {
      const liveProps = reactive(props), app = renderer.createApp(defineComponent({ setup: () => () => h(Graph, liveProps) }))
      for (const name of ['el-card', 'el-button', 'el-icon', 'el-empty', 'el-tag']) app.component(name, SlotUI)
      app.mount({ type: 'root', children: [] }); const instance = app._instance.subTree.component
      const mounted = { app, vm: instance.setupState, props: liveProps, closed: false, unmount() { if (!this.closed) { this.closed = true; app.unmount() } } }; s.mounts.push(mounted); return mounted
    }
    s.end = async () => { s.postHook = null; s.mounts.forEach(m => m.unmount()); s.held.forEach(p => p.resolve(ok(empty))); await turn(); request.interceptors.response.eject(hook); delete globalThis.ElMessage; delete globalThis.__graphFixture }
    return s
  }
  for (const wire of [{ code: 500, message: 'Old business failure', data: null }, { httpStatus: 500 }, { kind: 'network' }]) await test(`G1 unmount before ${JSON.stringify(wire)} emits neither shared nor Graph error`, async () => {
    const s = fixture(), p = s.hold(), m = s.mount()
    try { await turn(); m.unmount(); p.resolve(wire); await turn(); assert.deepEqual(s.messages, []); assert.equal(m.vm.loadFailed, false); assert.equal(p.config.signal?.aborted, true); assert.equal(s.charts.length, 0) } finally { await s.end() }
  })
  for (const [label, wire] of [['success', ok(data('Old graph'))], ['empty', ok(empty)], ['business401', { code: 401, message: 'Old expired', data: null }], ['http401', { httpStatus: 401 }], ['timeout', { kind: 'timeout' }]]) await test(`unmounted ${label} cannot write nodes, render, notify, or clear auth`, async () => {
    const s = fixture(), p = s.hold(), m = s.mount()
    try { await turn(); m.unmount(); p.resolve(wire); await turn(); assert.deepEqual([...m.vm.nodes], []); assert.deepEqual([...m.vm.edges], []); assert.equal(s.charts.length, 0); assert.deepEqual(s.messages, []); assert.deepEqual(s.routes, []); assert.equal(auth.getToken(), 'A'); assert.equal(p.config.signal?.aborted, true) } finally { await s.end() }
  })
  await test('normal graph renders actual graph options and cleanup disposes owned resources', async () => {
    const s = fixture(), m = s.mount()
    try { await turn(); assert.equal(m.vm.loading, false); assert.equal(m.vm.loadFailed, false); assert.equal(m.vm.hasData, true); const chart = s.charts[0]; assert.equal(chart.options[0].series[0].data[0].name, 'Current graph'); assert.deepEqual(chart.options[0].series[0].links.map(e => [e.source, e.target, e.type]), [['k-1', 'f-11', 'structure']]); assert.equal(s.listeners.size, 1); m.unmount(); assert.equal(chart.disposed, true); assert.equal(s.listeners.size, 0); assert.equal(s.observers[0].disconnected, true) } finally { await s.end() }
  })
  await test('true empty graph is empty rather than failed and a later explicit refresh succeeds', async () => {
    const s = fixture(), p = s.hold(), m = s.mount()
    try { p.resolve(ok(empty)); await turn(); assert.equal(m.vm.hasData, false); assert.equal(m.vm.loadFailed, false); assert.equal(m.vm.loading, false); assert.deepEqual(s.messages, []); await m.vm.loadGraph(); await turn(); assert.equal(m.vm.nodes[0].name, 'Current graph'); assert.equal(s.calls.length, 2) } finally { await s.end() }
  })
  for (const wire of [{ code: 500, message: 'Current business failure', data: null }, { httpStatus: 500 }, { kind: 'network' }, { kind: 'timeout' }]) await test(`current ${JSON.stringify(wire)} preserves failure/retry and existing nodes`, async () => {
    const s = fixture(), m = s.mount()
    try { await turn(); const p = s.hold(), op = m.vm.loadGraph(); await turn(); p.resolve(wire); await op; await turn(); assert.equal(m.vm.loading, false); assert.equal(m.vm.loadFailed, true); assert.equal(m.vm.nodes[0].name, 'Current graph'); assert.equal(s.messages.length, 2); assert.deepEqual(s.messages[1], ['error', 'graph.loadFailed']); assert.equal(s.calls.length, 2); await m.vm.loadGraph(); await turn(); assert.equal(m.vm.loadFailed, false); assert.equal(s.calls.length, 3) } finally { await s.end() }
  })
  for (const wire of [{ code: 401, message: 'Current expired', data: null }, { httpStatus: 401 }]) await test(`current ${JSON.stringify(wire)} keeps shared auth cleanup only and zero anonymous reload`, async () => {
    const s = fixture(), p = s.hold(), m = s.mount()
    try { p.resolve(wire); await turn(); assert.equal(auth.getToken(), null); assert.deepEqual(s.routes, ['/login']); assert.equal(s.messages.length, 1); assert.notEqual(s.messages[0][1], 'graph.loadFailed'); assert.equal(m.vm.loading, false); assert.equal(m.vm.loadFailed, false); assert.deepEqual([...m.vm.nodes], []); await m.vm.loadGraph(); await turn(); assert.equal(s.calls.length, 1) } finally { await s.end() }
  })
  await test('current real CanceledError is silent and frees refresh without automatic GET', async () => {
    const s = fixture(), p = s.hold(), m = s.mount()
    try { p.resolve({ kind: 'cancel' }); await turn(); assert.deepEqual(s.messages, []); assert.equal(m.vm.loadFailed, false); assert.equal(m.vm.loading, false); assert.equal(s.calls.length, 1); await m.vm.loadGraph(); await turn(); assert.equal(s.calls.length, 2); assert.equal(m.vm.hasData, true) } finally { await s.end() }
  })
  await test('controlled same-instance replacement cancels old GET without old finally clearing new busy', async () => {
    const s = fixture(), old = s.hold(), m = s.mount()
    try { await turn(); const newer = s.hold(), op = m.vm.loadGraph(); await turn(); old.resolve({ code: 500, message: 'Replaced failure', data: null }); await turn(); assert.deepEqual(s.messages, []); assert.equal(old.config.signal?.aborted, true); assert.equal(newer.config.signal?.aborted, false); assert.equal(m.vm.loading, true); newer.resolve(ok(data('New owner'))); await op; await turn(); assert.equal(m.vm.nodes[0].name, 'New owner'); assert.equal(m.vm.loading, false) } finally { await s.end() }
  })
  await test('two Graph instances and independent no-signal API do not share cancellation', async () => {
    const s = fixture(), a = s.hold(), ma = s.mount(), b = s.hold(), mb = s.mount()
    try { await turn(); const c = s.hold(), independent = graphApi.getKnowledgeGraph(); await turn(); ma.unmount(); a.resolve({ code: 500, message: 'Old A', data: null }); b.resolve(ok(data('B'))); c.resolve(ok(data('Independent'))); const res = await independent; await turn(); assert.equal(a.config.signal?.aborted, true); assert.equal(b.config.signal?.aborted, false); assert.equal(c.config.signal, undefined); assert.equal(mb.vm.nodes[0].name, 'B'); assert.equal(res.data.nodes[0].name, 'Independent'); assert.deepEqual(s.messages, []) } finally { await s.end() }
  })
    for (const action of ['same-token', 'different-token', 'clear']) await test(`explicit ${action} cancels pending GET, clears old data, and ${action === 'clear' ? 'makes no anonymous GET' : 'automatically reloads for the current account'}`, async () => {
      const s = fixture(), m = s.mount()
      try {
        await turn(); const chart = s.charts[0]; chart.handlers.get('click')({ data: { node: data('Current graph').nodes[0] } }); await turn()
        const p = s.hold(), op = m.vm.loadGraph(); await turn()
        const reload = action === 'clear' ? null : s.hold()
        if (action === 'clear') auth.clearToken(); else auth.setToken(action === 'same-token' ? 'A' : 'B')
        assert.equal(p.config.signal?.aborted, true); assert.equal(m.vm.loadFailed, false); assert.deepEqual([...m.vm.nodes], []); assert.deepEqual([...m.vm.edges], []); assert.equal(m.vm.selected, null); assert.equal(chart.disposed, true); assert.equal(s.listeners.size, 0); assert.equal(s.observers[0].disconnected, true)
        p.resolve({ code: 500, message: 'Old auth failure', data: null }); await op; await turn()
        assert.deepEqual(s.messages, []); assert.equal(s.calls.length, action === 'clear' ? 2 : 3)
        if (action === 'clear') { assert.equal(m.vm.loading, false); await m.vm.loadGraph(); await turn(); assert.equal(s.calls.length, 2); assert.equal(m.vm.hasData, false) }
        else { assert.equal(m.vm.loading, true); assert.equal(reload.config.headers.get('Authorization'), `Bearer ${action === 'same-token' ? 'A' : 'B'}`); reload.resolve(ok(data('Reloaded graph'))); await turn(); assert.equal(m.vm.loading, false); assert.equal(m.vm.nodes[0].name, 'Reloaded graph'); assert.equal(s.charts.length, 2) }
      } finally { await s.end() }
    })
    await test('rapid A-B-A account switch aborts intermediate B graph request and renders only final A graph', async () => {
      const s = fixture(), m = s.mount()
      try {
        await turn(); const initialCalls = s.calls.length
        const b = s.hold(), a = s.hold()
        auth.setToken('B'); auth.setToken('A')
        assert.equal(s.calls.length, initialCalls + 2)
        assert.equal(b.config.headers.get('Authorization'), 'Bearer B'); assert.equal(b.config.signal?.aborted, true)
        assert.equal(a.config.headers.get('Authorization'), 'Bearer A'); assert.equal(a.config.signal?.aborted, false)
        b.resolve(ok(data('Stale B graph'))); a.resolve(ok(data('Final A graph'))); await turn()
        assert.equal(m.vm.nodes[0].name, 'Final A graph'); assert.equal(m.vm.loading, false); assert.deepEqual(s.messages, [])
      } finally { await s.end() }
    })
    for (const action of ['begin', 'cancel']) await test(`unnotified auth ${action} rejects result but releases only its own busy for recovery`, async () => {
      const s = fixture(), p = s.hold(), m = s.mount()
      try { await turn(); if (action === 'begin') auth.beginAuthAttempt(); else auth.cancelAuthAttempt(auth.getAuthContext()); p.resolve(ok(data('Stale generation'))); await turn(); assert.deepEqual([...m.vm.nodes], []); assert.equal(m.vm.loadFailed, false); assert.equal(m.vm.loading, false); assert.deepEqual(s.messages, []); assert.equal(s.calls.length, 1); await m.vm.loadGraph(); await turn(); assert.equal(m.vm.nodes[0].name, 'Current graph'); assert.equal(s.calls.length, 2) } finally { await s.end() }
    })
    for (const action of ['unmount', 'auth', 'replace']) await test(`shared-unwrapped success then ${action} cannot write old nodes or render`, async () => {
      const s = fixture(), p = s.hold(), m = s.mount(); let newer, op
      try { await turn(); s.postHook = () => { s.postHook = null; if (action === 'unmount') m.unmount(); else if (action === 'auth') { newer = s.hold(); auth.setToken('B') } else { newer = s.hold(); op = m.vm.loadGraph() } }; p.resolve(ok(data('Already unwrapped old'))); await turn(); assert.deepEqual([...m.vm.nodes], []); assert.equal(s.charts.length, 0); assert.deepEqual(s.messages, []); if (action !== 'unmount') { assert.equal(m.vm.loading, true); newer.resolve(ok(data('Fresh graph'))); await op; await turn(); assert.equal(m.vm.nodes[0].name, 'Fresh graph') } } finally { await s.end() }
    })
    for (const action of ['unmount', 'auth', 'replace']) await test(`actual Vue nextTick ${action} guard blocks old chart resource creation`, async () => {
      const s = fixture(), p = s.hold(), m = s.mount(); let newer, op, stop
      try { await turn(); stop = watch(() => m.vm.nodes, () => { stop(); if (action === 'unmount') m.unmount(); else if (action === 'auth') { newer = s.hold(); auth.setToken('B') } else { newer = s.hold(); op = m.vm.loadGraph() } }, { flush: 'post' }); p.resolve(ok(data('Before nextTick'))); await turn(); assert.equal(s.charts.length, 0); assert.deepEqual(s.messages, []); if (action !== 'unmount') { assert.equal(m.vm.loading, true); newer.resolve(ok(data('Current after tick'))); await op; await turn(); assert.equal(s.charts.length, 1); assert.equal(s.charts[0].options[0].series[0].data[0].name, 'Current after tick') } } finally { stop?.(); await s.end() }
    })
  await test('node selection, knowledge/file navigation, preview forwarding and showHeader remain compatible', async () => {
    const s = fixture(), m = s.mount({ showHeader: true })
    try { await turn(); const chart = s.charts[0], click = chart.handlers.get('click'); click({ data: { node: data('Current graph').nodes[0] } }); await turn(); assert.equal(m.vm.selectedCategory, 'Study'); assert.equal(m.vm.relatedCount('k-1'), 1); m.vm.goDetail(); click({ data: { node: data('Current graph').nodes[1] } }); await turn(); m.vm.goDetail(); m.vm.openOriginal(); assert.deepEqual(s.routes, [{ path: '/tree', query: { knowledgeId: '1' } }, '/knowledge/1']); assert.deepEqual(s.previews, [{ id: 11, fileName: 'Source.md' }]); m.props.showHeader = false; await turn(); assert.equal(s.calls.length, 1); await m.vm.loadGraph(); await turn(); assert.equal(m.vm.selected, null); assert.equal(s.previews.length, 1); assert.equal(s.calls.length, 2) } finally { await s.end() }
  })
  await test('theme switching dynamically updates chart label, legend and edge colors without extra GET or losing selection', async () => {
    const s = fixture(), m = s.mount()
    try {
      await turn()
      const chart = s.charts[0]
      chart.handlers.get('click')({ data: { node: data('Current graph').nodes[0] } })
      await turn()
      assert.equal(m.vm.selected?.id, 'k-1')
      const initialCalls = s.calls.length
      const initialOptionsCount = chart.options.length
      assert.equal(chart.options.at(-1).series[0].data[0].label.color, '#536059')
      assert.equal(chart.options.at(-1).series[0].links[0].lineStyle.color, '#8191a7')

      themeMod.useTheme().selectTheme('mist')
      await turn()
      assert.equal(s.calls.length, initialCalls)
      assert.equal(chart.options.length, initialOptionsCount + 1)
      assert.equal(chart.options.at(-1).series[0].data[0].label.color, '#506457')
      assert.equal(chart.options.at(-1).series[0].links[0].lineStyle.color, '#98b0a1')
      assert.equal(m.vm.selected?.id, 'k-1')

      themeMod.useTheme().selectTheme('white')
      await turn()
      assert.equal(s.calls.length, initialCalls)
      assert.equal(chart.options.length, initialOptionsCount + 2)
      assert.equal(chart.options.at(-1).series[0].data[0].label.color, '#526078')
      assert.equal(chart.options.at(-1).series[0].links[0].lineStyle.color, '#98acca')
    } finally { await s.end() }
  })
  await test('failed refresh hides chart container so error empty-state and stale chart never stack, and retry restores visibility', async () => {
    const s = fixture(), m = s.mount()
    try {
      await turn()
      assert.notEqual(s.charts[0].element.style.display, 'none')
      const p = s.hold(), op = m.vm.loadGraph()
      await turn()
      p.resolve({ httpStatus: 500 })
      await op
      await turn()
      assert.equal(m.vm.loadFailed, true)
      assert.equal(m.vm.hasData, true)
      assert.equal(s.charts[0].element.style.display, 'none')
      await m.vm.loadGraph()
      await turn()
      assert.equal(m.vm.loadFailed, false)
      assert.notEqual(s.charts[0].element.style.display, 'none')
    } finally { await s.end() }
  })
  await test('echarts.init and setOption run only after chart container is visible (loading === false)', async () => {
    const s = fixture(), m = s.mount()
    try {
      await turn()
      assert.equal(m.vm.loading, false)
      assert.equal(s.charts.length, 1)
      assert.notEqual(s.charts[0].initDisplay, 'none')
      assert.ok(s.charts[0].optionDisplays.length > 0)
      assert.ok(s.charts[0].optionDisplays.every(d => d !== 'none'))
    } finally { await s.end() }
  })
  await test('cross-tab auth change resets scopedGroup, activeFilter, and nodeSearch', async () => {
    const s = fixture(), m = s.mount()
    try {
      await turn()
      m.vm.scopedGroup = 1
      m.vm.activeFilter = 'due'
      m.vm.nodeSearch = 'Source'
      m.vm.currentZoom = 2
      const reload = s.hold()
      auth.setToken('B')
      assert.equal(m.vm.scopedGroup, null)
      assert.equal(m.vm.activeFilter, 'all')
      assert.equal(m.vm.nodeSearch, '')
      assert.equal(m.vm.currentZoom, 1)
      reload.resolve(ok(data('Account B graph')))
      await turn()
      assert.equal(m.vm.nodes[0].name, 'Account B graph')
    } finally { await s.end() }
  })
  await test('pickSearchNode clears scopedGroup and re-renders when picking a cross-book node', async () => {
    const s = fixture(), p = s.hold(), m = s.mount()
    try {
      const twoBooks = {
        nodes: [
          { id: 'k-1', type: 'knowledge', name: 'Book 1', group: 1, category: 'Study' },
          { id: 'f-11', type: 'file', name: 'File 1', group: 1, status: 'SUCCESS' },
          { id: 'k-2', type: 'knowledge', name: 'Book 2', group: 2, category: 'Work' },
          { id: 'f-22', type: 'file', name: 'Cross Book Target', group: 2, status: 'SUCCESS' },
        ],
        edges: [
          { source: 'k-1', target: 'f-11', type: 'structure', weight: 1 },
          { source: 'k-2', target: 'f-22', type: 'structure', weight: 1 },
        ],
      }
      p.resolve(ok(twoBooks)); await turn()
      m.vm.toggleBookScope(1)
      await turn()
      assert.equal(m.vm.scopedGroup, 1)
      const optionsBefore = s.charts[0].options.length
      m.vm.nodeSearch = 'Cross Book'
      m.vm.pickSearchNode(twoBooks.nodes[3])
      await turn()
      assert.equal(m.vm.scopedGroup, null)
      assert.equal(m.vm.nodeSearch, '')
      assert.equal(m.vm.selected?.id, 'f-22')
      assert.equal(s.charts[0].options.length, optionsBefore + 1)
    } finally { await s.end() }
  })
} finally {
  await Promise.all(Object.values(entries).map(filename => rm(filename, { force: true })))
  console.log(JSON.stringify({ total: passed + failed, passed, failed }))
  if (failed) process.exitCode = 1
}
