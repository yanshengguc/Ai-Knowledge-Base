// Exercises the actual List SFC, Vue visibility, and auth/request/knowledge modules.
// Only presentation/validation timing and the Axios transport are controlled boundaries.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, nextTick } from 'vue'
import { AxiosHeaders, AxiosError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.KNOWLEDGE_CREATE_DRAFT_OUTPUT_DIR || path.join(root, 'node_modules/.cache/knowledge-create-drafts'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', List: 'src/views/knowledge/List.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = name === 'List' && process.env.KNOWLEDGE_CREATE_DRAFT_SOURCE_BEFORE ? path.join(process.env.KNOWLEDGE_CREATE_DRAFT_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: `actual-create-${name}` })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: `actual-create-${name}`, compilerOptions: { bindingMetadata: script.bindings } })
    assert.deepEqual(template.errors, [])
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:path=>{globalThis.__createFixture.routes.push(path);return Promise.resolve()}}'
    if (dependency === 'vue-router') return 'const useRouter=()=>({push:path=>{globalThis.__createFixture.routes.push(path);return Promise.resolve()}})'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Plus=null,Delete=null,Search=null,Download=null'
    if (dependency === '@/utils/category') return 'const categoryTagType=()=>""'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const m = new Map(); return { getItem: k => m.get(k) ?? null, setItem: (k, v) => m.set(k, String(v)), removeItem: k => m.delete(k) } }
globalThis.localStorage = memory()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
const settled = promise => promise.then(value => ({ value }), error => ({ error }))
async function turn() { for (let i = 0; i < 45; i++) await Promise.resolve(); await nextTick() }
function detach(node) { if (node.parent) { const i = node.parent.children.indexOf(node); if (i >= 0) node.parent.children.splice(i, 1); node.parent = null } }
const renderer = createRenderer({
  createElement: type => ({ type, children: [], props: {}, parent: null }),
  insert(node, parent, anchor) { detach(node); const i = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(i < 0 ? parent.children.length : i, 0, node); node.parent = parent },
  remove: detach, setElementText: (node, text) => { node.text = text; node.children = [] }, createText: text => ({ type: '#text', text, children: [], props: {} }), setText: (node, text) => { node.text = text },
  createComment: text => ({ type: '#comment', text, children: [], props: {} }), setComment: () => {}, parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1], patchProp: (node, key, _old, value) => { node.props[key] = value },
})
const DialogUI = defineComponent({ props: ['modelValue'], setup: (props, { slots }) => () => h('div', { 'data-visible': props.modelValue }, [slots.default?.(), slots.footer?.()]) })
const FormUI = defineComponent({ setup: (_props, { expose, slots }) => { expose({ validate: () => globalThis.__createFixture.validate() }); return () => h('form', slots.default?.()) } })
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
const InputUI = defineComponent({ setup: (_props, { attrs }) => () => h('input', attrs) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })
function instances(vnode, found = []) { if (!vnode) return found; if (vnode.component) { found.push(vnode.component); instances(vnode.component.subTree, found) } if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, found)); return found }
let passed = 0, failed = 0
async function test(name, body) { try { await body(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, List = (await import(urls.List)).default
  async function fixture() {
    globalThis.localStorage = memory(); auth.setToken('A')
    const state = { calls: [], messages: [], routes: [], held: [], plans: new Map(), validate: () => Promise.resolve(true), persisted: [], categories: ['Existing'], unmounted: false, postHook: null }
    globalThis.__createFixture = state
    globalThis.ElMessage = { success: v => state.messages.push(['success', v]), error: v => state.messages.push(['error', v]), warning: v => state.messages.push(['warning', v]) }
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`, body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      state.calls.push({ key, body, params: config.params, config })
      const plan = state.plans.get(key)?.shift(); let wire = plan ? await plan.promise : ok(null)
      if (wire.httpStatus) throw new AxiosError('Synthetic HTTP failure', 'ERR_BAD_RESPONSE', config, {}, { config, status: wire.httpStatus, data: wire, headers: new AxiosHeaders() })
      if (wire.code === 200) {
        if (key === 'post /knowledge') state.persisted.push({ id: 100 + state.persisted.length, ...body })
        else if (key === 'get /knowledge/page') wire = ok({ list: [...state.persisted], total: state.persisted.length, page: config.params.page, size: config.params.size })
        else if (key === 'get /knowledge/categories') wire = ok([...state.categories])
        else throw new Error(`Unknown synthetic endpoint ${key}`)
      }
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    const hook = request.interceptors.response.use(value => { state.postHook?.(value); return value })
    state.hold = key => { const plan = deferred(); state.held.push(plan); const q = state.plans.get(key) || []; q.push(plan); state.plans.set(key, q); return plan }
    const app = renderer.createApp(List)
    for (const [name, ui] of Object.entries({ 'el-dialog': DialogUI, 'el-form': FormUI, 'el-form-item': SlotUI, 'el-input': InputUI, 'el-select': SlotUI, 'el-option': SlotUI, 'el-button': ButtonUI, 'el-tag': SlotUI, 'el-empty': SlotUI, 'el-skeleton': SlotUI, 'el-skeleton-item': SlotUI, 'el-pagination': SlotUI })) app.component(name, ui)
    app.mount({ type: 'root', children: [] }); state.vm = app._instance.setupState
    state.open = async () => { state.vm.dialogVisible = true; await turn() }
    state.close = () => { const dialog = instances(app._instance.subTree).find(i => i.type === DialogUI); assert.ok(dialog); dialog.emit('update:modelValue', false) }
    state.save = () => settled(state.vm.onCreate())
    state.posts = () => state.calls.filter(c => c.key === 'post /knowledge')
    state.gets = () => state.calls.filter(c => c.key.startsWith('get '))
    state.unmount = () => { if (!state.unmounted) { state.unmounted = true; app.unmount() } }
    state.end = async () => { state.unmount(); state.postHook = null; state.held.forEach(p => p.resolve(ok(null))); await turn(); request.interceptors.response.eject(hook); delete globalThis.ElMessage; delete globalThis.__createFixture }
    await turn(); return state
  }
  const raw = { title: '  First title  ', category: '', content: '  First body\n ' }
  const newer = { title: 'New title', category: 'New category', content: '\n New body ' }
  const submit = async t => { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); return op }
  for (const mode of ['continued', 'reopened-different', 'reopened-same']) await test(`late success preserves ${mode} draft and refreshes persisted data`, async () => {
    const t = await fixture(), held = t.hold('post /knowledge')
    try {
      await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn()
      if (mode.startsWith('reopened')) { t.close(); await turn(); await t.open() }
      const current = mode === 'reopened-same' ? raw : newer; Object.assign(t.vm.form, current)
      held.resolve(ok(null)); assert.equal((await op).error, undefined); await turn()
      assert.equal(t.vm.dialogVisible, true); assert.deepEqual({ ...t.vm.form }, current); assert.deepEqual(t.messages, [])
      assert.equal(t.vm.list[0].title, '  First title  '); assert.equal(t.posts().length, 1); assert.equal(t.gets().length, 4)
      assert.deepEqual(t.posts()[0].body, { title: '  First title  ', content: '  First body\n ' })
    } finally { await t.end() }
  })
  await test('normal unchanged raw succeeds, clears, closes, and refreshes', async () => {
    const t = await fixture(); try { await submit(t); await turn(); assert.equal(t.vm.dialogVisible, false); assert.deepEqual({ ...t.vm.form }, { title: '', category: '', content: '' }); assert.equal(t.vm.list.length, 1); assert.deepEqual(t.messages, [['success', 'knowledge.createSuccess']]); assert.equal(t.posts().length, 1) } finally { await t.end() }
  })
  await test('same session edit then revert to raw can complete normally', async () => {
    const t = await fixture(), held = t.hold('post /knowledge'); try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); Object.assign(t.vm.form, newer); Object.assign(t.vm.form, raw); held.resolve(ok(null)); await op; await turn(); assert.equal(t.vm.dialogVisible, false); assert.equal(t.messages.length, 1) } finally { await t.end() }
  })
  await test('ordinary close and reopen retains draft before submission', async () => {
    const t = await fixture(); try { await t.open(); Object.assign(t.vm.form, newer); t.close(); await turn(); await t.open(); assert.deepEqual({ ...t.vm.form }, newer); assert.equal(t.posts().length, 0) } finally { await t.end() }
  })
  await test('lock is acquired before async validation and survives reopen', async () => {
    const t = await fixture(), validation = deferred(); t.validate = () => validation.promise
    try { await t.open(); Object.assign(t.vm.form, raw); const a = t.save(), b = t.save(); assert.equal(t.vm.saving, true); t.close(); await turn(); await t.open(); const c = t.save(); validation.resolve(true); await Promise.all([a, b, c]); await turn(); assert.equal(t.posts().length, 0); assert.equal(t.vm.saving, false); t.validate = () => Promise.resolve(true); await t.save(); await turn(); assert.equal(t.posts().length, 1) } finally { validation.resolve(true); await t.end() }
  })
  await test('pending POST cannot duplicate after close and reopen', async () => {
    const t = await fixture(), held = t.hold('post /knowledge')
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); await t.save(); t.close(); await turn(); await t.open(); await t.save(); assert.equal(t.posts().length, 1); assert.equal(t.vm.saving, true); held.resolve(ok(null)); await op; await turn(); assert.equal(t.vm.saving, false); assert.equal(t.vm.dialogVisible, true) } finally { await t.end() }
  })
  for (const field of ['title', 'content', 'category']) await test(`changed ${field} during validation prevents unvalidated snapshot POST`, async () => {
    const t = await fixture(), v = deferred(); t.validate = () => v.promise
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); t.vm.form[field] = newer[field]; v.resolve(true); assert.equal((await op).error, undefined); await turn(); assert.equal(t.posts().length, 0); assert.equal(t.vm.saving, false); assert.equal(t.vm.form[field], newer[field]) } finally { v.resolve(true); await t.end() }
  })
  for (const mode of ['false', 'reject']) await test(`validation ${mode} has no write or uncaught rejection and unlocks`, async () => {
    const t = await fixture(); t.validate = () => mode === 'false' ? Promise.resolve(false) : Promise.reject(new Error('Invalid required fields'))
    try { await t.open(); Object.assign(t.vm.form, raw); const result = await t.save(); await turn(); assert.equal(t.posts().length, 0); assert.equal(result.error, undefined); assert.equal(t.vm.saving, false); assert.deepEqual({ ...t.vm.form }, raw) } finally { await t.end() }
  })
  for (const action of ['close', 'clear', 'same-token', 'different-token', 'attempt', 'unmount']) await test(`validation then ${action} prevents late POST`, async () => {
    const t = await fixture(), v = deferred(); t.validate = () => v.promise
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); if (action === 'close') t.close(); else if (action === 'clear') auth.clearToken(); else if (action === 'same-token') auth.setToken('A'); else if (action === 'different-token') auth.setToken('B'); else if (action === 'attempt') auth.beginAuthAttempt(); else t.unmount(); v.resolve(true); await op; await turn(); assert.equal(t.posts().length, 0); assert.equal(t.vm.saving, false); if (['clear', 'same-token', 'different-token'].includes(action)) { assert.equal(t.vm.dialogVisible, false); assert.deepEqual({ ...t.vm.form }, { title: '', category: '', content: '' }) } } finally { v.resolve(true); await t.end() }
  })
  for (const action of ['clear', 'same-token', 'different-token', 'attempt', 'unmount']) await test(`pending POST then ${action} has no create completion effects`, async () => {
    const t = await fixture(), held = t.hold('post /knowledge')
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); if (action === 'clear') auth.clearToken(); else if (action === 'same-token') auth.setToken('A'); else if (action === 'different-token') auth.setToken('B'); else if (action === 'attempt') auth.beginAuthAttempt(); else t.unmount(); if (['clear', 'same-token', 'different-token'].includes(action)) { assert.equal(t.vm.dialogVisible, false); assert.deepEqual({ ...t.vm.form }, { title: '', category: '', content: '' }); await t.open(); Object.assign(t.vm.form, newer) } const getsBeforeResolve = t.gets().length; assert.equal(getsBeforeResolve, ['same-token', 'different-token'].includes(action) ? 4 : 2); held.resolve(ok(null)); await op; await turn(); assert.equal(t.gets().length, getsBeforeResolve); assert.deepEqual(t.messages, []); assert.equal(t.vm.saving, false); if (['clear', 'same-token', 'different-token'].includes(action)) { assert.deepEqual({ ...t.vm.form }, newer); assert.equal(t.vm.dialogVisible, true) } } finally { await t.end() }
  })
  await test('auth change after shared response unwrap still blocks create consumer effects', async () => {
    const t = await fixture(); try { await t.open(); Object.assign(t.vm.form, raw); let getsAfterAuthChange = 0; t.postHook = () => { t.postHook = null; auth.setToken('B'); getsAfterAuthChange = t.gets().length; assert.equal(getsAfterAuthChange, 4); t.vm.dialogVisible = true; Object.assign(t.vm.form, newer) }; await t.save(); await turn(); assert.equal(t.posts().length, 1); assert.equal(t.gets().length, getsAfterAuthChange); assert.deepEqual(t.messages, []); assert.equal(t.vm.dialogVisible, true); assert.deepEqual({ ...t.vm.form }, newer) } finally { await t.end() }
  })
  await test('current POST failure preserves draft, unlocks, and only explicit retry writes again', async () => {
    const t = await fixture(), held = t.hold('post /knowledge')
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); held.resolve({ code: 500, message: 'Synthetic create failed', data: null }); await op; await turn(); assert.equal(t.vm.dialogVisible, true); assert.deepEqual({ ...t.vm.form }, raw); assert.equal(t.vm.saving, false); assert.equal(t.posts().length, 1); assert.equal(t.gets().length, 2); assert.deepEqual(t.messages, [['error', 'Synthetic create failed']]); await t.save(); await turn(); assert.equal(t.posts().length, 2); assert.equal(t.vm.list.length, 1); assert.equal(t.vm.dialogVisible, false) } finally { await t.end() }
  })
  for (const transport of ['business', 'http']) await test(`current ${transport} 401 keeps shared clear and login navigation`, async () => {
    const t = await fixture(), held = t.hold('post /knowledge'); try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); held.resolve(transport === 'business' ? { code: 401, message: 'Synthetic expired', data: null } : { httpStatus: 401 }); await op; await turn(); assert.equal(auth.getToken(), null); assert.deepEqual(t.routes, ['/login']); assert.equal(t.vm.dialogVisible, false); assert.deepEqual({ ...t.vm.form }, { title: '', category: '', content: '' }); assert.equal(t.gets().length, 2); assert.equal(t.messages.filter(x => x[0] === 'error').length, 1); assert.equal(t.vm.saving, false) } finally { await t.end() }
  })
  await test('successful create refreshes current filters and page one while preserving changed draft', async () => {
    const t = await fixture(), held = t.hold('post /knowledge')
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); t.vm.keyword = ' current '; t.vm.categoryFilter = 'Chosen'; await new Promise(resolve => setTimeout(resolve, 330)); await turn(); t.vm.page = 3; Object.assign(t.vm.form, newer); held.resolve(ok(null)); await op; await turn(); const latest = t.calls.filter(c => c.key === 'get /knowledge/page').at(-1); assert.deepEqual(latest.params, { page: 1, size: 12, keyword: 'current', category: 'Chosen' }); assert.deepEqual({ ...t.vm.form }, newer); assert.equal(t.vm.dialogVisible, true); assert.equal(t.posts().length, 1) } finally { await t.end() }
  })
  await test('post-success list/category failures do not resubmit or erase a changed draft', async () => {
    const t = await fixture(), held = t.hold('post /knowledge'), page = t.hold('get /knowledge/page'), cats = t.hold('get /knowledge/categories')
    try { await t.open(); Object.assign(t.vm.form, raw); const op = t.save(); await turn(); Object.assign(t.vm.form, newer); held.resolve(ok(null)); await op; page.resolve({ code: 500, message: 'List refresh failed', data: null }); cats.resolve({ code: 500, message: 'Category refresh failed', data: null }); await turn(); assert.equal(t.persisted.length, 1); assert.equal(t.posts().length, 1); assert.equal(t.vm.loadError, true); assert.deepEqual([...t.vm.categories], ['Existing']); assert.deepEqual({ ...t.vm.form }, newer); assert.equal(t.vm.dialogVisible, true); assert.equal(t.vm.saving, false); await t.vm.load(); await turn(); assert.equal(t.vm.loadError, false); assert.equal(t.vm.list.length, 1); assert.equal(t.posts().length, 1) } finally { await t.end() }
  })
  await test('closed dialog refuses programmatic submit and preserves ordinary draft', async () => {
    const t = await fixture(); try { Object.assign(t.vm.form, raw); await t.save(); await turn(); assert.equal(t.posts().length, 0); assert.deepEqual({ ...t.vm.form }, raw) } finally { await t.end() }
  })
} finally {
  await Promise.all(Object.values(entries).map(filename => rm(filename, { force: true })))
  console.log(JSON.stringify({ total: passed + failed, passed, failed }))
  if (failed) process.exitCode = 1
}
