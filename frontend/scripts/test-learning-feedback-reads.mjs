// Actual LearningFeedback SFC, Vue/Pinia, auth/request/learning APIs; only the HTTP adapter is synthetic.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { createHash } from 'node:crypto'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick } from 'vue'
import { createPinia } from 'pinia'
import { AxiosHeaders } from 'axios'
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.FEEDBACK_READ_OUTPUT_DIR || path.join(root, 'node_modules/.cache/feedback-read-logic'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', learning: 'src/api/learning.ts', requestId: 'src/utils/requestId.ts', userApi: 'src/api/modules/user.ts', user: 'src/stores/user.ts', Feedback: 'src/features/learning/LearningFeedback.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/learning': 'learning', '@/utils/requestId': 'requestId', '@/api/modules/user': 'userApi', '@/stores/user': 'user' }
const sourceSha256 = {}
for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  sourceSha256[relative] = createHash('sha256').update(await readFile(filename)).digest('hex')
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: `actual-feedback-${name}` })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: `actual-feedback-${name}`, compilerOptions: { bindingMetadata: script.bindings } })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component=') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'pinia', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:path=>globalThis.__feedbackFixture.routes.push(path)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const m = new Map(); return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k), clear: () => m.clear() } }
globalThis.localStorage = memory()
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const ok = data => ({ code: 200, message: 'success', data })
const record = (id = 501) => ({ id, userId: 1, nodeId: 11, fileId: 101, title: 'Owned record', question: 'Explain ownership', answer: 'Check owner', referenceRevealed: true, referenceAnswer: 'Check owner', answeredAfterReveal: false, sourceState: 'current', criteriaState: 'available', criteria: [{ point: 'Ownership', chunkId: 1001, quote: 'Check owner' }], createdAt: '2026-10-01T00:00:00', answeredAt: '2026-10-02T00:00:00', sources: [{ fileId: 101, chunkId: 1001, content: 'Check owner', hash: 'fixture' }] })
const result = () => ({ recordId: 501, userId: 1, promptVersion: 'v1', model: 'synthetic', sourceState: 'current', overall: 'acceptable', summary: 'Owned summary', followUp: '', items: [{ criterionIndex: 1, point: 'Ownership', chunkId: 1001, status: 'supported', answerQuote: 'Check owner', sourceQuote: 'Check owner', reason: 'Matches source' }] })
const saved = (state = 'SUCCEEDED', questioned = false) => ({ recordId: 501, userId: 1, requestId: '11111111-1111-4111-8111-111111111111', state, questioned, createdAt: '2026-10-01T00:00:00', completedAt: state === 'SUCCEEDED' ? '2026-10-02T00:00:00' : null, feedback: state === 'SUCCEEDED' ? result() : null })
async function turn() { for (let n = 0; n < 60; n++) await Promise.resolve(); await nextTick() }
function detach(n) { if (n.parent) { const i = n.parent.children.indexOf(n); if (i >= 0) n.parent.children.splice(i, 1); n.parent = null } }
const renderer = createRenderer({ createElement: type => ({ type, props: {}, children: [], parent: null }), insert(n, p, a) { detach(n); const i = a ? p.children.indexOf(a) : -1; p.children.splice(i < 0 ? p.children.length : i, 0, n); n.parent = p }, remove: detach, setElementText(n, text) { n.text = text; n.children = [] }, createText: text => ({ type: '#text', text, props: {}, children: [] }), setText: (n, text) => { n.text = text }, createComment: () => ({ type: '#comment', props: {}, children: [] }), setComment() {}, parentNode: n => n.parent, nextSibling: n => n.parent?.children[n.parent.children.indexOf(n) + 1], patchProp: (n, key, _old, v) => { n.props[key] = v } })
const SlotUI = defineComponent({ setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })
function nodes(n) { return [n, ...(n.children || []).flatMap(nodes)] }
function text(n) { return n.text || (n.children || []).map(text).join('') }
const cases = []
async function test(name, fn) {
  try { await fn(); cases.push({ name, passed: true }); console.log('PASS ' + name) }
  catch (error) { cases.push({ name, passed: false, error: error.stack }); console.error('FAIL ' + name + ': ' + error.stack) }
}
const statusKey = 'get /learning/feedback/status'
const historyKey = 'get /learning/feedback/history/status'
const savedKey = 'get /learning/records/501/feedback/saved'
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default
  const Feedback = (await import(urls.Feedback)).default, users = await import(urls.user)
  async function fixture(options = {}) {
    globalThis.localStorage = memory(); auth.setToken('A')
    const t = { calls: [], messages: [], routes: [], plans: new Map(), held: [], saved: options.saved ?? null }
    globalThis.__feedbackFixture = t
    globalThis.ElMessage = { error: value => t.messages.push(value) }
    const events = new EventTarget()
    globalThis.window = { addEventListener: events.addEventListener.bind(events), removeEventListener: events.removeEventListener.bind(events) }
    t.storage = (key, storageArea = localStorage) => { const e = new Event('storage'); Object.assign(e, { key, storageArea, newValue: key ? storageArea.getItem(key) : null }); events.dispatchEvent(e) }
    globalThis.sessionStorage = memory()
    t.hold = key => { const gate = deferred(), queue = t.plans.get(key) || []; queue.push(gate); t.plans.set(key, queue); t.held.push(gate); return gate }
    if (options.hold) t.initial = t.hold(options.hold)
    request.defaults.adapter = async config => {
      const key = config.method + ' ' + config.url
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      t.calls.push({ key, body, config })
      let wire
      if (key === statusKey) wire = ok(options.enabled !== false)
      else if (key === historyKey) wire = ok({ enabled: options.history !== false, available: options.available !== false })
      else if (key === savedKey) wire = ok(t.saved)
      else if (key === 'post /learning/records/501/feedback/saved') { assert.deepEqual(Object.keys(body), ['requestId']); wire = ok(saved()) }
      else if (key === 'post /learning/records/501/feedback') wire = ok(result())
      else if (key === 'put /learning/records/501/feedback/saved/questioned') { assert.deepEqual(Object.keys(body), ['questioned']); wire = ok(saved('SUCCEEDED', body.questioned)) }
      else throw Error('Uncontrolled synthetic API ' + key)
      const plan = t.plans.get(key)?.shift()
      if (plan) { plan.config = config; const value = await plan.promise; if (value !== 'default') wire = value }
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    const pinia = createPinia(), app = renderer.createApp(Feedback, { record: record() })
    app.use(pinia); app.component('el-button', SlotUI)
    t.user = users.useUserStore(pinia)
    const host = { type: 'root', children: [] }; app.mount(host)
    t.s = app._instance.setupState
    t.click = key => { const found = nodes(host).find(n => n.type === 'button' && text(n) === key); assert.ok(found, 'Actual template button ' + key); return found.props.onClick() }
    t.count = key => t.calls.filter(c => c.key === key).length
    t.unmount = () => { if (!t.unmounted) { app.unmount(); t.unmounted = true } }
    t.end = async () => { t.unmount(); t.held.forEach(g => g.resolve('default')); await turn(); pinia._s.forEach(store => store.$dispose()) }
    await turn(); return t
  }
  for (const key of [statusKey, historyKey, savedKey]) await test('unmount cancels owned ' + key + ' before stale business 401', async () => {
    const t = await fixture({ hold: key })
    try {
      assert.ok(t.initial.config, 'real Axios adapter must have entered held GET')
      t.unmount(); const wasAborted = t.initial.config.signal?.aborted === true
      t.initial.resolve({ code: 401, message: 'Old feedback read', data: null }); await turn()
      assert.equal(auth.getToken(), 'A'); assert.deepEqual(t.routes, []); assert.deepEqual(t.messages, [])
      assert.equal(wasAborted, true); assert.equal(t.count(historyKey), key === statusKey ? 0 : 1)
    } finally { await t.end() }
  })
  await test('status replacement uses one signal for both steps; late first chain cannot start saved read', async () => {
    const t = await fixture({ hold: historyKey })
    try {
      const first = t.calls.find(c => c.key === statusKey), old = t.initial
      const later = t.hold(historyKey); t.s.loadStatus(); await turn()
      old.resolve(ok({ enabled: true, available: true })); await turn()
      assert.equal(t.count(savedKey), 0); assert.equal(t.s.statusLoading, true)
      assert.equal(first.config.signal, old.config.signal); assert.equal(old.config.signal?.aborted, true)
      later.resolve('default'); await turn(); assert.equal(t.count(savedKey), 1); assert.equal(t.s.statusLoading, false)
      assert.equal(t.calls.filter(c => c.key === statusKey)[1].config.signal, later.config.signal)
    } finally { await t.end() }
  })
  for (const channel of ['status', 'saved']) await test('same token new auth generation rejects post-shared ' + channel + ' result', async () => {
    const t = await fixture()
    const gate = deferred(), entered = deferred(); let armed = true
    const interceptor = request.interceptors.response.use(async response => {
      if (armed) { armed = false; entered.resolve(); await gate.promise }
      return response
    })
    try {
      const done = channel === 'status' ? t.s.loadStatus() : t.s.refreshSaved()
      await entered.promise
      // Already unwrapped Result: Axios transport cancellation alone cannot guard this window.
      auth.beginAuthAttempt()
      gate.resolve(); await done; await turn()
      if (channel === 'status') assert.equal(t.s.enabled, false, 'old unwrapped true cannot enable a new auth attempt')
      else assert.equal(t.s.historyReadConfirmed, false, 'old unwrapped null cannot authorize generation')
      assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, [])
    } finally { gate.resolve(); request.interceptors.response.eject(interceptor); await t.end() }
  })
  await test('same-byte setToken invalidates owned reads even when Pinia token string is unchanged', async () => {
    const t = await fixture({ hold: statusKey })
    try {
      const before = t.count(statusKey); auth.setToken('A'); await turn()
      const cancelled = t.initial.config.signal?.aborted
      t.initial.resolve(ok(false)); await turn()
      assert.equal(t.s.enabled, true); assert.equal(t.count(statusKey), before + 1); assert.equal(cancelled, true)
    } finally { await t.end() }
  })
  await test('native-shaped localStorage clear+same-byte restore cancels old read; unrelated storage keeps current read', async () => {
    const t = await fixture({ hold: savedKey })
    try {
      const before = t.calls.length; t.storage(null, sessionStorage); t.storage('unrelated'); await turn()
      assert.equal(t.calls.length, before); assert.notEqual(t.initial.config.signal?.aborted, true)
      localStorage.clear(); localStorage.setItem('akb_token', 'A'); t.storage(null); await turn()
      const cancelled = t.initial.config.signal?.aborted
      t.initial.resolve(ok(saved())); await turn()
      assert.equal(t.s.feedback, null); assert.equal(cancelled, true); assert.equal(t.s.historyReadConfirmed, true)
      assert.equal(t.count(savedKey), 2); assert.equal(auth.getToken(), 'A')
    } finally { await t.end() }
  })
  await test('post-shared old saved finally cannot release a newer in-flight generation write or pending UUID', async () => {
    const t = await fixture(), gate = deferred(), entered = deferred(); let armed = true
    const interceptor = request.interceptors.response.use(async response => { if (armed) { armed = false; entered.resolve(); await gate.promise } return response })
    try {
      const old = t.s.refreshSaved(); await entered.promise
      // A genuine new identity generation clears the prior read UI, then rechecks saved state.
      auth.setToken('A'); await turn()
      const post = t.hold('post /learning/records/501/feedback/saved')
      const write = t.click('learning.feedbackHistoryGenerate'); await turn()
      const uuid = t.s.pendingRequest; assert.match(uuid, /^[\da-f-]{36}$/i)
      gate.resolve(); await old; await turn()
      assert.equal(t.s.busy, true); assert.equal(t.s.pendingRequest, uuid)
      assert.equal(post.config.signal, undefined, 'issued write is not owned by any read controller')
      post.resolve('default'); await write; await turn()
      assert.equal(t.s.busy, false); assert.equal(t.s.feedback.summary, 'Owned summary')
      assert.equal(t.count('post /learning/records/501/feedback/saved'), 1)
    } finally { gate.resolve(); request.interceptors.response.eject(interceptor); await t.end() }
  })
  for (const method of ['post', 'put']) await test('unmount never aborts or repeats issued ' + method + ' feedback write', async () => {
    const t = await fixture({ saved: method === 'put' ? saved() : null })
    const key = method + ' /learning/records/501/feedback/saved' + (method === 'put' ? '/questioned' : '')
    try {
      const held = t.hold(key)
      const done = t.click(method === 'put' ? 'learning.feedbackQuestion' : 'learning.feedbackHistoryGenerate'); await turn()
      assert.equal(t.count(key), 1); t.unmount()
      held.resolve('default'); await done; await turn()
      assert.equal(held.config.signal, undefined); assert.equal(t.count(key), 1)
    } finally { await t.end() }
  })
  await test('current status/saved failures retain explicit retry and current controls', async () => {
    const t = await fixture({ hold: statusKey })
    try {
      t.initial.resolve({ code: 503, message: 'Current status failure', data: null }); await turn()
      assert.equal(t.s.statusError, 'Current status failure'); assert.equal(t.s.statusLoading, false)
      t.click('common.retry'); await turn(); assert.equal(t.s.canGenerate, true)
      const fail = t.hold(savedKey); const done = t.click('learning.feedbackHistoryRefresh'); await turn()
      fail.resolve({ code: 503, message: 'Current saved failure', data: null }); await done; await turn()
      assert.equal(t.s.errorMessage, 'Current saved failure'); assert.equal(t.s.busy, false); assert.equal(t.s.canGenerate, false)
      await t.click('learning.feedbackHistoryRefresh'); await turn(); assert.equal(t.s.canGenerate, true)
      assert.deepEqual(t.messages, ['Current status failure', 'Current saved failure'])
    } finally { await t.end() }
  })
  for (const options of [{ enabled: false }, { available: false }, { saved: saved('PENDING') }, { saved: saved('UNKNOWN') }, { saved: saved('FAILED') }]) await test('normal disabled/unavailable/persistent state ' + (options.saved?.state ?? JSON.stringify(options)), async () => {
    const t = await fixture(options)
    try {
      assert.equal(t.s.busy, false); assert.equal(t.s.statusLoading, false)
      assert.equal(t.calls.filter(c => c.key.startsWith('post ')).length, 0)
      if (options.saved || options.available === false) assert.equal(t.s.canGenerate, false)
      if (options.enabled === false) assert.equal(t.s.enabled, false)
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })
  await test('same-user profile hydration (null -> record.userId) preserves in-flight non-history POST feedback', async () => {
    const t = await fixture({ history: false })
    try {
      assert.equal(t.user.id, null)
      const post = t.hold('post /learning/records/501/feedback')
      const done = t.click('learning.feedbackGenerate'); await turn()
      assert.equal(t.s.busy, true)
      const statusCount = t.count(statusKey)
      t.user.id = 1; await turn()
      assert.equal(t.count(statusKey), statusCount)
      assert.equal(t.s.busy, true)
      post.resolve('default'); await done; await turn()
      assert.equal(t.s.feedback?.summary, 'Owned summary')
      assert.equal(t.s.busy, false)
    } finally { await t.end() }
  })
  await test('same-user profile hydration preserves in-flight saved POST feedback and rendered feedback without redundant GET', async () => {
    const t = await fixture({ history: true })
    try {
      assert.equal(t.user.id, null)
      const post = t.hold('post /learning/records/501/feedback/saved')
      const done = t.click('learning.feedbackHistoryGenerate'); await turn()
      const statusCount = t.count(statusKey), savedCount = t.count(savedKey)
      t.user.id = 1; await turn()
      post.resolve('default'); await done; await turn()
      assert.equal(t.s.feedback?.summary, 'Owned summary')
      assert.equal(t.s.busy, false)
      assert.equal(t.count(statusKey), statusCount)
      assert.equal(t.count(savedKey), savedCount)
    } finally { await t.end() }
    const rendered = await fixture({ saved: saved() })
    try {
      assert.equal(rendered.user.id, null)
      assert.equal(rendered.s.feedback?.summary, 'Owned summary')
      const statusCount = rendered.count(statusKey)
      rendered.user.id = 1; await turn()
      assert.equal(rendered.s.feedback?.summary, 'Owned summary')
      assert.equal(rendered.count(statusKey), statusCount)
    } finally { await rendered.end() }
  })
  await test('same-user profile hydration preserves in-flight questioned PUT', async () => {
    const t = await fixture({ saved: saved('SUCCEEDED', false) })
    try {
      assert.equal(t.user.id, null)
      const put = t.hold('put /learning/records/501/feedback/saved/questioned')
      const done = t.click('learning.feedbackQuestion'); await turn()
      t.user.id = 1; await turn()
      put.resolve('default'); await done; await turn()
      assert.equal(t.s.questioned, true)
      assert.equal(t.s.questionBusy, false)
    } finally { await t.end() }
  })
  await test('different-user profile hydration (null -> other userId) still clears rendered and in-flight feedback', async () => {
    const t = await fixture({ history: false })
    try {
      assert.equal(t.user.id, null)
      const post = t.hold('post /learning/records/501/feedback')
      const done = t.s.generate(); await turn()
      t.user.id = 2; await turn()
      assert.equal(t.s.eligible, false)
      assert.equal(t.s.busy, false)
      assert.equal(t.s.feedback, null)
      post.resolve('default'); await done; await turn()
      assert.equal(t.s.feedback, null)
    } finally { await t.end() }
  })
  await test('non-null userStore.id change (1 -> null or 1 -> 2) still clears rendered feedback', async () => {
    const t = await fixture({ saved: saved() })
    try {
      t.user.id = 1; await turn()
      assert.equal(t.s.feedback?.summary, 'Owned summary')
      const statusCount = t.count(statusKey), reload = t.hold(statusKey)
      t.user.id = null; await turn()
      assert.equal(t.s.feedback, null)
      assert.equal(t.count(statusKey), statusCount + 1)
      reload.resolve('default'); await turn()
      t.user.id = 1; await turn()
      assert.equal(t.s.feedback?.summary, 'Owned summary')
      t.user.id = 2; await turn()
      assert.equal(t.s.feedback, null)
      assert.equal(t.s.eligible, false)
    } finally { await t.end() }
  })
  await test('same-user profile hydration after stale auth generation still clears and reloads', async () => {
    const t = await fixture({ saved: saved() })
    try {
      assert.equal(t.user.id, null)
      assert.equal(t.s.feedback?.summary, 'Owned summary')
      const statusCount = t.count(statusKey)
      auth.beginAuthAttempt()
      t.user.id = 1; await turn()
      assert.equal(t.count(statusKey), statusCount + 1)
    } finally { await t.end() }
  })
} finally {
  for (const file of Object.values(entries)) await rm(file, { force: true })
  delete globalThis.localStorage; delete globalThis.sessionStorage; delete globalThis.window; delete globalThis.ElMessage; delete globalThis.__feedbackFixture
}
const receipt = { source_sha256: sourceSha256, total: cases.length, passed: cases.filter(c => c.passed).length, failed: cases.filter(c => !c.passed).length, cases }
await writeFile(path.join(out, 'results.json'), JSON.stringify(receipt, null, 2))
console.log(JSON.stringify({ total: receipt.total, passed: receipt.passed, failed: receipt.failed }))
if (receipt.failed) process.exitCode = 1
