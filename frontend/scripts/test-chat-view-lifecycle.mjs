// Exercises the actual Chat.vue SFC (script + template), real Vue reactivity/Pinia, and real auth.ts.
// Controlled boundaries: @/stores/chat, @/api/modules/chat, @/utils/markdown, icons, child components, ElMessageBox, ElMessage.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick, reactive } from 'vue'
import { createPinia, setActivePinia } from 'pinia'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.CHAT_VIEW_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/chat-view-lifecycle'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  Chat: 'src/views/chat/Chat.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))

const chatStoreStub = `
import { ref } from ${JSON.stringify(import.meta.resolve('vue'))};
import { defineStore } from ${JSON.stringify(import.meta.resolve('pinia'))};
export const toolLabel = (name) => name;
export const useChatStore = defineStore('chat', () => {
  const messages = ref([]);
  const sending = ref(false);
  return {
    messages,
    sending,
    syncAuthContext: (...args) => globalThis.__chatViewFixture.syncAuthContext(...args),
    sendStream: (...args) => globalThis.__chatViewFixture.sendStream(...args),
    stop: (...args) => globalThis.__chatViewFixture.stop(...args),
    clear: (...args) => globalThis.__chatViewFixture.clear(...args),
    retry: (...args) => globalThis.__chatViewFixture.retry(...args),
  };
});
`.trim()

const storeEntry = path.join(out, `chat-store-${process.pid}.mjs`)
await writeFile(storeEntry, chatStoreStub)
const storeUrl = pathToFileURL(storeEntry).href
entries.chatStore = storeEntry

for (const [name, relative] of Object.entries(paths)) {
  const filename = name === 'Chat' && process.env.CHAT_VIEW_LIFECYCLE_SOURCE_BEFORE
    ? path.join(process.env.CHAT_VIEW_LIFECYCLE_SOURCE_BEFORE, 'frontend', relative)
    : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: `actual-chat-view-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-chat-view-${name}`,
      compilerOptions: { bindingMetadata: script.bindings },
    })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
  source = source.replace(/^import\b[\s\S]*?\bfrom\s+['"]([^'"]+)['"];?/gm, (line, dependency) => {
    if (dependency === '@/utils/auth') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls.auth))
    if (dependency === '@/stores/chat') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(storeUrl))
    if (['vue', 'pinia'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === 'vue-router') return 'const useRoute = () => globalThis.__chatViewFixture.route; const useRouter = () => globalThis.__chatViewFixture.router;'
    if (dependency === '@element-plus/icons-vue') {
      return 'const StubIcon={render:()=>null},ArrowDown=StubIcon,Clock=StubIcon,CollectionTag=StubIcon,DataAnalysis=StubIcon,Delete=StubIcon,Document=StubIcon,DocumentCopy=StubIcon,RefreshRight=StubIcon,Search=StubIcon,SetUp=StubIcon,VideoPause=StubIcon;'
    }
    if (dependency === '@/api/modules/chat') return 'const getChatHistory = (signal) => globalThis.__chatViewFixture.getChatHistory(signal);'
    if (dependency === '@/utils/markdown') return 'const renderMarkdown = (s) => String(s || "");'
    if (dependency === 'vue-i18n') return 'const useI18n = () => ({ t: (key, params) => params ? Object.entries(params).reduce((s, [k, v]) => s + " " + k + "=" + v, key) : key });'
    if (dependency === './components/ChatScopePicker.vue') return 'const ChatScopePicker = { props: ["modelValue"], emits: ["update:modelValue"], render: () => null };'
    if (dependency === './components/SaveAsNoteDialog.vue') return 'const SaveAsNoteDialog = { render: () => null };'
    if (dependency === './components/TokenUsageStrip.vue') return 'const TokenUsageStrip = { render: () => null };'
    if (dependency === '@/features/locate/SelectionLocateButton.vue') return 'const SelectionLocateButton = { render: () => null };'
    if (dependency === '@/features/locate/KnowledgeLocatePanel.vue') return 'const KnowledgeLocatePanel = { setup(_p, { expose }) { expose({ locate: () => {}, openFile: (opts) => globalThis.__chatViewFixture.openFile?.(opts) }); return () => null } };'
    if (dependency === '@/features/memory/MemoryProfileDrawer.vue') return 'const MemoryProfileDrawer = { props: ["visible"], emits: ["update:visible", "ask-in-chat"], render: () => null };'
    if (dependency === '@/composables/useTextSelection') {
      return 'const useTextSelection = () => ({ visible: ref(false), x: ref(0), top: ref(0), bottom: ref(0), text: ref(""), clearSelection: () => {} });'
    }
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}

const memory = () => {
  const m = new Map()
  return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) }
}
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
async function turn() { for (let i = 0; i < 40; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const i = node.parent.children.indexOf(node); if (i >= 0) node.parent.children.splice(i, 1); node.parent = null } }
const renderer = createRenderer({
  createElement: type => ({ type, children: [], props: {}, parent: null, scrollTo: () => {}, scrollHeight: 0, scrollTop: 0, clientHeight: 0 }),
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
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
const InputUI = defineComponent({ setup: (_props, { attrs }) => () => h('textarea', attrs) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })

const cases = []
async function test(name, body) {
  try { await body(); cases.push({ name, passed: true }); console.log(`PASS ${name}`) }
  catch (error) { cases.push({ name, passed: false, error: error.stack }); console.error(`FAIL ${name}: ${error.stack}`) }
}

try {
  const auth = await import(urls.auth)
  const { useChatStore } = await import(storeUrl)
  const Chat = (await import(urls.Chat)).default

  async function fixture(options = {}) {
    globalThis.localStorage = memory()
    if (options.token === null) auth.clearToken()
    else auth.setToken(options.token ?? 'A')
    setActivePinia(createPinia())
    const chatStore = useChatStore()
    const state = {
      chatStore,
      route: reactive({ query: { ...(options.query ?? {}) } }),
      router: {
        replaceCalls: [],
        replace: loc => {
          state.router.replaceCalls.push(loc)
          if (loc && typeof loc === 'object' && 'query' in loc) {
            state.route.query = { ...(loc.query || {}) }
          }
        },
      },
      messages: [],
      closedBoxes: 0,
      dialogs: [],
      stopCalls: [],
      sendStreamCalls: [],
      clearCalls: [],
      openFileCalls: [],
      syncCalls: 0,
      unmounted: false,
      stopHandler: () => Promise.resolve(true),
      sendStreamHandler: () => Promise.resolve(),
      clearHandler: () => Promise.resolve(),
      getChatHistory: () => Promise.resolve({ data: [] }),
      openFile: opts => state.openFileCalls.push(opts),
    }
    state.syncAuthContext = () => { state.syncCalls += 1 }
    state.stop = (...args) => { state.stopCalls.push(args); return state.stopHandler(...args) }
    state.sendStream = (...args) => { state.sendStreamCalls.push(args); return state.sendStreamHandler(...args) }
    state.clear = (...args) => { state.clearCalls.push(args); return state.clearHandler(...args) }
    state.retry = () => Promise.resolve()
    globalThis.__chatViewFixture = state
    globalThis.ElMessage = {
      success: v => state.messages.push(['success', v]),
      error: v => state.messages.push(['error', v]),
      warning: v => state.messages.push(['warning', v]),
      info: v => state.messages.push(['info', v]),
    }
    globalThis.ElMessageBox = {
      confirm: () => {
        const box = deferred()
        state.dialogs.push(box)
        return box.promise
      },
      close: () => { state.closedBoxes += 1 },
    }
    const app = renderer.createApp(Chat)
    for (const [name, ui] of Object.entries({
      'el-empty': SlotUI,
      'el-icon': SlotUI,
      'el-button': ButtonUI,
      'el-collapse': SlotUI,
      'el-collapse-item': SlotUI,
      'el-tag': SlotUI,
      'el-switch': SlotUI,
      'el-input': InputUI,
    })) app.component(name, ui)
    const host = { type: 'root', children: [] }
    app.mount(host)
    state.host = host
    state.vm = app._instance.setupState
    state.unmount = () => { if (!state.unmounted) { state.unmounted = true; app.unmount() } }
    state.end = async () => {
      state.unmount()
      state.dialogs.forEach(box => box.reject('cancel'))
      await turn()
      delete globalThis.ElMessage
      delete globalThis.ElMessageBox
      delete globalThis.__chatViewFixture
    }
    await turn()
    return state
  }

  await test('rapid double onSend while chatStore.sending is true calls stop once and sendStream once', async () => {
    const t = await fixture()
    const stopGate = deferred()
    const streamGate = deferred()
    t.chatStore.sending = true
    t.stopHandler = () => stopGate.promise
    t.sendStreamHandler = () => streamGate.promise
    t.vm.input = 'hello'
    try {
      const first = t.vm.onSend()
      const second = t.vm.onSend()
      await turn()
      assert.equal(t.stopCalls.length, 1, 'rapid double onSend must only call stop once')
      assert.equal(t.sendStreamCalls.length, 0, 'sendStream must wait for stop')
      t.chatStore.sending = false
      stopGate.resolve(true)
      await turn()
      assert.equal(t.sendStreamCalls.length, 1, 'sendStream must only be called once')
      assert.equal(t.sendStreamCalls[0][0], 'hello')
      assert.equal(t.vm.input, '')
      streamGate.resolve()
      await Promise.all([first, second])
    } finally {
      stopGate.resolve(true)
      streamGate.resolve()
      await t.end()
    }
  })

  await test('unmounting Chat.vue while awaiting chatStore.stop prevents sendStream after unmount', async () => {
    const t = await fixture()
    const stopGate = deferred()
    t.chatStore.sending = true
    t.stopHandler = () => stopGate.promise
    t.vm.input = 'after unmount'
    try {
      const pending = t.vm.onSend()
      await turn()
      t.unmount()
      t.chatStore.sending = false
      stopGate.resolve(true)
      await pending
      await turn()
      assert.equal(t.sendStreamCalls.length, 0, 'unmounted Chat.vue must not call sendStream after stop resolves')
    } finally {
      stopGate.resolve(true)
      await t.end()
    }
  })

  await test('auth change while awaiting chatStore.stop unlocks send for the new account without interference', async () => {
    const t = await fixture({ token: 'A' })
    const stopGateA = deferred()
    const stopGateB = deferred()
    let stopPhase = 'A'
    t.chatStore.sending = true
    t.stopHandler = () => (stopPhase === 'A' ? stopGateA.promise : stopGateB.promise)
    t.vm.input = 'A message'
    try {
      const oldSend = t.vm.onSend()
      await turn()
      assert.equal(t.stopCalls.length, 1)

      stopPhase = 'B'
      auth.setToken('B')
      await turn()
      assert.equal(t.vm.input, '')

      // New account B submits while B is stopping; old A stop settling must neither send A nor unlock B's lock.
      t.chatStore.sending = true
      t.vm.input = 'B message'
      const newSend = t.vm.onSend()
      await turn()
      assert.equal(t.stopCalls.length, 2, 'auth change must reset send lock so B can submit immediately')

      stopGateA.resolve(true)
      await oldSend
      await turn()
      assert.equal(t.sendStreamCalls.length, 0, 'old A stop settling must not send A or release B lock')

      // Duplicate B submit while stopGateB is still pending must still be blocked by B's activeSend token.
      const duplicateB = t.vm.onSend()
      await turn()
      assert.equal(t.stopCalls.length, 2, 'duplicate B submit while B is stopping must remain locked')

      t.chatStore.sending = false
      stopGateB.resolve(true)
      await Promise.all([newSend, duplicateB])
      await turn()
      assert.equal(t.sendStreamCalls.length, 1)
      assert.equal(t.sendStreamCalls[0][0], 'B message')
    } finally {
      stopGateA.resolve(true)
      stopGateB.resolve(true)
      await t.end()
    }
  })

  await test('chatStore.stop failure unlocks onSend for retry and shows error message', async () => {
    const t = await fixture()
    const stopGate = deferred()
    let failStop = true
    t.chatStore.sending = true
    t.stopHandler = () => (failStop ? stopGate.promise : Promise.resolve(true))
    t.vm.input = 'retry message'
    try {
      const first = t.vm.onSend()
      await turn()
      stopGate.reject(new Error('stop failed'))
      await first
      await turn()
      assert.equal(t.sendStreamCalls.length, 0)
      assert.equal(t.vm.input, 'retry message')
      assert.ok(t.messages.some(([kind, msg]) => kind === 'error' && msg === '后端停止未确认,请重试停止'))

      failStop = false
      t.chatStore.sending = false
      await t.vm.onSend()
      await turn()
      assert.equal(t.sendStreamCalls.length, 1)
      assert.equal(t.sendStreamCalls[0][0], 'retry message')
      assert.equal(t.vm.input, '')
    } finally {
      stopGate.reject(new Error('cleanup'))
      await t.end()
    }
  })

  await test('onClear blocks duplicate confirms and unmount closes owned open clear confirm while ignoring late resolve', async () => {
    const t = await fixture()
    t.chatStore.messages = [{ id: 'm1', role: 'user', content: 'hello' }]
    try {
      const firstClear = t.vm.onClear()
      const secondClear = t.vm.onClear()
      await turn()
      assert.equal(t.dialogs.length, 1, 'duplicate onClear while confirm is open must be ignored')
      assert.equal(t.closedBoxes, 0)

      t.unmount()
      await turn()
      assert.equal(t.closedBoxes, 1, 'unmount must close owned open clear confirm once')

      t.dialogs[0].resolve('confirm')
      await Promise.all([firstClear, secondClear])
      await turn()
      assert.equal(t.clearCalls.length, 0, 'late confirm resolve after unmount must not call chatStore.clear')
    } finally {
      await t.end()
    }
  })

  await test('unmounting Chat.vue without open clear confirm or after confirm settles does not call ElMessageBox.close', async () => {
    const t1 = await fixture()
    try {
      t1.unmount()
      await turn()
      assert.equal(t1.closedBoxes, 0, 'unmount without open confirm must not call ElMessageBox.close')
    } finally {
      await t1.end()
    }

    const t2 = await fixture()
    t2.chatStore.messages = [{ id: 'm2', role: 'user', content: 'hello' }]
    try {
      const cancelled = t2.vm.onClear()
      await turn()
      assert.equal(t2.dialogs.length, 1)
      t2.dialogs[0].reject('cancel')
      await cancelled
      await turn()
      t2.unmount()
      await turn()
      assert.equal(t2.closedBoxes, 0, 'unmount after cancelled confirm must not call ElMessageBox.close')
    } finally {
      await t2.end()
    }

    const t3 = await fixture()
    t3.chatStore.messages = [{ id: 'm3', role: 'user', content: 'hello' }]
    try {
      const confirmed = t3.vm.onClear()
      await turn()
      assert.equal(t3.dialogs.length, 1)
      t3.dialogs[0].resolve('confirm')
      await confirmed
      await turn()
      const closedAfterSettle = t3.closedBoxes
      t3.unmount()
      await turn()
      assert.equal(t3.closedBoxes, closedAfterSettle, 'unmount after settled confirm must not call ElMessageBox.close')
    } finally {
      await t3.end()
    }
  })

  await test('selectedKnowledgeIds are passed to sendStream when non-empty, omitted when empty, and cleared on auth change', async () => {
    const t = await fixture({ token: 'A' })
    try {
      t.vm.selectedKnowledgeIds = [12, 34]
      t.vm.input = 'scoped question'
      await t.vm.onSend()
      assert.equal(t.sendStreamCalls.length, 1)
      assert.deepEqual(t.sendStreamCalls[0], ['scoped question', false, false, [12, 34]])

      t.vm.selectedKnowledgeIds = []
      t.vm.input = 'unscoped question'
      await t.vm.onSend()
      assert.equal(t.sendStreamCalls.length, 2)
      assert.deepEqual(t.sendStreamCalls[1], ['unscoped question', false, false])

      t.vm.selectedKnowledgeIds = [99]
      auth.setToken('B')
      await turn()
      assert.deepEqual(t.vm.selectedKnowledgeIds, [])
    } finally {
      await t.end()
    }
  })

  await test('renderMessageContent replaces valid inline [n] citations, escapes title, skips code/pre/a/button, and preserves out-of-range [n]', async () => {
    const t = await fixture()
    try {
      const refs = [
        { knowledgeId: 1, fileId: 101, fileName: 'Doc "A" <1>', chunkIndex: 4, content: 'chunk-4', score: 0.9 },
        { knowledgeId: 2, fileId: 102, fileName: 'Doc B', content: 'chunk-b', score: 0.8 },
      ]
      const assistantMsg = {
        id: 'a1',
        role: 'assistant',
        content: 'See [1][2] and [9] and [0]; skip <code>arr[1]</code>, <pre><code>arr[2]</code></pre>, <a href="#">link[1]</a>, <button type="button">btn[2]</button>.',
        references: refs,
      }
      const rendered = t.vm.renderMessageContent(assistantMsg)
      assert.ok(rendered.includes('<button type="button" class="inline-cite-btn" data-cite-idx="0" title="chat.citeTooltip source=Doc &quot;A&quot; &lt;1&gt; #4">[1]</button>'))
      assert.ok(rendered.includes('<button type="button" class="inline-cite-btn" data-cite-idx="1" title="chat.citeTooltip source=Doc B">[2]</button>'))
      assert.ok(rendered.includes('and [9] and [0];'))
      assert.ok(rendered.includes('<code>arr[1]</code>'))
      assert.ok(rendered.includes('<pre><code>arr[2]</code></pre>'))
      assert.ok(rendered.includes('<a href="#">link[1]</a>'))
      assert.ok(rendered.includes('<button type="button">btn[2]</button>'))

      const userMsg = { id: 'u1', role: 'user', content: 'Question [1]', references: refs }
      assert.equal(t.vm.renderMessageContent(userMsg), 'Question [1]')

      const noRefsMsg = { id: 'a2', role: 'assistant', content: 'Answer [1]' }
      assert.equal(t.vm.renderMessageContent(noRefsMsg), 'Answer [1]')
    } finally {
      await t.end()
    }
  })

  await test('onMessageContentClick invokes openFile on valid citation button and ignores invalid targets', async () => {
    const t = await fixture()
    try {
      const msg = {
        id: 'a3',
        role: 'assistant',
        content: 'See [1][2]',
        references: [
          { knowledgeId: 1, fileId: 101, fileName: 'Doc A', chunkIndex: 1, content: 'chunk-a', score: 0.9 },
          { knowledgeId: 2, fileId: 102, fileName: 'Doc B', content: 'chunk-b', score: 0.8 },
        ],
      }
      t.vm.onMessageContentClick({ target: { getAttribute: (name) => (name === 'data-cite-idx' ? '1' : null) } }, msg)
      assert.equal(t.openFileCalls.length, 1)
      assert.deepEqual(t.openFileCalls[0], { id: 102, fileName: 'Doc B', locate: { content: 'chunk-b', query: '' } })

      // Clicking out-of-range or non-citation target does nothing
      t.vm.onMessageContentClick({ target: { getAttribute: (name) => (name === 'data-cite-idx' ? '9' : null) } }, msg)
      t.vm.onMessageContentClick({ target: { getAttribute: () => null } }, msg)
      assert.equal(t.openFileCalls.length, 1)
    } finally {
      await t.end()
    }
  })

  await test('retrieval meta pill renders summary badges and toggles detail panel on click', async () => {
    const t = await fixture()
    const walk = (node, list = []) => {
      if (!node) return list
      list.push(node)
      if (Array.isArray(node.children)) node.children.forEach(c => walk(c, list))
      return list
    }
    const textOf = node => {
      if (!node) return ''
      if (node.type === '#text') return node.text || ''
      if (typeof node.text === 'string') return node.text
      return (node.children || []).map(textOf).join('')
    }
    try {
      t.chatStore.messages = [
        { id: 'u-meta', role: 'user', content: 'follow-up question' },
        {
          id: 'a-meta',
          role: 'assistant',
          content: 'grounded answer',
          retrievalMeta: {
            vectorHits: 7,
            bm25Hits: 3,
            reranked: true,
            treeBoostHits: 2,
            finalCount: 4,
            cacheHit: false,
            scopedCount: 2,
            elapsedMs: 128,
            rewrittenQuery: 'expanded search term',
          },
        },
      ]
      await turn()
      const all = () => walk(t.host)
      const wrap = all().find(n => String(n.props?.class || '').includes('retrieval-meta-wrap'))
      assert.ok(wrap, 'retrieval-meta-wrap must render when retrievalMeta exists')
      const pill = all().find(n => n.type === 'button' && String(n.props?.class || '').includes('retrieval-meta-pill'))
      assert.ok(pill, 'retrieval-meta-pill button must render')
      const summary = textOf(pill)
      assert.ok(summary.includes('chat.metaHits n=4'))
      assert.ok(summary.includes('chat.metaRewritten'))
      assert.ok(summary.includes('chat.metaScoped n=2'))
      assert.ok(summary.includes('chat.metaElapsed ms=128'))
      assert.equal(all().some(n => String(n.props?.class || '').includes('retrieval-meta-detail')), false, 'detail must be collapsed initially')

      pill.props.onClick()
      await turn()
      const detail = all().find(n => String(n.props?.class || '').includes('retrieval-meta-detail'))
      assert.ok(detail, 'retrieval-meta-detail must expand on click')
      const detailText = textOf(detail)
      assert.ok(detailText.includes('chat.metaRewrittenQuery q=expanded search term'))
      assert.ok(detailText.includes('chat.metaVectorHits n=7'))
      assert.ok(detailText.includes('chat.metaBm25Hits n=3'))
      assert.ok(detailText.includes('chat.metaReranked'))
      assert.ok(detailText.includes('chat.metaTreeBoostHits n=2'))
      assert.ok(detailText.includes('chat.metaCacheMiss'))
      assert.ok(detailText.includes('chat.metaElapsed ms=128'))

      pill.props.onClick()
      await turn()
      assert.equal(all().some(n => String(n.props?.class || '').includes('retrieval-meta-detail')), false, 'detail must collapse on second click')
    } finally {
      await t.end()
    }
  })

  await test('deep-link query preselects valid unique knowledgeId (<=50), prefills q (<=2000), clears query via router.replace, and auth change does not reread old scope', async () => {
    const manyIds = Array.from({ length: 60 }, (_, i) => i + 1).join(',')
    const longQ = 'Q'.repeat(2100)
    const t = await fixture({
      token: 'A',
      query: { knowledgeId: `12,abc,0,-5,34,12,${manyIds}`, q: longQ, keep: 'yes' },
    })
    try {
      assert.equal(t.vm.selectedKnowledgeIds.length, 50)
      assert.equal(t.vm.selectedKnowledgeIds[0], 12)
      assert.equal(t.vm.selectedKnowledgeIds[1], 34)
      assert.ok(!t.vm.selectedKnowledgeIds.includes(0))
      assert.ok(!t.vm.selectedKnowledgeIds.includes(-5))
      assert.equal(t.vm.input.length, 2000)
      assert.equal(t.router.replaceCalls.length, 1)
      assert.deepEqual(t.route.query, { keep: 'yes' })

      t.vm.expandedRefMsgs = new Set(['m1'])
      t.vm.expandedMetaMsgs = new Set(['m2'])
      auth.setToken('B')
      await turn()
      assert.deepEqual(t.vm.selectedKnowledgeIds, [])
      assert.equal(t.vm.input, '')
      assert.equal(t.vm.expandedRefMsgs.size, 0)
      assert.equal(t.vm.expandedMetaMsgs.size, 0)
    } finally {
      await t.end()
    }
  })

  await test('signed-out mount does not consume deep-link query params', async () => {
    const t = await fixture({
      token: null,
      query: { knowledgeId: '7,8', q: 'secret question' },
    })
    try {
      assert.deepEqual(t.vm.selectedKnowledgeIds, [])
      assert.equal(t.vm.input, '')
      assert.equal(t.router.replaceCalls.length, 0)
      assert.deepEqual(t.route.query, { knowledgeId: '7,8', q: 'secret question' })
    } finally {
      await t.end()
    }
  })
} finally {
  await Promise.all(Object.values(entries).map(filename => rm(filename, { force: true })))
  delete globalThis.localStorage
}

const result = { total: cases.length, passed: cases.filter(c => c.passed).length, failed: cases.filter(c => !c.passed).length, cases }
await writeFile(path.join(out, 'results.json'), JSON.stringify(result, null, 2))
console.log(JSON.stringify({ total: result.total, passed: result.passed, failed: result.failed }))
if (result.failed) process.exitCode = 1
