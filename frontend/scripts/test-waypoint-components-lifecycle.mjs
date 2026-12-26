// Real waypoint SFCs (QuickPortalDialog, WaypointPinDialog, Waypoints, WaypointPreviewDrawer) + real auth, Pinia jumpTrail, Axios.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript } from '@vue/compiler-sfc'
import { createPinia, setActivePinia } from 'pinia'
import { createRenderer, defineComponent, h, nextTick, reactive, ref } from 'vue'
import { AxiosHeaders } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.WAYPOINT_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/waypoint-components-lifecycle'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  waypointApi: 'src/api/modules/waypoint.ts',
  knowledgeApi: 'src/api/modules/knowledge.ts',
  highlight: 'src/utils/highlight.ts',
  jumpTrail: 'src/stores/jumpTrail.ts',
  QuickPortalDialog: 'src/features/waypoint/QuickPortalDialog.vue',
  WaypointPinDialog: 'src/features/waypoint/WaypointPinDialog.vue',
  Waypoints: 'src/views/waypoint/Waypoints.vue',
  WaypointPreviewDrawer: 'src/features/waypoint/WaypointPreviewDrawer.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '../request': 'request',
  '@/api/modules/waypoint': 'waypointApi',
  '@/api/modules/knowledge': 'knowledgeApi',
  '@/utils/highlight': 'highlight',
  '@/stores/jumpTrail': 'jumpTrail',
  '@/features/waypoint/WaypointPinDialog.vue': 'WaypointPinDialog',
  './WaypointPinDialog.vue': 'WaypointPinDialog',
}

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    source = compileScript(parse(source).descriptor, { id: `actual-wp-${name}` }).content
  }
  source = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext },
  }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')

  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'pinia', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:(...a)=>globalThis.__wpFixture.routes.push(...a)}'
    if (dependency === 'vue-router') return 'const useRouter=()=>({push:(...a)=>globalThis.__wpFixture.routes.push(...a)})'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Aim=null,ArrowLeft=null,Delete=null,Edit=null,Flag=null,Refresh=null,Search=null'
    if (dependency === '@/views/knowledge/components/FilePreview.vue') return 'const FilePreview=globalThis.__wpPreviewStub'
    if (dependency === '@/features/locate/KnowledgeLocatePanel.vue') return 'const KnowledgeLocatePanel={render:()=>null}'
    if (dependency === '@/composables/useTextSelection') {
      return 'const useTextSelection=()=>({visible:ref(false),x:ref(0),top:ref(0),bottom:ref(0),text:ref(""),clearSelection:()=>{}})'
    }
    throw new Error(`Uncontrolled import ${dependency} in ${name}`)
  })
  await writeFile(entries[name], source)
}

const memory = () => {
  const map = new Map()
  return { getItem: k => map.get(k) ?? null, setItem: (k, v) => map.set(k, String(v)), removeItem: k => map.delete(k) }
}
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
async function turn() { for (let i = 0; i < 40; i++) await Promise.resolve(); await nextTick() }
const renderer = createRenderer({
  createElement: type => ({ type, children: [] }),
  insert: (n, p) => p.children.push(n),
  remove: () => {},
  setElementText: () => {},
  createText: text => ({ text }),
  setText: () => {},
  createComment: () => ({}),
  setComment: () => {},
  parentNode: () => null,
  nextSibling: () => null,
  patchProp: () => {},
})

let passed = 0, failed = 0
async function test(name, body) {
  try { await body(); passed++; console.log(`PASS ${name}`) }
  catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) }
}

try {
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const { useJumpTrailStore } = await import(urls.jumpTrail)
  const QuickPortalDialog = (await import(urls.QuickPortalDialog)).default
  const WaypointPinDialog = (await import(urls.WaypointPinDialog)).default
  const Waypoints = (await import(urls.Waypoints)).default
  const WaypointPreviewDrawer = (await import(urls.WaypointPreviewDrawer)).default

  QuickPortalDialog.render = () => h('div')
  WaypointPinDialog.render = () => h('div')
  Waypoints.render = () => h('div')
  WaypointPreviewDrawer.render = () => h('div')

  globalThis.__wpPreviewStub = defineComponent({
    setup(_props, { expose }) {
      const visible = ref(false)
      const activeFileId = ref(null)
      expose({
        visible,
        activeFileId,
        open(opts) { visible.value = true; activeFileId.value = opts.id; globalThis.__wpFixture?.previewCalls.push(['open', opts]) },
        jumpTo(locate) { globalThis.__wpFixture?.previewCalls.push(['jumpTo', locate]); return true },
      })
      return () => h('div')
    },
  })

  function fixture(token = 'A') {
    globalThis.localStorage = memory()
    auth.clearToken()
    if (token) auth.setToken(token)
    globalThis.window = { innerWidth: 1440 }
    setActivePinia(createPinia())
    const jumpTrail = useJumpTrailStore()
    const calls = [], messages = [], routes = [], dialogs = [], previewCalls = [], queues = new Map(), held = [], mounted = []
    let closedBoxes = 0

    const state = {
      calls, messages, routes, dialogs, previewCalls, jumpTrail,
      get closedBoxes() { return closedBoxes },
      hold(method, url) {
        const key = `${method.toUpperCase()} ${url}`
        const d = deferred()
        held.push(d)
        const q = queues.get(key) || []
        q.push(d)
        queues.set(key, q)
        return d
      },
      mount(component, initialProps = {}, events = {}) {
        const props = reactive({ ...initialProps })
        const app = renderer.createApp(defineComponent({
          setup: () => () => h(component, { ...props, ...events }),
        }))
        app.mount({ children: [] })
        const instance = app._instance.subTree.component
        let closed = false
        const m = {
          app, props, vm: instance.setupState,
          unmount() { if (!closed) { closed = true; app.unmount() } },
        }
        mounted.push(m)
        return m
      },
      async end() {
        mounted.forEach(m => m.unmount())
        held.forEach(d => d.resolve(ok([])))
        dialogs.forEach(d => d.reject('cleanup'))
        await turn()
        delete globalThis.ElMessage
        delete globalThis.ElMessageBox
        delete globalThis.__wpFixture
        delete globalThis.window
      },
    }

    globalThis.__wpFixture = state
    globalThis.ElMessage = {
      success: m => messages.push(['success', m]),
      error: m => messages.push(['error', m]),
    }
    globalThis.ElMessageBox = {
      confirm: () => {
        const d = deferred()
        dialogs.push(d)
        return d.promise
      },
      close: () => { closedBoxes += 1 },
    }

    request.defaults.adapter = async config => {
      const method = (config.method || 'get').toUpperCase()
      const key = `${method} ${config.url}`
      calls.push({ method, url: config.url, signal: config.signal, token: config.headers.get('Authorization'), data: config.data })
      const plan = queues.get(key)?.shift()
      let data
      if (plan) {
        plan.config = config
        data = await plan.promise
      } else if (config.url === '/waypoints' && method === 'GET') {
        data = ok([{ id: 1, knowledgeId: 10, fileId: 100, fileName: 'A.md', title: 'WP1', excerpt: 'excerpt-1', tag: 'concept' }])
      } else if (config.url === '/knowledge/page' && method === 'GET') {
        data = ok({ list: [{ id: 10, title: 'Book A' }], total: 1, page: 1, size: 30 })
      } else if (config.url === '/waypoints' && method === 'POST') {
        data = ok({ id: 99, knowledgeId: 10, fileId: 100, title: 'Created', excerpt: 'ex', tag: 'concept' })
      } else if (/^\/waypoints\/\d+$/.test(config.url) && method === 'PUT') {
        data = ok({ id: 1, knowledgeId: 10, fileId: 100, title: 'Updated', excerpt: 'ex', tag: 'concept' })
      } else if (/^\/waypoints\/\d+$/.test(config.url) && method === 'DELETE') {
        data = ok(null)
      } else {
        data = ok(null)
      }
      return { config, status: 200, statusText: 'OK', headers: new AxiosHeaders(), data }
    }

    return state
  }

  // ── QuickPortalDialog tests ──
  await test('QuickPortalDialog: closing portal aborts in-flight requests and clears state', async () => {
    const t = fixture('A'), wp = t.hold('GET', '/waypoints'), kb = t.hold('GET', '/knowledge/page')
    try {
      const m = t.mount(QuickPortalDialog)
      t.jumpTrail.openPortal()
      m.vm.onOpened()
      m.vm.query = 'stale-search'
      await turn()
      assert.equal(m.vm.loading, true)
      t.jumpTrail.closePortal()
      await turn()
      assert.equal(wp.config.signal?.aborted, true)
      assert.equal(kb.config.signal?.aborted, true)
      assert.equal(m.vm.loading, false)
      assert.equal(m.vm.query, '')
      assert.deepEqual([...m.vm.waypoints], [])
      assert.deepEqual([...m.vm.books], [])
      wp.resolve(ok([{ id: 1, fileId: 10, title: 'Stale WP', excerpt: 'x', tag: 'concept' }]))
      kb.resolve(ok({ list: [{ id: 10, title: 'Stale Book' }], total: 1, page: 1, size: 30 }))
      await turn()
      assert.deepEqual([...m.vm.waypoints], [])
      assert.deepEqual([...m.vm.books], [])
    } finally { await t.end() }
  })

  await test('QuickPortalDialog: fast reopen ignores stale Promise.allSettled and keeps loading until latest finishes', async () => {
    const t = fixture('A')
    const wp1 = t.hold('GET', '/waypoints'), kb1 = t.hold('GET', '/knowledge/page')
    const wp2 = t.hold('GET', '/waypoints'), kb2 = t.hold('GET', '/knowledge/page')
    try {
      const m = t.mount(QuickPortalDialog)
      t.jumpTrail.openPortal()
      m.vm.onOpened()
      await turn()
      // Reopen immediately
      t.jumpTrail.closePortal()
      t.jumpTrail.openPortal()
      m.vm.onOpened()
      await turn()
      assert.equal(wp1.config.signal?.aborted, true)
      assert.equal(kb1.config.signal?.aborted, true)
      assert.equal(wp2.config.signal?.aborted, false)
      wp1.resolve(ok([{ id: 1, fileId: 10, title: 'Old WP', excerpt: 'x', tag: 'concept' }]))
      kb1.resolve(ok({ list: [{ id: 10, title: 'Old Book' }], total: 1, page: 1, size: 30 }))
      await turn()
      assert.equal(m.vm.loading, true, 'stale Promise.allSettled must not clear newer loading state')
      assert.deepEqual([...m.vm.waypoints], [])
      wp2.resolve(ok([{ id: 2, fileId: 20, title: 'New WP', excerpt: 'y', tag: 'exam' }]))
      kb2.resolve(ok({ list: [{ id: 20, title: 'New Book' }], total: 1, page: 1, size: 30 }))
      await turn()
      assert.equal(m.vm.loading, false)
      assert.equal(m.vm.waypoints[0].title, 'New WP')
      assert.equal(m.vm.books[0].title, 'New Book')
    } finally { await t.end() }
  })

  await test('QuickPortalDialog: cross-tab auth change and unmount abort requests and clear state', async () => {
    const t = fixture('A'), wp = t.hold('GET', '/waypoints'), kb = t.hold('GET', '/knowledge/page')
    try {
      const m = t.mount(QuickPortalDialog)
      t.jumpTrail.openPortal()
      m.vm.onOpened()
      m.vm.query = 'account-a-query'
      await turn()
      auth.setToken('B')
      await turn()
      assert.equal(wp.config.signal?.aborted, true)
      assert.equal(kb.config.signal?.aborted, true)
      assert.equal(m.vm.query, '')
      assert.equal(m.vm.loading, false)
      assert.deepEqual([...m.vm.waypoints], [])
      wp.resolve(ok([{ id: 1, fileId: 10, title: 'A WP', excerpt: 'x', tag: 'concept' }]))
      kb.resolve(ok({ list: [{ id: 10, title: 'A Book' }], total: 1, page: 1, size: 30 }))
      await turn()
      assert.deepEqual([...m.vm.waypoints], [])

      // Unmount test
      const wpU = t.hold('GET', '/waypoints'), kbU = t.hold('GET', '/knowledge/page')
      t.jumpTrail.openPortal()
      m.vm.onOpened()
      await turn()
      m.unmount()
      assert.equal(wpU.config.signal?.aborted, true)
      assert.equal(kbU.config.signal?.aborted, true)
    } finally { await t.end() }
  })

  // ── WaypointPinDialog tests ──
  await test('WaypointPinDialog: close aborts candidates; fast close+reopen isolates stale POST settlement', async () => {
    const t = fixture('A'), cand1 = t.hold('GET', '/waypoints'), post1 = t.hold('POST', '/waypoints')
    const savedEvents = [], visibleEvents = []
    try {
      const m = t.mount(WaypointPinDialog, { visible: false, fileId: 100, excerpt: 'ex' }, {
        'onSaved': v => savedEvents.push(v),
        'onUpdate:visible': v => { visibleEvents.push(v); m.props.visible = v },
      })
      m.props.visible = true
      await turn()
      assert.equal(cand1.config.signal?.aborted, false)

      // Start submit, then close and reopen immediately while POST is in-flight
      m.vm.title = 'First WP'
      const submitTask = m.vm.onSubmit()
      await turn()
      assert.equal(m.vm.saving, true)

      m.props.visible = false
      await nextTick()
      assert.equal(cand1.config.signal?.aborted, true)
      assert.equal(m.vm.saving, false)
      assert.deepEqual([...m.vm.allWaypoints], [])

      const cand2 = t.hold('GET', '/waypoints')
      m.props.visible = true
      await turn()
      cand2.resolve(ok([{ id: 5, fileId: 50, title: 'Cand 2', excerpt: 'c', tag: 'concept' }]))
      await turn()

      // Stale POST from session 1 finishes now
      post1.resolve(ok({ id: 99, fileId: 100, title: 'First WP', excerpt: 'ex', tag: 'concept' }))
      await submitTask
      await turn()

      assert.equal(m.props.visible, true, 'stale POST must NOT close the reopened dialog')
      assert.equal(savedEvents.length, 0)
      assert.deepEqual(t.messages, [])
      assert.equal(visibleEvents.filter(v => v === false).length, 0)
    } finally { await t.end() }
  })

  await test('WaypointPinDialog: cross-tab auth change cancels candidates, closes dialog, and ignores stale POST', async () => {
    const t = fixture('A'), cand = t.hold('GET', '/waypoints'), post = t.hold('POST', '/waypoints')
    const savedEvents = []
    try {
      const m = t.mount(WaypointPinDialog, { visible: false, fileId: 100, excerpt: 'ex' }, {
        'onSaved': v => savedEvents.push(v),
        'onUpdate:visible': v => { m.props.visible = v },
      })
      m.props.visible = true
      await turn()
      m.vm.title = 'Cross Auth WP'
      const submitTask = m.vm.onSubmit()
      await turn()

      auth.setToken('B')
      await turn()
      assert.equal(cand.config.signal?.aborted, true)
      assert.equal(m.props.visible, false)
      assert.equal(m.vm.saving, false)

      post.resolve(ok({ id: 77, fileId: 100, title: 'Cross Auth WP', excerpt: 'ex', tag: 'concept' }))
      await submitTask
      await turn()
      assert.equal(savedEvents.length, 0)
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })

  // ── Waypoints.vue tests ──
  await test('Waypoints: onSaved and onDelete each trigger only ONE GET /waypoints via waypointVersion', async () => {
    const t = fixture('A')
    try {
      const m = t.mount(Waypoints)
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'GET' && c.url === '/waypoints').length, 1)

      m.vm.onSaved()
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'GET' && c.url === '/waypoints').length, 2, 'onSaved must emit single GET')

      const delTask = m.vm.onDelete(m.vm.items[0])
      await turn()
      t.dialogs[0].resolve('confirm')
      await delTask
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'DELETE').length, 1)
      assert.equal(t.calls.filter(c => c.method === 'GET' && c.url === '/waypoints').length, 3, 'onDelete must emit single GET')
    } finally { await t.end() }
  })

  await test('Waypoints: unmount closes open delete confirm and blocks DELETE', async () => {
    const t = fixture('A')
    try {
      const m = t.mount(Waypoints)
      await turn()
      const delTask = m.vm.onDelete(m.vm.items[0])
      await turn()
      assert.equal(t.dialogs.length, 1)
      assert.equal(t.closedBoxes, 0)

      m.unmount()
      await turn()
      assert.equal(t.closedBoxes, 1)

      t.dialogs[0].resolve('confirm')
      await delTask
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'DELETE').length, 0)
    } finally { await t.end() }
  })

  await test('Waypoints: cross-tab auth change closes confirm, resets edit state/loadError, and blocks DELETE', async () => {
    const t = fixture('A')
    try {
      const m = t.mount(Waypoints)
      await turn()
      m.vm.openEdit(m.vm.items[0])
      m.vm.loadError = true
      assert.equal(m.vm.editVisible, true)

      const delTask = m.vm.onDelete(m.vm.items[0])
      const dupTask = m.vm.onDelete(m.vm.items[0])
      await turn()
      assert.equal(t.dialogs.length, 1, 'duplicate onDelete for same id must be locked')

      auth.setToken('B')
      await turn()
      assert.equal(t.closedBoxes, 1)
      assert.equal(m.vm.editVisible, false)
      assert.equal(m.vm.editingItem, null)
      assert.equal(m.vm.loadError, false)

      t.dialogs[0].resolve('confirm')
      await Promise.all([delTask, dupTask])
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'DELETE').length, 0)
    } finally { await t.end() }
  })

  // ── WaypointPreviewDrawer tests ──
  await test('WaypointPreviewDrawer: close preview aborts waypoints GET; auth change closes confirm & blocks DELETE', async () => {
    const t = fixture('A'), wpGet = t.hold('GET', '/waypoints')
    try {
      const m = t.mount(WaypointPreviewDrawer)
      m.vm.previewRef = reactive({
        visible: false,
        activeFileId: null,
        open(opts) { this.visible = true; this.activeFileId = opts.id; t.previewCalls.push(['open', opts]) },
        jumpTo(locate) { t.previewCalls.push(['jumpTo', locate]); return true },
      })
      m.vm.open({ id: 100, fileName: 'A.md', waypointId: 1 })
      await turn()
      assert.equal(m.vm.activeWaypointId, 1)
      assert.equal(wpGet.config.signal?.aborted, false)

      // Closing FilePreview visible aborts in-flight fetch and clears activeWaypointId
      m.vm.previewRef.visible = false
      await turn()
      assert.equal(wpGet.config.signal?.aborted, true)
      assert.equal(m.vm.activeWaypointId, null)

      // Open again, start delete confirm, then switch auth
      m.vm.open({ id: 100, fileName: 'A.md', waypointId: 1 })
      await turn()
      const delTask = m.vm.onRemove({ id: 1, knowledgeId: 10, fileId: 100, title: 'WP1', excerpt: 'ex', tag: 'concept' }, 100)
      await turn()
      assert.equal(t.dialogs.length, 1)

      auth.setToken('B')
      await turn()
      assert.equal(t.closedBoxes, 1)
      assert.equal(m.vm.activeWaypointId, null)

      t.dialogs[0].resolve('confirm')
      await delTask
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'DELETE').length, 0)
    } finally { await t.end() }
  })
} finally {
  await Promise.all(Object.values(entries).map(filename => rm(filename, { force: true })))
  delete globalThis.localStorage
  delete globalThis.__wpPreviewStub
}

console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
