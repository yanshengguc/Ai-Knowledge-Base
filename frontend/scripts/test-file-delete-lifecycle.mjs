// Actual FileListPanel SFC (script + template), real auth, request, knowledge API, user store, and Pinia.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, ref, nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { AxiosHeaders } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.FILE_DELETE_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/file-delete-lifecycle'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  knowledge: 'src/api/modules/knowledge.ts',
  userApi: 'src/api/modules/user.ts',
  user: 'src/stores/user.ts',
  retry: 'src/views/knowledge/components/useFileIndexRetry.ts',
  FileListPanel: 'src/views/knowledge/components/FileListPanel.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '@/api/modules/knowledge': 'knowledge',
  '@/api/modules/user': 'userApi',
  '@/stores/user': 'user',
  './useFileIndexRetry': 'retry',
}

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: `actual-file-delete-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-file-delete-${name}`,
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
    if (dependency === '@/router') return 'const router={push:()=>Promise.resolve()}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:(key,params)=>params?.name?`${key}:${params.name}`:key})'
    if (dependency === '@element-plus/icons-vue') return 'const Delete=null,List=null,View=null'
    if (dependency === '@/components/Tip.vue') return 'const Tip={props:["content"],setup(_,{slots}){return()=>slots.default?.()}}'
    if (dependency === './FilePreview.vue' || dependency === './OutlinePanel.vue') return `const ${line.match(/^import\s+(\w+)/)[1]}={render:()=>null}`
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
globalThis.window = new EventTarget()

const deferred = () => {
  let resolve, reject
  const promise = new Promise((a, b) => { resolve = a; reject = b })
  return { promise, resolve, reject }
}
const ok = data => ({ code: 200, message: 'success', data })
async function turn() {
  for (let i = 0; i < 30; i++) await Promise.resolve()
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

const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })

function findDeleteButtons(node, found = []) {
  if (!node) return found
  if (node.type === 'button' && String(node.props?.class || '').split(/\s+/).includes('delete-btn')) found.push(node)
  if (Array.isArray(node.children)) node.children.forEach(child => findDeleteButtons(child, found))
  return found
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
  const FileListPanel = (await import(urls.FileListPanel)).default

  const file101 = (overrides = {}) => ({ id: 101, knowledgeId: 1, fileName: 'alpha.md', fileType: 'text/markdown', status: 'SUCCESS', ...overrides })
  const file102 = (overrides = {}) => ({ id: 102, knowledgeId: 1, fileName: 'beta.md', fileType: 'text/markdown', status: 'SUCCESS', ...overrides })

  function fixture(initialFiles = [file101(), file102()]) {
    globalThis.localStorage = memory()
    auth.setToken('A')
    setActivePinia(createPinia())
    const user = useUserStore()
    const state = {
      calls: [],
      messages: [],
      confirms: [],
      closedBoxes: 0,
      events: [],
      held: [],
      plans: new Map(),
      files: ref(initialFiles),
      knowledgeId: ref(1),
      loadError: ref(false),
      root: { type: 'root', children: [], props: {} },
      unmounted: false,
    }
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
      const key = `${config.method} ${config.url}`
      state.calls.push({ key, config })
      const plan = state.plans.get(key)?.shift()
      const wire = plan ? await plan.promise : ok(null)
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    state.hold = key => {
      const plan = deferred()
      state.held.push(plan)
      const queue = state.plans.get(key) || []
      queue.push(plan)
      state.plans.set(key, queue)
      return plan
    }
    state.app = renderer.createApp(defineComponent({
      setup: () => () => h(FileListPanel, {
        files: state.files.value,
        knowledgeId: state.knowledgeId.value,
        loadError: state.loadError.value,
        onDeleted: id => state.events.push(['deleted', id]),
        onRetry: () => state.events.push(['retry']),
        onChanged: () => state.events.push(['changed']),
      }),
    }))
    for (const [name, ui] of Object.entries({ 'el-empty': SlotUI, 'el-button': ButtonUI, 'el-tag': SlotUI })) {
      state.app.component(name, ui)
    }
    state.app.mount(state.root)
    state.deleteButtons = () => findDeleteButtons(state.root)
    state.buttonFor = fileName => state.deleteButtons().find(btn => String(btn.props['aria-label'] || '').includes(fileName))
    state.panel = () => state.app._instance.subTree.component
    state.clickDelete = fileName => {
      const btn = state.buttonFor(fileName)
      assert.ok(btn, `delete button for ${fileName} must exist`)
      return settled(Promise.resolve(btn.props.onClick()))
    }
    state.unmount = () => {
      if (!state.unmounted) {
        state.app.unmount()
        state.unmounted = true
      }
    }
    state.end = async () => {
      state.unmount()
      state.held.forEach(plan => plan.resolve(ok(null)))
      state.confirms.forEach(c => c.resolve())
      await turn()
      user.$dispose()
      delete globalThis.ElMessage
      delete globalThis.ElMessageBox
    }
    return state
  }

  await test('1. cancel/reject ElMessageBox.confirm settles cleanly, sends zero DELETE, and releases file for retry', async () => {
    const t = fixture([file101()])
    try {
      const first = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 1)
      t.confirms[0].reject(new Error('cancel'))
      const res = await first
      await turn()
      assert.equal(res.ok, true, 'cancelled onDeleteFile must settle without throwing')
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.events, [])

      const second = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 2, 'file ID must be released for subsequent retry')
      t.confirms[1].resolve()
      await second
      await turn()
      assert.deepEqual(t.calls.map(c => c.key), ['delete /file/101'])
      assert.deepEqual(t.events, [['deleted', 101]])
    } finally { await t.end() }
  })

  await test('2. duplicate click while confirmation is open does not open second dialog; distinct file IDs run concurrently', async () => {
    const t = fixture([file101(), file102()])
    try {
      const p1 = t.clickDelete('alpha.md')
      const p1Dup = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 1, 'duplicate click on same file while confirming must not open second dialog')
      await turn()
      assert.equal(t.buttonFor('alpha.md').props.disabled, true)

      const p2 = t.clickDelete('beta.md')
      assert.equal(t.confirms.length, 2, 'distinct file ID must be allowed to confirm concurrently')
      t.confirms[1].resolve()
      await p2
      await turn()
      assert.deepEqual(t.calls.map(c => c.key), ['delete /file/102'])
      assert.deepEqual(t.events, [['deleted', 102]])

      t.confirms[0].resolve()
      await Promise.all([p1, p1Dup])
      await turn()
      assert.deepEqual(t.calls.map(c => c.key), ['delete /file/102', 'delete /file/101'])
      assert.deepEqual(t.events, [['deleted', 102], ['deleted', 101]])
    } finally { await t.end() }
  })

  await test('3. duplicate click while DELETE /file/101 is in-flight is blocked and button is disabled; file 102 runs concurrently', async () => {
    const t = fixture([file101(), file102()])
    const held101 = t.hold('delete /file/101')
    try {
      const p1 = t.clickDelete('alpha.md')
      t.confirms[0].resolve()
      await turn()
      assert.equal(t.calls.filter(c => c.key === 'delete /file/101').length, 1)
      assert.equal(t.buttonFor('alpha.md').props.disabled, true, 'template delete button must be disabled while DELETE is in-flight')

      const p1Dup = t.clickDelete('alpha.md')
      await turn()
      assert.equal(t.confirms.length, 1)
      assert.equal(t.calls.filter(c => c.key === 'delete /file/101').length, 1)

      const p2 = t.clickDelete('beta.md')
      assert.equal(t.confirms.length, 2)
      t.confirms[1].resolve()
      await p2
      await turn()
      assert.deepEqual(t.calls.map(c => c.key), ['delete /file/101', 'delete /file/102'])

      held101.resolve(ok(null))
      await Promise.all([p1, p1Dup])
      await turn()
      assert.deepEqual(t.events, [['deleted', 102], ['deleted', 101]])
      assert.equal(t.buttonFor('alpha.md').props.disabled, false)
    } finally { await t.end() }
  })

  await test('4. failed DELETE /file/101 (503) shows error, does not emit deleted, and releases 101 for retry', async () => {
    const t = fixture([file101()])
    const fail101 = t.hold('delete /file/101')
    try {
      const first = t.clickDelete('alpha.md')
      t.confirms[0].resolve()
      await turn()
      fail101.resolve({ code: 503, message: 'SYNTHETIC_503', data: null })
      const res = await first
      await turn()
      assert.equal(res.ok, true)
      assert.deepEqual(t.messages, [['error', 'SYNTHETIC_503']])
      assert.deepEqual(t.events, [])
      assert.equal(t.buttonFor('alpha.md').props.disabled, false)

      const retry = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 2)
      t.confirms[1].resolve()
      await retry
      await turn()
      assert.deepEqual(t.calls.map(c => c.key), ['delete /file/101', 'delete /file/101'])
      assert.deepEqual(t.events, [['deleted', 101]])
      assert.deepEqual(t.messages, [['error', 'SYNTHETIC_503'], ['success', 'upload.deleteSuccess']])
    } finally { await t.end() }
  })

  await test('5. unmount while confirmation is open calls ElMessageBox.close() once and late confirm sends zero DELETE', async () => {
    const t = fixture([file101()])
    try {
      const op = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 1)
      assert.equal(t.closedBoxes, 0)
      t.unmount()
      await turn()
      assert.equal(t.closedBoxes, 1)
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })

  await test('6. knowledgeId prop change while confirmation is open calls ElMessageBox.close() once and late confirm sends zero DELETE', async () => {
    const t = fixture([file101()])
    try {
      const op = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 1)
      t.knowledgeId.value = 2
      await turn()
      assert.equal(t.closedBoxes, 1)
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })

  for (const kind of ['setToken', 'clearToken', 'storage']) {
    await test(`7. auth change (${kind}) while confirmation is open calls ElMessageBox.close() once and late confirm sends zero DELETE`, async () => {
      const t = fixture([file101()])
      try {
        const op = t.clickDelete('alpha.md')
        assert.equal(t.confirms.length, 1)
        if (kind === 'setToken') auth.setToken('B')
        else if (kind === 'clearToken') auth.clearToken()
        else {
          localStorage.setItem('akb_token', 'C')
          const ev = new Event('storage')
          Object.assign(ev, { key: 'akb_token', storageArea: localStorage, newValue: 'C' })
          window.dispatchEvent(ev)
        }
        await turn()
        assert.equal(t.closedBoxes, 1)
        t.confirms[0].resolve()
        await op
        await turn()
        assert.equal(t.calls.length, 0)
        assert.deepEqual(t.events, [])
        assert.deepEqual(t.messages, [])
      } finally { await t.end() }
    })
  }

  await test('8. already-settled confirmation (cancelled or completed) does NOT call ElMessageBox.close() on unmount or auth change', async () => {
    const t1 = fixture([file101()])
    try {
      const cancelled = t1.clickDelete('alpha.md')
      t1.confirms[0].reject(new Error('cancel'))
      await cancelled
      await turn()
      auth.setToken('B')
      t1.unmount()
      await turn()
      assert.equal(t1.closedBoxes, 0, 'cancelled confirmation must not call close() later')
    } finally { await t1.end() }

    const t2 = fixture([file101()])
    try {
      const done = t2.clickDelete('alpha.md')
      t2.confirms[0].resolve()
      await done
      await turn()
      auth.clearToken()
      t2.unmount()
      await turn()
      assert.equal(t2.closedBoxes, 0, 'completed delete must not call close() later')
    } finally { await t2.end() }
  })

  await test('9. external props.files update removing file 101 while confirmation is open blocks DELETE /file/101', async () => {
    const t = fixture([file101(), file102()])
    try {
      const op = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 1)
      t.files.value = [file102()]
      await turn()
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })

  await test('10. external props.files update changing file 101 status to PROCESSING while confirmation is open blocks DELETE /file/101', async () => {
    const t = fixture([file101()])
    try {
      const op = t.clickDelete('alpha.md')
      assert.equal(t.confirms.length, 1)
      t.files.value = [file101({ status: 'PROCESSING' })]
      await turn()
      t.confirms[0].resolve()
      await op
      await turn()
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })

  for (const kind of ['unmount', 'knowledgeId', 'setToken']) {
    await test(`11. in-flight DELETE /file/101 followed by ${kind}: late success gives zero toast, zero emit, and zero close()`, async () => {
      const t = fixture([file101()])
      const held = t.hold('delete /file/101')
      try {
        const op = t.clickDelete('alpha.md')
        t.confirms[0].resolve()
        await turn()
        assert.equal(t.calls.length, 1)
        if (kind === 'unmount') t.unmount()
        else if (kind === 'knowledgeId') t.knowledgeId.value = 2
        else auth.setToken('B')
        await turn()
        assert.equal(t.closedBoxes, 0)
        held.resolve(ok(null))
        await op
        await turn()
        assert.deepEqual(t.messages, [])
        assert.deepEqual(t.events, [])
        assert.equal(t.closedBoxes, 0)
      } finally { await t.end() }
    })
  }

  await test('12. empty token blocks onDeleteFile from opening confirmation or sending DELETE', async () => {
    const t = fixture([file101()])
    try {
      auth.clearToken()
      await turn()
      const op = t.clickDelete('alpha.md')
      await turn()
      assert.equal(t.confirms.length, 0)
      await op
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })
} finally {
  for (const filename of Object.values(entries)) await rm(filename, { force: true })
  delete globalThis.localStorage
  delete globalThis.window
}
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
