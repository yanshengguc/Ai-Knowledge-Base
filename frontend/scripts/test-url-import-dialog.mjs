// Actual UrlImportDialog & FileListPanel SFCs (script + template), real auth, request, and knowledge API.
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
const out = path.resolve(process.env.URL_IMPORT_TEST_OUTPUT_DIR || path.join(root, 'node_modules/.cache/url-import-dialog'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  knowledge: 'src/api/modules/knowledge.ts',
  userApi: 'src/api/modules/user.ts',
  user: 'src/stores/user.ts',
  retry: 'src/views/knowledge/components/useFileIndexRetry.ts',
  UrlImportDialog: 'src/views/knowledge/components/UrlImportDialog.vue',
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
    const script = compileScript(descriptor, { id: `actual-url-import-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-url-import-${name}`,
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
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:(key,params)=>params?`${key}:${JSON.stringify(params)}`:key})'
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

const DialogUI = defineComponent({
  name: 'DialogBoundary',
  props: ['modelValue'],
  setup: (props, { slots }) => () => h('div', { 'data-visible': props.modelValue }, [slots.default?.(), slots.footer?.()]),
})
const FormUI = defineComponent({ setup: (_props, { attrs, slots }) => () => h('form', attrs, slots.default?.()) })
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
const InputUI = defineComponent({ setup: (_props, { attrs }) => () => h('input', attrs) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })

function instances(vnode, found = []) {
  if (!vnode) return found
  if (vnode.component) {
    found.push(vnode.component)
    instances(vnode.component.subTree, found)
  }
  if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, found))
  return found
}

function collectNodes(node, found = []) {
  if (!node) return found
  found.push(node)
  if (Array.isArray(node.children)) node.children.forEach(child => collectNodes(child, found))
  return found
}

function nodeText(node) {
  if (!node) return ''
  if (node.type === '#text') return node.text || ''
  return (node.children || []).map(nodeText).join('')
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
  const UrlImportDialog = (await import(urls.UrlImportDialog)).default
  const FileListPanel = (await import(urls.FileListPanel)).default

  function fixture() {
    globalThis.localStorage = memory()
    auth.setToken('A')
    setActivePinia(createPinia())
    const user = useUserStore()
    const state = {
      calls: [],
      messages: [],
      events: [],
      modelEvents: [],
      held: [],
      plans: new Map(),
      visible: ref(false),
      knowledgeId: ref(1),
      delayVisibility: false,
      root: { type: 'root', children: [], props: {} },
      unmounted: false,
    }
    globalThis.ElMessage = {
      success: v => state.messages.push(['success', v]),
      warning: v => state.messages.push(['warning', v]),
      error: v => state.messages.push(['error', v]),
    }
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      state.calls.push({ key, body, config })
      const plan = state.plans.get(key)?.shift()
      if (plan) {
        plan.body = body
        plan.config = config
      }
      const wire = plan ? await plan.promise : ok({ title: body?.title || 'Fetched Title', sourceUrl: body?.url, contentLength: 1234 })
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    state.hold = key => {
      const plan = deferred()
      state.held.push(plan)
      const q = state.plans.get(key) || []
      q.push(plan)
      state.plans.set(key, q)
      return plan
    }
    state.app = renderer.createApp(defineComponent({
      setup: () => () => h(UrlImportDialog, {
        visible: state.visible.value,
        knowledgeId: state.knowledgeId.value,
        'onUpdate:visible': v => {
          state.modelEvents.push(v)
          if (!state.delayVisibility) state.visible.value = v
        },
        onImported: () => state.events.push('imported'),
      }),
    }))
    for (const [name, ui] of Object.entries({
      'el-dialog': DialogUI,
      'el-form': FormUI,
      'el-form-item': SlotUI,
      'el-input': InputUI,
      'el-button': ButtonUI,
    })) {
      state.app.component(name, ui)
    }
    state.app.mount(state.root)
    state.child = () => state.app._instance.subTree.component
    state.vm = () => state.child().setupState
    state.form = () => state.vm().form
    state.open = async () => { state.visible.value = true; await turn() }
    state.closeViaDialog = async () => {
      const dialog = instances(state.child().subTree).find(i => i.type === DialogUI)
      assert.ok(dialog)
      dialog.emit('update:modelValue', false)
      await turn()
    }
    state.submitBtn = () => collectNodes(state.root).filter(n => n.type === 'button').at(-1)
    state.urlInput = () => collectNodes(state.root).filter(n => n.type === 'input')[0]
    state.submit = () => settled(Promise.resolve(state.vm().onSubmit()))
    state.unmount = () => {
      if (!state.unmounted) {
        state.unmounted = true
        state.app.unmount()
      }
    }
    state.end = async () => {
      state.unmount()
      state.held.forEach(p => p.resolve(ok({ title: 'cleanup', sourceUrl: 'https://x', contentLength: 1 })))
      await turn()
      user.$dispose()
      delete globalThis.ElMessage
    }
    return state
  }

  await test('1. blank and non-http(s) URLs are rejected locally with zero POSTs', async () => {
    const t = fixture()
    try {
      await t.open()
      for (const bad of ['', '   ', 'ftp://example.com/a', 'javascript:alert(1)', 'example.com/post', 'http://', 'https://   ']) {
        t.form().url = bad
        await t.submit()
        await turn()
      }
      assert.equal(t.calls.length, 0)
      assert.equal(t.messages.filter(m => m[0] === 'warning').length, 7)
      assert.equal(t.visible.value, true)
      assert.equal(t.vm().importing, false)
      assert.ok(t.vm().errorHint.length > 0)
    } finally { await t.end() }
  })

  await test('2. concurrent double-click / enter-submit lock permits only one POST', async () => {
    const t = fixture()
    const held = t.hold('post /knowledge/1/import-url')
    try {
      await t.open()
      t.form().url = '  https://example.com/guide  '
      t.form().title = '  Guide Title  '
      const p1 = t.submit()
      const p2 = t.submit()
      t.submitBtn().props.onClick?.()
      await turn()
      assert.equal(t.calls.length, 1)
      assert.equal(t.vm().importing, true)
      assert.deepEqual(t.calls[0].body, { url: 'https://example.com/guide', title: 'Guide Title' })

      held.resolve(ok({ title: 'Guide Title', sourceUrl: 'https://example.com/guide', contentLength: 888 }))
      await Promise.all([p1, p2])
      await turn()
      assert.equal(t.vm().importing, false)
      assert.equal(t.visible.value, false)
      assert.deepEqual(t.events, ['imported'])
    } finally { await t.end() }
  })

  await test('3. valid submit via Enter key calls API, shows title/count toast, emits imported, and closes dialog', async () => {
    const t = fixture()
    try {
      await t.open()
      t.urlInput().props['onUpdate:modelValue']('https://docs.example.org/intro')
      await turn()
      await t.urlInput().props.onKeyup({ key: 'Enter' })
      await turn()
      assert.equal(t.calls.length, 1)
      assert.deepEqual(t.calls[0].body, { url: 'https://docs.example.org/intro' })
      assert.deepEqual(t.events, ['imported'])
      assert.equal(t.visible.value, false)
      assert.equal(t.messages.length, 1)
      assert.equal(t.messages[0][0], 'success')
      assert.ok(t.messages[0][1].includes('Fetched Title'))
      assert.ok(t.messages[0][1].includes('1234'))
    } finally { await t.end() }
  })

  for (const kind of ['setToken', 'clearToken', 'storage']) {
    await test(`4. cross-tab/auth change (${kind}) clears draft, closes dialog, and blocks stale response from closing new dialog`, async () => {
      const t = fixture()
      const held = t.hold('post /knowledge/1/import-url')
      try {
        await t.open()
        t.form().url = 'https://account-a.example.com/post'
        t.form().title = 'Account A Draft'
        const op = t.submit()
        await turn()
        assert.equal(t.calls.length, 1)

        if (kind === 'setToken') auth.setToken('B')
        else if (kind === 'clearToken') auth.clearToken()
        else {
          localStorage.setItem('akb_token', 'C')
          const ev = new Event('storage')
          Object.assign(ev, { key: 'akb_token', storageArea: localStorage, newValue: 'C' })
          window.dispatchEvent(ev)
        }
        await turn()

        assert.equal(t.visible.value, false)
        assert.equal(t.form().url, '')
        assert.equal(t.form().title, '')
        assert.equal(t.vm().importing, false)

        if (kind !== 'clearToken') {
          await t.open()
          t.form().url = 'https://new-account.example.com/draft'
          t.form().title = 'New Account Draft'
        }

        held.resolve(ok({ title: 'Stale A', sourceUrl: 'https://account-a.example.com/post', contentLength: 500 }))
        await op
        await turn()

        assert.deepEqual(t.events, [])
        assert.deepEqual(t.messages, [])
        if (kind !== 'clearToken') {
          assert.equal(t.visible.value, true)
          assert.equal(t.form().url, 'https://new-account.example.com/draft')
          assert.equal(t.form().title, 'New Account Draft')
        }
      } finally { await t.end() }
    })
  }

  await test('5. close and reopen isolates dialogSession: draft cleared, importing reset, stale response cannot close reopened dialog', async () => {
    const t = fixture()
    const held = t.hold('post /knowledge/1/import-url')
    try {
      await t.open()
      t.form().url = 'https://first.example.com/a'
      t.form().title = 'First'
      const firstOp = t.submit()
      await turn()
      assert.equal(t.calls.length, 1)
      assert.equal(t.vm().importing, true)

      await t.closeViaDialog()
      assert.equal(t.visible.value, false)
      assert.equal(t.form().url, '')
      assert.equal(t.form().title, '')
      assert.equal(t.vm().importing, false)

      await t.open()
      t.form().url = 'https://second.example.com/b'
      t.form().title = 'Second'

      held.resolve(ok({ title: 'First', sourceUrl: 'https://first.example.com/a', contentLength: 321 }))
      await firstOp
      await turn()

      assert.equal(t.visible.value, true, 'old submit from closed session must NOT close newly reopened dialog')
      assert.equal(t.form().url, 'https://second.example.com/b')
      assert.equal(t.form().title, 'Second')
      assert.deepEqual(t.events, ['imported'])
      assert.equal(t.messages.filter(m => m[0] === 'success').length, 1)

      const secondOp = t.submit()
      await secondOp
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(t.visible.value, false)
      assert.deepEqual(t.events, ['imported', 'imported'])
    } finally { await t.end() }
  })

  await test('6. close + reopen + new submit supersedes old in-flight submit without clobbering lock or emitting stale events', async () => {
    const t = fixture()
    const first = t.hold('post /knowledge/1/import-url')
    const second = t.hold('post /knowledge/1/import-url')
    try {
      await t.open()
      t.form().url = 'https://one.example.com'
      const op1 = t.submit()
      await turn()
      await t.closeViaDialog()
      await t.open()
      t.form().url = 'https://two.example.com'
      const op2 = t.submit()
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(t.vm().importing, true)

      first.resolve(ok({ title: 'One', sourceUrl: 'https://one.example.com', contentLength: 100 }))
      await op1
      await turn()
      assert.equal(t.vm().importing, true, 'stale first completion must not unlock active second submit')
      assert.deepEqual(t.events, [])
      assert.equal(t.visible.value, true)

      second.resolve(ok({ title: 'Two', sourceUrl: 'https://two.example.com', contentLength: 200 }))
      await op2
      await turn()
      assert.equal(t.vm().importing, false)
      assert.deepEqual(t.events, ['imported'])
      assert.equal(t.visible.value, false)
    } finally { await t.end() }
  })

  await test('7. knowledgeId change clears draft and blocks stale response', async () => {
    const t = fixture()
    const held = t.hold('post /knowledge/1/import-url')
    try {
      await t.open()
      t.form().url = 'https://k1.example.com'
      t.form().title = 'K1'
      const op = t.submit()
      await turn()

      t.knowledgeId.value = 2
      await turn()
      assert.equal(t.form().url, '')
      assert.equal(t.form().title, '')
      assert.equal(t.vm().importing, false)

      held.resolve(ok({ title: 'K1', sourceUrl: 'https://k1.example.com', contentLength: 55 }))
      await op
      await turn()
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [])
      assert.equal(t.visible.value, true)
    } finally { await t.end() }
  })

  await test('8. failed request preserves draft and unlocks for retry', async () => {
    const t = fixture()
    const fail = t.hold('post /knowledge/1/import-url')
    try {
      await t.open()
      t.form().url = 'https://retry.example.com/doc'
      t.form().title = 'Retry Doc'
      const op = t.submit()
      await turn()
      fail.resolve({ code: 500, message: 'FETCH_FAILED', data: null })
      await op
      await turn()
      assert.equal(t.visible.value, true)
      assert.equal(t.vm().importing, false)
      assert.equal(t.form().url, 'https://retry.example.com/doc')
      assert.equal(t.form().title, 'Retry Doc')
      assert.deepEqual(t.events, [])
      assert.deepEqual(t.messages, [['error', 'FETCH_FAILED']])

      await t.submit()
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(t.visible.value, false)
      assert.deepEqual(t.events, ['imported'])
    } finally { await t.end() }
  })

  await test('9. FileListPanel renders WEB tag for source=web-import without affecting AI or normal files', async () => {
    globalThis.localStorage = memory()
    auth.setToken('A')
    setActivePinia(createPinia())
    const user = useUserStore()
    const root = { type: 'root', children: [], props: {} }
    const app = renderer.createApp(FileListPanel, {
      knowledgeId: 1,
      files: [
        { id: 1, fileName: 'web-article.md', fileType: 'text/markdown;source=web-import', status: 'SUCCESS' },
        { id: 2, fileName: 'ai-note.md', fileType: 'text/markdown;source=ai-chat', status: 'SUCCESS' },
        { id: 3, fileName: 'plain.md', fileType: 'text/markdown', status: 'SUCCESS' },
      ],
    })
    for (const [name, ui] of Object.entries({ 'el-empty': SlotUI, 'el-button': ButtonUI, 'el-tag': SlotUI })) {
      app.component(name, ui)
    }
    try {
      app.mount(root)
      await turn()
      const rows = collectNodes(root).filter(n => String(n.props?.class || '').includes('file-row'))
      assert.equal(rows.length, 3)
      const webTags = collectNodes(rows[0]).filter(n => String(n.props?.class || '').includes('web-tag'))
      assert.equal(webTags.length, 1)
      assert.equal(nodeText(webTags[0]), 'WEB')
      assert.equal(collectNodes(rows[0]).filter(n => String(n.props?.class || '').includes('ai-tag')).length, 0)

      assert.equal(collectNodes(rows[1]).filter(n => String(n.props?.class || '').includes('ai-tag')).length, 1)
      assert.equal(collectNodes(rows[1]).filter(n => String(n.props?.class || '').includes('web-tag')).length, 0)

      assert.equal(collectNodes(rows[2]).filter(n => String(n.props?.class || '').includes('web-tag')).length, 0)
      assert.equal(collectNodes(rows[2]).filter(n => String(n.props?.class || '').includes('ai-tag')).length, 0)
    } finally {
      app.unmount()
      user.$dispose()
    }
  })
} finally {
  for (const filename of Object.values(entries)) await rm(filename, { force: true })
  delete globalThis.localStorage
  delete globalThis.window
}
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
