// Actual LearningRecordPractice SFC (script + template), real auth, request, learning API, user store, and Pinia.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, ref, nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { AxiosHeaders } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.LEARNING_RECORDS_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/learning-records-lifecycle'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  learning: 'src/api/learning.ts',
  attemptDraftKey: 'src/features/learning/attemptDraftKey.ts',
  userApi: 'src/api/modules/user.ts',
  user: 'src/stores/user.ts',
  LearningRecordPractice: 'src/features/learning/LearningRecordPractice.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '@/api/learning': 'learning',
  '@/features/learning/attemptDraftKey': 'attemptDraftKey',
  '@/api/modules/user': 'userApi',
  '@/stores/user': 'user',
}

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: `actual-learning-records-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-learning-records-${name}`,
      compilerOptions: { bindingMetadata: script.bindings },
    })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } })
    .outputText
    .replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios', 'pinia'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:p=>globalThis.__learningRecordsFixture?.routes.push(p)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:(key,params)=>params?.id!==undefined?`${key}:${params.id}`:key})'
    if (['./LearningAnswerAttempts.vue', './LearningCriteria.vue', './LearningFeedback.vue'].includes(dependency)) {
      return `const ${line.match(/^import\s+(\w+)/)[1]}={render:()=>null}`
    }
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}

const memory = () => {
  const map = new Map()
  return {
    getItem: k => map.get(k) ?? null,
    setItem: (k, v) => map.set(k, String(v)),
    removeItem: k => map.delete(k),
    clear: () => map.clear(),
  }
}
globalThis.localStorage = memory()
globalThis.sessionStorage = memory()
globalThis.window = new EventTarget()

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
const settled = promise => promise.then(value => ({ ok: true, value }), error => ({ ok: false, error }))

function detach(node) {
  if (node.parent) {
    const index = node.parent.children.indexOf(node)
    if (index >= 0) node.parent.children.splice(index, 1)
    node.parent = null
  }
}
const renderer = createRenderer({
  createElement: type => ({ type, children: [], props: {}, parent: null }),
  insert(node, parent, anchor) {
    detach(node)
    const index = anchor ? parent.children.indexOf(anchor) : -1
    parent.children.splice(index < 0 ? parent.children.length : index, 0, node)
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

const SlotUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('div', attrs, slots.default?.()) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })
const InputUI = defineComponent({
  inheritAttrs: false,
  props: ['modelValue'],
  emits: ['update:modelValue'],
  setup: (props, { attrs, emit }) => () => h('textarea', {
    ...attrs,
    value: props.modelValue,
    onInput: value => emit('update:modelValue', value),
  }),
})

function collectNodes(node, found = []) {
  if (!node) return found
  found.push(node)
  if (Array.isArray(node.children)) node.children.forEach(child => collectNodes(child, found))
  return found
}
function collectText(node) {
  if (!node) return ''
  if (node.type === '#text') return node.text || ''
  if (typeof node.text === 'string') return node.text
  return (node.children || []).map(collectText).join('')
}

let passed = 0, failed = 0
async function test(name, body) {
  try {
    await body()
    passed++
    console.log(`PASS ${name}`)
  } catch (error) {
    failed++
    console.error(`FAIL ${name}: ${error.stack}`)
  }
}

try {
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const { useUserStore } = await import(urls.user)
  const LearningRecordPractice = (await import(urls.LearningRecordPractice)).default

  const makeRecord = (id = 501, overrides = {}) => ({
    id,
    userId: 1,
    nodeId: 11,
    fileId: 101,
    title: `Chapter ${overrides.nodeId ?? 11}`,
    question: `Question ${id}`,
    answer: null,
    referenceRevealed: false,
    answeredAfterReveal: null,
    referenceAnswer: null,
    sources: [{ fileId: overrides.fileId ?? 101, chunkId: 1000 + id, chunkIndex: 0, content: 'Source chunk', hash: 'h1' }],
    sourceState: 'current',
    createdAt: '2026-11-22T08:00:00',
    answeredAt: null,
    ...overrides,
  })

  async function fixture(options = {}) {
    globalThis.localStorage = memory()
    globalThis.sessionStorage = memory()
    auth.setToken(options.token ?? 'A')
    setActivePinia(createPinia())
    const user = useUserStore()
    const state = {
      calls: [],
      messages: [],
      routes: [],
      confirms: [],
      closedBoxes: 0,
      held: [],
      plans: new Map(),
      records: new Map(options.records ?? [[501, makeRecord(501)]]),
      nodeId: ref(options.nodeId ?? 11),
      fileId: ref(options.fileId ?? 101),
      hasSources: ref(options.hasSources ?? true),
      root: { type: 'root', children: [], props: {} },
      unmounted: false,
    }
    globalThis.__learningRecordsFixture = state
    globalThis.ElMessage = {
      success: value => state.messages.push(['success', value]),
      warning: value => state.messages.push(['warning', value]),
      error: value => state.messages.push(['error', value]),
    }
    globalThis.ElMessageBox = {
      confirm: (...args) => {
        const d = deferred()
        state.confirms.push({ args, ...d })
        return d.promise
      },
      close: () => { state.closedBoxes += 1 },
    }
    request.defaults.adapter = async config => {
      const url = config.url
      const method = config.method.toLowerCase()
      const key = `${method} ${url}`
      state.calls.push({ key, method, url, config })
      const plan = state.plans.get(key)?.shift()
      if (plan) {
        plan.config = config
        const replacement = await plan.promise
        if (replacement !== 'default') {
          return { config, data: replacement, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
        }
      }
      let wire
      const recordMatch = url.match(/^\/learning\/records\/(\d+)$/)
      if (key === 'get /learning/records/status') {
        wire = ok({ enabled: true, available: true })
      } else if (key === 'get /learning/records') {
        const fileId = Number(config.params?.fileId)
        wire = ok([...state.records.values()].filter(r => r.fileId === fileId).sort((a, b) => b.id - a.id))
      } else if (key === 'post /learning/records') {
        const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
        const created = makeRecord(state.records.size ? Math.max(...state.records.keys()) + 1 : 501, {
          nodeId: body.nodeId,
          fileId: state.fileId.value,
        })
        state.records.set(created.id, created)
        wire = ok({ ...created })
      } else if (recordMatch && method === 'get') {
        const rec = state.records.get(Number(recordMatch[1]))
        wire = rec ? ok({ ...rec }) : { code: 404, message: 'Not found', data: null }
      } else if (recordMatch && method === 'delete') {
        state.records.delete(Number(recordMatch[1]))
        wire = ok(null)
      } else {
        throw new Error(`Uncontrolled API ${key}`)
      }
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    state.hold = key => {
      const p = deferred()
      const queue = state.plans.get(key) || []
      queue.push(p)
      state.plans.set(key, queue)
      state.held.push(p)
      return p
    }
    state.count = key => state.calls.filter(c => c.key === key).length
    state.deletes = () => state.calls.filter(c => c.method === 'delete' && /^\/learning\/records\/\d+$/.test(c.url))
    state.lists = () => state.calls.filter(c => c.method === 'get' && c.url === '/learning/records')
    state.app = renderer.createApp(defineComponent({
      setup: () => () => h(LearningRecordPractice, {
        nodeId: state.nodeId.value,
        fileId: state.fileId.value,
        hasSources: state.hasSources.value,
      }),
    }))
    for (const [name, ui] of Object.entries({
      'el-button': ButtonUI,
      'el-input': InputUI,
      'el-tag': SlotUI,
    })) {
      state.app.component(name, ui)
    }
    state.app.mount(state.root)
    await turn()
    state.component = () => state.app._instance.subTree.component
    state.setupState = () => state.component().setupState
    state.buttons = () => collectNodes(state.root).filter(n => n.type === 'button')
    state.findButton = text => state.buttons().find(b => collectText(b).includes(text))
    state.clickButton = text => {
      const btn = state.findButton(text)
      assert.ok(btn, `Expected button containing "${text}"`)
      return settled(Promise.resolve(btn.props.onClick?.()))
    }
    state.hasText = text => collectText(state.root).includes(text)
    state.hasHistoryPanel = () => collectNodes(state.root).some(n => String(n.props?.class || '').split(/\s+/).includes('record-history'))
    state.dispatchCrossTabClearRestore = (restoredToken = 'A') => {
      localStorage.clear()
      if (restoredToken !== null) localStorage.setItem('akb_token', restoredToken)
      const ev = new Event('storage')
      Object.assign(ev, { key: null, storageArea: localStorage, newValue: null })
      window.dispatchEvent(ev)
    }
    state.loadRecord501 = async () => {
      const btn = state.findButton('learning.recordsRecent')
      if (btn?.props['aria-expanded'] !== true) await state.clickButton('learning.recordsRecent')
      else await state.clickButton('learning.recordsRefresh')
      await turn()
      await state.clickButton('learning.recordsItem:501')
      await turn()
    }
    state.unmount = () => {
      if (!state.unmounted) {
        state.app.unmount()
        state.unmounted = true
      }
    }
    state.end = async () => {
      state.unmount()
      state.held.forEach(p => p.resolve('default'))
      state.confirms.forEach(c => c.reject(new Error('cleanup')))
      await turn()
      user.$dispose()
      delete globalThis.ElMessage
      delete globalThis.ElMessageBox
      delete globalThis.__learningRecordsFixture
    }
    return state
  }

  await test('1a. removeRecord closes owned ElMessageBox.confirm on chapter switch (nodeId change)', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const op = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      assert.equal(t.closedBoxes, 0)
      t.nodeId.value = 12
      await turn()
      assert.equal(t.closedBoxes, 1, 'chapter switch must close owned delete confirm')
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.deletes().length, 0)
    } finally { await t.end() }
  })

  await test('1b. removeRecord closes owned ElMessageBox.confirm on file switch (fileId change)', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const op = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      assert.equal(t.closedBoxes, 0)
      t.fileId.value = 102
      await turn()
      assert.equal(t.closedBoxes, 1, 'file switch must close owned delete confirm')
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.deletes().length, 0)
    } finally { await t.end() }
  })

  await test('1c. removeRecord closes owned ElMessageBox.confirm on cross-tab clear() + same-token restore', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const op = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      assert.equal(t.closedBoxes, 0)
      t.dispatchCrossTabClearRestore('A')
      await turn()
      assert.equal(t.closedBoxes, 1, 'cross-tab clear + same-token restore must close owned confirm once')
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.deletes().length, 0)
    } finally { await t.end() }
  })

  await test('1d. removeRecord closes owned ElMessageBox.confirm on account switch (setToken / clearToken)', async () => {
    for (const mode of ['setToken', 'clearToken']) {
      const t = await fixture()
      try {
        await t.loadRecord501()
        const op = t.clickButton('learning.recordsDelete')
        assert.equal(t.confirms.length, 1)
        if (mode === 'setToken') auth.setToken('B')
        else auth.clearToken()
        await turn()
        assert.equal(t.closedBoxes, 1, `${mode} must close owned confirm once`)
        t.confirms[0].resolve()
        await op
        await turn()
        assert.equal(t.deletes().length, 0)
      } finally { await t.end() }
    }
  })

  await test('1e. removeRecord closes owned ElMessageBox.confirm on unmount (onBeforeUnmount)', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const op = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      t.unmount()
      await turn()
      assert.equal(t.closedBoxes, 1, 'unmount must close owned delete confirm')
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.deletes().length, 0)
    } finally { await t.end() }
  })

  await test('1f. token mismatch in current() closes owned confirm and resets historyOpen', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      assert.equal(t.findButton('learning.recordsRecent').props['aria-expanded'], true)
      const deleteOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      const heldCreate = t.hold('post /learning/records')
      const createOp = t.clickButton('learning.recordsBegin')
      await turn()
      assert.ok(heldCreate.config, 'POST /learning/records must be in flight')
      localStorage.setItem('akb_token', 'B')
      heldCreate.resolve('default')
      await createOp
      await turn()
      assert.equal(t.closedBoxes, 1, 'token mismatch in current() must close owned delete confirm')
      assert.equal(t.findButton('learning.recordsRecent')?.props['aria-expanded'], undefined, 'available becomes false on token mismatch')
      assert.equal(t.hasHistoryPanel(), false, 'history panel must close on token mismatch in current()')
      assert.equal(t.setupState().historyOpen, false)
      assert.equal(t.setupState().recent.length, 0)
      t.confirms[0].resolve()
      await deleteOp
      await turn()
      assert.equal(t.deletes().length, 0)
    } finally { await t.end() }
  })

  await test('2. negative ownership guard: no open confirm (or after cancel/confirm) never calls ElMessageBox.close()', async () => {
    const t1 = await fixture()
    try {
      await t1.loadRecord501()
      t1.nodeId.value = 12
      await turn()
      t1.fileId.value = 102
      await turn()
      auth.setToken('B')
      await turn()
      t1.dispatchCrossTabClearRestore('B')
      await turn()
      t1.unmount()
      await turn()
      assert.equal(t1.closedBoxes, 0, 'must never call close() when no confirm was opened')
    } finally { await t1.end() }

    const t2 = await fixture()
    try {
      await t2.loadRecord501()
      const cancelled = t2.clickButton('learning.recordsDelete')
      t2.confirms[0].reject(new Error('cancel'))
      await cancelled
      await turn()
      t2.nodeId.value = 12
      await turn()
      t2.fileId.value = 102
      await turn()
      auth.setToken('B')
      await turn()
      t2.unmount()
      await turn()
      assert.equal(t2.closedBoxes, 0, 'cancelled confirm must not call close() later')
    } finally { await t2.end() }

    const t3 = await fixture()
    try {
      await t3.loadRecord501()
      const confirmed = t3.clickButton('learning.recordsDelete')
      t3.confirms[0].resolve()
      await confirmed
      await turn()
      assert.equal(t3.deletes().length, 1)
      t3.nodeId.value = 12
      await turn()
      auth.clearToken()
      await turn()
      t3.unmount()
      await turn()
      assert.equal(t3.closedBoxes, 0, 'completed confirm must not call close() later')
    } finally { await t3.end() }
  })

  await test('3. duplicate confirm lock: calling removeRecord() twice while pending opens only ONE confirm and at most ONE DELETE', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const p1 = t.clickButton('learning.recordsDelete')
      const p2 = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1, 'second click while confirm is pending must not open duplicate dialog')
      t.confirms[0].resolve()
      await Promise.all([p1, p2])
      await turn()
      assert.equal(t.deletes().length, 1)

      const rec502 = makeRecord(502)
      t.records.set(502, rec502)
      await t.clickButton('learning.recordsRefresh')
      await turn()
      await t.clickButton('learning.recordsItem:502')
      await turn()
      const cancelOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 2)
      t.confirms[1].reject(new Error('cancel'))
      await cancelOp
      await turn()
      const retryOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 3, 'cancel must release duplicate confirm lock')
      t.confirms[2].resolve()
      await retryOp
      await turn()
      assert.equal(t.deletes().length, 2)
    } finally { await t.end() }
  })

  await test('4a. stale confirm resolution guard after chapter switch even if same record.id is re-selected', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const staleOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      t.nodeId.value = 12
      await turn()
      t.nodeId.value = 11
      await turn()
      await t.loadRecord501()
      assert.equal(t.setupState().selected?.id, 501)
      t.confirms[0].resolve()
      await staleOp
      await turn()
      assert.equal(t.deletes().length, 0, 'stale confirm from prior chapter must not delete re-selected record with same ID')
      assert.equal(t.setupState().selected?.id, 501)
    } finally { await t.end() }
  })

  await test('4b. stale confirm resolution guard after cross-tab clear() + same-token restore even if same record.id is re-selected', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      const staleOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      t.dispatchCrossTabClearRestore('A')
      await turn()
      await t.loadRecord501()
      assert.equal(t.setupState().selected?.id, 501)
      t.confirms[0].resolve()
      await staleOp
      await turn()
      assert.equal(t.deletes().length, 0, 'stale confirm from prior auth generation must not delete re-selected record with same ID')
      assert.equal(t.setupState().selected?.id, 501)
    } finally { await t.end() }
  })

  await test('5. historyOpen resets to false and recent empties on nodeId, fileId, cross-tab clear, and account switch', async () => {
    for (const trigger of ['nodeId', 'fileId', 'crossTabClear', 'accountSwitch']) {
      const t = await fixture()
      try {
        await t.clickButton('learning.recordsRecent')
        await turn()
        assert.equal(t.findButton('learning.recordsRecent').props['aria-expanded'], true)
        assert.equal(t.hasHistoryPanel(), true)
        assert.ok(t.findButton('learning.recordsItem:501'))
        assert.equal(t.hasText('learning.recordsEmpty'), false)

        if (trigger === 'nodeId') t.nodeId.value = 12
        else if (trigger === 'fileId') t.fileId.value = 102
        else if (trigger === 'crossTabClear') t.dispatchCrossTabClearRestore('A')
        else auth.setToken('B')
        await turn()

        assert.equal(t.setupState().historyOpen, false, `${trigger} must reset historyOpen to false`)
        assert.equal(t.setupState().recent.length, 0, `${trigger} must clear recent`)
        assert.equal(t.findButton('learning.recordsRecent').props['aria-expanded'], false, `${trigger} must reset aria-expanded to false`)
        assert.equal(t.hasHistoryPanel(), false, `${trigger} must hide record-history container`)
        assert.equal(t.hasText('learning.recordsEmpty'), false, `${trigger} must not falsely render recordsEmpty`)
      } finally { await t.end() }
    }
  })

  await test('6. positive control: cancel preserves selected; confirmed delete clears selected, removes draft keys, skips list GET when historyOpen=false', async () => {
    const t = await fixture()
    try {
      await t.loadRecord501()
      await t.clickButton('learning.recordsRecent')
      await turn()
      assert.equal(t.findButton('learning.recordsRecent').props['aria-expanded'], false)
      sessionStorage.setItem('aikb.learning.draft.v1:1:501', 'first answer draft')
      sessionStorage.setItem('aikb.learning.reanswer.v1:1:501', JSON.stringify({ draft: 'retry draft', pending: null }))

      const cancelOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 1)
      t.confirms[0].reject(new Error('cancel'))
      await cancelOp
      await turn()
      assert.equal(t.deletes().length, 0)
      assert.equal(t.setupState().selected?.id, 501)
      assert.equal(sessionStorage.getItem('aikb.learning.draft.v1:1:501'), 'first answer draft')
      assert.ok(sessionStorage.getItem('aikb.learning.reanswer.v1:1:501'))

      const listsBefore = t.lists().length
      const confirmOp = t.clickButton('learning.recordsDelete')
      assert.equal(t.confirms.length, 2)
      t.confirms[1].resolve()
      await confirmOp
      await turn()
      assert.equal(t.deletes().length, 1)
      assert.equal(t.setupState().selected, null)
      assert.equal(sessionStorage.getItem('aikb.learning.draft.v1:1:501'), null)
      assert.equal(sessionStorage.getItem('aikb.learning.reanswer.v1:1:501'), null)
      assert.equal(t.lists().length, listsBefore, 'confirmed delete with history closed must not issue extra list GET')
    } finally { await t.end() }
  })
} finally {
  for (const filename of Object.values(entries)) await rm(filename, { force: true })
  delete globalThis.localStorage
  delete globalThis.sessionStorage
  delete globalThis.window
}
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
