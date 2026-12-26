// Actual preview SFC + auth/request/knowledge, real Vue and Axios transport semantics.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { parse, compileScript } from '@vue/compiler-sfc'
import { createRenderer, h, nextTick, watch } from 'vue'
import { AxiosError, AxiosHeaders, CanceledError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.FILE_PREVIEW_OUTPUT_DIR || path.join(root, 'node_modules/.cache/file-preview'))
await mkdir(out, { recursive: true })
const paths = { auth: 'src/utils/auth.ts', request: 'src/api/request.ts', knowledge: 'src/api/modules/knowledge.ts', highlight: 'src/utils/highlight.ts', preview: 'src/views/knowledge/components/FilePreview.vue' }
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/knowledge': 'knowledge', '@/utils/highlight': 'highlight' }
for (const [name, relative] of Object.entries(paths)) {
  const filename = process.env.FILE_PREVIEW_SOURCE_BEFORE && ['preview', 'knowledge'].includes(name) ? path.join(process.env.FILE_PREVIEW_SOURCE_BEFORE, 'frontend', relative) : path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (name === 'preview') source = compileScript(parse(source).descriptor, { id: 'actual-file-preview' }).content
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:(...a)=>globalThis.__previewFixture.routes.push(...a)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Fold=null,FullScreen=null,Loading=null,WarningFilled=null'
    if (dependency === '@/composables/useDrawerSize') return 'const useDrawerSize=()=>({fullscreen:false,size:"640px",toggle:()=>{}})'
    if (dependency === '@/utils/markdown') return 'const renderMarkdown=value=>value' // DOM rendering is covered by real browser.
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  // Hold the renderer module independently of the HTTP response to exercise the real SFC lifecycle.
  source = source.replace(/import\((['"])@\/utils\/markdown\1\)/g, 'globalThis.__previewFixture.loadMarkdown()')
  await writeFile(entries[name], source)
}
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
const ok = (id, content = `body-${id}`) => ({ code: 200, message: 'success', data: { id, fileName: `${id}.md`, fileType: 'text/markdown', content } })
async function turn() { for (let i = 0; i < 30; i++) await Promise.resolve(); await nextTick() }
const renderer = createRenderer({ createElement: type => ({ type, children: [] }), insert: (n, p) => p.children.push(n), remove: () => {}, setElementText: () => {}, createText: text => ({ text }), setText: () => {}, createComment: () => ({}), setComment: () => {}, parentNode: () => null, nextSibling: () => null, patchProp: () => {} })
const memory = () => { const map = new Map(); return { getItem: k => map.get(k) ?? null, setItem: (k, v) => map.set(k, String(v)), removeItem: k => map.delete(k) } }
globalThis.localStorage = memory()
let passed = 0, failed = 0
async function test(name, body) { try { await body(); passed++; console.log(`PASS ${name}`) } catch (error) { failed++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, knowledge = await import(urls.knowledge), Preview = (await import(urls.preview)).default
  Preview.render = () => h('div')
  function fixture() {
    globalThis.localStorage = memory(); auth.setToken('A')
    const messages = [], routes = [], calls = [], held = [], queues = new Map(), timers = new Map(), stops = []
    const markdown = { renderMarkdown: text => text }
    const imports = [], importQueue = []
    function holdImport() { const hold = deferred(); importQueue.push(hold); return hold }
    globalThis.__previewFixture = { messages, routes, loadMarkdown() {
      imports.push(true)
      return importQueue.shift()?.promise ?? Promise.resolve(markdown)
    } }
    globalThis.ElMessage = { error: message => messages.push(message) }
    globalThis.window = { setTimeout: (fn, delay) => { const id = timers.size + 1; timers.set(id, { fn, delay }); return id }, clearTimeout: id => timers.delete(id) }
    request.defaults.adapter = async config => {
      const id = Number(config.url.match(/\/file\/(\d+)\/content$/)?.[1]); assert.ok(id, `Unexpected API ${config.url}`)
      calls.push({ id, config })
      const hold = queues.get(id)?.shift()
      if (hold) { hold.config = config; const data = await hold.promise; return { config, data, status: 200, statusText: 'OK', headers: new AxiosHeaders() } }
      return { config, data: ok(id), status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    const app = renderer.createApp(Preview); app.mount({ children: [] }); const state = app._instance.setupState
    let mounted = true
    const unmount = () => { if (mounted) { app.unmount(); mounted = false } }
    function hold(id) { const value = deferred(); held.push(value); const queue = queues.get(id) || []; queue.push(value); queues.set(id, queue); return value }
    return { state, calls, messages, routes, timers, stops, hold, unmount, imports, holdImport, markdown,
      open(id = 101, locate) { state.open({ id, fileName: `file-${id}.md`, locate }) },
      close() { state.visible = false },
      async end() { stops.forEach(stop => stop()); unmount(); held.forEach(value => value.resolve(ok(999, null))); await turn(); delete globalThis.ElMessage; delete globalThis.window; delete globalThis.__previewFixture },
    }
  }
  await test('first nonempty body waits for the renderer; mount, pending GET, empty and unsupported do not load it', async () => {
    const t = fixture()
    try {
      for (const content of [null, '']) {
        const get = t.hold(101)
        t.open(101, { content: 'missing', query: 'missing' }); await turn()
        assert.equal(t.imports.length, 0)
        get.resolve(ok(101, content)); await turn()
        assert.equal(t.imports.length, 0)
        assert.equal(t.state.notSupported, content === null)
        assert.equal(t.state.locateBanner, content === '')
      }
      const module = t.holdImport()
      t.open(); await turn()
      assert.equal(t.state.loading, true, 'body must not be exposed before renderer is ready')
      assert.equal(t.state.renderedHtml, '')
      assert.equal(t.imports.length, 1)
      module.resolve({ renderMarkdown: text => '<p>' + text + '</p>' }); await turn()
      assert.equal(t.state.renderedHtml, '<p>body-101</p>')
      assert.equal(t.state.loading, false)
    } finally { await t.end() }
  })
  for (const interrupt of ['close','unmount','same-token','open-B']) await test(
    `pending renderer cannot affect the preview after ${interrupt}`, async () => {
      const t = fixture(), module = t.holdImport()
      try {
        t.open(101, { content: 'old', query: 'old' }); await turn()
        assert.equal(t.state.loading, true, 'the old operation must still own the pending renderer')
        let next
        if (interrupt === 'open-B') { next = t.hold(202); t.open(202) }
        else if (interrupt === 'close') t.close()
        else if (interrupt === 'unmount') t.unmount()
        else auth.setToken('A')
        if (interrupt === 'close' || interrupt === 'open-B') module.reject(new Error('obsolete renderer'))
        else module.resolve(t.markdown)
        await turn()
        assert.equal(t.state.renderedHtml, '')
        assert.equal(t.state.locateBanner, false)
        assert.equal(t.state.loadFailed, false)
        assert.deepEqual(t.messages, [])
        assert.equal(t.state.loading, !!next)
        if (next) {
          next.resolve(ok(202, 'current B')); await turn()
          assert.equal(t.state.renderedHtml, 'current B')
        }
      } finally { await t.end() }
    })
  await test('retry on the same open file replaces its previous HTML with an empty supported body', async () => {
    const t = fixture()
    try {
      t.open(101); await turn()
      assert.equal(t.state.renderedHtml, 'body-101')
      const previousImports = t.imports.length
      const get = t.hold(101)
      t.state.retry(); await turn()
      assert.equal(t.calls.length, 2)
      assert.equal(t.state.loading, true)
      get.resolve(ok(101, '')); await turn()
      assert.equal(t.state.renderedHtml, '')
      assert.equal(t.state.visible, true)
      assert.equal(t.state.activeFileId, 101)
      assert.equal(t.state.loading, false)
      assert.equal(t.state.loadFailed, false)
      assert.equal(t.state.notSupported, false)
      assert.equal(t.imports.length, previousImports)
    } finally { await t.end() }
  })
  await test('current renderer failure exposes retry and a fresh attempt can render and locate', async () => {
    const t = fixture(), module = t.holdImport()
    try {
      t.open(101, { content: 'missing', query: 'missing' }); await turn()
      assert.equal(t.state.loading, true)
      module.reject(new Error('renderer unavailable')); await turn()
      assert.equal(t.state.loadFailed, true)
      assert.deepEqual(t.messages, ['filePreview.loadFailed'])
      t.state.retry(); await turn()
      assert.equal(t.imports.length, 2)
      assert.equal(t.state.renderedHtml, 'body-101')
      assert.equal(t.state.loadFailed, false)
      assert.equal(t.state.locateBanner, true)
    } finally { await t.end() }
  })
  for (const kind of ['business', 'network']) await test(`close cancels owned Axios GET before late ${kind} error can show any message`, async () => {
    const t = fixture(), hold = t.hold(101)
    try {
      t.open(); await turn(); t.close()
      if (kind === 'business') hold.resolve({ code: 500, message: 'old server failure', data: null }); else hold.reject(new AxiosError('old network failure', 'ERR_NETWORK', hold.config))
      await turn(); assert.deepEqual(t.messages, []); assert.equal(t.state.loadFailed, false); assert.equal(t.state.loading, false); assert.equal(hold.config.signal?.aborted, true)
    } finally { await t.end() }
  })
  await test('unmount rejects late content/error effects and ignores exposed open/retry', async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.open(); await turn(); t.unmount(); hold.resolve({ code: 500, message: 'old after unmount' }); await turn(); t.open(202); t.state.retry(); await turn(); assert.deepEqual(t.messages, []); assert.equal(t.calls.length, 1); assert.equal(hold.config.signal?.aborted, true); assert.equal(t.state.renderedHtml, '') } finally { await t.end() }
  })
  await test('closing suppresses a late successful body and clears current rendered content synchronously', async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.open(); await turn(); t.close(); hold.resolve(ok(101, 'obsolete body')); await turn(); assert.equal(t.state.renderedHtml, ''); t.open(202); await turn(); assert.equal(t.state.renderedHtml, 'body-202'); t.close(); assert.equal(t.state.renderedHtml, ''); assert.equal(t.state.locateBanner, false) } finally { await t.end() }
  })
  await test('opening B aborts A and its failure/finally cannot finish B loading', async () => {
    const t = fixture(), a = t.hold(101), b = t.hold(202)
    try { t.open(); await turn(); t.open(202); await turn(); a.resolve({ code: 500, message: 'A failed' }); await turn(); assert.deepEqual(t.messages, []); assert.equal(t.state.loading, true); assert.equal(t.state.activeFileId, 202); b.resolve(ok(202, 'B current')); await turn(); assert.equal(t.state.renderedHtml, 'B current'); assert.equal(t.state.loading, false); assert.equal(a.config.signal?.aborted, true) } finally { await t.end() }
  })
  await test('same-file reopen owns a fresh request and old success/finally stays obsolete', async () => {
    const t = fixture(), first = t.hold(101), second = t.hold(101)
    try { t.open(); await turn(); t.close(); t.open(); await turn(); first.resolve(ok(101, 'old same file')); await turn(); assert.equal(t.state.renderedHtml, ''); assert.equal(t.state.loading, true); second.resolve(ok(101, 'current same file')); await turn(); assert.equal(t.state.renderedHtml, 'current same file'); assert.equal(first.config.signal?.aborted, true); assert.notEqual(first.config.signal, second.config.signal) } finally { await t.end() }
  })
  for (const token of ['B', 'A']) await test(`explicit new ${token === 'A' ? 'same-token' : 'account'} session closes and clears preview without cancelled-error UI`, async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.open(); await turn(); auth.clearToken(); auth.setToken(token); assert.equal(t.state.visible, false); hold.resolve(ok(101)); await turn(); assert.deepEqual(t.messages, []); assert.equal(t.state.loadFailed, false); assert.equal(t.state.loading, false); assert.equal(t.state.renderedHtml, ''); assert.equal(auth.getToken(), token) } finally { await t.end() }
  })
  await test('explicit same-token replacement also clears already rendered content', async () => {
    const t = fixture()
    try { t.open(); await turn(); assert.equal(t.state.renderedHtml, 'body-101'); auth.setToken('A'); assert.equal(t.state.visible, false); assert.equal(t.state.renderedHtml, ''); assert.equal(t.calls.length, 1) } finally { await t.end() }
  })
  await test('closed retry is ignored and a later live open still works', async () => {
    const t = fixture()
    try { t.open(); await turn(); t.close(); t.state.retry(); await turn(); assert.equal(t.calls.length, 1); t.open(202); await turn(); assert.equal(t.calls.length, 2); assert.equal(t.state.renderedHtml, 'body-202') } finally { await t.end() }
  })
  await test('rapid retry during current loading cannot stack requests', async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.open(); t.state.retry(); t.state.retry(); await turn(); hold.resolve(ok(101)); await turn(); assert.equal(t.calls.length, 1); assert.equal(t.state.renderedHtml, 'body-101') } finally { await t.end() }
  })
  await test('current genuine failure exposes retry and preserves pending locate through successful retry', async () => {
    const t = fixture(), failure = t.hold(101), success = t.hold(101)
    try {
      t.open(101, { content: 'missing located chunk', query: 'located' }); await turn(); failure.resolve({ code: 500, message: 'current wire error' }); await turn()
      assert.equal(t.state.loadFailed, true); assert.equal(t.state.loading, false); assert.deepEqual(t.messages, ['current wire error', 'filePreview.loadFailed'])
      t.state.retry(); t.state.retry(); await turn(); success.resolve(ok(101, 'new current body')); await turn()
      assert.equal(t.calls.length, 2); assert.equal(t.state.renderedHtml, 'new current body'); assert.equal(t.state.loadFailed, false); assert.equal(t.state.locateBanner, true); assert.equal(t.state.locateChunkText, 'missing located chunk'); assert.equal(t.state.locateQuery, 'located'); assert.notEqual(failure.config.signal, success.config.signal)
    } finally { await t.end() }
  })
  await test('a current Axios cancellation has no failure UI or hung loading', async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.open(); await turn(); hold.reject(new CanceledError('synthetic transport cancellation', hold.config)); await turn(); assert.equal(t.state.loadFailed, false); assert.equal(t.state.loading, false); assert.deepEqual(t.messages, []) } finally { await t.end() }
  })
  for (const content of [null, '']) await test(`current ${content === null ? 'unsupported null' : 'empty supported'} content keeps normal state`, async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.open(); await turn(); hold.resolve(ok(101, content)); await turn(); assert.equal(t.state.notSupported, content === null); assert.equal(t.state.loading, false); assert.equal(t.state.loadFailed, false); assert.deepEqual(t.messages, []) } finally { await t.end() }
  })
  for (const kind of ['business', 'http']) await test(`current ${kind} 401 still clears authentication/navigates without component false failure`, async () => {
    const t = fixture(), hold = t.hold(101)
    try {
      t.open(); await turn()
      if (kind === 'business') hold.resolve({ code: 401, message: 'current unauthorized' }); else hold.reject(new AxiosError('current unauthorized', 'ERR_BAD_REQUEST', hold.config, null, { config: hold.config, status: 401, statusText: 'Unauthorized', data: {}, headers: new AxiosHeaders() }))
      await turn(); assert.equal(auth.getToken(), null); assert.deepEqual(t.routes, ['/login']); assert.equal(t.messages.length, 1); assert.equal(t.messages.includes('filePreview.loadFailed'), false); assert.equal(t.state.visible, false); assert.equal(t.state.loading, false)
    } finally { await t.end() }
  })
  await test('close in real Vue post-flush before nextTick locate cannot add a stale fallback banner', async () => {
    const t = fixture(), hold = t.hold(101)
    try { t.stops.push(watch(() => t.state.renderedHtml, value => { if (value) t.close() }, { flush: 'post' })); t.open(101, { content: 'locate me', query: 'me' }); await turn(); hold.resolve(ok(101, 'content ready')); await turn(); assert.equal(t.state.visible, false); assert.equal(t.state.locateBanner, false); assert.equal(t.state.locateChunkText, ''); assert.equal(t.timers.size, 0) } finally { await t.end() }
  })
  await test('unbound getFileContent(id) stays compatible with existing callers', async () => {
    const t = fixture()
    try { const result = await knowledge.getFileContent(404); assert.equal(result.data.id, 404); assert.equal(t.calls.at(-1).config.url, '/file/404/content'); assert.equal(t.calls.at(-1).config.signal, undefined) } finally { await t.end() }
  })
  await test('closing preview cancels only its GET and leaves another consumer request/session usable', async () => {
    const t = fixture(), own = t.hold(101), other = t.hold(404)
    try {
      t.open(); const separate = knowledge.getFileContent(404); await turn(); t.close()
      own.resolve(ok(101)); other.resolve(ok(404, 'other consumer body')); const result = await separate; await turn()
      assert.equal(result.data.content, 'other consumer body'); assert.equal(auth.getToken(), 'A'); assert.equal(other.config.signal, undefined); assert.equal(own.config.signal?.aborted, true); assert.deepEqual(t.messages, [])
    } finally { await t.end() }
  })
  await test('jumpTo during loading updates pendingLocate instead of dropping the new target', async () => {
    const t = fixture(), get = t.hold(101)
    try {
      t.open(101, { content: 'initial chunk', query: 'initial' }); await turn()
      assert.equal(t.state.loading, true)
      assert.equal(t.state.jumpTo({ content: 'updated chunk', query: 'updated' }), true)
      get.resolve(ok(101, 'body without match')); await turn()
      assert.equal(t.state.loading, false)
      assert.equal(t.state.locateBanner, true)
      assert.equal(t.state.locateChunkText, 'updated chunk')
      assert.equal(t.state.locateQuery, 'updated')
    } finally { await t.end() }
  })
  await test('highlightChunk retries without trailing "..." or "…" when exact match misses', async () => {
    const t = fixture()
    const oldDoc = globalThis.document, oldNodeFilter = globalThis.NodeFilter
    try {
      const fullText = '这是完整原文内容后面还有更多说明文字'
      const textNode = { data: fullText }
      const marks = []
      globalThis.NodeFilter = { SHOW_TEXT: 4 }
      globalThis.document = {
        createTreeWalker: () => {
          let done = false
          return { nextNode: () => { if (done) return null; done = true; return textNode } }
        },
        createRange: () => {
          let s = 0, e = 0
          return {
            setStart(_n, off) { s = off },
            setEnd(_n, off) { e = off },
            extractContents() { return { text: textNode.data.slice(s, e) } },
            insertNode(mark) { marks.push({ mark, start: s, end: e, text: textNode.data.slice(s, e) }) },
          }
        },
        createElement: () => ({
          className: '',
          children: [],
          classList: { add() {}, remove() {} },
          appendChild(child) { this.children.push(child) },
          scrollIntoView() {},
        }),
      }
      t.open(101); await turn()
      t.state.articleRef = { querySelectorAll: () => [] }
      assert.equal(t.state.jumpTo({ content: '这是完整原文内容...', query: '标题' }), true)
      assert.equal(t.state.locateBanner, false)
      assert.equal(marks.at(-1).text, '这是完整原文内容')
      assert.equal(t.state.jumpTo({ content: '这是完整原文内容…', query: '标题' }), true)
      assert.equal(t.state.locateBanner, false)
      assert.equal(marks.at(-1).text, '这是完整原文内容')
      textNode.data = '原文真的包含...'
      assert.equal(t.state.jumpTo({ content: '原文真的包含...', query: '标题' }), true)
      assert.equal(marks.at(-1).text, '原文真的包含...')
    } finally {
      if (oldDoc === undefined) delete globalThis.document; else globalThis.document = oldDoc
      if (oldNodeFilter === undefined) delete globalThis.NodeFilter; else globalThis.NodeFilter = oldNodeFilter
      await t.end()
    }
  })
} finally { for (const entry of Object.values(entries)) await rm(entry, { force: true }); delete globalThis.localStorage }
console.log(`RESULT ${passed} passed; ${failed} failed`)
if (failed) process.exitCode = 1
