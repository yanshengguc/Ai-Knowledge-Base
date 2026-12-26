// Actual ContextualAskDrawer.vue SFC + real chatStream.ts + real auth.ts + Vue reactivity.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick, ref } from 'vue'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.CONTEXTUAL_ASK_OUTPUT_DIR || path.join(root, 'node_modules/.cache/contextual-ask-drawer'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  chatStream: 'src/utils/chatStream.ts',
  ContextualAskDrawer: 'src/features/chat/ContextualAskDrawer.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: `actual-contextual-ask-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-contextual-ask-${name}`,
      compilerOptions: { bindingMetadata: script.bindings },
    })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext },
  }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')

  source = source.replace(/^import\b[\s\S]*?\bfrom\s+['"]([^'"]+)['"];?/gm, (line, dependency) => {
    if (dependency === '@/utils/auth') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls.auth))
    if (dependency === '@/utils/chatStream') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls.chatStream))
    if (dependency === 'vue') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve('vue')))
    if (dependency === '@/router') return 'const router = { push: (...args) => globalThis.__askFixture.routes.push(...args) };'
    if (dependency === 'vue-router') return 'const useRouter = () => ({ push: (...args) => globalThis.__askFixture.routes.push(...args) });'
    if (dependency === 'vue-i18n') return 'const useI18n = () => ({ t: (key, params) => params ? Object.entries(params).reduce((s, [k, v]) => s + " " + k + "=" + v, key) : key });'
    if (dependency === '@/utils/markdown') return 'const renderMarkdown = (s) => String(s || "");'
    if (dependency === '@/composables/useDrawerSize') return 'const useDrawerSize = (half) => ({ fullscreen: ref(false), size: ref(half), toggle: () => {} });'
    throw new Error(`Uncontrolled import ${dependency} in ${name}`)
  })
  await writeFile(entries[name], source)
}

const memory = () => {
  const m = new Map()
  return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) }
}
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
async function turn() { for (let i = 0; i < 45; i++) await Promise.resolve(); await nextTick() }

function detach(node) {
  if (node.parent) {
    const i = node.parent.children.indexOf(node)
    if (i >= 0) node.parent.children.splice(i, 1)
    node.parent = null
  }
}
globalThis.Document ??= class {}
globalThis.ShadowRoot ??= class {}
const renderer = createRenderer({
  createElement: type => ({
    type,
    children: [],
    props: {},
    parent: null,
    scrollTo: () => {},
    scrollHeight: 0,
    value: '',
    checked: false,
    style: {},
    getRootNode: () => null,
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => true,
  }),
  insert(node, parent, anchor) { detach(node); const i = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(i < 0 ? parent.children.length : i, 0, node); node.parent = parent },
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

const DrawerUI = defineComponent({
  props: ['modelValue', 'size', 'showClose'],
  emits: ['update:modelValue'],
  setup(props, { slots, emit }) {
    return () => props.modelValue
      ? h('div', { class: 'mock-drawer' }, [
          slots.header?.({ titleId: 't1', titleClass: 'tc', close: () => emit('update:modelValue', false) }),
          slots.default?.(),
        ])
      : null
  },
})
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })

function collectNodes(node, found = []) {
  if (!node) return found
  found.push(node)
  if (Array.isArray(node.children)) node.children.forEach(c => collectNodes(c, found))
  return found
}
function collectText(node) {
  if (!node) return ''
  if (node.type === '#text') return node.text || ''
  if (typeof node.text === 'string') return node.text
  return (node.children || []).map(collectText).join('')
}

function makeSseStream(chunks, holdAfterFirst = null) {
  const encoder = new TextEncoder()
  let index = 0
  return {
    getReader() {
      return {
        async read() {
          if (index === 1 && holdAfterFirst) {
            await holdAfterFirst.promise
          }
          if (index >= chunks.length) return { done: true, value: undefined }
          const value = encoder.encode(chunks[index++])
          return { done: false, value }
        },
      }
    },
  }
}

const cases = []
async function test(name, body) {
  try { await body(); cases.push({ name, passed: true }); console.log(`PASS ${name}`) }
  catch (error) { cases.push({ name, passed: false, error: error.stack }); console.error(`FAIL ${name}: ${error.stack}`) }
}

try {
  const auth = await import(urls.auth)
  const { startChatStream } = await import(urls.chatStream)
  const ContextualAskDrawer = (await import(urls.ContextualAskDrawer)).default

  async function mountDrawer(options = {}) {
    globalThis.localStorage = memory()
    if (options.token === null) auth.clearToken()
    else auth.setToken(options.token ?? 'A')

    const visible = ref(options.visible ?? true)
    const knowledgeId = ref(options.knowledgeId ?? 42)
    const knowledgeTitle = ref(options.knowledgeTitle ?? 'Database Internals')
    const fileId = ref(options.fileId ?? 108)
    const fileName = ref(options.fileName ?? 'btree.md')
    const chapterTitle = ref(options.chapterTitle ?? 'B+Tree Split')
    const headingPath = ref(options.headingPath ?? 'Storage > B+Tree Split')
    const excerpt = ref(options.excerpt ?? 'A page splits when full.')

    const state = {
      visible,
      knowledgeId,
      knowledgeTitle,
      fileId,
      fileName,
      chapterTitle,
      headingPath,
      excerpt,
      routes: [],
      messages: [],
      openSources: [],
      portalCalls: [],
      fetchCalls: [],
      fetchHandler: null,
      unmounted: false,
    }
    globalThis.__askFixture = state
    globalThis.ElMessage = {
      success: v => state.messages.push(['success', v]),
      warning: v => state.messages.push(['warning', v]),
      error: v => state.messages.push(['error', v]),
    }
    globalThis.fetch = async (url, init = {}) => {
      state.fetchCalls.push({ url, init, body: init.body ? JSON.parse(init.body) : null })
      if (state.fetchHandler) return state.fetchHandler(url, init)
      if (url.endsWith('/runs')) {
        return {
          ok: true,
          status: 200,
          headers: { get: () => 'application/json' },
          json: async () => ({ code: 200, data: { runId: 'run-1' } }),
        }
      }
      if (url.endsWith('/cancel')) {
        return {
          ok: true,
          status: 200,
          headers: { get: () => 'application/json' },
          json: async () => ({ code: 200, data: true }),
        }
      }
      return {
        ok: true,
        status: 200,
        headers: { get: () => 'text/event-stream' },
        body: makeSseStream([
          'event:run\ndata:run-1\n\n',
          'event:meta\ndata:{"vectorHits":5,"bm25Hits":2,"reranked":true,"treeBoostHits":1,"finalCount":2,"cacheHit":false,"scopedCount":1,"elapsedMs":88,"rewrittenQuery":"b+tree split"}\n\n',
          'data:Hello [1] ',
          'world\n\nevent:refs\ndata:[{"knowledgeId":42,"fileId":108,"fileName":"btree.md","chunkIndex":3,"content":"A page splits","score":0.9}]',
        ]),
      }
    }

    const Root = defineComponent({
      setup() {
        return () => h(ContextualAskDrawer, {
          visible: visible.value,
          knowledgeId: knowledgeId.value,
          knowledgeTitle: knowledgeTitle.value,
          fileId: fileId.value,
          fileName: fileName.value,
          chapterTitle: chapterTitle.value,
          headingPath: headingPath.value,
          excerpt: excerpt.value,
          'onUpdate:visible': v => { visible.value = v },
          onOpenSource: refItem => state.openSources.push(refItem),
        })
      },
    })

    const app = renderer.createApp(Root)
    if (options.providePortal) {
      app.provide('aikb-preview-portal', opts => state.portalCalls.push(opts))
    }
    app.component('el-drawer', DrawerUI)
    app.component('el-button', ButtonUI)
    const host = { type: 'root', children: [] }
    app.mount(host)
    await turn()

    state.host = host
    state.drawer = () => app._instance.subTree.component.setupState
    state.buttons = () => collectNodes(host).filter(n => n.type === 'button')
    state.findButton = text => state.buttons().find(b => collectText(b).includes(text))
    state.hasText = text => collectText(host).includes(text)
    state.unmount = () => { if (!state.unmounted) { state.unmounted = true; app.unmount() } }
    state.end = async () => {
      state.unmount()
      await turn()
      delete globalThis.ElMessage
      delete globalThis.__askFixture
    }
    return state
  }

  await test('1. chatStream.ts: EOF residual event flush & auth-guarded 401 never harms newer session', async () => {
    globalThis.localStorage = memory()
    auth.setToken('A')
    const routes = []
    globalThis.__askFixture = { routes }
    globalThis.ElMessage = { error: () => {} }

    const holdStream = deferred()
    globalThis.fetch = async (url) => {
      if (url.endsWith('/runs')) {
        return { ok: true, status: 200, json: async () => ({ code: 200, data: { runId: 'r-old' } }) }
      }
      if (url.endsWith('/stream')) {
        await holdStream.promise
        return { ok: false, status: 401, headers: { get: () => 'application/json' }, json: async () => ({ code: 401, message: 'expired' }) }
      }
      return { ok: true, status: 200, json: async () => ({ code: 200 }) }
    }

    const oldCtx = auth.getAuthContext()
    const ctrl = startChatStream({ message: 'hi', context: oldCtx })
    await turn()
    // Switch to account B before old stream receives 401
    auth.setToken('B')
    holdStream.resolve()
    const outcome = await ctrl.promise
    assert.equal(outcome.status, 'unauthorized')
    assert.equal(auth.getToken(), 'B', 'old-account 401 must NOT clear new account token')
    assert.equal(routes.length, 0, 'old-account 401 must NOT redirect new account to /login')
    delete globalThis.ElMessage
    delete globalThis.__askFixture
  })

  await test('2. ContextualAskDrawer.vue: streams EOF refs, renders inline citations, expands meta, and falls back to openSource emit when portal absent', async () => {
    const t = await mountDrawer({ providePortal: false })
    try {
      assert.ok(t.hasText('chat.askScopeBook title=Database Internals'))
      assert.ok(t.hasText('chat.askScopeChapter title=B+Tree Split'))
      assert.ok(t.hasText('chat.askChipChapter1 title=B+Tree Split'))

      // Apply first prompt chip and send
      const chip = t.findButton('chat.askChipChapter1')
      chip.props.onClick()
      await turn()
      assert.ok(t.drawer().input.includes('chat.askChipChapter1'))

      await t.drawer().onSend()
      await turn()

      const streamReq = t.fetchCalls.find(c => c.url.endsWith('/stream'))
      assert.ok(streamReq, 'must POST /api/chat/stream')
      assert.deepEqual(streamReq.body.knowledgeIds, [42])
      assert.ok(streamReq.body.message.includes('A page splits when full.'))

      const assistant = t.drawer().messages[1]
      assert.equal(assistant.content, 'Hello [1] world')
      assert.equal(assistant.references?.length, 1)
      assert.equal(assistant.retrievalMeta?.finalCount, 2)

      // Expand retrieval meta pill
      const metaBtn = t.findButton('chat.metaHits')
      assert.ok(metaBtn)
      metaBtn.props.onClick()
      await turn()
      assert.ok(t.hasText('chat.metaRewrittenQuery q=b+tree split'))

      // Inline citation click falls back to openSource emit when portal is absent
      t.drawer().onMessageContentClick({ target: { getAttribute: k => (k === 'data-cite-idx' ? '0' : null) } }, assistant)
      assert.equal(t.openSources.length, 1)
      assert.equal(t.openSources[0].fileId, 108)
    } finally {
      await t.end()
    }
  })

  await test('3. ContextualAskDrawer.vue: prefers aikb-preview-portal when provided, enforces <=300 excerpt & <=2000 message validation, and openFullChat routes with query', async () => {
    const t = await mountDrawer({
      providePortal: true,
      excerpt: 'X'.repeat(500),
    })
    try {
      assert.equal(t.drawer().clippedExcerpt.length, 300, 'excerpt must be clipped to <= 300 chars')
      t.drawer().input = 'Y'.repeat(1800)
      await t.drawer().onSend()
      assert.equal(t.fetchCalls.length, 0, 'combined length > 2000 must be blocked before fetch')
      assert.equal(t.drawer().validationError, 'chat.askTooLong')

      t.drawer().input = 'follow up'
      t.findButton('chat.openFullChat').props.onClick()
      await turn()
      assert.equal(t.visible.value, false)
      assert.equal(t.routes.length, 1)
      assert.deepEqual(t.routes[0], { path: '/chat', query: { knowledgeId: '42', q: 'follow up' } })

      // Direct openRefSource invokes aikb-preview-portal
      t.drawer().openRefSource({ knowledgeId: 42, fileId: 108, fileName: 'btree.md', content: 'A page splits', score: 0.9 })
      assert.equal(t.portalCalls.length, 1)
      assert.deepEqual(t.portalCalls[0], { id: 108, fileName: 'btree.md', locate: { content: 'A page splits', query: '' } })
    } finally {
      await t.end()
    }
  })

  await test('4. ContextualAskDrawer.vue: closing drawer, switching scope, and auth change abort in-flight stream, send cancel, and discard late tokens', async () => {
    // 4a: closing drawer mid-stream
    {
      const hold = deferred()
      const t = await mountDrawer()
      t.fetchHandler = async (url) => {
        if (url.endsWith('/runs')) return { ok: true, status: 200, json: async () => ({ code: 200, data: { runId: 'run-close' } }) }
        if (url.endsWith('/cancel')) return { ok: true, status: 200, json: async () => ({ code: 200, data: true }) }
        return { ok: true, status: 200, headers: { get: () => 'text/event-stream' }, body: makeSseStream(['data:first\n\n', 'data:LATE_TOKEN\n\n'], hold) }
      }
      try {
        t.drawer().input = 'question 1'
        const sendPromise = t.drawer().onSend()
        await turn()
        assert.equal(t.drawer().sending, true)
        assert.equal(t.drawer().messages[1].content, 'first')

        t.visible.value = false
        // Wait for parent render to propagate props.visible=false; flush:'sync' must immediately abort and clear sending
        await nextTick()
        assert.equal(t.drawer().sending, false)
        hold.resolve()
        await sendPromise
        await turn()
        assert.equal(t.drawer().messages[1].content, 'first', 'late token after drawer close must be discarded')
        assert.ok(t.fetchCalls.some(c => c.url.endsWith('/runs/run-close/cancel')), 'close must send best-effort cancel')
      } finally {
        hold.resolve()
        await t.end()
      }
    }

    // 4b: switching knowledgeId mid-stream aborts stream, clears messages, and discards late tokens
    {
      const hold = deferred()
      const t = await mountDrawer()
      t.fetchHandler = async (url) => {
        if (url.endsWith('/runs')) return { ok: true, status: 200, json: async () => ({ code: 200, data: { runId: 'run-scope' } }) }
        if (url.endsWith('/cancel')) return { ok: true, status: 200, json: async () => ({ code: 200, data: true }) }
        return { ok: true, status: 200, headers: { get: () => 'text/event-stream' }, body: makeSseStream(['data:old-book\n\n', 'data:LATE_SCOPE\n\n'], hold) }
      }
      try {
        t.drawer().input = 'book 42 question'
        const sendPromise = t.drawer().onSend()
        await turn()
        assert.equal(t.drawer().sending, true)

        t.knowledgeId.value = 99
        await nextTick()
        assert.equal(t.drawer().sending, false)
        assert.equal(t.drawer().messages.length, 0)

        hold.resolve()
        await sendPromise
        await turn()
        assert.equal(t.drawer().messages.length, 0, 'late token after scope switch must not repopulate messages')
        assert.ok(t.fetchCalls.some(c => c.url.endsWith('/runs/run-scope/cancel')), 'scope switch must send cancel')
      } finally {
        hold.resolve()
        await t.end()
      }
    }

    // 4c: auth change mid-stream clears messages, input, and requests drawer close
    {
      const hold = deferred()
      const t = await mountDrawer()
      t.fetchHandler = async (url) => {
        if (url.endsWith('/runs')) return { ok: true, status: 200, json: async () => ({ code: 200, data: { runId: 'run-auth' } }) }
        if (url.endsWith('/cancel')) return { ok: true, status: 200, json: async () => ({ code: 200, data: true }) }
        return { ok: true, status: 200, headers: { get: () => 'text/event-stream' }, body: makeSseStream(['data:secret\n\n', 'data:LATE_AUTH\n\n'], hold) }
      }
      try {
        t.drawer().input = 'question A'
        const sendPromise = t.drawer().onSend()
        await turn()
        t.drawer().input = 'draft A'

        auth.setToken('B')
        await turn()
        assert.equal(t.visible.value, false)
        assert.equal(t.drawer().messages.length, 0)
        assert.equal(t.drawer().input, '')

        hold.resolve()
        await sendPromise
        await turn()
        assert.equal(t.drawer().messages.length, 0)
        assert.ok(t.fetchCalls.some(c => c.url.endsWith('/runs/run-auth/cancel')), 'auth change must send cancel for old run')
      } finally {
        hold.resolve()
        await t.end()
      }
    }
  })
} finally {
  await rm(out, { recursive: true, force: true })
}

const result = { total: cases.length, passed: cases.filter(c => c.passed).length, failed: cases.filter(c => !c.passed).length, cases }
console.log(JSON.stringify({ total: result.total, passed: result.passed, failed: result.failed }))
if (result.failed) process.exitCode = 1
