// Actual Review -> LearningAnswerAttempts SFCs, Vue/Pinia, auth/request/learning APIs.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick } from 'vue'
import { createPinia } from 'pinia'
import { AxiosHeaders } from 'axios'
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.LEARNING_ATTEMPT_DRAFT_OUTPUT_DIR || path.join(root, 'node_modules/.cache/learning-attempt-drafts'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', learning: 'src/api/learning.ts', requestId: 'src/utils/requestId.ts', attemptDraftKey: 'src/features/learning/attemptDraftKey.ts', userApi: 'src/api/modules/user.ts', user: 'src/stores/user.ts', Review: 'src/views/learning/Review.vue', Attempts: 'src/features/learning/LearningAnswerAttempts.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/learning': 'learning', '@/utils/requestId': 'requestId', '@/features/learning/attemptDraftKey': 'attemptDraftKey', '@/api/modules/user': 'userApi', '@/stores/user': 'user', '@/features/learning/LearningAnswerAttempts.vue': 'Attempts' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = name === 'Attempts' && process.env.LEARNING_ATTEMPT_DRAFT_SOURCE_BEFORE ? path.join(process.env.LEARNING_ATTEMPT_DRAFT_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: `actual-attempt-${name}` })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: `actual-attempt-${name}`, compilerOptions: { bindingMetadata: script.bindings } })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component=') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'pinia', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:path=>globalThis.__attemptFixture.routes.push(path)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency.endsWith('/LearningCriteria.vue') || dependency.endsWith('/LearningFeedback.vue')) return `const ${line.match(/^import\s+(\w+)/)[1]}={render:()=>null}`
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const m = new Map(); return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) } }
globalThis.localStorage = memory()
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const ok = data => ({ code: 200, message: 'success', data })
const raw = '  My current answer\n精确原文 📝  ', stale = 'Older stored answer'
const record = id => ({ id, userId: 1, nodeId: id, fileId: 101, title: `Question ${id}`, question: `Explain ${id}`, answer: 'First immutable answer', referenceRevealed: false, referenceAnswer: null, answeredAfterReveal: false, sourceState: 'current', criteriaState: 'legacy', criteria: null, createdAt: '2026-10-01T00:00:00', answeredAt: '2026-10-02T00:00:00', sources: [{ fileId: 101, chunkId: id, content: 'Owned source', hash: 'fixture' }] })
async function turn() { for (let n = 0; n < 60; n++) await Promise.resolve(); await nextTick() }
function detach(n) { if (n.parent) { const i = n.parent.children.indexOf(n); if (i >= 0) n.parent.children.splice(i, 1); n.parent = null } }
const renderer = createRenderer({ createElement: type => ({ type, props: {}, children: [], parent: null }), insert(n, p, a) { detach(n); const i = a ? p.children.indexOf(a) : -1; p.children.splice(i < 0 ? p.children.length : i, 0, n); n.parent = p }, remove: detach, setElementText(n, text) { n.text = text; n.children = [] }, createText: text => ({ type: '#text', text, props: {}, children: [] }), setText: (n, text) => { n.text = text }, createComment: () => ({ type: '#comment', props: {}, children: [] }), setComment() {}, parentNode: n => n.parent, nextSibling: n => n.parent?.children[n.parent.children.indexOf(n) + 1], patchProp: (n, key, _old, v) => { n.props[key] = v } })
const SlotUI = defineComponent({ setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })
const InputUI = defineComponent({ props: ['modelValue'], setup: (props, { attrs }) => () => h('textarea', { ...attrs, value: props.modelValue }) })
function instances(vnode, result = []) { if (!vnode) return result; if (vnode.component) { result.push(vnode.component); instances(vnode.component.subTree, result) } if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, result)); return result }
function nodes(n) { return [n, ...(n.children || []).flatMap(nodes)] }
function text(n) { return n.text || (n.children || []).map(text).join('') }
const cases = []
async function test(name, fn) { try { await fn(); cases.push({ name, passed: true }); console.log(`PASS ${name}`) } catch (error) { cases.push({ name, passed: false, error: error.stack }); console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, Review = (await import(urls.Review)).default, Attempts = (await import(urls.Attempts)).default, users = await import(urls.user)
  async function fixture(mode = 'normal', options = {}) {
    globalThis.localStorage = memory(); if (options.noAuth) auth.clearToken(); else auth.setToken('A')
    const store = memory(), t = { calls: [], messages: [], routes: [], records: new Map([[501, record(501)], [502, record(502)]]), due: [501, 502], receipts: new Map(), held: [], plans: new Map(), mode, writeFail: false }
    globalThis.__attemptFixture = t
    globalThis.ElMessage = { error: value => t.messages.push(value) }
    globalThis.window = { addEventListener() {}, removeEventListener() {} }
    globalThis.sessionStorage = { getItem(key) { if (t.mode === 'blocked') throw new Error('Storage blocked'); return store.getItem(key) }, setItem(key, value) { if (t.mode === 'blocked' || t.writeFail) throw new Error('Storage write failed'); store.setItem(key, value) }, removeItem(key) { if (t.mode === 'blocked') throw new Error('Storage blocked'); store.removeItem(key) } }
    if (mode === 'stale') { store.setItem('aikb.learning.reanswer.v1:1:501', JSON.stringify({ draft: stale, pending: null })); t.writeFail = true }
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`, body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      t.calls.push({ key, body, config }); let wire
      const match = config.url.match(/^\/learning\/records\/(\d+)(\/attempts|\/reveal)?$/), id = Number(match?.[1])
      if (key === 'get /learning/records/attempts/status') wire = ok(true)
      else if (key === 'get /learning/review') wire = ok(t.due.map(id => ({ recordId: id, knowledgeId: 1, fileId: 101, fileName: 'Study.md', title: `Question ${id}`, question: `Explain ${id}`, lastAnsweredAt: '2026-10-02T00:00:00', dueAt: '2026-10-03T00:00:00' })))
      else if (match && !match[2] && config.method === 'get') wire = ok({ ...t.records.get(id) })
      else if (match?.[2] === '/reveal' && config.method === 'post') { const updated = { ...t.records.get(id), referenceRevealed: true, referenceAnswer: 'Recorded explanation' }; t.records.set(id, updated); wire = ok({ ...updated }) }
      else if (match?.[2] === '/attempts' && config.method === 'get') wire = ok([...t.receipts.values()].filter(row => row.recordId === id))
      else if (match?.[2] === '/attempts' && config.method === 'post') {
        assert.deepEqual(Object.keys(body).sort(), ['answer', 'requestId']); assert.match(body.requestId, /^[\da-f-]{36}$/i)
        const receiptKey = `${id}:${body.requestId.toLowerCase()}`, existing = t.receipts.get(receiptKey)
        if (existing && existing.answer !== body.answer) wire = { code: 409, message: 'Immutable answer conflict' }
        else { if (!existing) t.receipts.set(receiptKey, { id: 900 + t.receipts.size, recordId: id, requestId: body.requestId.toLowerCase(), answer: body.answer, answeredAfterReveal: t.records.get(id).referenceRevealed, answeredAt: `2026-11-01T00:00:0${t.receipts.size}` }); wire = ok({ ...t.receipts.get(receiptKey) }); t.due = t.due.filter(value => value !== id) }
      } else throw new Error(`Unknown synthetic API ${key}`)
      const plan = t.plans.get(key)?.shift()
      if (plan) { plan.config = config; plan.body = body; const replacement = await plan.promise; if (replacement !== 'default') wire = replacement }
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    t.hold = key => { const p = deferred(), queue = t.plans.get(key) || []; queue.push(p); t.plans.set(key, queue); t.held.push(p); return p }
    t.count = key => t.calls.filter(call => call.key === key).length
    t.writes = () => t.calls.filter(call => /^post \/learning\/records\/\d+\/attempts$/.test(call.key))
    const app = renderer.createApp(options.directChild ? defineComponent({ setup: () => () => h(Attempts, { record: record(501) }) }) : Review), pinia = createPinia(); app.use(pinia); app.component('el-button', SlotUI); app.component('el-input', InputUI); t.user = users.useUserStore(pinia)
    const host = { type: 'root', children: [] }; app.mount(host); t.review = app._instance.setupState
    t.child = () => instances(app._instance.subTree).find(i => i.type === Attempts)
    t.click = key => { const found = nodes(host).find(n => n.type === 'button' && text(n) === key); assert.ok(found, `Actual template button ${key}`); return found.props.onClick() }
    t.open = async (index = 0) => { const button = nodes(host).filter(n => n.type === 'button' && n.props.class === 'review-list-item')[index]; assert.ok(button); button.props.onClick(); await turn(); assert.ok(t.child()) }
    t.fill = value => { const input = instances(t.child().subTree).find(i => i.type === InputUI); assert.ok(input, 'Actual attempts input binding'); input.emit('update:modelValue', value) }
    t.begin = async () => { t.click('learning.attemptsBegin'); await turn() }
    t.reveal = async () => { await t.click('learning.reviewShowExplanation'); await turn() }
    t.unmount = () => { if (t.alive) { app.unmount(); t.alive = false } }; t.alive = true
    t.end = async () => { t.unmount(); t.held.forEach(p => p.resolve('default')); await turn(); delete globalThis.__attemptFixture; delete globalThis.ElMessage }
    await turn(); return t
  }
  for (const mode of ['blocked', 'stale', 'normal']) await test(`actual Review reveal preserves same editor raw draft with ${mode} storage`, async () => {
    const t = await fixture(mode)
    try { await t.open(); const child = t.child(); if (!child.setupState.editing) await t.begin(); t.fill(raw); const before = t.calls.length; await t.reveal(); assert.equal(t.child(), child); assert.equal(t.review.explanationVisible, true); assert.equal(child.setupState.editing, true); assert.equal(child.setupState.draft, raw); assert.equal(t.writes().length, 0); assert.equal(t.calls.length, before + 1); assert.equal(child.setupState.storageUnavailable, mode !== 'normal') } finally { await t.end() }
  })
  await test('in-flight write keeps original busy and pending through actual reveal and consumes its ack once', async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill(raw); const p = t.hold('post /learning/records/501/attempts'); t.click('learning.attemptsSave'); await turn(); const pending = { ...t.child().setupState.pending }, reads = t.count('get /learning/review'); await t.reveal(); assert.equal(t.child().setupState.busy, true); assert.deepEqual(t.child().setupState.pending, pending); assert.equal(t.child().setupState.draft, raw); assert.equal(t.writes().length, 1); p.resolve('default'); await turn(); assert.equal(t.review.savedMessage, true); assert.equal(t.count('get /learning/review'), reads + 1); assert.equal(t.child().setupState.editing, false); assert.equal(t.child().setupState.pending, null); assert.equal(t.receipts.size, 1); assert.equal([...t.receipts.values()][0].answeredAfterReveal, false) } finally { await t.end() }
  })
  await test('unknown persisted submission survives reveal and explicit retry reuses UUID/raw and first receipt', async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill(raw); const p = t.hold('post /learning/records/501/attempts'); t.click('learning.attemptsSave'); await turn(); p.resolve({ code: 503, message: 'Synthetic acknowledgement lost' }); await turn(); const frozen = { ...t.child().setupState.pending }, receipt = { ...[...t.receipts.values()][0] }; await t.reveal(); assert.deepEqual(t.child().setupState.pending, frozen); assert.equal(t.child().setupState.error, 'Synthetic acknowledgement lost'); assert.equal(t.child().setupState.draft, raw); assert.equal(t.child().setupState.busy, false); assert.equal(t.writes().length, 1); const reads = t.count('get /learning/review'); t.click('learning.attemptsRetry'); await turn(); assert.equal(t.writes().length, 2); assert.deepEqual(t.writes()[0].body, t.writes()[1].body); assert.deepEqual([...t.receipts.values()], [receipt]); assert.equal(t.count('get /learning/review'), reads + 1); assert.equal(t.child().setupState.pending, null) } finally { await t.end() }
  })
  await test('explicit GET reconciliation preserves unmatched pending then accepts same key and exact answer without POST', async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill(raw); const p = t.hold('post /learning/records/501/attempts'); t.click('learning.attemptsSave'); await turn(); p.resolve({ code: 503, message: 'Unknown write' }); await turn(); const frozen = { ...t.child().setupState.pending }; await t.reveal(); assert.deepEqual(t.child().setupState.pending, frozen); const list = t.hold('get /learning/records/501/attempts'); t.click('learning.attemptsRefresh'); await turn(); list.resolve(ok([{ ...[...t.receipts.values()][0], answer: 'Different answer' }])); await turn(); assert.deepEqual(t.child().setupState.pending, frozen); assert.equal(t.review.savedMessage, false); t.click('learning.attemptsRefresh'); await turn(); assert.equal(t.child().setupState.pending, null); assert.equal(t.review.savedMessage, true); assert.equal(t.writes().length, 1) } finally { await t.end() }
  })
  for (const field of ['id', 'userId', 'token']) await test(`same-tick scalar ${field} A-B-A invalidates an old pending completion`, async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill(raw); const p = t.hold('post /learning/records/501/attempts'); t.click('learning.attemptsSave'); await turn(); const child = t.child(), status = t.count('get /learning/records/attempts/status'); if (field === 'token') { auth.setToken('B'); auth.setToken('A') } else { const owned = t.review.selectedRecord, before = owned[field]; owned[field] = before + 100; owned[field] = before } await turn(); assert.equal(t.child(), child); p.resolve('default'); await turn(); assert.equal(t.review.savedMessage, false); assert.equal(t.child().setupState.draft, ''); assert.equal(t.child().setupState.busy, false); assert.equal(t.count('get /learning/records/attempts/status'), status + 2) } finally { await t.end() }
  })
  await test('real parent selection change mounts target identity and late old ack cannot clear its draft', async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill(raw); const old = t.child(), p = t.hold('post /learning/records/501/attempts'); t.click('learning.attemptsSave'); await turn(); await t.open(1); assert.notEqual(t.child(), old); await t.begin(); t.fill('Target 502 draft'); p.resolve('default'); await turn(); assert.equal(t.child().setupState.draft, 'Target 502 draft'); assert.equal(t.review.savedMessage, false) } finally { await t.end() }
  })
  await test('status error and false still block writes; explicit status retry recovers on the current question', async () => {
    const t = await fixture('blocked')
    try { const status = t.hold('get /learning/records/attempts/status'); await t.open(); status.resolve({ code: 503, message: 'Editor unavailable' }); await turn(); assert.equal(t.child().setupState.available, false); assert.equal(t.child().setupState.error, 'Editor unavailable'); t.child().setupState.begin(); assert.equal(t.child().setupState.editing, false); const off = t.hold('get /learning/records/attempts/status'); t.click('common.retry'); await turn(); off.resolve(ok(false)); await turn(); assert.equal(t.child().setupState.available, false); assert.equal(t.writes().length, 0); t.click('common.retry'); await turn(); assert.equal(t.child().setupState.available, true); await t.begin(); t.fill(raw); t.click('learning.attemptsSave'); await turn(); assert.equal(t.review.savedMessage, true); assert.equal(t.writes().length, 1) } finally { await t.end() }
  })
  await test('normal storage still restores exact owned draft after real selection unmount and remount', async () => {
    const t = await fixture()
    try { await t.open(); await t.begin(); t.fill(raw); await t.open(1); await t.open(0); assert.equal(t.child().setupState.draft, raw); assert.equal(t.child().setupState.editing, true); assert.equal(t.writes().length, 0) } finally { await t.end() }
  })
  await test('explicit cancel and length guard keep existing clear/no-write behavior', async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill('x'.repeat(4001)); t.click('learning.attemptsSave'); await turn(); assert.equal(t.writes().length, 0); t.click('common.cancel'); await turn(); assert.equal(t.child().setupState.editing, false); await t.begin(); t.fill(raw); assert.equal(t.child().setupState.draft, raw) } finally { await t.end() }
  })
  await test('actual Review logout adds no anonymous status whose delayed 401 can notify after child unmount', async () => {
    const t = await fixture('blocked')
    try {
      await t.open(); await t.begin(); t.fill(raw)
      const statusBefore = t.count('get /learning/records/attempts/status'), trap = t.hold('get /learning/records/attempts/status')
      t.user.logout(); await turn()
      const added = t.calls.filter(call => call.key === 'get /learning/records/attempts/status').slice(statusBefore)
      const beforeResponse = { childUnmounted: !t.child(), statusRequestsAdded: added.length, authorizations: added.map(call => call.config.headers.Authorization ?? null), selectedRecord: t.review.selectedRecord, attemptPosts: t.writes().length }
      trap.resolve({ code: 401, message: 'Synthetic delayed logout 401' }); await turn()
      const afterResponse = { messages: [...t.messages], routes: [...t.routes], savedMessage: t.review.savedMessage, attemptPosts: t.writes().length }
      await writeFile(path.join(out, 'logout-observation.json'), JSON.stringify({ beforeResponse, afterResponse }, null, 2))
      assert.equal(beforeResponse.childUnmounted, true); assert.deepEqual(afterResponse.messages, []); assert.deepEqual(afterResponse.routes, []); assert.equal(beforeResponse.statusRequestsAdded, 0); assert.equal(afterResponse.savedMessage, false); assert.equal(afterResponse.attemptPosts, 0)
    } finally { await t.end() }
  })
  await test('owned status in flight before logout rejects late 401 without another anonymous GET', async () => {
    const t = await fixture('blocked'), status = t.hold('get /learning/records/attempts/status')
    try { await t.open(); assert.equal(status.config.headers.Authorization, 'Bearer A'); const before = t.calls.length; t.user.logout(); await turn(); status.resolve({ code: 401, message: 'Old authenticated status expired' }); await turn(); assert.equal(t.calls.length, before); assert.equal(t.child(), undefined); assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, []); assert.equal(t.review.savedMessage, false); assert.equal(t.writes().length, 0) } finally { await t.end() }
  })
  await test('old pending write acknowledgement after logout cannot notify saved or trigger new reads', async () => {
    const t = await fixture('blocked')
    try { await t.open(); await t.begin(); t.fill(raw); const write = t.hold('post /learning/records/501/attempts'); t.click('learning.attemptsSave'); await turn(); const before = t.calls.length; t.user.logout(); await turn(); write.resolve({ code: 401, message: 'Old write expired' }); await turn(); assert.equal(t.calls.length, before); assert.equal(t.child(), undefined); assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, []); assert.equal(t.review.savedMessage, false); assert.equal(t.writes().length, 1) } finally { await t.end() }
  })
  await test('initial no-auth child and explicit no-auth retry end loading with zero reads or writes', async () => {
    const t = await fixture('blocked', { noAuth: true, directChild: true })
    try { const child = t.child(); assert.equal(child.setupState.loading, false); assert.equal(child.setupState.busy, false); assert.equal(child.setupState.available, false); assert.equal(t.calls.length, 0); await t.click('common.retry'); await turn(); child.setupState.begin(); await child.setupState.save(); assert.equal(child.setupState.loading, false); assert.equal(child.setupState.editing, false); assert.equal(t.calls.length, 0); assert.deepEqual(t.messages, []) } finally { await t.end() }
  })
} finally {
  for (const file of Object.values(entries)) await rm(file, { force: true })
  delete globalThis.localStorage; delete globalThis.sessionStorage; delete globalThis.window
}
const result = { total: cases.length, passed: cases.filter(c => c.passed).length, failed: cases.filter(c => !c.passed).length, cases }
await writeFile(path.join(out, 'results.json'), JSON.stringify(result, null, 2))
console.log(JSON.stringify({ total: result.total, passed: result.passed, failed: result.failed }))
if (result.failed) process.exitCode = 1
