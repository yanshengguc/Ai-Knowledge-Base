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
const out = path.resolve(process.env.KNOWLEDGE_LIST_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/knowledge-list-lifecycle'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', List: 'src/views/knowledge/List.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = ['List', 'knowledge'].includes(name) && process.env.KNOWLEDGE_LIST_LIFECYCLE_SOURCE_BEFORE ? path.join(process.env.KNOWLEDGE_LIST_LIFECYCLE_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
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
    if (dependency === '@/router') return 'const router={push:path=>{globalThis.__listFixture.routes.push(path);return Promise.resolve()}}'
    if (dependency === 'vue-router') return 'const useRouter=()=>({push:path=>{globalThis.__listFixture.routes.push(path);return Promise.resolve()}})'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Plus={render:()=>null},Delete=Plus,Search=Plus,Download=Plus'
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
const FormUI = defineComponent({ setup: (_props, { expose, slots }) => { expose({ validate: () => globalThis.__listFixture.validate() }); return () => h('form', slots.default?.()) } })
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, [attrs.description, slots.default?.()]) })
const InputUI = defineComponent({ setup: (_props, { attrs }) => () => h('input', attrs) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })
function instances(vnode, found = []) { if (!vnode) return found; if (vnode.component) { found.push(vnode.component); instances(vnode.component.subTree, found) } if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, found)); return found }

// Each case targets a lost cancellation/ownership branch, not the written shape of a watcher.
const cases = []
async function test(name, body) { try { await body(); cases.push({ name, passed: true }); console.log(`PASS ${name}`) } catch (error) { cases.push({ name, passed: false, error: error.stack }); console.error(`FAIL ${name}: ${error.stack}`) } }
function nodes(node) { return [node, ...(node.children || []).flatMap(nodes)] }
function text(node) { return node.text || (node.children || []).map(text).join('') }
const waitDebounce = () => new Promise(resolve => setTimeout(resolve, 330))
const entry = (id, title, category = 'Existing') => ({ id, title, category, content: 'Synthetic owned content', createTime: '2026-11-01T00:00:00', updateTime: '2026-11-01T00:00:00' })
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, List = (await import(urls.List)).default
  async function fixture(options = {}) {
    globalThis.localStorage = memory(); if (!options.noAuth) auth.setToken('A')
    const state = { calls: [], messages: [], routes: [], held: [], plans: new Map(), validate: () => Promise.resolve(true), records: [entry(1, 'Alpha')], categories: ['Existing'], unmounted: false }
    globalThis.__listFixture = state
    globalThis.ElMessage = { success: v => state.messages.push(['success', v]), error: v => state.messages.push(['error', v]), warning: v => state.messages.push(['warning', v]) }
    state.closedBoxes = 0
    globalThis.ElMessageBox = { confirm: () => Promise.resolve(), close: () => { state.closedBoxes += 1 } }
    state.hold = key => { const plan = deferred(); state.held.push(plan); const q = state.plans.get(key) || []; q.push(plan); state.plans.set(key, q); return plan }
    if (options.initialCategories) state.initialCategories = state.hold('get /knowledge/categories')
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`, body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      const call = { key, body, params: config.params, config }; state.calls.push(call)
      let wire
      if (key === 'get /knowledge/page') {
        const rows = state.records.filter(row => (!config.params.keyword || row.title.toLowerCase().includes(config.params.keyword.toLowerCase())) && (!config.params.category || row.category === config.params.category))
        wire = ok({ list: rows.slice((config.params.page - 1) * 12, config.params.page * 12), total: rows.length, page: config.params.page, size: config.params.size })
      } else if (key === 'get /knowledge/categories') wire = ok([...state.categories])
      else if (/^delete \/knowledge\/\d+$/.test(key)) wire = ok(null)
      else if (key === 'post /knowledge') { state.records.push(entry(100 + state.records.length, body.title, body.category)); if (body.category && !state.categories.includes(body.category)) state.categories.push(body.category); wire = ok(null) }
      else throw new Error(`Unknown synthetic endpoint ${key}`)
      // Freeze server output at arrival, BEFORE waiting; stale successful snapshots must stay stale.
      wire = JSON.parse(JSON.stringify(wire)); call.snapshot = wire
      const plan = state.plans.get(key)?.shift()
      if (plan) { plan.call = call; const replacement = await plan.promise; if (replacement !== 'captured') wire = replacement }
      // A held DELETE has not committed yet. GET snapshots can therefore be from either side of its commit.
      if (config.method === 'delete' && wire.code === 200) state.records = state.records.filter(row => row.id !== Number(config.url.split('/').at(-1)))
      if (wire.httpStatus) throw new AxiosError('Synthetic HTTP failure', 'ERR_BAD_RESPONSE', config, {}, { config, status: wire.httpStatus, data: wire, headers: new AxiosHeaders() })
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    const app = renderer.createApp(List)
    for (const [name, ui] of Object.entries({ 'el-dialog': DialogUI, 'el-form': FormUI, 'el-form-item': SlotUI, 'el-input': InputUI, 'el-select': SlotUI, 'el-option': SlotUI, 'el-button': ButtonUI, 'el-tag': SlotUI, 'el-empty': SlotUI, 'el-skeleton': SlotUI, 'el-skeleton-item': SlotUI, 'el-pagination': SlotUI })) app.component(name, ui)
    const host = { type: 'root', children: [] }; app.mount(host); state.host = host; state.vm = app._instance.setupState
    state.click = label => { const button = nodes(host).find(n => n.type === 'button' && text(n) === label); assert.ok(button, `Actual template button ${label}`); return button.props.onClick() }
    state.fill = (placeholder, value) => { const target = instances(app._instance.subTree).find(i => i.type === InputUI && i.attrs.placeholder === placeholder); assert.ok(target, placeholder); target.emit('update:modelValue', value) }
    state.search = value => state.fill('knowledge.searchPlaceholder', value)
    state.category = value => { const select = instances(app._instance.subTree).find(i => i.type === SlotUI && i.attrs.class === 'category-select'); assert.ok(select); select.emit('update:modelValue', value) }
    state.page = value => { const pager = instances(app._instance.subTree).find(i => i.type === SlotUI && i.attrs.class === 'pager'); assert.ok(pager); pager.emit('current-change', value) }
    state.description = () => nodes(host).filter(n => n.props?.description).map(n => n.props.description)
    state.create = async () => { state.click('knowledge.createTitle'); await turn(); state.fill('knowledge.name', 'Created now'); state.fill('knowledge.categoryPlaceholder', 'New category'); state.fill('knowledge.content', '  exact new content\n '); await state.click('knowledge.create'); await turn() }
    state.gets = () => state.calls.filter(c => c.key.startsWith('get '))
    state.posts = () => state.calls.filter(c => c.key.startsWith('post '))
    state.unmount = () => { if (!state.unmounted) { state.unmounted = true; app.unmount() } }
    state.end = async () => { state.unmount(); state.held.forEach(p => p.resolve('captured')); await turn(); delete globalThis.ElMessage; delete globalThis.ElMessageBox; delete globalThis.__listFixture }
    await turn(); return state
  }
  async function deleteFixture(count) {
    const t = await fixture()
    t.records = Array.from({ length: count }, (_, i) => entry(i + 1, `Item ${i + 1}`))
    await t.vm.load()
    return t
  }
  await test('one confirmation per id permits other deletes and releases a cancelled or failed id for retry', async () => {
    const t = await deleteFixture(2), dialogs = []
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs.push(box); return box.promise }
    const [a,b] = t.vm.list
    try {
      t.vm.onDelete(a); t.vm.onDelete(a); t.vm.onDelete(b)
      assert.equal(dialogs.length, 2, 'a duplicate click while confirming must not open a second dialog for A')
      dialogs[0].reject('cancel'); dialogs[1].resolve(); await turn()
      assert.deepEqual(t.calls.filter(c => c.config.method === 'delete').map(c => c.config.url), ['/knowledge/2'])
      const failure = t.hold('delete /knowledge/1')
      t.vm.onDelete(a); dialogs[2].resolve(); await turn()
      t.vm.onDelete(a); assert.equal(dialogs.length, 3, 'pending DELETE must keep its id busy')
      failure.resolve({ code: 500, message: 'current failure' }); await turn()
      t.vm.onDelete(a); dialogs[3].resolve(); await turn()
      assert.equal(t.calls.filter(c => c.key === 'delete /knowledge/1').length, 2)
      assert.deepEqual([...t.vm.list], [])
    } finally { t.unmount(); dialogs.forEach(box => box.reject('cancel')); await t.end() }
  })
  await test('old account confirmation cannot unlock a newer confirmation on the same id', async () => {
    const t = await deleteFixture(1), dialogs = []
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs.push(box); return box.promise }
    try {
      t.vm.onDelete(t.vm.list[0])
      auth.setToken('B'); await t.vm.load()
      assert.equal(t.closedBoxes, 1, 'auth change with open delete confirmation closes the stale message box')
      const current = t.vm.list[0]
      t.vm.onDelete(current); assert.equal(dialogs.length, 2)
      dialogs[0].resolve(); await turn()
      t.vm.onDelete(current)
      assert.equal(dialogs.length, 2)
      dialogs[1].resolve(); await turn()
      assert.equal(t.calls.filter(c => c.key === 'delete /knowledge/1').length, 1)
    } finally { t.unmount(); dialogs.forEach(box => box.reject('cancel')); await t.end() }
  })
  for (const submitted of [false, true]) await test(`a displaced ${submitted ? 'receipt' : 'confirmation'} cannot act when another tab restores its old token`, async () => {
    const t = await deleteFixture(1), dialogs = []
    const pending = submitted ? t.hold('delete /knowledge/1') : null
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs.push(box); return box.promise }
    try {
      t.vm.onDelete(t.vm.list[0])
      if (pending) { dialogs[0].resolve(); await turn(); assert.ok(pending.call) }
      localStorage.setItem('akb_token', 'B'); await t.vm.load()
      t.vm.onDelete(t.vm.list[0]); assert.equal(dialogs.length, 2)
      localStorage.setItem('akb_token', 'A')
      const reads = t.gets().length
      if (pending) pending.resolve('captured'); else dialogs[0].resolve()
      await turn()
      assert.equal(t.calls.filter(c => c.key === 'delete /knowledge/1').length, Number(submitted))
      assert.equal(t.gets().length, reads)
      assert.deepEqual(t.messages, [])
    } finally { t.unmount(); dialogs.forEach(box => box.reject('cancel')); await t.end() }
  })
  await test('two distinct ids can both submit DELETE before either receipt arrives', async () => {
    const t = await deleteFixture(2), a = t.hold('delete /knowledge/1'), b = t.hold('delete /knowledge/2')
    try {
      const first = t.vm.onDelete(t.vm.list[0]); await turn()
      const second = t.vm.onDelete(t.vm.list[1]); await turn()
      assert.equal(a.call.config.url, '/knowledge/1')
      assert.equal(b.call.config.url, '/knowledge/2')
      b.resolve('captured'); await second; await turn()
      assert.deepEqual(t.vm.list.map(row => row.id), [1])
      a.resolve('captured'); await first; await turn()
      assert.deepEqual([...t.vm.list], [])
    } finally { await t.end() }
  })
  await test('a delete receipt during filter debounce preserves the upcoming page-one search', async () => {
    const t = await deleteFixture(30), hold = t.hold('delete /knowledge/13')
    try {
      t.records[29].title = 'Unique needle'
      t.page(2); await turn()
      const deleting = t.vm.onDelete(t.vm.list[0]); await turn()
      assert.equal(hold.call.config.url, '/knowledge/13')
      const mark = t.calls.length
      t.search('needle')
      hold.resolve('captured'); await deleting; await waitDebounce(); await turn()
      assert.equal(t.vm.page, 1)
      assert.deepEqual(t.vm.list.map(row => row.id), [30])
      assert.deepEqual(t.calls.slice(mark).filter(c => c.key === 'get /knowledge/page').map(c => [c.params.keyword,c.params.page]), [['needle',1]])
    } finally { await t.end() }
  })
  await test('a delete from another filter does not subtract from a populated new last page', async () => {
    const t = await deleteFixture(14), hold = t.hold('delete /knowledge/1')
    try {
      t.records.slice(1).forEach(row => { row.category = 'Beta' })
      const deleting = t.vm.onDelete(t.vm.list[0]); await turn()
      t.category('Beta'); await waitDebounce(); await turn(); t.page(2); await turn()
      assert.equal(t.vm.total, 13); assert.deepEqual(t.vm.list.map(row => row.id), [14])
      hold.resolve('captured'); await deleting; await turn()
      assert.equal(t.vm.page, 2); assert.deepEqual(t.vm.list.map(row => row.id), [14])
    } finally { await t.end() }
  })
  await test('late page response captured before the delete cannot resurrect the removed row', async () => {
    const t = await deleteFixture(14), hold = t.hold('delete /knowledge/14')
    try {
      t.page(2); await turn()
      const deleting = t.vm.onDelete(t.vm.list[1]); await turn()
      const stale = t.hold('get /knowledge/page')
      const old = t.vm.load(); await turn()
      assert.deepEqual(stale.call.snapshot.data.list.map(row => row.id), [13,14])
      hold.resolve('captured'); await deleting; await turn()
      stale.resolve('captured'); await old; await turn()
      assert.equal(stale.call.config.signal.aborted, true)
      assert.equal(t.vm.page, 2); assert.deepEqual(t.vm.list.map(row => row.id), [13])
    } finally { await t.end() }
  })
  await test('authoritative total corrects an out-of-range current page after concurrent removal', async () => {
    const t = await deleteFixture(26), hold = t.hold('delete /knowledge/25')
    try {
      t.page(3); await turn()
      const deleting = t.vm.onDelete(t.vm.list[0]); await turn()
      t.records = t.records.filter(row => row.id !== 26)
      hold.resolve('captured'); await deleting; await turn()
      assert.equal(t.vm.page, 2)
      assert.deepEqual(t.vm.list.map(row => row.id), Array.from({ length:12 }, (_, i) => i + 13))
      assert.equal(t.vm.total, 24)
    } finally { await t.end() }
  })
  await test('concurrent addition can keep a formerly singleton last page valid after deletion', async () => {
    const t = await deleteFixture(13), hold = t.hold('delete /knowledge/13')
    try {
      t.page(2); await turn()
      const deleting = t.vm.onDelete(t.vm.list[0]); await turn()
      t.records.push(entry(14, 'New last item'))
      hold.resolve('captured'); await deleting; await turn()
      assert.equal(t.vm.page, 2); assert.deepEqual(t.vm.list.map(row => row.id), [14])
    } finally { await t.end() }
  })
  await test('superseded page error cannot toast over a newer successful result', async () => {
    const t = await fixture(), old = t.hold('get /knowledge/page')
    try { const a = t.vm.load(); await turn(); t.records = [entry(2, 'Beta')]; await t.vm.load(); old.resolve({ code: 500, message: 'Stale page failure' }); await a; await turn(); assert.deepEqual(t.messages, []); assert.equal(t.vm.list[0].title, 'Beta'); assert.equal(t.vm.loading, false); assert.equal(t.vm.loadError, false); assert.equal(old.call.config.signal.aborted, true) } finally { await t.end() }
  })
  await test('actual create refresh retains new category when the initial old snapshot arrives last', async () => {
    const t = await fixture({ initialCategories: true })
    try { await t.create(); assert.deepEqual([...t.vm.categories], ['Existing', 'New category']); t.initialCategories.resolve('captured'); await turn(); assert.deepEqual([...t.vm.categories], ['Existing', 'New category']); assert.equal(t.posts().length, 1); assert.equal(t.posts()[0].body.content, '  exact new content\n '); assert.equal(t.vm.dialogVisible, false); assert.equal(t.vm.form.content, '') } finally { await t.end() }
  })
  await test('input immediately cancels old page before debounce can dispatch', async () => {
    const t = await fixture(), old = t.hold('get /knowledge/page')
    try { const a = t.vm.load(); await turn(); const count = t.gets().length; t.search(' beta '); await turn(); old.resolve({ code: 500, message: 'Debounce gap old failure' }); await a; await turn(); assert.deepEqual(t.messages, []); assert.equal(t.gets().length, count); assert.equal(old.call.config.signal.aborted, true); await waitDebounce(); await turn(); assert.deepEqual(t.gets().at(-1).params, { page: 1, size: 12, keyword: 'beta', category: undefined }) } finally { await t.end() }
  })
  await test('old page success cannot replace a newer page and old finally cannot end its loading', async () => {
    const t = await fixture(), first = t.hold('get /knowledge/page')
    try { const a = t.vm.load(); await turn(); const last = t.hold('get /knowledge/page'); t.records = [entry(2, 'New page')]; const b = t.vm.load(); await turn(); first.resolve('captured'); await a; assert.equal(t.vm.loading, true); last.resolve('captured'); await b; assert.equal(t.vm.list[0].title, 'New page'); assert.equal(t.vm.loading, false) } finally { await t.end() }
  })
  await test('clear two filters debounces once with trimmed input and page one', async () => {
    const t = await fixture()
    try { t.search(' missing '); t.category('Other'); await waitDebounce(); await turn(); assert.ok(t.description().includes('knowledge.noResults')); const n = t.gets().length; t.click('knowledge.clearFilters'); await waitDebounce(); await turn(); assert.equal(t.gets().length, n + 1); assert.deepEqual(t.gets().at(-1).params, { page: 1, size: 12, keyword: undefined, category: undefined }); assert.equal(t.vm.list[0].title, 'Alpha') } finally { await t.end() }
  })
  await test('explicit pagination cancels a pending filter timer instead of later returning to page one', async () => {
    const t = await fixture()
    try { t.records = Array.from({ length: 30 }, (_, i) => entry(i + 1, `Page ${i + 1}`)); await t.vm.load(); t.search('Page'); await turn(); t.page(2); await turn(); const n = t.gets().length; await waitDebounce(); await turn(); assert.equal(t.gets().length, n); assert.equal(t.vm.page, 2); assert.equal(t.vm.list[0].title, 'Page 13'); assert.equal(t.vm.total, 30) } finally { await t.end() }
  })
  await test('page and categories requests remain independent while the other channel is replaced', async () => {
    const t = await fixture(), cats = t.hold('get /knowledge/categories')
    try { const c = t.vm.loadCategories(); await turn(); const page = t.hold('get /knowledge/page'); const a = t.vm.load(); await turn(); await t.vm.loadCategories(); assert.notEqual(page.call.config.signal?.aborted, true); await t.vm.load(); cats.resolve('captured'); page.resolve('captured'); await Promise.all([a, c]); assert.equal(t.vm.list[0].title, 'Alpha'); assert.deepEqual([...t.vm.categories], ['Existing']); assert.deepEqual(t.messages, []) } finally { await t.end() }
  })
  for (const http of [false, true]) await test(`current ${http ? 'HTTP' : 'business'} page failure remains visible and explicit GET retry recovers`, async () => {
    const t = await fixture(), held = t.hold('get /knowledge/page')
    try { const op = t.vm.load(); await turn(); held.resolve(http ? { httpStatus: 500, message: 'Current page failure' } : { code: 500, message: 'Current page failure' }); await op; assert.equal(t.vm.loadError, true); assert.ok(t.description().includes('knowledge.loadFailed')); assert.equal(t.messages.filter(v => v[0] === 'error').length, 1); await t.click('common.retry'); await turn(); assert.equal(t.vm.loadError, false); assert.equal(t.vm.list[0].title, 'Alpha'); assert.equal(t.posts().length, 0) } finally { await t.end() }
  })
  await test('current category failure preserves previous options without failing the page', async () => {
    const t = await fixture(), held = t.hold('get /knowledge/categories')
    try { const op = t.vm.loadCategories(); held.resolve({ code: 500, message: 'Current category failure' }); await op; assert.deepEqual([...t.vm.categories], ['Existing']); assert.equal(t.vm.loadError, false); assert.equal(t.vm.list[0].title, 'Alpha'); assert.deepEqual(t.messages, [['error', 'Current category failure']]) } finally { await t.end() }
  })
  for (const http of [false, true]) await test(`current ${http ? 'HTTP' : 'business'} 401 retains shared logout with no anonymous follow-up GET`, async () => {
    const t = await fixture(), held = t.hold('get /knowledge/page')
    try { const op = t.vm.load(); await turn(); const n = t.gets().length; held.resolve(http ? { httpStatus: 401 } : { code: 401, message: 'Current auth expired' }); await op; await turn(); assert.equal(auth.getToken(), null); assert.deepEqual(t.routes, ['/login']); assert.equal(t.messages.filter(m => m[0] === 'error').length, 1); assert.equal(t.gets().length, n); assert.deepEqual([...t.vm.list], []); assert.deepEqual([...t.vm.categories], []); assert.equal(t.vm.loading, false); assert.equal(t.vm.loadError, false) } finally { await t.end() }
  })
  await test('unmount aborts both reads and the scheduled input never dispatches afterwards', async () => {
    const t = await fixture(), cats = t.hold('get /knowledge/categories'), page = t.hold('get /knowledge/page')
    try { const a = t.vm.load(), c = t.vm.loadCategories(); await turn(); t.search('new'); await turn(); t.unmount(); const n = t.gets().length; page.resolve({ code: 500, message: 'Unmount page error' }); cats.resolve({ code: 500, message: 'Unmount categories error' }); await Promise.all([a, c]); await waitDebounce(); assert.deepEqual(t.messages, []); assert.equal(t.gets().length, n); assert.equal(page.call.config.signal.aborted, true); assert.equal(cats.call.config.signal.aborted, true); await t.vm.load(); await t.vm.loadCategories(); assert.equal(t.gets().length, n) } finally { await t.end() }
  })
  // A token notification while List is visible comes from another tab (same-tab login happens on /login).
  for (const kind of ['clear', 'same-token', 'A-B-A']) await test(`auth ${kind} clears old reads/options and scheduled reload${kind === 'clear' ? ' without an anonymous GET' : ', then reloads page one once for the current account'}`, async () => {
    const t = await fixture(), cats = t.hold('get /knowledge/categories')
    try {
      const c = t.vm.loadCategories(); t.search('waiting'); await turn(); const n = t.gets().length
      t.records = [entry(2, 'Beta waiting')]; t.categories = ['Current']
      if (kind === 'clear') auth.clearToken(); else if (kind === 'same-token') auth.setToken('A'); else { auth.setToken('B'); auth.setToken('A') }
      await turn(); cats.resolve(ok(['Stale old option'])); await c; await waitDebounce(); await turn()
      assert.equal(cats.call.config.signal.aborted, true); assert.equal(t.vm.loading, false); assert.equal(t.vm.loadError, false); assert.equal(t.vm.keyword, 'waiting'); assert.deepEqual(t.messages, [])
      if (kind === 'clear') { assert.equal(t.gets().length, n); assert.deepEqual([...t.vm.list], []); assert.deepEqual([...t.vm.categories], []); assert.equal(t.vm.total, 0); return }
      const after = t.gets().slice(n), pages = after.filter(call => call.key === 'get /knowledge/page'), options = after.filter(call => call.key === 'get /knowledge/categories')
      const bearer = call => call.config.headers.get('Authorization')
      assert.equal(pages.length, kind === 'A-B-A' ? 2 : 1); assert.equal(options.length, pages.length)
      assert.ok([...pages.slice(0, -1), ...options.slice(0, -1)].every(call => call.config.signal.aborted), 'superseded B reads are aborted')
      assert.deepEqual(pages.at(-1).params, { page: 1, size: 12, keyword: 'waiting', category: undefined }); assert.equal(bearer(pages.at(-1)), 'Bearer A'); assert.equal(bearer(options.at(-1)), 'Bearer A')
      assert.deepEqual(t.vm.list.map(row => row.title), ['Beta waiting']); assert.equal(t.vm.total, 1); assert.equal(t.vm.page, 1); assert.deepEqual([...t.vm.categories], ['Current'])
      const reads = t.gets().length; await waitDebounce(); await turn(); assert.equal(t.gets().length, reads, 'cancelled debounce must not add a second page read')
      assert.equal(t.calls.length, t.gets().length, 'account reload sends no write')
    } finally { await t.end() }
  })
  await test('account notification on page two shows the new account page one, total and categories', async () => {
    const t = await fixture()
    try {
      t.records = Array.from({ length: 30 }, (_, i) => entry(i + 1, `Page ${i + 1}`)); await t.vm.load(); t.page(2); await turn(); assert.equal(t.vm.page, 2); assert.equal(t.vm.list[0].title, 'Page 13')
      t.records = [entry(91, 'Beta 91', 'B only')]; t.categories = ['B only']; const n = t.gets().length
      auth.setToken('B'); await turn()
      const after = t.gets().slice(n)
      assert.deepEqual(after.map(call => call.key).sort(), ['get /knowledge/categories', 'get /knowledge/page'])
      assert.deepEqual(after.find(call => call.key === 'get /knowledge/page').params, { page: 1, size: 12, keyword: undefined, category: undefined })
      assert.ok(after.every(call => call.config.headers.get('Authorization') === 'Bearer B'))
      assert.equal(t.vm.page, 1); assert.deepEqual(t.vm.list.map(row => row.title), ['Beta 91']); assert.equal(t.vm.total, 1); assert.deepEqual([...t.vm.categories], ['B only'])
      assert.equal(t.vm.loading, false); assert.equal(t.vm.loadError, false); assert.deepEqual(t.messages, []); assert.equal(t.calls.length, t.gets().length)
    } finally { await t.end() }
  })
  await test('empty token initial mount and explicit reads make no GET or POST and do not stay busy', async () => {
    const t = await fixture({ noAuth: true })
    try { assert.equal(t.calls.length, 0); await t.vm.load(); await t.vm.loadCategories(); t.search('empty auth'); await waitDebounce(); assert.equal(t.calls.length, 0); assert.equal(t.vm.loading, false); assert.equal(t.vm.loadError, false) } finally { await t.end() }
  })
  await test('silent auth generation change rejects old data/error and releases only its own page busy', async () => {
    const t = await fixture(), old = t.hold('get /knowledge/page')
    try { const a = t.vm.load(); await turn(); auth.beginAuthAttempt(); old.resolve({ code: 500, message: 'Silent stale error' }); await a; assert.deepEqual(t.messages, []); assert.equal(t.vm.loading, false); assert.equal(t.vm.loadError, false); const last = t.hold('get /knowledge/page'); const b = t.vm.load(); await turn(); assert.equal(t.vm.loading, true); last.resolve('captured'); await b; assert.equal(t.vm.list[0].title, 'Alpha') } finally { await t.end() }
  })
  await test('silent generation old finally cannot release a newer operation in the same channel', async () => {
    const t = await fixture(), old = t.hold('get /knowledge/page')
    try { const a = t.vm.load(); await turn(); auth.beginAuthAttempt(); const newer = t.hold('get /knowledge/page'); const b = t.vm.load(); old.resolve('captured'); await a; assert.equal(t.vm.loading, true); newer.resolve('captured'); await b; assert.equal(t.vm.loading, false); assert.equal(t.vm.list[0].title, 'Alpha') } finally { await t.end() }
  })
  await test('true empty library and filtered-empty render distinct existing actions', async () => {
    const t = await fixture()
    try { t.records = []; await t.vm.load(); assert.ok(t.description().includes('knowledge.empty')); t.search('nothing'); await waitDebounce(); await turn(); assert.ok(t.description().includes('knowledge.noResults')); assert.equal(t.posts().length, 0) } finally { await t.end() }
  })
  await test('auth change closes open delete confirmation box only when a delete is active and export button uses i18n key', async () => {
    const t = await deleteFixture(1), dialogs = []
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs.push(box); return box.promise }
    try {
      assert.equal(t.closedBoxes, 0)
      auth.setToken('B'); await turn()
      assert.equal(t.closedBoxes, 0, 'auth change without active delete must not call ElMessageBox.close')
      t.records = [entry(1, 'Alpha')]; await t.vm.load()
      t.vm.onDelete(t.vm.list[0])
      auth.clearToken(); await turn()
      assert.equal(t.closedBoxes, 1, 'logout with open delete confirmation closes the stale message box')
      const buttons = nodes(t.host).filter(n => n.type === 'button').map(text)
      assert.ok(buttons.includes('knowledge.export'), 'export button must use localized knowledge.export key')
    } finally { t.unmount(); dialogs.forEach(box => box.reject('cancel')); await t.end() }
  })
  await test('unmount closes owned open delete confirmation and ignores late resolve without DELETE', async () => {
    const t = await deleteFixture(1), dialogs = []
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs.push(box); return box.promise }
    try {
      const pending = t.vm.onDelete(t.vm.list[0]); await turn()
      assert.equal(dialogs.length, 1)
      assert.equal(t.closedBoxes, 0)
      t.unmount(); await turn()
      assert.equal(t.closedBoxes, 1, 'unmount with open delete confirmation must close the stale message box once')
      dialogs[0].resolve(); await pending; await turn()
      assert.equal(t.calls.filter(c => c.config.method === 'delete').length, 0, 'late confirm resolve after unmount must not send DELETE')
    } finally { t.unmount(); dialogs.forEach(box => box.reject('cancel')); await t.end() }
  })
  await test('unmount without open delete confirmation or after confirm settles does not call ElMessageBox.close', async () => {
    const t1 = await deleteFixture(1)
    try {
      t1.unmount(); await turn()
      assert.equal(t1.closedBoxes, 0, 'unmount without open delete confirmation must not call ElMessageBox.close')
    } finally { await t1.end() }
    const t2 = await deleteFixture(1), dialogs2 = []
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs2.push(box); return box.promise }
    try {
      const cancelled = t2.vm.onDelete(t2.vm.list[0]); await turn()
      dialogs2[0].reject('cancel'); await cancelled; await turn()
      t2.unmount(); await turn()
      assert.equal(t2.closedBoxes, 0, 'unmount after cancelled delete confirmation must not call ElMessageBox.close')
    } finally { t2.unmount(); dialogs2.forEach(box => box.reject('cancel')); await t2.end() }
    const t3 = await deleteFixture(1), dialogs3 = []
    globalThis.ElMessageBox.confirm = () => { const box = deferred(); dialogs3.push(box); return box.promise }
    try {
      const del = t3.hold('delete /knowledge/1')
      const deleting = t3.vm.onDelete(t3.vm.list[0]); await turn()
      dialogs3[0].resolve(); await turn()
      assert.ok(del.call)
      t3.unmount(); await turn()
      assert.equal(t3.closedBoxes, 0, 'unmount after delete confirmation already settled must not call ElMessageBox.close')
      del.resolve('captured'); await deleting; await turn()
    } finally { t3.unmount(); dialogs3.forEach(box => box.reject('cancel')); await t3.end() }
  })
} finally {
  await Promise.all(Object.values(entries).map(filename => rm(filename, { force: true })))
  delete globalThis.localStorage
}
const result = { total: cases.length, passed: cases.filter(c => c.passed).length, failed: cases.filter(c => !c.passed).length, cases }
await writeFile(path.join(out, 'results.json'), JSON.stringify(result, null, 2))
console.log(JSON.stringify({ total: result.total, passed: result.passed, failed: result.failed }))
if (result.failed) process.exitCode = 1
