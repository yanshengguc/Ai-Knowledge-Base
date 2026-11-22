// Actual auth.ts, tokenUsage.ts, and TokenUsageStrip.vue SFC (script + template) with controlled request/store/UI stubs.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, reactive, nextTick } from 'vue'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.TOKEN_USAGE_STRIP_OUTPUT_DIR || path.join(root, 'node_modules/.cache/token-usage-strip'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  tokenUsage: 'src/api/modules/tokenUsage.ts',
  TokenUsageStrip: 'src/views/chat/components/TokenUsageStrip.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/modules/tokenUsage': 'tokenUsage',
}

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: 'actual-token-usage-strip' })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: 'actual-token-usage-strip',
      compilerOptions: { bindingMetadata: script.bindings },
    })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (dependency === 'vue') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve('vue')))
    if (dependency === '@/api/request') return 'const request={get:(...args)=>globalThis.__tokenStripFixture.requestGet(...args)}'
    if (dependency === '@/stores/chat') return 'const useChatStore=()=>globalThis.__tokenStripFixture.chatStore'
    if (dependency === '@element-plus/icons-vue') return 'const DataLine={name:"DataLine",render:()=>null}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@/components/Tip.vue') return 'const Tip={props:["showAfter"],setup(_,{slots}){return()=>[slots.default?.(),slots.content?.()]}}'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}

const memory = () => {
  const map = new Map()
  return {
    getItem: key => map.get(key) ?? null,
    setItem: (key, value) => map.set(key, String(value)),
    removeItem: key => map.delete(key),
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
const usage = (todayTokens, monthCost, embeddingCost = 0) => ({
  chat: { todayTokens, monthTokens: todayTokens, monthCost },
  embedding: { monthTokens: 0, monthCost: embeddingCost },
  trend: [],
})
async function turn() {
  for (let i = 0; i < 30; i++) await Promise.resolve()
  await nextTick()
}
function detach(node) {
  if (node.parent) {
    const at = node.parent.children.indexOf(node)
    if (at >= 0) node.parent.children.splice(at, 1)
    node.parent = null
  }
}
const renderer = createRenderer({
  createElement: type => ({ type, props: {}, children: [], parent: null }),
  insert(node, parent, anchor) {
    detach(node)
    const at = anchor ? parent.children.indexOf(anchor) : -1
    parent.children.splice(at < 0 ? parent.children.length : at, 0, node)
    node.parent = parent
  },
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
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
function collectText(node) {
  if (!node) return ''
  if (node.type === '#text') return node.text || ''
  if (typeof node.text === 'string') return node.text
  return (node.children || []).map(collectText).join('')
}

const unhandled = []
const onUnhandled = reason => unhandled.push(reason)
process.on('unhandledRejection', onUnhandled)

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
  const { getTokenUsageSummary } = await import(urls.tokenUsage)
  const TokenUsageStrip = (await import(urls.TokenUsageStrip)).default

  function dispatchStorage(key, newValue = null, oldValue = null) {
    const event = new Event('storage')
    event.storageArea = globalThis.localStorage
    event.key = key
    event.newValue = newValue
    event.oldValue = oldValue
    globalThis.window.dispatchEvent(event)
  }

  function fixture(initialToken = 'A', { autoResolve = true } = {}) {
    globalThis.localStorage.clear()
    if (initialToken) auth.setToken(initialToken)
    else auth.clearToken()

    const t = {
      calls: [],
      plans: [],
      held: [],
      autoData: ok(usage(123, 0.1234)),
      chatStore: reactive({ sending: false }),
      rootNode: { type: 'root', children: [] },
      unsubs: [],
      app: null,
      state: null,
      requestGet(url, config) {
        const tokenAtCall = auth.getToken()
        const record = { url, config, token: tokenAtCall, signal: config?.signal }
        t.calls.push(record)
        const plan = t.plans.shift()
        if (plan) {
          plan.record = record
          return plan.promise
        }
        return autoResolve ? Promise.resolve(t.autoData) : Promise.reject(new Error('No plan'))
      },
      hold() {
        const plan = deferred()
        t.plans.push(plan)
        t.held.push(plan)
        return plan
      },
      mount() {
        const app = renderer.createApp(defineComponent({ setup: () => () => h(TokenUsageStrip) }))
        app.component('el-icon', SlotUI)
        app.mount(t.rootNode)
        t.app = app
        t.state = app._instance.subTree.component.setupState
        return t.state
      },
      unmount() {
        if (t.app) {
          t.app.unmount()
          t.app = null
        }
      },
      text() {
        return collectText(t.rootNode)
      },
      onAuthEarlier(fn) {
        const unsub = auth.onAuthChange(fn)
        t.unsubs.push(unsub)
        return unsub
      },
      async end() {
        t.unmount()
        for (const unsub of t.unsubs) unsub()
        t.held.forEach(p => p.resolve(ok(null)))
        await turn()
        delete globalThis.__tokenStripFixture
      },
    }
    globalThis.__tokenStripFixture = t
    return t
  }

  await test('1. getTokenUsageSummary forwards optional signal to request.get', async () => {
    const t = fixture('A')
    try {
      const controller = new AbortController()
      await getTokenUsageSummary(controller.signal)
      assert.equal(t.calls.length, 1)
      assert.equal(t.calls[0].url, '/token-usage/summary')
      assert.deepEqual(t.calls[0].config, { signal: controller.signal })
    } finally {
      await t.end()
    }
  })

  await test('2. mount with valid token loads summary and displays today tokens & month cost', async () => {
    const t = fixture('A')
    try {
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)
      assert.equal(t.calls[0].token, 'A')
      assert.equal(state.summary.chat.todayTokens, 123)
      assert.ok(t.text().includes('123'))
      assert.ok(t.text().includes('¥0.12'))
    } finally {
      await t.end()
    }
  })

  await test('3. mount with empty token sends ZERO requests and keeps summary === null', async () => {
    const t = fixture(null)
    try {
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 0)
      assert.equal(state.summary, null)
      assert.equal(t.text(), '')
    } finally {
      await t.end()
    }
  })

  await test('4. normal chat turn (sending: false -> true -> false) refreshes summary once', async () => {
    const t = fixture('A')
    try {
      t.autoData = ok(usage(100, 0.05))
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)
      assert.ok(t.text().includes('100'))

      t.autoData = ok(usage(250, 0.25))
      t.chatStore.sending = true
      await turn()
      assert.equal(t.calls.length, 1)
      t.chatStore.sending = false
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(state.summary.chat.todayTokens, 250)
      assert.ok(t.text().includes('250'))
      assert.ok(t.text().includes('¥0.25'))
    } finally {
      await t.end()
    }
  })

  await test('5. logout during streaming (both listener orders) clears summary and sends ZERO anonymous GETs', async () => {
    // Order A: clearToken() before chatStore.sending = false
    {
      const t = fixture('A')
      try {
        t.autoData = ok(usage(123, 0.1234))
        const state = t.mount()
        await turn()
        assert.equal(t.calls.length, 1)
        assert.equal(state.summary.chat.todayTokens, 123)

        t.chatStore.sending = true
        await turn()
        auth.clearToken()
        t.chatStore.sending = false
        await turn()

        assert.equal(state.summary, null)
        assert.equal(t.text(), '')
        assert.equal(t.calls.length, 1, 'Expected zero anonymous GETs on clearToken() -> sending=false')
        assert.equal(t.calls.filter(c => !c.token).length, 0)
      } finally {
        await t.end()
      }
    }

    // Order B: earlier onAuthChange listener sets chatStore.sending = false synchronously (like Chat.vue)
    {
      const t = fixture('A')
      try {
        t.autoData = ok(usage(123, 0.1234))
        t.onAuthEarlier(() => {
          t.chatStore.sending = false
        })
        const state = t.mount()
        await turn()
        assert.equal(t.calls.length, 1)

        t.chatStore.sending = true
        await turn()
        auth.clearToken()
        await turn()

        assert.equal(state.summary, null)
        assert.equal(t.text(), '')
        assert.equal(t.calls.length, 1, 'Expected zero anonymous GETs when earlier onAuthChange clears sending')
        assert.equal(t.calls.filter(c => !c.token).length, 0)
      } finally {
        await t.end()
      }
    }
  })

  await test('6. cross-tab switch A -> B while idle clears A summary, aborts in-flight A GET, and issues ONE B GET', async () => {
    const t = fixture('A')
    try {
      const state = t.mount()
      await turn()
      assert.equal(state.summary.chat.todayTokens, 123)

      // Start an in-flight refresh for Account A
      const heldA = t.hold()
      t.chatStore.sending = true
      await turn()
      t.chatStore.sending = false
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(heldA.record.signal?.aborted, false)

      // Cross-tab switch to Account B via storage event
      const heldB = t.hold()
      globalThis.localStorage.setItem('akb_token', 'B')
      dispatchStorage('akb_token', 'B', 'A')

      assert.equal(state.summary, null, 'Account A summary must clear immediately on cross-tab switch')
      assert.equal(heldA.record.signal?.aborted, true, 'In-flight Account A GET must be aborted')
      await turn()

      const bCalls = t.calls.filter(c => c.token === 'B')
      assert.equal(bCalls.length, 1, 'Exactly ONE GET must be issued for Account B')

      heldB.resolve(ok(usage(456, 0.5678)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 456)
      assert.ok(t.text().includes('456'))
      assert.ok(t.text().includes('¥0.57'))
    } finally {
      await t.end()
    }
  })

  await test('7. cross-tab switch A -> B while streaming clears A summary and issues ONLY ONE GET for B', async () => {
    const t = fixture('A')
    try {
      t.onAuthEarlier(() => {
        t.chatStore.sending = false
      })
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)

      t.chatStore.sending = true
      await turn()

      const heldB = t.hold()
      globalThis.localStorage.setItem('akb_token', 'B')
      dispatchStorage('akb_token', 'B', 'A')

      assert.equal(state.summary, null)
      await turn()

      const bCalls = t.calls.filter(c => c.token === 'B')
      assert.equal(bCalls.length, 1, 'Must issue only ONE GET for B even when sending transitions true -> false')

      heldB.resolve(ok(usage(789, 0.89)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 789)
    } finally {
      await t.end()
    }
  })

  await test('8. cross-tab localStorage.clear() + same-token restore aborts old GET, clears stale summary, and reloads cleanly', async () => {
    const t = fixture('A')
    try {
      t.autoData = ok(usage(111, 0.11))
      const state = t.mount()
      await turn()
      assert.equal(state.summary.chat.todayTokens, 111)

      const heldOld = t.hold()
      t.chatStore.sending = true
      await turn()
      t.chatStore.sending = false
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(heldOld.record.signal?.aborted, false)

      const heldNew = t.hold()
      globalThis.localStorage.clear()
      globalThis.localStorage.setItem('akb_token', 'A')
      dispatchStorage(null, null, null)

      assert.equal(heldOld.record.signal?.aborted, true)
      assert.equal(state.summary, null)
      await turn()
      assert.equal(t.calls.length, 3)

      heldNew.resolve(ok(usage(222, 0.22)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 222)

      // Late resolution of aborted GET cannot overwrite
      heldOld.resolve(ok(usage(111, 0.11)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 222)
    } finally {
      await t.end()
    }
  })

  await test('9. overlapping refresh race: slow GET #1 aborted and late resolution cannot overwrite faster GET #2', async () => {
    const t = fixture('A')
    try {
      const slow1 = t.hold()
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)
      assert.equal(slow1.record.signal?.aborted, false)

      const fast2 = t.hold()
      t.chatStore.sending = true
      await turn()
      t.chatStore.sending = false
      await turn()

      assert.equal(t.calls.length, 2)
      assert.equal(slow1.record.signal?.aborted, true)
      assert.equal(fast2.record.signal?.aborted, false)

      fast2.resolve(ok(usage(500, 0.5)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 500)

      // Even if mock ignores abort and resolves late with old values:
      slow1.resolve(ok(usage(100, 0.1)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 500)
    } finally {
      await t.end()
    }
  })

  await test('10. late Account A response resolving after Account B switch cannot write into Account B state', async () => {
    const t = fixture('A')
    try {
      const heldA = t.hold()
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)

      const heldB = t.hold()
      auth.setToken('B')
      await turn()
      assert.equal(state.summary, null)

      // Even if mock ignores abort and resolves Account A late:
      heldA.resolve(ok(usage(999, 9.99)))
      await turn()
      assert.equal(state.summary, null, 'Late Account A response must not populate Account B state')

      heldB.resolve(ok(usage(321, 0.32)))
      await turn()
      assert.equal(state.summary.chat.todayTokens, 321)
    } finally {
      await t.end()
    }
  })

  await test('11. unmount while GET is in-flight aborts signal, unsubscribes auth, and ignores late responses', async () => {
    const t = fixture('A')
    try {
      const held = t.hold()
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)
      assert.equal(held.record.signal?.aborted, false)

      t.unmount()
      assert.equal(held.record.signal?.aborted, true, 'Unmount must abort in-flight GET')

      held.resolve(ok(usage(888, 0.88)))
      await turn()
      assert.equal(state.summary, null, 'Late response after unmount must be ignored')

      auth.setToken('B')
      t.chatStore.sending = true
      await turn()
      t.chatStore.sending = false
      await turn()
      assert.equal(t.calls.length, 1, 'Subsequent auth/sending changes after unmount must send ZERO requests')
    } finally {
      await t.end()
    }
  })

  await test('12. API error / non-200 response fails silently without unhandled rejection and stays alive for next refresh', async () => {
    const t = fixture('A')
    try {
      const failPlan = t.hold()
      const state = t.mount()
      await turn()
      assert.equal(t.calls.length, 1)

      failPlan.reject(new Error('Synthetic 500 error'))
      await turn()
      assert.equal(state.summary, null)
      assert.equal(unhandled.length, 0)

      t.autoData = ok(usage(654, 0.65))
      t.chatStore.sending = true
      await turn()
      t.chatStore.sending = false
      await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(state.summary.chat.todayTokens, 654)
      assert.equal(unhandled.length, 0)
    } finally {
      await t.end()
    }
  })

  assert.equal(unhandled.length, 0, `Unexpected unhandledRejections: ${unhandled}`)
} finally {
  process.off('unhandledRejection', onUnhandled)
  for (const filename of Object.values(entries)) await rm(filename, { force: true })
  delete globalThis.localStorage
  delete globalThis.window
}

console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
