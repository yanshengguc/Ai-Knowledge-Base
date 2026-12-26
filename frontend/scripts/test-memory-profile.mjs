// Real SFC tests for MemoryProfilePanel.vue, MemoryProfileDrawer.vue, MemoryProfile.vue,
// real auth.ts, request.ts, learning.ts, memory.ts, and Axios interceptors.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick, reactive } from 'vue'
import { AxiosHeaders, CanceledError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.MEMORY_PROFILE_TEST_OUTPUT_DIR || path.join(root, 'node_modules/.cache/memory-profile-test'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  learning: 'src/api/learning.ts',
  memory: 'src/api/memory.ts',
  useDrawerSize: 'src/composables/useDrawerSize.ts',
  MemoryProfilePanel: 'src/features/memory/MemoryProfilePanel.vue',
  MemoryProfileDrawer: 'src/features/memory/MemoryProfileDrawer.vue',
  MemoryProfile: 'src/views/memory/MemoryProfile.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '@/api/learning': 'learning',
  '@/api/memory': 'memory',
  '@/composables/useDrawerSize': 'useDrawerSize',
  './MemoryProfilePanel.vue': 'MemoryProfilePanel',
  '@/features/memory/MemoryProfilePanel.vue': 'MemoryProfilePanel',
}

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: `actual-mp-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-mp-${name}`,
      compilerOptions: { bindingMetadata: script.bindings },
    })
    if (template.errors.length) throw new Error(`${name} template errors: ${JSON.stringify(template.errors)}`)
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } })
    .outputText
    .replaceAll('import.meta.env.VITE_API_BASE', 'undefined')

  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:(...a)=>{globalThis.__mpFixture?.routes.push(...a);return Promise.resolve()}}'
    if (dependency === 'vue-router') return 'const useRouter=()=>({push:(...a)=>{globalThis.__mpFixture?.routes.push(...a);return Promise.resolve()}})'
    if (dependency === 'vue-i18n') {
      return 'const useI18n=()=>({t:(key,params)=>params&&Object.keys(params).length?`${key}:${JSON.stringify(params)}`:key})'
    }
    throw new Error(`Uncontrolled import ${dependency} in ${name}`)
  })
  await writeFile(entries[name], source)
}

const memoryStorage = () => {
  const map = new Map()
  return {
    getItem: k => map.get(k) ?? null,
    setItem: (k, v) => map.set(k, String(v)),
    removeItem: k => map.delete(k),
    clear: () => map.clear(),
  }
}
globalThis.localStorage = memoryStorage()
globalThis.Document = class {}
globalThis.ShadowRoot = class {}

const deferred = () => {
  let resolve, reject
  const promise = new Promise((a, b) => { resolve = a; reject = b })
  return { promise, resolve, reject }
}
const ok = data => ({ code: 200, message: 'success', data })
async function turn() {
  for (let i = 0; i < 40; i++) await Promise.resolve()
  await nextTick()
}

function detach(node) {
  if (node.parent) {
    const idx = node.parent.children.indexOf(node)
    if (idx >= 0) node.parent.children.splice(idx, 1)
    node.parent = null
  }
}
const renderer = createRenderer({
  createElement: type => ({
    type,
    children: [],
    props: {},
    parent: null,
    value: '',
    isConnected: true,
    getRootNode: () => null,
    addEventListener: () => {},
    removeEventListener: () => {},
  }),
  insert(node, parent, anchor) {
    detach(node)
    const idx = anchor ? parent.children.indexOf(anchor) : -1
    parent.children.splice(idx < 0 ? parent.children.length : idx, 0, node)
    node.parent = parent
  },
  remove: detach,
  setElementText: (node, text) => { node.text = text; node.children = [] },
  createText: text => ({ type: '#text', text, children: [], props: {} }),
  setText: (node, text) => { node.text = text },
  createComment: text => ({ type: '#comment', text, children: [], props: {} }),
  setComment: () => {},
  parentNode: node => node.parent,
  nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1],
  patchProp: (node, key, _old, value) => { node.props[key] = value },
})

const ButtonUI = defineComponent({
  inheritAttrs: false,
  setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()),
})
const DrawerUI = defineComponent({
  props: ['modelValue', 'size', 'showClose'],
  emits: ['update:modelValue'],
  setup(props, { slots }) {
    return () => props.modelValue
      ? h('div', { class: 'el-drawer-stub' }, [
          slots.header?.({ titleId: 'mp-t', titleClass: 'mp-tc', close: () => {} }),
          slots.default?.(),
        ])
      : null
  },
})

function collectNodes(node, outList = []) {
  if (!node) return outList
  outList.push(node)
  if (Array.isArray(node.children)) node.children.forEach(c => collectNodes(c, outList))
  return outList
}
function textOf(node) {
  if (!node) return ''
  if (node.type === '#text') return node.text || ''
  if (typeof node.text === 'string') return node.text
  return (node.children || []).map(textOf).join('')
}

function awaitWithAbort(promise, signal, config) {
  if (signal?.aborted) return Promise.reject(new CanceledError('Aborted', config))
  if (!signal) return promise
  return new Promise((resolve, reject) => {
    const onAbort = () => reject(new CanceledError('Aborted', config))
    signal.addEventListener('abort', onAbort, { once: true })
    promise.then(
      val => { signal.removeEventListener('abort', onAbort); resolve(val) },
      err => { signal.removeEventListener('abort', onAbort); reject(err) },
    )
  })
}

let passed = 0
let failed = 0
async function test(name, body) {
  try {
    await body()
    passed += 1
    console.log(`PASS ${name}`)
  } catch (err) {
    failed += 1
    console.error(`FAIL ${name}: ${err.stack}`)
  }
}

try {
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const MemoryProfilePanel = (await import(urls.MemoryProfilePanel)).default
  const MemoryProfileDrawer = (await import(urls.MemoryProfileDrawer)).default
  const MemoryProfile = (await import(urls.MemoryProfile)).default

  const sampleProfile = (overrides = {}) => ({
    recordsAvailable: true,
    scheduleEnabled: true,
    totalBooks: 2,
    totalRecords: 6,
    answeredCount: 5,
    masteredCount: 3,
    dueCount: 2,
    weakCount: 3,
    overallMasteryRate: 50,
    books: [
      {
        knowledgeId: 10,
        title: '分布式系统原理',
        category: '系统',
        recordCount: 4,
        answeredCount: 4,
        masteredCount: 2,
        dueCount: 1,
        weakCount: 2,
        masteryRate: 50,
      },
      {
        knowledgeId: 20,
        title: '数据库内核',
        category: '存储',
        recordCount: 2,
        answeredCount: 1,
        masteredCount: 1,
        dueCount: 1,
        weakCount: 1,
        masteryRate: 50,
      },
    ],
    categories: [],
    weakChapters: [
      {
        recordId: 101,
        knowledgeId: 10,
        knowledgeTitle: '分布式系统原理',
        fileId: 501,
        fileName: 'raft.md',
        nodeId: 88,
        chapterTitle: 'Raft 领导者选举',
        question: '为什么预投票能防止网络分区恢复后的任期震荡？',
        reason: 'due',
        easeFactor: 2.1,
        intervalDays: 1,
        lastRating: 'again',
        dueAt: '2026-12-23T10:00:00',
      },
      {
        recordId: 102,
        knowledgeId: 20,
        knowledgeTitle: '数据库内核',
        fileId: 502,
        fileName: 'btree.md',
        nodeId: 99,
        chapterTitle: 'B+ 树页分裂',
        question: '并发场景下蟹行锁如何避免死锁？',
        reason: 'after_reveal',
        easeFactor: 2.5,
        intervalDays: 3,
        lastRating: 'good',
        dueAt: null,
      },
    ],
    ...overrides,
  })

  function fixture(token = 'A') {
    globalThis.localStorage = memoryStorage()
globalThis.Document = class {}
globalThis.ShadowRoot = class {}
    auth.clearToken()
    if (token) auth.setToken(token)
    globalThis.window = { innerWidth: 1440, matchMedia: () => ({ matches: false }) }

    const calls = []
    const messages = []
    const routes = []
    const portalCalls = []
    const dialogs = []
    const held = []
    const queues = new Map()
    const mounted = []
    let closedBoxes = 0

    const state = {
      calls,
      messages,
      routes,
      portalCalls,
      dialogs,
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
      mount(component, initialProps = {}, events = {}, options = {}) {
        const props = reactive({ ...initialProps })
        const host = { type: 'root', children: [] }
        const app = renderer.createApp(defineComponent({
          setup: () => () => h(component, { ...props, ...events }),
        }))
        app.component('el-button', ButtonUI)
        app.component('el-drawer', DrawerUI)
        if (options.providePortal !== false) {
          app.provide('aikb-preview-portal', opts => portalCalls.push(opts))
        }
        app.mount(host)
        const instance = app._instance.subTree.component
        let unmounted = false
        const m = {
          app,
          host,
          props,
          vm: instance.setupState,
          unmount() {
            if (!unmounted) {
              unmounted = true
              app.unmount()
            }
          },
        }
        mounted.push(m)
        return m
      },
      async end() {
        mounted.forEach(m => m.unmount())
        held.forEach(d => d.resolve(ok({})))
        dialogs.forEach(d => d.reject('cleanup'))
        await turn()
        delete globalThis.ElMessage
        delete globalThis.ElMessageBox
        delete globalThis.__mpFixture
        delete globalThis.window
      },
    }

    globalThis.__mpFixture = state
    globalThis.ElMessage = {
      success: m => messages.push(['success', m]),
      error: m => messages.push(['error', m]),
      warning: m => messages.push(['warning', m]),
      info: m => messages.push(['info', m]),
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
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      calls.push({
        method,
        url: config.url,
        params: config.params,
        data: body,
        signal: config.signal,
        token: config.headers.get('Authorization'),
      })
      const plan = queues.get(key)?.shift()
      let data
      if (plan) {
        plan.config = config
        data = await awaitWithAbort(plan.promise, config.signal, config)
      } else if (method === 'GET' && config.url === '/learning/profile') {
        data = ok(sampleProfile())
      } else if (method === 'GET' && config.url === '/memory/status') {
        data = ok({ enabled: true, available: true, reason: null, maxLength: 200, maxPerUser: 500, governanceEnabled: false })
      } else if (method === 'GET' && config.url === '/memory') {
        data = ok({ available: true, page: 1, size: 10, total: 0, list: [] })
      } else {
        data = ok({})
      }
      return { config, status: 200, statusText: 'OK', headers: new AxiosHeaders(), data }
    }

    return state
  }

  // ── Scenario 1: L2 unavailable never calls GET /api/memory and shows 0 ElMessage.error ──
  await test('1. memory/status available=false skips GET /api/memory, renders gentle notice, and emits 0 ElMessage.error', async () => {
    const t = fixture('A')
    const statusGate = t.hold('GET', '/memory/status')
    try {
      const m = t.mount(MemoryProfilePanel, { mode: 'page', active: true })
      await turn()
      // Default tab is L3; switching to L2 triggers /memory/status
      m.vm.switchTab('memory')
      await turn()
      statusGate.resolve(ok({
        enabled: false,
        available: false,
        reason: 'disabled',
        maxLength: 200,
        maxPerUser: 500,
        governanceEnabled: false,
      }))
      await turn()

      const memoryGetCalls = t.calls.filter(c => c.method === 'GET' && c.url === '/memory')
      assert.equal(memoryGetCalls.length, 0, 'must NOT call GET /api/memory when status.available === false')
      assert.equal(t.messages.filter(([kind]) => kind === 'error').length, 0, 'must emit 0 ElMessage.error')
      const text = textOf(m.host)
      assert.ok(text.includes('memory.unavailableTitle'), 'should render warm unavailable card title')
      assert.ok(text.includes('memory.unavailableDisabled'), 'should explain disabled reason')
    } finally {
      await t.end()
    }
  })

  // ── Scenario 2: L3 profile rendering, book filter, ask-in-chat emit / router.push, and aikb-preview-portal ──
  await test('2. L3 profile renders metrics/books/weak chapters, routes or emits ask-in-chat, and invokes aikb-preview-portal', async () => {
    const t = fixture('A')
    const askEvents = []
    const closeEvents = []
    try {
      // Page mode
      const pagePanel = t.mount(MemoryProfilePanel, { mode: 'page', active: true })
      await turn()
      const pageText = textOf(pagePanel.host)
      assert.ok(pageText.includes('分布式系统原理'))
      assert.ok(pageText.includes('Raft 领导者选举'))
      assert.ok(pageText.includes('50%'))

      // Filter by book 20 -> only B+ 树页分裂 remains
      pagePanel.vm.toggleBookFilter(20)
      await turn()
      const filteredText = textOf(pagePanel.host)
      assert.ok(!filteredText.includes('Raft 领导者选举'))
      assert.ok(filteredText.includes('B+ 树页分裂'))
      pagePanel.vm.toggleBookFilter(20)
      await turn()

      // Page mode ask button pushes to /chat with knowledgeId & q
      const weak1 = pagePanel.vm.profile.weakChapters[0]
      pagePanel.vm.onAskWeakChapter(weak1)
      await turn()
      assert.equal(t.routes.length, 1)
      assert.equal(t.routes[0].path, '/chat')
      assert.equal(t.routes[0].query.knowledgeId, '10')
      assert.ok(t.routes[0].query.q.includes('分布式系统原理'))

      // View source invokes aikb-preview-portal with fileId/knowledgeId/nodeId
      pagePanel.vm.onOpenWeakSource(weak1)
      assert.equal(t.portalCalls.length, 1)
      assert.equal(t.portalCalls[0].fileId, 501)
      assert.equal(t.portalCalls[0].knowledgeId, 10)
      assert.equal(t.portalCalls[0].nodeId, 88)

      // Drawer mode: inactive does not fetch until active=true; ask emits ask-in-chat + request-close
      const callsBeforeDrawer = t.calls.length
      const drawerPanel = t.mount(
        MemoryProfilePanel,
        { mode: 'drawer', active: false },
        {
          'onAsk-in-chat': payload => askEvents.push(payload),
          'onRequest-close': () => closeEvents.push(true),
        },
      )
      await turn()
      assert.equal(t.calls.length, callsBeforeDrawer, 'inactive drawer must not fetch on mount')

      drawerPanel.props.active = true
      await turn()
      assert.ok(t.calls.some((c, i) => i >= callsBeforeDrawer && c.url === '/learning/profile'), 'activating drawer must load profile')
      drawerPanel.vm.onAskWeakChapter(weak1)
      assert.equal(askEvents.length, 1)
      assert.equal(askEvents[0].knowledgeId, 10)
      assert.ok(askEvents[0].q.includes('Raft 领导者选举'))
      assert.equal(closeEvents.length, 1)

      // Also verify MemoryProfileDrawer & MemoryProfile view mount cleanly
      const drawerWrap = t.mount(MemoryProfileDrawer, { visible: false })
      const pageWrap = t.mount(MemoryProfile)
      await turn()
      assert.ok(drawerWrap.vm)
      assert.ok(pageWrap.vm)
    } finally {
      await t.end()
    }
  })

  // ── Scenario 3: L2 create (validation + double-click lock), inline edit (row lock + unchanged skip), delete (dedup + AB parallel + cancel unlock) ──
  await test('3. L2 create, inline edit, and delete concurrency locks & validation', async () => {
    const t = fixture('A')
    const memA = { id: 'mem-a', content: '偏好 Java 示例', state: 'READY', createdAt: '2026-12-24T08:00:00', expiresAt: null }
    const memB = { id: 'mem-b', content: '准备分布式面试', state: 'PENDING', createdAt: '2026-12-24T08:05:00', expiresAt: null }
    const listGate = t.hold('GET', '/memory')
    const postGate = t.hold('POST', '/memory')
    const putAGate = t.hold('PUT', '/memory/mem-a')
    const delAGate = t.hold('DELETE', '/memory/mem-a')
    const delBGate = t.hold('DELETE', '/memory/mem-b')
    try {
      const m = t.mount(MemoryProfilePanel, { mode: 'page', active: true })
      await turn()
      m.vm.switchTab('memory')
      await turn()
      listGate.resolve(ok({ available: true, page: 1, size: 10, total: 2, list: [memA, memB] }))
      await turn()

      // Validation: empty and over maxLength blocked
      m.vm.createDraft = '   '
      await m.vm.submitCreate()
      assert.equal(t.calls.filter(c => c.method === 'POST' && c.url === '/memory').length, 0)
      m.vm.createDraft = 'x'.repeat(201)
      await m.vm.submitCreate()
      assert.equal(t.calls.filter(c => c.method === 'POST' && c.url === '/memory').length, 0)

      // Double click create sends only one POST
      m.vm.createOpen = true
      m.vm.createDraft = '  新增长期记忆 C  '
      const c1 = m.vm.submitCreate()
      const c2 = m.vm.submitCreate()
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'POST' && c.url === '/memory').length, 1)
      postGate.resolve(ok({ id: 'mem-c', content: '新增长期记忆 C', state: 'PENDING', createdAt: '2026-12-24T08:10:00' }))
      await Promise.all([c1, c2])
      await turn()
      assert.equal(m.vm.memories[0].id, 'mem-c')
      assert.equal(m.vm.createDraft, '')
      assert.equal(m.vm.creating, false)

      // Inline edit: unchanged content skips PUT
      m.vm.startEdit(memA)
      m.vm.editDraft = '  偏好 Java 示例  '
      await m.vm.onEditSave(memA)
      assert.equal(t.calls.filter(c => c.method === 'PUT').length, 0)
      assert.equal(m.vm.editingId, null)

      // Inline edit with change: row lock blocks duplicate PUT on mem-a
      m.vm.startEdit(memA)
      m.vm.editDraft = '偏好 Java 21 示例'
      const e1 = m.vm.onEditSave(memA)
      const e2 = m.vm.onEditSave(memA)
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'PUT' && c.url === '/memory/mem-a').length, 1)
      putAGate.resolve(ok({ ...memA, content: '偏好 Java 21 示例', state: 'PENDING' }))
      await Promise.all([e1, e2])
      await turn()
      assert.equal(m.vm.memories.find(x => x.id === 'mem-a').content, '偏好 Java 21 示例')
      assert.equal(m.vm.savingIds.has('mem-a'), false)

      // Delete same ID deduplication + cancel unlocks for retry + AB parallel delete
      const dA1 = m.vm.onDelete(memA)
      const dA2 = m.vm.onDelete(memA) // deduplicated while confirm open
      await turn()
      assert.equal(t.dialogs.length, 1, 'duplicate delete on same ID must not open a second confirm')
      t.dialogs[0].reject('cancel')
      await Promise.all([dA1, dA2])
      await turn()
      assert.equal(m.vm.deletingIds.has('mem-a'), false, 'cancel must unlock row for retry')
      assert.equal(t.calls.filter(c => c.method === 'DELETE').length, 0)

      // Parallel delete on A and B
      const pDelA = m.vm.onDelete(memA)
      const pDelB = m.vm.onDelete(memB)
      await turn()
      assert.equal(t.dialogs.length, 3, 'different IDs A and B can enter delete confirm independently')
      t.dialogs[1].resolve('confirm')
      t.dialogs[2].resolve('confirm')
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'DELETE' && c.url === '/memory/mem-a').length, 1)
      assert.equal(t.calls.filter(c => c.method === 'DELETE' && c.url === '/memory/mem-b').length, 1)
      delAGate.resolve(ok({ ...memA, state: 'DELETED' }))
      delBGate.resolve(ok({ ...memB, state: 'DELETED' }))
      await Promise.all([pDelA, pDelB])
      await turn()
      assert.ok(!m.vm.memories.some(x => x.id === 'mem-a' || x.id === 'mem-b'))
      assert.equal(m.vm.deletingIds.size, 0)
    } finally {
      await t.end()
    }
  })

  // ── Scenario 4: Rapid search / refresh out-of-order elimination ──
  await test('4. rapid search/refresh aborts old GET /api/memory, ignores stale late resolve, and keeps loading until latest finishes', async () => {
    const t = fixture('A')
    const listInit = t.hold('GET', '/memory')
    const listOld = t.hold('GET', '/memory')
    const listNew = t.hold('GET', '/memory')
    try {
      const m = t.mount(MemoryProfilePanel, { mode: 'page', active: true })
      await turn()
      m.vm.switchTab('memory')
      await turn()
      listInit.resolve(ok({ available: true, page: 1, size: 10, total: 1, list: [{ id: 'init', content: 'init', state: 'READY' }] }))
      await turn()

      m.vm.searchQuery = 'old-q'
      m.vm.onSearchImmediate()
      await turn()
      assert.equal(m.vm.memoryLoading, true)

      m.vm.searchQuery = 'new-q'
      m.vm.onSearchImmediate()
      await turn()
      assert.equal(listOld.config.signal.aborted, true, 'newer search must abort older GET /api/memory')
      assert.equal(listNew.config.signal.aborted, false)

      // Resolving old request must neither overwrite memories nor clear memoryLoading
      listOld.resolve(ok({ available: true, page: 1, size: 10, total: 1, list: [{ id: 'old', content: 'OLD', state: 'READY' }] }))
      await turn()
      assert.equal(m.vm.memoryLoading, true, 'stale resolve must not prematurely turn off loading')
      assert.equal(m.vm.memories[0].id, 'init')

      listNew.resolve(ok({ available: true, page: 1, size: 10, total: 1, list: [{ id: 'new', content: 'NEW', state: 'READY' }] }))
      await turn()
      assert.equal(m.vm.memoryLoading, false)
      assert.equal(m.vm.memories.length, 1)
      assert.equal(m.vm.memories[0].id, 'new')
    } finally {
      await t.end()
    }
  })

  // ── Scenario 5: Cross-account & same-token onAuthChange cleanup + confirm guard ──
  await test('5. cross-account and same-token onAuthChange abort GETs, clear drafts/filters, close only owned open confirms, and block late DELETE', async () => {
    const t = fixture('A')
    const memA = { id: 'mem-a', content: 'A secret memory', state: 'READY' }
    const listA = t.hold('GET', '/memory')
    const listRefreshA = t.hold('GET', '/memory')
    const createA = t.hold('POST', '/memory')
    try {
      const m = t.mount(MemoryProfilePanel, { mode: 'page', active: true })
      await turn()
      m.vm.switchTab('memory')
      await turn()
      listA.resolve(ok({ available: true, page: 1, size: 10, total: 1, list: [memA] }))
      await turn()

      // Seed dirty drafts, filters, search debounce timer, in-flight GET, in-flight POST, and open confirm
      m.vm.selectedBookId = 10
      m.vm.searchQuery = 'dirty'
      m.vm.onSearchInput() // schedules 300ms debounce timer
      m.vm.createOpen = true
      m.vm.createDraft = 'A unsaved draft'
      const pendingCreate = m.vm.submitCreate()
      m.vm.loadMemoryListOnly()
      const pendingDelete = m.vm.onDelete(memA)
      await turn()

      assert.equal(t.dialogs.length, 1)
      assert.equal(t.closedBoxes, 0)

      // Cross-account switch A -> B
      auth.setToken('B')
      await turn()
      assert.equal(listRefreshA.config.signal.aborted, true, 'in-flight GET must be aborted on auth change')
      assert.equal(t.closedBoxes, 1, 'open confirm must be closed on auth change')
      assert.equal(m.vm.selectedBookId, null)
      assert.equal(m.vm.searchQuery, '')
      assert.equal(m.vm.createDraft, '')
      assert.equal(m.vm.createOpen, false)
      assert.equal(m.vm.creating, false)
      assert.equal(m.vm.deletingIds.size, 0)

      // Late confirm resolve & late POST resolve from A must NOT send DELETE or overwrite B
      m.vm.createDraft = 'B fresh draft'
      t.dialogs[0].resolve('confirm')
      createA.resolve(ok({ id: 'late-a', content: 'A late', state: 'READY' }))
      await Promise.all([pendingCreate, pendingDelete])
      await turn()
      assert.equal(t.calls.filter(c => c.method === 'DELETE').length, 0, 'late confirm resolve after auth change must NOT send DELETE')
      assert.equal(m.vm.createDraft, 'B fresh draft', 'late POST settle from A must not clear B draft')

      // Same-token re-login (clearToken + setToken('B')) WITHOUT open confirm must NOT call ElMessageBox.close again
      const boxesBeforeSameToken = t.closedBoxes
      m.vm.searchQuery = 'same-token-stale'
      const statusHold = t.hold('GET', '/memory/status')
      m.vm.loadMemorySection()
      await turn()
      auth.clearToken()
      auth.setToken('B')
      await turn()
      assert.equal(statusHold.config.signal.aborted, true, 'same-token re-login must still abort stale requests via generation bump')
      assert.equal(t.closedBoxes, boxesBeforeSameToken, 'when openConfirms.size === 0, must NOT call ElMessageBox.close')
      assert.equal(m.vm.searchQuery, '')
    } finally {
      await t.end()
    }
  })

  // ── Scenario 6: Unmount cleanup (no toast, no route push, no ghost requests, closes only owned open confirm) ──
  await test('6. unmount clears timers, aborts requests, closes owned open confirms, and prevents ghost requests/toasts/routes', async () => {
    const t = fixture('A')
    const memA = { id: 'mem-a', content: 'Unmounting memory A', state: 'READY' }
    const memB = { id: 'mem-b', content: 'Unmounting memory B', state: 'READY' }
    const listGate = t.hold('GET', '/memory')
    const editGate = t.hold('PUT', '/memory/mem-a')
    try {
      const m = t.mount(MemoryProfilePanel, { mode: 'page', active: true })
      await turn()
      m.vm.switchTab('memory')
      await turn()
      listGate.resolve(ok({ available: true, page: 1, size: 10, total: 2, list: [memA, memB] }))
      await turn()

      // Hold a fresh profile GET, start debounce timer, start in-flight PUT on memA, and open confirm on memB
      const profGate = t.hold('GET', '/learning/profile')
      m.vm.searchQuery = 'debounce-before-unmount'
      m.vm.onSearchInput()
      m.vm.loadProfile()
      m.vm.startEdit(memA)
      m.vm.editDraft = 'Edited before unmount'
      const pendingEdit = m.vm.onEditSave(memA)
      const pendingDel = m.vm.onDelete(memB)
      await turn()

      const callsAtUnmount = t.calls.length
      const msgsAtUnmount = t.messages.length
      const routesAtUnmount = t.routes.length

      m.unmount()
      await turn()
      assert.equal(profGate.config.signal.aborted, true, 'unmount must abort in-flight profile GET')
      assert.equal(t.closedBoxes, 1, 'unmount must close owned open confirm')

      // Resolve late confirm & late PUT after unmount
      t.dialogs[0].resolve('confirm')
      editGate.resolve(ok({ ...memA, content: 'Edited before unmount' }))
      await Promise.all([pendingEdit, pendingDel])
      // Wait past 300ms search debounce window to prove timer was cleared on unmount
      await new Promise(r => setTimeout(r, 340))
      await turn()

      assert.equal(t.calls.length, callsAtUnmount, 'unmount must emit zero ghost requests (neither late DELETE nor debounced GET)')
      assert.equal(t.messages.length, msgsAtUnmount, 'unmount must emit zero Toasts')
      assert.equal(t.routes.length, routesAtUnmount, 'unmount must trigger zero route pushes')
    } finally {
      await t.end()
    }
  })

  // ── Scenario 7: Drawer deactivation resets loading flags & search interrupting refresh resets memoryStatusLoading ──
  await test('7. drawer deactivation resets *Loading flags for clean reopen, and search interrupting refresh resets memoryStatusLoading', async () => {
    const t = fixture('A')
    try {
      const profGate1 = t.hold('GET', '/learning/profile')
      const m = t.mount(MemoryProfilePanel, { mode: 'drawer', active: true })
      await turn()
      assert.equal(m.vm.profileLoading, true)

      // Deactivate drawer mid-request -> aborts profile GET and resets profileLoading
      m.props.active = false
      await turn()
      assert.equal(profGate1.config.signal.aborted, true)
      assert.equal(m.vm.profileLoading, false, 'deactivating drawer must reset profileLoading')

      // Reopen drawer -> profile loads cleanly; then switch to L2 while status is pending and deactivate drawer
      m.props.active = true
      await turn()
      assert.ok(m.vm.profile, 'reopening drawer must load profile cleanly')
      assert.equal(m.vm.profileLoading, false)

      const statusGate1 = t.hold('GET', '/memory/status')
      m.vm.switchTab('memory')
      await turn()
      assert.equal(m.vm.memoryStatusLoading, true)

      m.props.active = false
      await turn()
      assert.equal(statusGate1.config.signal.aborted, true)
      assert.equal(m.vm.memoryStatusLoading, false, 'deactivating drawer must reset memoryStatusLoading')
      assert.equal(m.vm.memoryLoading, false)

      // Reopen drawer on memory tab -> loads status and list cleanly
      m.props.active = true
      await turn()
      assert.equal(m.vm.memoryStatus?.available, true)
      assert.equal(m.vm.memoryStatusLoading, false)
      assert.equal(m.vm.memoryLoading, false)

      // Trigger refresh (loadMemorySection -> memoryStatusLoading=true), interrupt with search (loadMemoryListOnly)
      const statusGate2 = t.hold('GET', '/memory/status')
      const searchGate = t.hold('GET', '/memory')
      m.vm.refreshCurrentTab()
      await turn()
      assert.equal(m.vm.memoryStatusLoading, true)

      m.vm.searchQuery = 'interrupt'
      m.vm.onSearchImmediate()
      await turn()
      assert.equal(statusGate2.config.signal.aborted, true)
      assert.equal(m.vm.memoryStatusLoading, false, 'loadMemoryListOnly interrupting loadMemorySection must reset memoryStatusLoading immediately')
      assert.equal(m.vm.memoryLoading, true)

      searchGate.resolve(ok({ available: true, page: 1, size: 10, total: 1, list: [{ id: 'hit-1', content: 'hit', state: 'READY' }] }))
      await turn()
      assert.equal(m.vm.memoryStatusLoading, false)
      assert.equal(m.vm.memoryLoading, false)
      assert.equal(m.vm.memories[0].id, 'hit-1')

      const refreshBtn = collectNodes(m.host).find(n => n.type === 'button' && String(n.props?.class || '').includes('mp-refresh-btn'))
      assert.ok(refreshBtn, 'refresh button should exist')
      assert.equal(Boolean(refreshBtn.props.disabled), false, 'refresh button must not remain disabled')
    } finally {
      await t.end()
    }
  })
} finally {
  await rm(out, { recursive: true, force: true })
  delete globalThis.localStorage
}

console.log(JSON.stringify({ total: passed + failed, passed, failed }))
if (failed > 0) process.exitCode = 1
