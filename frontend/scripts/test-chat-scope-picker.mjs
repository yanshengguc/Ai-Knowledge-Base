// Exercises the actual ChatScopePicker.vue SFC (script + template), real Vue reactivity, auth.ts, and Axios knowledge API chain.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, ref, nextTick } from 'vue'
import { AxiosHeaders, CanceledError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.CHAT_SCOPE_PICKER_OUTPUT_DIR || path.join(root, 'node_modules/.cache/chat-scope-picker'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  knowledge: 'src/api/modules/knowledge.ts',
  picker: 'src/views/chat/components/ChatScopePicker.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '@/api/modules/knowledge': 'knowledge',
}

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: 'actual-chat-scope-picker' })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: 'actual-chat-scope-picker',
      compilerOptions: { bindingMetadata: script.bindings },
    })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
    .replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router = { push: (...args) => globalThis.__scopePickerFixture.routes.push(...args) }'
    if (dependency === 'vue-i18n') return 'const useI18n = () => ({ t: (key, params) => params ? `${key}:${JSON.stringify(params)}` : key })'
    throw new Error(`Uncontrolled import ${dependency}`)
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
const books = [
  { id: 10, title: '操作系统导论', category: 'CS' },
  { id: 20, title: 'Java 并发实战', category: 'Java' },
  { id: 30, title: '编译原理笔记', category: 'CS' },
]

async function turn() { for (let i = 0; i < 40; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const i = node.parent.children.indexOf(node); if (i >= 0) node.parent.children.splice(i, 1); node.parent = null } }
const renderer = createRenderer({
  createElement: type => ({ type, props: {}, children: [], parent: null }),
  insert(node, parent, anchor) { detach(node); const i = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(i < 0 ? parent.children.length : i, 0, node); node.parent = parent },
  remove: detach,
  setElementText: (node, text) => { node.text = text; node.children = [] },
  createText: text => ({ type: '#text', text, props: {}, children: [] }),
  setText: (node, text) => { node.text = text },
  createComment: () => ({ type: '#comment', props: {}, children: [] }),
  setComment: () => {},
  parentNode: node => node.parent,
  nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1],
  patchProp: (node, key, _old, value) => { node.props[key] = value },
})

function findAll(node, predicate, outList = []) {
  if (!node) return outList
  if (predicate(node)) outList.push(node)
  if (Array.isArray(node.children)) node.children.forEach(c => findAll(c, predicate, outList))
  return outList
}

let passed = 0
let failed = 0
async function test(name, body) {
  try { await body(); passed++; console.log(`PASS ${name}`) }
  catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) }
}

try {
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const ChatScopePicker = (await import(urls.picker)).default

  function fixture(initialScope = []) {
    globalThis.localStorage = memory()
    auth.setToken('A')
    const t = {
      calls: [],
      messages: [],
      routes: [],
      plans: new Map(),
      held: [],
      modelEvents: [],
      scope: ref([...initialScope]),
      host: { type: 'root', children: [] },
    }
    globalThis.__scopePickerFixture = t
    globalThis.ElMessage = {
      success: v => t.messages.push(['success', v]),
      warning: v => t.messages.push(['warning', v]),
      error: v => t.messages.push(['error', v]),
    }
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`
      assert.equal(key, 'get /knowledge', `Unexpected API ${key}`)
      t.calls.push({ key, config })
      const plan = t.plans.get(key)?.shift()
      let data
      if (plan) {
        plan.config = config
        data = await plan.promise
        if (config.signal?.aborted) throw new CanceledError('Synthetic canceled', config)
      } else {
        data = ok(books)
      }
      return { config, data, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    t.hold = (key = 'get /knowledge') => {
      const plan = deferred()
      const queue = t.plans.get(key) || []
      queue.push(plan)
      t.plans.set(key, queue)
      t.held.push(plan)
      return plan
    }
    const app = renderer.createApp(defineComponent({
      setup: () => () => h(ChatScopePicker, {
        modelValue: t.scope.value,
        'onUpdate:modelValue': val => {
          t.modelEvents.push(val)
          t.scope.value = val
        },
      }),
    }))
    app.mount(t.host)
    t.state = app._instance.subTree.component.setupState
    let alive = true
    t.unmount = () => { if (alive) { app.unmount(); alive = false } }
    t.end = async () => {
      t.unmount()
      t.held.forEach(p => p.resolve(ok([])))
      await turn()
      delete globalThis.ElMessage
      delete globalThis.__scopePickerFixture
    }
    return t
  }

  await test('lazy loads getKnowledgeList2 only on open and supports search, toggle, and clear', async () => {
    const t = fixture()
    try {
      assert.equal(t.calls.length, 0, 'must not fetch eagerly on mount')
      t.state.togglePanel()
      await turn()
      assert.equal(t.calls.length, 1, 'opening panel must lazy-load books once')
      assert.equal(t.state.knowledgeList.length, 3)

      // Search input uses :value + @input (no v-model) and filters books
      const inputEl = findAll(t.host, n => n.type === 'input')[0]
      assert.ok(inputEl, 'search input must render when open')
      inputEl.props.onInput({ target: { value: 'Java' } })
      await turn()
      assert.deepEqual(t.state.filteredBooks.map(b => b.id), [20])

      inputEl.props.onInput({ target: { value: '' } })
      await turn()
      t.state.toggleBook(10)
      await turn()
      t.state.toggleBook(30)
      await turn()
      assert.deepEqual(t.scope.value, [10, 30])

      t.state.toggleBook(10)
      await turn()
      assert.deepEqual(t.scope.value, [30])

      t.state.clearScope()
      await turn()
      assert.deepEqual(t.scope.value, [])

      // Reopening after successful load uses cached list without extra GET
      t.state.closePanel()
      await turn()
      t.state.openPanel()
      await turn()
      assert.equal(t.calls.length, 1)
    } finally {
      await t.end()
    }
  })

  await test('opening while signed out emits zero anonymous GET', async () => {
    const t = fixture()
    try {
      auth.clearToken()
      t.state.openPanel()
      await turn()
      assert.equal(t.calls.length, 0)
      assert.deepEqual(t.state.knowledgeList, [])
    } finally {
      await t.end()
    }
  })

  await test('closing panel while GET is pending aborts request and blocks late 500/401/data', async () => {
    for (const wire of [{ code: 500, message: 'late 500' }, { code: 401, message: 'late 401' }, ok(books)]) {
      const t = fixture()
      const pending = t.hold()
      try {
        t.state.openPanel()
        await turn()
        assert.equal(pending.config.signal?.aborted, false)
        t.state.closePanel()
        assert.equal(pending.config.signal?.aborted, true, 'closing panel must abort in-flight GET')
        pending.resolve(wire)
        await turn()
        assert.deepEqual(t.state.knowledgeList, [])
        assert.deepEqual(t.messages, [])
        assert.deepEqual(t.routes, [])
        assert.equal(auth.getToken(), 'A')
      } finally {
        await t.end()
      }
    }
  })

  await test('unmounting aborts in-flight GET and ignores late response', async () => {
    const t = fixture()
    const pending = t.hold()
    try {
      t.state.openPanel()
      await turn()
      assert.equal(pending.config.signal?.aborted, false)
      t.unmount()
      assert.equal(pending.config.signal?.aborted, true)
      pending.resolve({ code: 401, message: 'late unmount 401' })
      await turn()
      assert.deepEqual(t.messages, [])
      assert.deepEqual(t.routes, [])
      assert.equal(auth.getToken(), 'A')
    } finally {
      await t.end()
    }
  })

  await test('stale unwrapped GET after auth switch cannot overwrite new session list', async () => {
    const t = fixture([10])
    const pending = t.hold()
    const hook = request.interceptors.response.use(result => {
      auth.setToken('B')
      return result
    })
    try {
      t.state.openPanel()
      await turn()
      pending.resolve(ok(books))
      await turn()
      assert.deepEqual(t.state.knowledgeList, [])
      assert.deepEqual(t.scope.value, [])
    } finally {
      request.interceptors.response.eject(hook)
      await t.end()
    }
  })

  await test('auth change clears selected scope, clears book cache, closes panel, and aborts pending GET', async () => {
    for (const action of ['switch', 'clear']) {
      const t = fixture([10, 20])
      const pending = t.hold()
      try {
        t.state.openPanel()
        await turn()
        assert.equal(t.state.open, true)
        assert.equal(pending.config.signal?.aborted, false)

        if (action === 'switch') auth.setToken('B')
        else auth.clearToken()
        await turn()

        assert.equal(pending.config.signal?.aborted, true)
        assert.equal(t.state.open, false)
        assert.deepEqual(t.state.knowledgeList, [])
        assert.deepEqual(t.scope.value, [])

        pending.resolve(ok(books))
        await turn()
        assert.deepEqual(t.state.knowledgeList, [])
        assert.deepEqual(t.scope.value, [])
      } finally {
        await t.end()
      }
    }
  })
} finally {
  await Promise.all(Object.values(entries).map(filename => rm(filename, { force: true })))
  delete globalThis.localStorage
}

console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
