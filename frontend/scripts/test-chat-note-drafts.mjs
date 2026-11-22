// Actual SaveAsNoteDialog script/template, real Vue parent/model and Axios API chain.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, ref, nextTick } from 'vue'
import { AxiosHeaders, CanceledError } from 'axios'
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.CHAT_NOTE_DRAFT_OUTPUT_DIR || path.join(root, 'node_modules/.cache/chat-note-drafts'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', dialog: 'src/views/chat/components/SaveAsNoteDialog.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = name === 'dialog' && process.env.CHAT_NOTE_DRAFT_SOURCE_BEFORE ? path.join(process.env.CHAT_NOTE_DRAFT_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (name === 'dialog') {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: 'actual-chat-note' })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: 'actual-chat-note', compilerOptions: { bindingMetadata: script.bindings } })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component=') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:(...a)=>globalThis.__chatNoteFixture.routes.push(...a)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const map = new Map(); return { getItem: key => map.get(key) ?? null, setItem: (key, value) => map.set(key, String(value)), removeItem: key => map.delete(key) } }
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
const targets = [{ id: 1, title: 'K1', content: 'First target' }, { id: 2, title: 'K2', content: 'Second target' }]
const first = { title: '  First title  ', content: '  First body\n ' }, second = { title: '  Second title  ', content: '  Second body\n ' }
async function turn() { for (let i = 0; i < 40; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const at = node.parent.children.indexOf(node); if (at >= 0) node.parent.children.splice(at, 1); node.parent = null } }
const renderer = createRenderer({ createElement: type => ({ type, props: {}, children: [], parent: null }), insert(node, parent, anchor) { detach(node); const at = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(at < 0 ? parent.children.length : at, 0, node); node.parent = parent }, remove: detach, setElementText: (node, text) => { node.text = text; node.children = [] }, createText: text => ({ type: '#text', text, props: {}, children: [] }), setText: (node, text) => { node.text = text }, createComment: () => ({ type: '#comment', props: {}, children: [] }), setComment: () => {}, parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1], patchProp: (node, key, _old, value) => { node.props[key] = value } })
const DialogUI = defineComponent({ props: ['modelValue'], setup: (props, { slots }) => () => h('div', { 'data-visible': props.modelValue }, [slots.default?.(), slots.footer?.()]) })
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
function instances(vnode, all = []) { if (!vnode) return all; if (vnode.component) { all.push(vnode.component); instances(vnode.component.subTree, all) } if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, all)); return all }
let passed = 0, failed = 0
async function test(name, body) { try { await body(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, Dialog = (await import(urls.dialog)).default
  function fixture() {
    globalThis.localStorage = memory(); auth.setToken('A')
    const t = { calls: [], messages: [], saved: 0, modelEvents: [], routes: [], held: [], plans: new Map(), visible: ref(false), answer: ref('Answer A'), question: ref('Question A'), delayVisibility: false }
    globalThis.__chatNoteFixture = t
    globalThis.ElMessage = { success: text => t.messages.push(['success', text]), warning: text => t.messages.push(['warning', text]), error: text => t.messages.push(['error', text]) }
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`, body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      assert.ok(key === 'get /knowledge' || /^post \/knowledge\/[12]\/note$/.test(key), `Unexpected API ${key}`)
      t.calls.push({ key, body, config }); const plan = t.plans.get(key)?.shift()
      let data
      if (plan) { plan.body = body; plan.config = config; data = await plan.promise; if (config.signal?.aborted) throw new CanceledError('Synthetic canceled', config) } else data = config.method === 'get' ? ok(targets) : ok({ id: 700 })
      return { config, data, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    t.hold = key => { const plan = deferred(), queue = t.plans.get(key) || []; queue.push(plan); t.plans.set(key, queue); t.held.push(plan); return plan }
    const app = renderer.createApp(defineComponent({ setup: () => () => h(Dialog, { visible: t.visible.value, answer: t.answer.value, question: t.question.value, 'onUpdate:visible': value => { t.modelEvents.push(value); if (!t.delayVisibility) t.visible.value = value }, onSaved: () => { t.saved++ } }) }))
    for (const [name, component] of Object.entries({ 'el-dialog': DialogUI, 'el-form': SlotUI, 'el-form-item': SlotUI, 'el-input': SlotUI, 'el-select': SlotUI, 'el-option': SlotUI, 'el-button': SlotUI })) app.component(name, component)
    app.mount({ type: 'root', children: [] }); t.state = app._instance.subTree.component.setupState
    let alive = true
    t.unmount = () => { if (alive) { app.unmount(); alive = false } }
    t.open = async (answer = 'Answer A', question = 'Question A') => { t.answer.value = answer; t.question.value = question; t.visible.value = true; await turn() }
    t.close = () => { const ui = instances(app._instance.subTree).find(instance => instance.type === DialogUI); assert.ok(ui); ui.emit('update:modelValue', false) }
    t.fill = (value = first, target = 1) => { Object.assign(t.state.form, value); t.state.targetId = target }
    t.end = async () => { t.unmount(); t.held.forEach(plan => plan.resolve(ok(null))); await turn(); delete globalThis.ElMessage; delete globalThis.__chatNoteFixture }
    return t
  }
  for (const reopen of [false, true]) await test(`pending K1 save preserves ${reopen ? 'another answer reopened' : 'continued input and K2'} draft`, async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); if (reopen) { t.close(); await turn(); await t.open('Answer B', 'Question B') } t.fill(second, 2); write.resolve(ok({ id: 700 })); await task; await turn(); assert.equal(t.visible.value, true); assert.deepEqual({ ...t.state.form }, second); assert.equal(t.state.targetId, 2); assert.deepEqual(t.messages, []); assert.equal(t.saved, 1); assert.deepEqual(write.body, { title: 'First title', content: '  First body\n ', source: 'ai-chat' }); assert.equal(write.config.url, '/knowledge/1/note') } finally { await t.end() }
  })
  await test('current raw spaced title completes normally while payload trims and preserves body/source', async () => {
    const t = fixture()
    try { await t.open(); t.fill(); await t.state.onSave(); await turn(); assert.equal(t.visible.value, false); assert.equal(t.saved, 1); assert.deepEqual(t.messages, [['success', 'chat.saveNoteSuccess']]); assert.deepEqual(t.calls.find(call => call.key.startsWith('post')).body, { title: 'First title', content: '  First body\n ', source: 'ai-chat' }) } finally { await t.end() }
  })
  await test('changing only target preserves draft instead of claiming the new target saved', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); t.state.targetId = 2; write.resolve(ok({ id: 700 })); await task; assert.equal(t.visible.value, true); assert.equal(t.state.targetId, 2); assert.deepEqual(t.messages, []); assert.equal(t.saved, 1) } finally { await t.end() }
  })
  await test('title whitespace-only edit is a raw draft change even when trimmed payload would match', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); t.state.form.title = 'First title'; write.resolve(ok({ id: 700 })); await task; assert.equal(t.visible.value, true); assert.equal(t.state.form.title, 'First title'); assert.deepEqual(t.messages, []); assert.equal(t.saved, 1) } finally { await t.end() }
  })
  await test('returning target and raw fields to submitted snapshot permits normal completion', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); t.fill(second, 2); t.fill(); write.resolve(ok({ id: 700 })); await task; await turn(); assert.equal(t.visible.value, false); assert.equal(t.saved, 1); assert.equal(t.messages.length, 1) } finally { await t.end() }
  })
  await test('reopen with identical raw values still belongs to a new dialog session', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); t.close(); await turn(); await t.open(); t.fill(); write.resolve(ok({ id: 700 })); await task; assert.equal(t.visible.value, true); assert.deepEqual(t.messages, []); assert.equal(t.saved, 1) } finally { await t.end() }
  })
  await test('write lock survives close/reopen; completion releases only its lock and explicit K2 save works', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const old = t.state.onSave(); await turn(); t.close(); await turn(); await t.open('Answer B'); t.fill(second, 2); await t.state.onSave(); assert.equal(t.calls.filter(call => call.key.startsWith('post')).length, 1); assert.equal(t.state.saving, true); write.resolve(ok({ id: 700 })); await old; assert.equal(t.state.saving, false); assert.equal(t.visible.value, true); await t.state.onSave(); await turn(); assert.equal(t.visible.value, false); const writes = t.calls.filter(call => call.key.startsWith('post')); assert.equal(writes.length, 2); assert.equal(writes[1].key, 'post /knowledge/2/note'); assert.deepEqual(writes[1].body, { title: 'Second title', content: '  Second body\n ', source: 'ai-chat' }) } finally { await t.end() }
  })
  await test('current duplicate method calls do not create a second POST', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const firstCall = t.state.onSave(); await t.state.onSave(); assert.equal(t.calls.filter(call => call.key.startsWith('post')).length, 1); write.resolve(ok({ id: 700 })); await firstCall } finally { await t.end() }
  })
  await test('missing target/title/content warn without POST or modifying the raw draft', async () => {
    const t = fixture()
    try { await t.open(); t.fill(); t.state.targetId = undefined; await t.state.onSave(); t.fill({ title: '  ', content: 'body' }); await t.state.onSave(); t.fill({ title: 'title', content: ' \n ' }); await t.state.onSave(); assert.equal(t.calls.filter(call => call.key.startsWith('post')).length, 0); assert.equal(t.messages.filter(item => item[0] === 'warning').length, 3); assert.equal(t.state.form.content, ' \n ') } finally { await t.end() }
  })
  await test('genuine failure retains target/raw draft and permits only explicit retry', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); write.resolve({ code: 500, message: 'Synthetic save failed' }); await task; assert.equal(t.visible.value, true); assert.deepEqual({ ...t.state.form }, first); assert.equal(t.state.targetId, 1); assert.equal(t.state.saving, false); assert.equal(t.saved, 0); await t.state.onSave(); await turn(); assert.equal(t.visible.value, false); assert.equal(t.calls.filter(call => call.key.startsWith('post')).length, 2) } finally { await t.end() }
  })
  await test('close invalidates immediately even before parent visible prop returns', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); t.delayVisibility = true; t.close(); assert.equal(t.visible.value, true); t.modelEvents.length = 0; write.resolve(ok({ id: 700 })); await task; assert.deepEqual(t.messages, []); assert.deepEqual(t.modelEvents, []); assert.equal(t.saved, 1); assert.equal(t.state.saving, false) } finally { await t.end() }
  })
  await test('current 401 retains shared auth expiry behavior and clears dialog target/cache', async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); write.resolve({ code: 401, message: 'Synthetic auth expired' }); await task; await turn(); assert.equal(auth.getToken(), null); assert.deepEqual(t.routes, ['/login']); assert.equal(t.visible.value, false); assert.equal(t.state.targetId, undefined); assert.deepEqual(t.state.knowledgeList, []); assert.equal(t.saved, 0); assert.equal(t.state.saving, false); assert.deepEqual(t.messages, [['error', 'Synthetic auth expired']]) } finally { await t.end() }
  })
  for (const change of ['same-token', 'B', 'unmount', 'unnotified-attempt']) await test(`${change} prevents old write completion UI/events and releases busy`, async () => {
    const t = fixture(), write = t.hold('post /knowledge/1/note')
    try { await t.open(); t.fill(); const task = t.state.onSave(); await turn(); if (change === 'unmount') t.unmount(); else if (change === 'unnotified-attempt') auth.beginAuthAttempt(); else { auth.setToken(change === 'B' ? 'B' : 'A'); assert.equal(t.visible.value, false); assert.equal(t.state.targetId, undefined); assert.deepEqual(t.state.knowledgeList, []) } t.messages.length = 0; t.modelEvents.length = 0; write.resolve(ok({ id: 700 })); await task; assert.deepEqual(t.messages, []); assert.deepEqual(t.modelEvents, []); assert.equal(t.saved, 0); assert.equal(t.state.saving, false) } finally { await t.end() }
  })
  await test('already unwrapped write success cannot complete after same-token auth replacement', async () => {
    const t = fixture()
    try { await t.open(); t.fill(); const hook = request.interceptors.response.use(result => { auth.setToken('A'); return result }); try { await t.state.onSave(); assert.equal(t.saved, 0); assert.deepEqual(t.messages, []); assert.equal(t.visible.value, false) } finally { request.interceptors.response.eject(hook) } } finally { await t.end() }
  })
  for (const change of ['auth', 'unmount']) await test(`already unwrapped list cannot fill cache after ${change}`, async () => {
    const t = fixture(), list = t.hold('get /knowledge')
    const hook = request.interceptors.response.use(result => { if (change === 'auth') auth.setToken('B'); else t.unmount(); return result })
    try { await t.open(); list.resolve(ok(targets)); await turn(); assert.deepEqual(t.state.knowledgeList, []); assert.equal(t.state.targetId, undefined) } finally { request.interceptors.response.eject(hook); await t.end() }
  })
  await test('same-auth closed list may fill cache; cached options and target survive ordinary reopen', async () => {
    const t = fixture(), list = t.hold('get /knowledge')
    try { await t.open(); t.close(); await turn(); list.resolve(ok(targets)); await turn(); assert.deepEqual(t.state.knowledgeList, targets); await t.open(); t.state.targetId = 2; t.close(); await turn(); await t.open('Answer B', 'Question B'); assert.equal(t.state.targetId, 2); assert.equal(t.state.form.content, 'Answer B'); assert.equal(t.calls.filter(call => call.key === 'get /knowledge').length, 1) } finally { await t.end() }
  })
  await test('failed initial list is retried on next open without changing the API protocol', async () => {
    const t = fixture(), list = t.hold('get /knowledge')
    try { await t.open(); list.resolve({ code: 500, message: 'Synthetic list failed' }); await turn(); assert.deepEqual(t.state.knowledgeList, []); t.close(); await turn(); await t.open(); assert.deepEqual(t.state.knowledgeList, targets); assert.equal(t.calls.filter(call => call.key === 'get /knowledge').length, 2) } finally { await t.end() }
  })
  await test('unmount aborts in-flight list GET so late 500 or 401 cannot toast or log out', async () => {
    for (const wire of [{ code: 500, message: 'Late unmount 500' }, { code: 401, message: 'Late unmount 401' }]) {
      const t = fixture(), list = t.hold('get /knowledge')
      try { await t.open(); assert.equal(list.config.signal?.aborted, false); t.unmount(); assert.equal(list.config.signal?.aborted, true); list.resolve(wire); await turn(); assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, []); assert.equal(auth.getToken(), 'A'); assert.deepEqual(t.state.knowledgeList, []) } finally { await t.end() }
    }
  })
  await test('auth clear or switch aborts in-flight list GET so late 500 or 401 cannot toast or clear new session', async () => {
    for (const kind of ['clear', 'B']) {
      const t = fixture(), list = t.hold('get /knowledge')
      try { await t.open(); if (kind === 'clear') auth.clearToken(); else auth.setToken('B'); assert.equal(list.config.signal?.aborted, true); list.resolve({ code: 401, message: 'Stale auth list 401' }); await turn(); assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, []); assert.equal(auth.getToken(), kind === 'B' ? 'B' : null); assert.deepEqual(t.state.knowledgeList, []) } finally { await t.end() }
    }
  })
  await test('reopening while initial list GET is still pending aborts first GET so stale snapshot or error cannot overwrite newer list', async () => {
    const t = fixture(), firstList = t.hold('get /knowledge'), secondList = t.hold('get /knowledge')
    try { await t.open(); assert.equal(firstList.config.signal?.aborted, false); t.close(); await turn(); await t.open('Answer B', 'Question B'); assert.equal(firstList.config.signal?.aborted, true); assert.equal(secondList.config.signal?.aborted, false); secondList.resolve(ok([{ id: 2, title: 'Fresh K2', content: 'Fresh' }])); await turn(); assert.deepEqual(t.state.knowledgeList.map(x => x.title), ['Fresh K2']); firstList.resolve(ok([{ id: 1, title: 'Stale K1', content: 'Stale' }])); await turn(); assert.deepEqual(t.state.knowledgeList.map(x => x.title), ['Fresh K2']); assert.deepEqual(t.messages, []) } finally { await t.end() }
  })
  await test('opening dialog while signed out emits zero anonymous list GET', async () => {
    const t = fixture()
    try { auth.clearToken(); await t.open(); assert.equal(t.calls.filter(c => c.key === 'get /knowledge').length, 0); assert.deepEqual(t.state.knowledgeList, []) } finally { await t.end() }
  })
} finally { for (const filename of Object.values(entries)) await rm(filename, { force: true }); delete globalThis.localStorage }
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
