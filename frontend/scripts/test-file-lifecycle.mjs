// Actual script-setup components, real Vue lifecycles, controlled API/UI boundaries.
// Removing session/run invalidation should fail the late-result assertions below.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import { createRequire } from 'node:module'
import { fileURLToPath, pathToFileURL } from 'node:url'
import path from 'node:path'
import ts from 'typescript'
import { parse, compileScript } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick, reactive, ref } from 'vue'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const require = createRequire(import.meta.url)
const out = path.resolve(process.env.FILE_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/file-lifecycle'))
await mkdir(out, { recursive: true })
const entries = []
async function actual(name) {
  // Optional byte-preserved baseline replay; default always reads current production SFCs.
  const filename = path.join(process.env.FILE_LIFECYCLE_SOURCE_BEFORE || path.join(root, 'src/views/knowledge/components'), `${name}.vue`)
  let source = compileScript(parse(await readFile(filename, 'utf8')).descriptor, { id: `lifecycle-${name}` }).content
  const boundaries = {
    vue: null,
    'vue-i18n': 'const useI18n=()=>({t:(key)=>key})',
    '@element-plus/icons-vue': 'const Close=null,Fold=null,FullScreen=null,Loading=null,Refresh=null,UploadFilled=null',
    '@/stores/user': 'const useUserStore=()=>globalThis.__fileLifecycle.user',
    '@/api/outline': 'const getOutlineTree=(...a)=>globalThis.__fileLifecycle.tree(...a),getOutlineNodeDetail=(...a)=>globalThis.__fileLifecycle.node(...a),rebuildOutline=(...a)=>globalThis.__fileLifecycle.rebuild(...a)',
    '@/api/modules/knowledge': 'const uploadFile=(...a)=>globalThis.__fileLifecycle.upload(...a),getFileById=(...a)=>globalThis.__fileLifecycle.get(...a)',
    '@/composables/useDrawerSize': 'const useDrawerSize=()=>({fullscreen:false,size:"640px",toggle:()=>{}})',
  }
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, name) => {
    if (line.startsWith('import type ')) return ''
    if (name === 'vue') return line.replace(/['"]vue['"]/, JSON.stringify(pathToFileURL(require.resolve('vue')).href))
    if (boundaries[name]) return boundaries[name]
    if (name.endsWith('.vue')) return `const ${line.match(/^import\s+(\w+)/)[1]}={}`
    throw new Error(`Uncontrolled import ${name}`)
  })
  const entry = path.join(out, `${name}-${process.pid}.mjs`)
  entries.push(entry)
  await writeFile(entry, ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText)
  const component = (await import(pathToFileURL(entry).href)).default
  component.render = () => h('div')
  return component
}
const renderer = createRenderer({
  createElement: type => ({ type, children: [] }), insert: (n, p) => p.children.push(n), remove: () => {},
  setElementText: () => {}, createText: text => ({ text }), setText: () => {}, createComment: () => ({}),
  setComment: () => {}, parentNode: () => null, nextSibling: () => null, patchProp: () => {},
})
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
async function turn() { for (let i = 0; i < 8; i++) await Promise.resolve(); await nextTick() }
const node = (id, fileId) => ({ id, fileId, parentId: null, nodeIndex: 0, level: 1, title: `chapter-${id}`, sourceChunkCount: 1, sourceChunks: [{ chunkId: id * 10, chunkIndex: 0, contentLength: 10, preview: 'synthetic source' }] })
const tree = id => ({ data: { fileId: id, nodeCount: 1, nodes: [node(id * 10, id)] } })
function clock() {
  let now = 1000, sequence = 0
  const timers = new Map()
  return {
    timers, now: () => now,
    setTimeout: (fn, delay) => { const id = ++sequence; timers.set(id, { fn, due: now + delay }); return id },
    clearTimeout: id => timers.delete(id),
    async next() { const [id, timer] = [...timers].sort((a, b) => a[1].due - b[1].due)[0] || []; assert.ok(timer, 'expected a pending timer'); timers.delete(id); now = Math.max(now, timer.due); timer.fn(); await turn() },
    elapse: ms => { now += ms },
  }
}
function mount(component, api = {}) {
  const calls = [], messages = [], confirms = [], events = [], user = reactive({ token: 'account-a' }), knowledge = ref(10), time = clock()
  const fixture = {
    user,
    tree: async id => { calls.push(['tree', id]); return api.tree ? api.tree(id) : tree(id) },
    node: async id => { calls.push(['node', id]); return api.node ? api.node(id) : { data: node(id, Math.floor(id / 10)) } },
    rebuild: async id => { calls.push(['rebuild', id]); return api.rebuild ? api.rebuild(id) : { data: 1 } },
    upload: async (...args) => { calls.push(['upload', args[0], args[1].name]); return api.upload ? api.upload(...args) : { data: { id: 301, knowledgeId: args[0], status: 'PROCESSING' } } },
    get: async id => { calls.push(['get', id]); return api.get ? api.get(id) : { data: { id, status: 'SUCCESS' } } },
  }
  globalThis.__fileLifecycle = fixture
  globalThis.ElMessage = { success: text => messages.push(['success', text]), error: text => messages.push(['error', text]) }
  globalThis.ElMessageBox = { confirm: (...args) => { confirms.push(args); return api.confirm ? api.confirm(...args) : Promise.resolve() } }
  globalThis.window = { setTimeout: time.setTimeout, clearTimeout: time.clearTimeout }
  const originalNow = Date.now
  Date.now = time.now
  const app = renderer.createApp(defineComponent({ setup: () => () => h(component, { knowledgeId: knowledge.value, onFileProcessed: () => events.push('done') }) }))
  app.mount({ children: [] })
  const state = app._instance.subTree.component.setupState
  let unmounted = false
  const unmount = () => { if (!unmounted) { app.unmount(); unmounted = true } }
  return { state, calls, messages, confirms, events, user, knowledge, time, unmount, end: () => { unmount(); Date.now = originalNow; delete globalThis.window; delete globalThis.ElMessage; delete globalThis.ElMessageBox; delete globalThis.__fileLifecycle } }
}
const select = (t, name = 'synthetic.md') => t.state.onFileChange({ raw: { name, size: 12 } })
async function open(t, id = 1) { t.state.open({ id, fileName: `file-${id}.md` }); await turn() }
async function invalidate(t, kind) {
  if (kind === 'unmount') t.unmount()
  if (kind === 'close') t.state.visible = false
  if (kind === 'account') t.user.token = 'account-b'
  if (kind === 'knowledge') t.knowledge.value = 11
  if (kind === 'reset') t.state.resetIf(301)
  if (kind === 'selection') select(t, 'new.md')
  await turn()
}
let passed = 0, failed = 0
async function test(name, body) {
  try { await body(); passed++; console.log(`PASS ${name}`) }
  catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) }
}
try {
  const Outline = await actual('OutlinePanel'), Upload = await actual('FileUploadPanel')
  await test('rebuild A finishing after open B preserves B tree and selected chapter', async () => {
    const pending = deferred(), t = mount(Outline, { rebuild: () => pending.promise })
    try {
      await open(t); const operation = t.state.onRebuild(); await turn(); assert.deepEqual(t.calls.filter(x => x[0] === 'rebuild'), [['rebuild', 1]])
      await invalidate(t, 'close'); await open(t, 2); await t.state.loadDetail(20); t.messages.length = 0
      pending.resolve({ data: 1 }); await operation
      assert.equal(t.state.treeData[0].id, 20); assert.equal(t.state.detail.id, 20)
      assert.deepEqual(t.calls.filter(x => x[0] === 'tree'), [['tree', 1], ['tree', 2]]); assert.deepEqual(t.messages, [])
    } finally { t.end() }
  })
  await test('close and reopen same file invalidates rebuild and its finally cannot unlock a new rebuild', async () => {
    const first = deferred(), second = deferred(); let count = 0
    const t = mount(Outline, { rebuild: () => ++count === 1 ? first.promise : second.promise })
    try {
      await open(t); const old = t.state.onRebuild(); await turn(); await invalidate(t, 'close'); await open(t)
      const current = t.state.onRebuild(); await turn(); assert.equal(count, 2)
      first.resolve({ data: 1 }); await old; assert.equal(t.state.rebuilding, true)
      second.resolve({ data: 1 }); await current; assert.equal(t.state.rebuilding, false)
      assert.deepEqual(t.calls.filter(x => x[0] === 'tree'), [['tree', 1], ['tree', 1], ['tree', 1]])
      assert.equal(t.messages.length, 1)
    } finally { first.resolve({ data: 1 }); second.resolve({ data: 1 }); await turn(); t.end() }
  })
  for (const kind of ['close', 'account', 'unmount']) {
    await test(`late confirmation after ${kind} cannot POST rebuild`, async () => {
      const pending = deferred(), t = mount(Outline, { confirm: () => pending.promise })
      try { await open(t); const task = t.state.onRebuild(); await turn(); await invalidate(t, kind); pending.resolve(); await task; assert.deepEqual(t.calls.filter(x => x[0] === 'rebuild'), []); assert.deepEqual(t.messages, []) } finally { t.end() }
    })
  }
  await test('repeated rebuild click while confirming opens one confirmation and one POST', async () => {
    const confirm = deferred(), t = mount(Outline, { confirm: () => confirm.promise })
    try { await open(t); const first = t.state.onRebuild(), second = t.state.onRebuild(); assert.equal(t.confirms.length, 1); confirm.resolve(); await Promise.all([first, second]); assert.deepEqual(t.calls.filter(x => x[0] === 'rebuild'), [['rebuild', 1]]) } finally { confirm.resolve(); await turn(); t.end() }
  })
  await test('cancelled rebuild can be confirmed again and refreshes its current tree', async () => {
    let count = 0; const t = mount(Outline, { confirm: () => ++count === 1 ? Promise.reject(new Error('cancel')) : Promise.resolve(), tree: id => count === 2 ? { data: { fileId: id, nodeCount: 1, nodes: [node(11, id)] } } : tree(id) })
    try { await open(t); await t.state.loadDetail(10); await t.state.onRebuild(); assert.equal(t.calls.filter(x => x[0] === 'rebuild').length, 0); await t.state.onRebuild(); assert.equal(t.calls.filter(x => x[0] === 'rebuild').length, 1); assert.equal(t.state.treeData[0].id, 11); assert.equal(t.state.detail, null); assert.equal(t.state.rebuilding, false) } finally { t.end() }
  })
  for (const operation of ['tree', 'node']) for (const outcome of ['success', 'failure']) for (const kind of ['close', 'account', 'unmount']) {
    await test(`late ${operation} ${outcome} after ${kind} cannot update outline or message`, async () => {
      const pending = deferred(), t = mount(Outline, { [operation]: () => pending.promise })
      try {
        t.state.open({ id: 1 }); if (operation === 'node') { await turn(); void t.state.loadDetail(10) }
        await turn(); await invalidate(t, kind)
        const beforeTree = JSON.stringify(t.state.treeData), beforeDetail = JSON.stringify(t.state.detail)
        if (outcome === 'success') pending.resolve(operation === 'tree' ? tree(1) : { data: node(10, 1) }); else pending.reject(new Error('synthetic late failure'))
        await turn(); assert.equal(JSON.stringify(t.state.treeData), beforeTree); assert.equal(JSON.stringify(t.state.detail), beforeDetail); assert.deepEqual(t.messages, [])
        if (kind === 'account') assert.equal(t.state.visible, false)
      } finally { t.end() }
    })
  }
  for (const kind of ['unmount', 'knowledge', 'account', 'selection']) {
    await test(`late upload and progress after ${kind} cannot schedule polling or message`, async () => {
      const pending = deferred(); let progress
      const t = mount(Upload, { upload: (_id, _file, onProgress) => { progress = onProgress; return pending.promise } })
      try { select(t); const task = t.state.onUpload(); await turn(); await invalidate(t, kind); const before = t.state.uploadProgress; progress(87); pending.resolve({ data: { id: 301 } }); await task; assert.equal(t.state.uploadProgress, before); assert.equal(t.time.timers.size, 0); assert.deepEqual(t.messages, []); assert.deepEqual(t.events, []); assert.equal(t.calls.filter(x => x[0] === 'get').length, 0) } finally { t.end() }
    })
  }
  for (const outcome of ['processing', 'success', 'failure']) for (const kind of ['unmount', 'knowledge', 'account', 'reset']) {
    await test(`late poll ${outcome} after ${kind} cannot restart or complete old upload`, async () => {
      const pending = deferred(), t = mount(Upload, { get: () => pending.promise })
      try {
        select(t); await t.state.onUpload(); await t.time.next(); t.messages.length = 0; await invalidate(t, kind)
        const before = JSON.stringify(t.state.uploadedFile)
        if (outcome === 'failure') pending.reject(new Error('synthetic late failure')); else pending.resolve({ data: { id: 301, status: outcome === 'success' ? 'SUCCESS' : 'PROCESSING' } })
        await turn(); assert.equal(t.time.timers.size, 0); assert.deepEqual(t.events, []); assert.deepEqual(t.messages, []); assert.equal(JSON.stringify(t.state.uploadedFile), before)
      } finally { t.end() }
    })
  }
  await test('old upload finally cannot unlock or replace a new upload in another knowledge', async () => {
    const first = deferred(), second = deferred(); let count = 0
    const t = mount(Upload, { upload: () => ++count === 1 ? first.promise : second.promise })
    try {
      select(t, 'first.md'); const old = t.state.onUpload(); await turn(); await invalidate(t, 'knowledge'); select(t, 'second.md'); const current = t.state.onUpload(); await turn()
      first.resolve({ data: { id: 301 } }); await old; assert.equal(t.state.uploading, true); assert.equal(t.state.selectedFile.name, 'second.md'); assert.equal(t.time.timers.size, 0)
      second.resolve({ data: { id: 302 } }); await current; assert.equal(t.state.uploadedFile.id, 302); assert.equal(t.state.uploading, false); assert.deepEqual(t.calls.filter(x => x[0] === 'upload'), [['upload', 10, 'first.md'], ['upload', 11, 'second.md']])
    } finally { t.end() }
  })
  await test('duplicate upload handler cannot send a second POST while pending', async () => {
    const pending = deferred(), t = mount(Upload, { upload: () => pending.promise })
    try { select(t); const first = t.state.onUpload(), second = t.state.onUpload(); assert.equal(t.calls.filter(x => x[0] === 'upload').length, 1); pending.resolve({ data: { id: 301 } }); await Promise.all([first, second]) } finally { pending.resolve({ data: { id: 301 } }); await turn(); t.end() }
  })
  await test('rejected old upload cannot unlock a pending upload for the new account', async () => {
    const oldResponse = deferred(), newResponse = deferred(); let uploads = 0
    const t = mount(Upload, { upload: () => ++uploads === 1 ? oldResponse.promise : newResponse.promise })
    try {
      select(t, 'old.md'); const old = t.state.onUpload(); await invalidate(t, 'account')
      select(t, 'current.md'); const current = t.state.onUpload(); await turn()
      oldResponse.reject(new Error('old upload failed')); await old
      assert.equal(t.state.uploading, true); assert.equal(t.state.selectedFile.name, 'current.md'); assert.deepEqual(t.messages, [])
      newResponse.resolve({ data: { id: 302 } }); await current; assert.equal(t.state.uploadedFile.id, 302)
    } finally { t.end() }
  })
  await test('reset old poll failure cannot consume the next upload polling failure budget', async () => {
    const pending = deferred(); let uploads = 0, currentGets = 0
    const t = mount(Upload, {
      upload: () => ({ data: { id: ++uploads === 1 ? 301 : 302 } }),
      get: id => id === 301 ? pending.promise : ++currentGets <= 2 ? Promise.reject(new Error('current transient failure')) : { data: { id: 302, status: 'SUCCESS' } },
    })
    try {
      select(t); await t.state.onUpload(); await t.time.next(); t.state.resetIf(301)
      select(t, 'next.md'); await t.state.onUpload(); await t.time.next()
      pending.reject(new Error('old poll failed')); await turn()
      await t.time.next(); assert.equal(t.state.pollingError, false)
      await t.time.next(); assert.equal(currentGets, 3); assert.deepEqual(t.events, ['done']); assert.equal(t.state.uploadedFile.id, 302)
    } finally { t.end() }
  })
  for (const status of ['SUCCESS', 'FAILED']) await test(`current upload polls every 2 seconds and completes ${status} once`, async () => {
    let gets = 0; const t = mount(Upload, { get: id => ({ data: { id, status: ++gets === 1 ? 'PROCESSING' : status } }) })
    try { select(t); await t.state.onUpload(); assert.equal(t.state.uploadedFile.status, 'PROCESSING'); assert.equal([...t.time.timers.values()][0].due - t.time.now(), 2000); await t.time.next(); assert.deepEqual(t.events, []); await t.time.next(); assert.equal(t.state.uploadedFile.status, status); assert.deepEqual(t.events, ['done']); assert.equal(t.time.timers.size, 0); assert.equal(gets, 2) } finally { t.end() }
  })
  await test('three poll failures pause; explicit recovery only GETs and can finish', async () => {
    let gets = 0; const t = mount(Upload, { get: id => ++gets <= 3 ? Promise.reject(new Error('offline fixture')) : { data: { id, status: 'SUCCESS' } } })
    try { select(t); await t.state.onUpload(); await t.time.next(); await t.time.next(); await t.time.next(); assert.equal(gets, 3); assert.equal(t.state.pollingError, true); assert.equal(t.time.timers.size, 0); t.state.retryPolling(); await t.time.next(); assert.equal(gets, 4); assert.deepEqual(t.events, ['done']); assert.equal(t.calls.filter(x => x[0] === 'upload').length, 1) } finally { t.end() }
  })
  await test('five minute polling timeout stops before another GET', async () => {
    const t = mount(Upload)
    try { select(t); await t.state.onUpload(); t.time.elapse(300001); await t.time.next(); assert.equal(t.state.pollingTimedOut, true); assert.equal(t.state.pollingError, true); assert.equal(t.calls.filter(x => x[0] === 'get').length, 0); assert.equal(t.time.timers.size, 0) } finally { t.end() }
  })
  await test('invalid format or over 20MB does not replace a valid selection', async () => {
    const t = mount(Upload)
    try { select(t, 'valid.md'); select(t, 'invalid.exe'); t.state.onFileChange({ raw: { name: 'large.pdf', size: 20 * 1024 * 1024 + 1 } }); assert.equal(t.state.selectedFile.name, 'valid.md'); assert.equal(t.messages.length, 2); assert.equal(t.calls.length, 0) } finally { t.end() }
  })
} finally { for (const entry of entries) await rm(entry, { force: true }) }
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1

