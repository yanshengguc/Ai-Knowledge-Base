// Actual dialog/Detail templates and script-setup, real Vue v-model and Axios transport.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, ref, reactive, nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { AxiosHeaders } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.MUTATION_DRAFT_OUTPUT_DIR || path.join(root, 'node_modules/.cache/mutation-drafts'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', userApi: 'src/api/modules/user.ts', user: 'src/stores/user.ts', Edit: 'src/views/knowledge/components/EditKnowledgeDialog.vue', Note: 'src/views/knowledge/components/NoteCreateDialog.vue', Detail: 'src/views/knowledge/Detail.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge', '@/api/modules/user': 'userApi', '@/stores/user': 'user', './components/EditKnowledgeDialog.vue': 'Edit', './components/NoteCreateDialog.vue': 'Note' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = process.env.MUTATION_DRAFT_SOURCE_BEFORE && ['Edit', 'Note', 'Detail'].includes(name) ? path.join(process.env.MUTATION_DRAFT_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor, script = compileScript(descriptor, { id: `actual-mutation-${name}` })
    const template = compileTemplate({ source: descriptor.template.content, filename, id: `actual-mutation-${name}`, compilerOptions: { bindingMetadata: script.bindings } })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios', 'pinia'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:()=>Promise.resolve()}'
    if (dependency === 'vue-router') return 'const useRoute=()=>globalThis.__mutationFixture.route,useRouter=()=>({push:()=>Promise.resolve()})'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const ArrowLeft=null,Edit=null,EditPen=null'
    if (dependency === '@/utils/markdown') return 'const renderMarkdown=value=>value'
    if (dependency === '@/composables/useTextSelection') return 'const useTextSelection=()=>({visible:false,x:0,top:0,bottom:0,text:"",clearSelection:()=>{}})'
    if (dependency.endsWith('/FileUploadPanel.vue')) return `const ${line.match(/^import\s+(\w+)/)[1]}={setup(_,{expose}){expose({resetIf:()=>{}});return()=>null}}`
    if (dependency.endsWith('.vue')) return `const ${line.match(/^import\s+(\w+)/)[1]}={render:()=>null}`
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
const memory = () => { const map = new Map(); return { getItem: k => map.get(k) ?? null, setItem: (k, v) => map.set(k, String(v)), removeItem: k => map.delete(k), clear: () => map.clear() } }
globalThis.localStorage = memory()
globalThis.window = new EventTarget()
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = data => ({ code: 200, message: 'success', data })
async function turn() { for (let i = 0; i < 45; i++) await Promise.resolve(); await nextTick() }
const settled = promise => promise.then(value => ({ value }), error => ({ error }))
function detach(node) { if (node.parent) { const index = node.parent.children.indexOf(node); if (index >= 0) node.parent.children.splice(index, 1); node.parent = null } }
const renderer = createRenderer({
  createElement: type => ({ type, children: [], props: {}, parent: null }),
  insert(node, parent, anchor) { detach(node); const index = anchor ? parent.children.indexOf(anchor) : -1; parent.children.splice(index < 0 ? parent.children.length : index, 0, node); node.parent = parent },
  remove: detach, setElementText: (node, text) => { node.text = text; node.children = [] }, createText: text => ({ type: '#text', text, children: [], props: {} }), setText: (node, text) => { node.text = text },
  createComment: text => ({ type: '#comment', text, children: [], props: {} }), setComment: () => {}, parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1], patchProp: (node, key, _old, value) => { node.props[key] = value },
})
const DialogUI = defineComponent({ name: 'DialogBoundary', props: ['modelValue'], setup: (props, { slots }) => () => h('div', { 'data-visible': props.modelValue }, [slots.default?.(), slots.footer?.()]) })
const FormUI = defineComponent({ name: 'ValidationBoundary', setup: (_props, { expose, slots }) => { expose({ validate: () => globalThis.__mutationFixture.validate() }); return () => h('form', slots.default?.()) } })
const SlotUI = defineComponent({ setup: (_props, { slots, attrs }) => () => h('span', attrs, slots.default?.()) })
const InputUI = defineComponent({ setup: (_props, { attrs }) => () => h('input', attrs) })
const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })
function instances(vnode, found = []) { if (!vnode) return found; if (vnode.component) { found.push(vnode.component); instances(vnode.component.subTree, found) } if (Array.isArray(vnode.children)) vnode.children.forEach(child => instances(child, found)); return found }
let passed = 0, failed = 0
async function test(name, body) { try { await body(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, { useUserStore } = await import(urls.user)
  const Edit = (await import(urls.Edit)).default, Note = (await import(urls.Note)).default, Detail = (await import(urls.Detail)).default
  function fixture() {
    globalThis.localStorage = memory(); auth.setToken('A'); setActivePinia(createPinia()); const user = useUserStore()
    const state = { calls: [], messages: [], events: [], modelEvents: [], route: reactive({ params: { id: '1' } }), server: new Map([[1, { id: 1, title: 'server title', category: 'server category', content: 'server content' }], [2, { id: 2, title: 'other title', content: 'other content' }]]), files: [], validate: () => Promise.resolve(true), delayVisibility: false, apps: [], held: [], plans: new Map(), visible: ref(false), target: ref({ id: 1, title: 'server title', category: 'server category', content: 'server content' }) }
    globalThis.__mutationFixture = state
    globalThis.ElMessage = { success: value => state.messages.push(['success', value]), warning: value => state.messages.push(['warning', value]), error: value => state.messages.push(['error', value]) }
    request.defaults.adapter = async config => {
      const key = `${config.method} ${config.url}`, body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      state.calls.push({ key, body, config })
      const plan = state.plans.get(key)?.shift(); let wire
      if (plan) { plan.body = body; plan.config = config; wire = await plan.promise }
      else wire = ok(null)
      if (wire.code === 200) {
        if (config.method === 'put') { const id = Number(config.url.split('/').pop()); state.server.set(id, { ...state.server.get(id), ...body }) }
        if (config.method === 'post') state.files.push({ id: 700 + state.files.length, fileName: `${body.title}.md`, knowledgeId: Number(config.url.split('/')[2]), status: 'SUCCESS' })
        if (config.method === 'get' && /^\/knowledge\/\d+$/.test(config.url)) wire = ok({ ...state.server.get(Number(config.url.split('/').pop())) })
        if (config.url.startsWith('/file/list/') && wire.data == null) wire = ok([...state.files])
      }
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    state.hold = key => { const plan = deferred(); state.held.push(plan); const queue = state.plans.get(key) || []; queue.push(plan); state.plans.set(key, queue); return plan }
    function install(component) {
      const app = renderer.createApp(component)
      for (const [name, ui] of Object.entries({ 'el-dialog': DialogUI, 'el-form': FormUI, 'el-form-item': SlotUI, 'el-input': InputUI, 'el-button': ButtonUI, 'el-tag': SlotUI, 'el-empty': SlotUI, 'el-skeleton': SlotUI })) app.component(name, ui)
      app.mount({ type: 'root', children: [] }); state.apps.push(app); return app
    }
    state.mount = kind => {
      state.kind = kind
      const component = kind === 'edit' ? Edit : Note
      state.app = install(defineComponent({ setup: () => () => h(component, { visible: state.visible.value, ...(kind === 'edit' ? { detail: state.target.value } : { knowledgeId: state.target.value.id }), 'onUpdate:visible': value => { state.modelEvents.push(value); if (!state.delayVisibility) state.visible.value = value }, [kind === 'edit' ? 'onSaved' : 'onCreated']: () => state.events.push(kind === 'edit' ? 'saved' : 'created') }) }))
      state.child = () => state.app._instance.subTree.component
    }
    state.mountDetail = () => { state.app = install(Detail); state.detail = state.app._instance.setupState }
    state.find = kind => instances(state.app._instance.subTree).find(instance => instance.type === (kind === 'edit' ? Edit : Note))
    state.form = kind => { const component = state.kind ? state.child() : state.find(kind); assert.ok(component, `${kind} must stay mounted`); return component.setupState[kind === 'edit' ? 'editForm' : 'noteForm'] }
    state.busy = kind => { const component = state.kind ? state.child() : state.find(kind); return component.setupState[kind === 'edit' ? 'editing' : 'noteSaving'] }
    state.open = async kind => { if (state.kind) state.visible.value = true; else state.detail[kind === 'edit' ? 'editVisible' : 'noteVisible'] = true; await turn() }
    state.save = kind => { const component = state.kind ? state.child() : state.find(kind); return component.setupState[kind === 'edit' ? 'onSaveEdit' : 'onSaveNote']() }
    state.close = kind => { const component = state.kind ? state.child() : state.find(kind); const dialog = instances(component.subTree).find(instance => instance.type === DialogUI); assert.ok(dialog); dialog.emit('update:modelValue', false) }
    state.end = async () => { state.apps.forEach(app => app.unmount()); state.held.forEach(plan => plan.resolve(ok(null))); await turn(); user.$dispose(); delete globalThis.ElMessage; delete globalThis.__mutationFixture }
    return state
  }
  await test('Detail: signed-out mount and explicit retries issue zero protected GETs', async () => {
    const t = fixture(); auth.clearToken(); t.mountDetail()
    try { await turn(); await t.detail.loadDetail(); await t.detail.loadFileList(); assert.equal(t.calls.length, 0); assert.equal(t.detail.detail, null) } finally { await t.end() }
  })
  for (const change of ['route', 'token', 'same-token', 'storage-clear', 'replace', 'unmount']) await test(`Detail: ${change} cancels old detail and cannot spawn files or apply old 401`, async () => {
    const t = fixture(), old = t.hold('get /knowledge/1'); t.mountDetail()
    try {
      await turn(); const signal = old.config.signal
      if (change === 'route') t.route.params.id = '2'
      if (change === 'token') auth.setToken('B')
      if (change === 'same-token') auth.setToken('A')
      if (change === 'storage-clear') {
        localStorage.clear(); localStorage.setItem('akb_token', 'A')
        const event = new Event('storage'); Object.assign(event, { key: null, storageArea: localStorage }); window.dispatchEvent(event)
      }
      if (change === 'replace') void t.detail.loadDetail()
      if (change === 'unmount') t.app.unmount()
      await turn(); assert.equal(signal?.aborted, true, 'superseded detail transport must be canceled')
      const callsBefore = t.calls.length, messagesBefore = [...t.messages]
      old.resolve({ code: 401, message: 'obsolete detail' }); await turn()
      assert.equal(t.calls.length, callsBefore, 'obsolete detail cannot derive a file GET'); assert.deepEqual(t.messages, messagesBefore); assert.ok(auth.getToken(), 'obsolete 401 cannot log out current account')
      if (change !== 'unmount') { assert.equal(t.detail.detail.id, change === 'route' ? 2 : 1); assert.equal(t.detail.loadFailed, false) }
    } finally { await t.end() }
  })
  for (const change of ['route', 'token', 'replace', 'unmount']) await test(`Detail: ${change} cancels old file list and ignores late failure`, async () => {
    const t = fixture(), old = t.hold('get /file/list/1'); t.mountDetail()
    try {
      await turn(); const signal = old.config.signal
      if (change === 'route') t.route.params.id = '2'
      if (change === 'token') auth.setToken('B')
      if (change === 'replace') void t.detail.loadFileList()
      if (change === 'unmount') t.app.unmount()
      await turn(); assert.equal(signal?.aborted, true, 'superseded file transport must be canceled'); old.resolve({ code: 401, message: 'obsolete files' }); await turn()
      assert.deepEqual(t.messages, []); assert.equal(auth.getToken(), change === 'token' ? 'B' : 'A'); assert.equal(t.detail.fileListLoadFailed, false)
    } finally { await t.end() }
  })
  await test('Detail: independent file refresh does not cancel detail; old storage token event cannot clear current state', async () => {
    const t = fixture(); t.mountDetail()
    try {
      await turn(); const old = t.hold('get /knowledge/1'), refresh = t.detail.reloadDetail(); await turn()
      await t.detail.loadFileList(); assert.equal(old.config.signal?.aborted, false)
      const calls = t.calls.length, event = new Event('storage'); Object.assign(event, { key: 'akb_token', storageArea: localStorage, newValue: 'obsolete' }); window.dispatchEvent(event)
      assert.equal(t.calls.length, calls); assert.equal(t.detail.detail.id, 1); old.resolve(ok(null)); await refresh
    } finally { await t.end() }
  })
  await test('Detail: current file failure exposes retry and a valid restored account reloads', async () => {
    const t = fixture(), old = t.hold('get /file/list/1'); t.mountDetail()
    try {
      await turn(); old.resolve({ code: 500, message: 'current file failure' }); await turn(); assert.equal(t.detail.fileListLoadFailed, true); assert.ok(t.messages.some(x => x[1] === 'current file failure'))
      await t.detail.loadFileList(); assert.equal(t.detail.fileListLoadFailed, false)
      auth.clearToken(); await turn(); const count = t.calls.length; await t.detail.loadDetail(); assert.equal(t.calls.length, count); assert.equal(t.detail.detail, null)
      auth.setToken('B'); await turn(); assert.equal(t.detail.detail.id, 1)
    } finally { await t.end() }
  })
  await test('Detail: onFileDeleted cancels in-flight pre-delete file list GET and reloads post-delete snapshot with new note', async () => {
    const t = fixture()
    const oldFile = { id: 101, fileName: 'old.md', knowledgeId: 1, status: 'SUCCESS' }
    const noteFile = { id: 202, fileName: 'new-note.md', knowledgeId: 1, status: 'SUCCESS' }
    t.files.push(oldFile)
    t.mountDetail()
    try {
      await turn()
      assert.deepEqual(t.detail.fileList.map(f => f.id), [101])
      const preDelete = t.hold('get /file/list/1')
      t.files.push(noteFile)
      const refresh = t.detail.loadFileList()
      await turn()
      assert.equal(preDelete.config.signal?.aborted, false)
      t.files = [noteFile]
      t.detail.onFileDeleted(101)
      assert.deepEqual(t.detail.fileList.map(f => f.id), [])
      assert.equal(preDelete.config.signal?.aborted, true, 'pre-delete in-flight file list GET must be aborted')
      await turn()
      assert.deepEqual(t.detail.fileList.map(f => f.id), [202], 'post-delete refresh keeps newly created note without deleted file')
      preDelete.resolve(ok([oldFile, noteFile]))
      await refresh
      await turn()
      assert.deepEqual(t.detail.fileList.map(f => f.id), [202], 'late pre-delete snapshot cannot resurrect deleted file')
      assert.equal(t.detail.fileListLoadFailed, false)
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })
  await test('Detail: onFileDeleted without an in-flight file list GET removes locally without extra GET', async () => {
    const t = fixture()
    t.files.push({ id: 101, fileName: 'old.md', knowledgeId: 1, status: 'SUCCESS' }, { id: 202, fileName: 'stay.md', knowledgeId: 1, status: 'SUCCESS' })
    t.mountDetail()
    try {
      await turn()
      const callsBefore = t.calls.length
      t.detail.onFileDeleted(101)
      await turn()
      assert.deepEqual(t.detail.fileList.map(f => f.id), [202])
      assert.equal(t.calls.length, callsBefore, 'normal delete with no in-flight GET must not trigger extra file list read')
    } finally { await t.end() }
  })
  await test('Detail: aborted pre-delete file list GET failure after onFileDeleted stays silent', async () => {
    const t = fixture()
    const oldFile = { id: 101, fileName: 'old.md', knowledgeId: 1, status: 'SUCCESS' }
    const noteFile = { id: 202, fileName: 'new-note.md', knowledgeId: 1, status: 'SUCCESS' }
    t.files.push(oldFile)
    t.mountDetail()
    try {
      await turn()
      const preDelete = t.hold('get /file/list/1')
      const refresh = t.detail.loadFileList()
      await turn()
      t.files = [noteFile]
      t.detail.onFileDeleted(101)
      await turn()
      preDelete.resolve({ code: 500, message: 'stale pre-delete list error' })
      await refresh
      await turn()
      assert.deepEqual(t.detail.fileList.map(f => f.id), [202])
      assert.equal(t.detail.fileListLoadFailed, false)
      assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })
  const key = kind => kind === 'edit' ? 'put /knowledge/1' : 'post /knowledge/1/note'
  const draft = (kind, name = 'first') => kind === 'edit' ? { title: `${name} title`, category: '', content: `  ${name} body\n ` } : { title: `  ${name} title  `, content: `  ${name} body\n ` }
  for (const kind of ['edit', 'note']) for (const reopen of [false, true]) await test(`${kind}: pending success preserves ${reopen ? 'reopened' : 'continued input'} draft and still emits same-target data event`, async () => {
    const t = fixture(), held = t.hold(key(kind)); t.mount(kind)
    try {
      await t.open(kind); Object.assign(t.form(kind), draft(kind)); const operation = settled(t.save(kind)); await turn()
      if (reopen) { t.close(kind); await turn(); await t.open(kind) }
      Object.assign(t.form(kind), draft(kind, 'new')); held.resolve(ok(null)); await operation; await turn()
      assert.equal(t.visible.value, true); assert.deepEqual({ ...t.form(kind) }, draft(kind, 'new')); assert.deepEqual(t.messages, []); assert.deepEqual(t.events, [kind === 'edit' ? 'saved' : 'created'])
      assert.deepEqual(held.body, kind === 'edit' ? { title: 'first title', content: '  first body\n ' } : { title: 'first title', content: '  first body\n ' })
    } finally { await t.end() }
  })
  for (const kind of ['edit', 'note']) await test(`${kind}: raw snapshot normalization still completes unchanged current draft`, async () => {
    const t = fixture(); t.mount(kind)
    try { await t.open(kind); Object.assign(t.form(kind), draft(kind)); await t.save(kind); await turn(); assert.equal(t.visible.value, false); assert.equal(t.messages.filter(x => x[0] === 'success').length, 1); assert.deepEqual(t.events, [kind === 'edit' ? 'saved' : 'created']); assert.deepEqual(t.calls.find(x => x.key === key(kind)).body, { title: 'first title', content: '  first body\n ' }) } finally { await t.end() }
  })
  for (const kind of ['edit', 'note']) await test(`${kind}: changing back to submitted raw snapshot permits normal completion`, async () => {
    const t = fixture(), held = t.hold(key(kind)); t.mount(kind)
    try { await t.open(kind); Object.assign(t.form(kind), draft(kind)); const operation = t.save(kind); await turn(); Object.assign(t.form(kind), draft(kind, 'new')); Object.assign(t.form(kind), draft(kind)); held.resolve(ok(null)); await operation; await turn(); assert.equal(t.visible.value, false); assert.equal(t.messages.length, 1) } finally { await t.end() }
  })
  for (const kind of ['edit', 'note']) await test(`${kind}: lock survives close/reopen until old write ends, then new draft can be explicitly saved`, async () => {
    const t = fixture(), held = t.hold(key(kind)); t.mount(kind)
    try {
      await t.open(kind); Object.assign(t.form(kind), draft(kind)); const old = settled(t.save(kind)); await turn(); t.close(kind); await turn(); await t.open(kind); Object.assign(t.form(kind), draft(kind, 'new'))
      await t.save(kind); assert.equal(t.calls.filter(x => x.key === key(kind)).length, 1); assert.equal(t.busy(kind), true)
      held.resolve(ok(null)); await old; await turn(); assert.equal(t.visible.value, true); assert.equal(t.busy(kind), false)
      await t.save(kind); await turn(); assert.equal(t.visible.value, false); assert.equal(t.calls.filter(x => x.key === key(kind)).length, 2); assert.equal(t.calls.filter(x => x.key === key(kind))[1].body.title, 'new title')
    } finally { await t.end() }
  })
  for (const kind of ['edit', 'note']) await test(`${kind}: current genuine failure retains draft and allows explicit retry`, async () => {
    const t = fixture(), held = t.hold(key(kind)); t.mount(kind)
    try { await t.open(kind); Object.assign(t.form(kind), draft(kind)); const operation = t.save(kind); await turn(); held.resolve({ code: 500, message: 'current mutation failed' }); await operation; assert.equal(t.visible.value, true); assert.deepEqual({ ...t.form(kind) }, draft(kind)); assert.equal(t.busy(kind), false); await t.save(kind); await turn(); assert.equal(t.visible.value, false); assert.equal(t.calls.filter(x => x.key === key(kind)).length, 2) } finally { await t.end() }
  })
  await test('edit: rejected validation is handled with zero PUT and unlocks for retry', async () => {
    const t = fixture(); t.mount('edit')
    try { await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); t.validate = () => Promise.reject(false); const result = await settled(t.save('edit')); assert.equal(result.error, undefined); assert.equal(t.calls.length, 0); assert.equal(t.busy('edit'), false); t.validate = () => Promise.resolve(true); await t.save('edit'); assert.equal(t.calls.length, 1) } finally { await t.end() }
  })
  await test('edit: validation lock and synchronous close invalidation work before delayed parent v-model return', async () => {
    const t = fixture(), validate = deferred(); t.mount('edit')
    try { await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); let validations = 0; t.validate = () => { validations++; return validate.promise }; const first = settled(t.save('edit')), second = settled(t.save('edit')); t.delayVisibility = true; t.close('edit'); assert.equal(t.visible.value, true); validate.resolve(true); await Promise.all([first, second]); assert.equal(validations, 1); assert.equal(t.calls.length, 0); assert.equal(t.busy('edit'), false) } finally { validate.resolve(true); await t.end() }
  })
  for (const change of ['target', 'same-token', 'unmount']) await test(`edit: ${change} after submission blocks obsolete UI/data events`, async () => {
    const t = fixture(), held = t.hold(key('edit')); t.mount('edit')
    try { await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); const operation = settled(t.save('edit')); await turn(); if (change === 'target') t.target.value = { id: 2, title: 'other title', content: 'other body' }; if (change === 'same-token') auth.setToken('A'); if (change === 'unmount') t.app.unmount(); await turn(); t.messages.length = 0; t.modelEvents.length = 0; held.resolve(ok(null)); await operation; await turn(); assert.deepEqual(t.events, []); assert.deepEqual(t.messages, []); assert.deepEqual(t.modelEvents, []) } finally { await t.end() }
  })
  await test('note: whitespace required validation warns without POST and raw content stays intact', async () => {
    const t = fixture(); t.mount('note')
    try { await t.open('note'); Object.assign(t.form('note'), { title: '  ', content: 'content' }); await t.save('note'); Object.assign(t.form('note'), { title: 'title', content: ' \n ' }); await t.save('note'); assert.equal(t.calls.length, 0); assert.equal(t.messages.filter(x => x[0] === 'warning').length, 2) } finally { await t.end() }
  })
  for (const failure of [false, true]) await test(`actual Detail saved background ${failure ? 'failure' : 'success'} preserves live new edit draft`, async () => {
    const t = fixture(); t.mountDetail()
    try {
      await turn(); await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); const write = t.hold(key('edit')); const operation = t.save('edit'); await turn(); Object.assign(t.form('edit'), draft('edit', 'new'))
      let refresh; if (failure) refresh = t.hold('get /knowledge/1')
      write.resolve(ok(null)); await operation; await turn(); if (failure) { refresh.resolve({ code: 500, message: 'background refresh failed' }); await turn() }
      assert.ok(t.detail.detail, 'already-loaded detail must survive background failure'); assert.equal(t.detail.editVisible, true); assert.deepEqual({ ...t.form('edit') }, draft('edit', 'new')); assert.equal(t.detail.loadFailed, false)
      assert.equal(t.server.get(1).title, 'first title'); assert.equal(t.calls.filter(x => x.key === 'get /knowledge/1').length, 2)
      if (!failure) assert.equal(t.detail.detail.title, 'first title'); else assert.ok(t.messages.some(x => x[1] === 'background refresh failed'))
    } finally { await t.end() }
  })
  await test('actual Detail current unchanged save still closes and refreshes persisted heading/files', async () => {
    const t = fixture(); t.mountDetail()
    try { await turn(); await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); await t.save('edit'); await turn(); assert.equal(t.detail.editVisible, false); assert.equal(t.detail.detail.title, 'first title'); assert.equal(t.calls.filter(x => x.key === 'get /knowledge/1').length, 2) } finally { await t.end() }
  })
  await test('actual Detail first-load failure still exposes failure state and retry', async () => {
    const t = fixture(), get = t.hold('get /knowledge/1'); t.mountDetail()
    try { get.resolve({ code: 403, message: 'initial denied' }); await turn(); assert.equal(t.detail.detail, null); assert.equal(t.detail.loadFailed, true); await t.detail.loadDetail(); await turn(); assert.equal(t.detail.detail.id, 1); assert.equal(t.detail.loadFailed, false) } finally { await t.end() }
  })
  await test('edit: submitted raw snapshot is captured before validation await, not from later typing', async () => {
    const t = fixture(), validate = deferred(); t.mount('edit')
    try {
      await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); t.validate = () => validate.promise
      const operation = t.save('edit'); Object.assign(t.form('edit'), draft('edit', 'new')); validate.resolve(true); await operation; await turn()
      assert.equal(t.calls[0].body.title, 'first title'); assert.equal(t.calls[0].body.content, '  first body\n '); assert.equal(t.visible.value, true); assert.equal(t.form('edit').title, 'new title')
    } finally { validate.resolve(true); await t.end() }
  })
  await test('edit: same-token auth change during validation cannot start a PUT', async () => {
    const t = fixture(), validate = deferred(); t.mount('edit')
    try { await t.open('edit'); Object.assign(t.form('edit'), draft('edit')); t.validate = () => validate.promise; const operation = t.save('edit'); auth.setToken('A'); validate.resolve(true); await operation; await turn(); assert.equal(t.calls.length, 0); assert.equal(t.busy('edit'), false) } finally { validate.resolve(true); await t.end() }
  })
  for (const change of ['target', 'unmount']) await test(`note: ${change} blocks old creation UI/data completion`, async () => {
    const t = fixture(), held = t.hold(key('note')); t.mount('note')
    try { await t.open('note'); Object.assign(t.form('note'), draft('note')); const operation = t.save('note'); await turn(); if (change === 'target') t.target.value = { id: 2, title: 'other', content: 'other' }; else t.app.unmount(); await turn(); t.modelEvents.length = 0; held.resolve(ok(null)); await operation; assert.deepEqual(t.events, []); assert.deepEqual(t.messages, []); assert.deepEqual(t.modelEvents, []); assert.equal(held.body.title, 'first title') } finally { await t.end() }
  })
  await test('note: explicit same-token auth change closes immediately before shared response cancellation', async () => {
    const t = fixture(), held = t.hold(key('note')); t.mount('note')
    try {
      await t.open('note'); Object.assign(t.form('note'), draft('note')); const operation = t.save('note'); await turn()
      auth.setToken('A'); assert.equal(t.visible.value, false) // New subscription effect, before the existing shared interceptor sees a response.
      held.resolve(ok(null)); await operation; assert.deepEqual(t.events, []); assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })
} finally { for (const filename of Object.values(entries)) await rm(filename, { force: true }); delete globalThis.localStorage }
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
