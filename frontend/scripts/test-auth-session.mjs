// Real Axios interceptors, auth, Pinia actions and Login/List script-setup.
// Network, storage, navigation, UI and download are the only replaced boundaries.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript } from '@vue/compiler-sfc'
import { createPinia, setActivePinia } from 'pinia'
import { createRenderer, defineComponent, h, nextTick } from 'vue'
import axios, { AxiosError, AxiosHeaders } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.AUTH_SESSION_OUTPUT_DIR || path.join(root, 'node_modules/.cache/auth-session'))
const before = process.env.AUTH_SESSION_SOURCE_BEFORE
await mkdir(out, { recursive: true })
const paths = {
  auth: 'src/utils/auth.ts', request: 'src/api/request.ts', userApi: 'src/api/modules/user.ts',
  knowledge: 'src/api/modules/knowledge.ts', user: 'src/stores/user.ts', routerIndex: 'src/router/index.ts', Login: 'src/views/auth/Login.vue', List: 'src/views/knowledge/List.vue', Layout: 'src/layouts/Layout.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const aliases = { '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/user': 'userApi', '@/api/modules/knowledge': 'knowledge', '@/stores/user': 'user' }
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const memory = () => { const map = new Map(); return { getItem: k => map.get(k) ?? null, setItem: (k, v) => map.set(k, String(v)), removeItem: k => map.delete(k), clear: () => map.clear() } }
globalThis.localStorage = memory()
const nativeStorageListeners = []
globalThis.window = { addEventListener: (name, listener) => { if (name === 'storage') nativeStorageListeners.push(listener) }, removeEventListener: () => {}, innerWidth: 1440 }
const deferred = () => { let resolve, reject; const promise = new Promise((a, b) => { resolve = a; reject = b }); return { promise, resolve, reject } }
async function turn() { for (let i = 0; i < 25; i++) await Promise.resolve(); await nextTick() }
const ok = data => ({ code: 200, message: 'success', data })
const renderer = createRenderer({ createElement: type => ({ type, children: [] }), insert: (n, p) => p.children.push(n), remove: () => {}, setElementText: () => {}, createText: text => ({ text }), setText: () => {}, createComment: () => ({}), setComment: () => {}, parentNode: () => null, nextSibling: () => null, patchProp: () => {} })
for (const [name, relative] of Object.entries(paths)) {
  let filename = path.join(root, relative)
  if (before && ['auth', 'request', 'user', 'routerIndex', 'Login', 'List', 'Layout'].includes(name)) filename = path.join(before, 'frontend', relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) source = compileScript(parse(source).descriptor, { id: `actual-auth-${name}` }).content
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
  source = source.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  if (name === 'routerIndex') {
    source = source.replace(/import\(['"]@\/stores\/user['"]\)/g, `import(${JSON.stringify(urls.user)})`)
    source = source.replace(/import\(['"]@\/(?:views|layouts)\/[^'"]+['"]\)/g, 'Promise.resolve({})')
  }
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'pinia', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === 'vue-router') return name === 'routerIndex'
      ? 'const createRouter=()=>({ beforeEach(fn){ globalThis.__routerBeforeEach=fn } }); const createWebHistory=()=>({})'
      : 'const useRouter=()=>globalThis.__authFixture.router; const router=globalThis.__authRouter; const useRoute=()=>({path:"/knowledge"})'
    if (dependency === '@/stores/chat') return 'const useChatStore=()=>globalThis.__authFixture.chat'
    if (dependency === '@/stores/jumpTrail') return 'const useJumpTrailStore=()=>({trail:[],cursor:-1,portalOpen:false,canGoBack:false,waypointVersion:0,openPortal:()=>{},closePortal:()=>{},clearTrail:()=>{},teleportToFile:()=>{},recordStop:()=>{},requestPin:()=>{},goBack:()=>{},jumpToIndex:()=>{}})'
    if (dependency === '@/api/learning') return 'const getLearningAttemptsStatus=()=>Promise.resolve({code:200,data:true}),listDueLearningReviews=()=>Promise.resolve({code:200,data:[]})'
    if (dependency === '@/api/modules/waypoint') return 'const listWaypoints=()=>Promise.resolve({code:200,data:[]})'
    if (dependency === '@/i18n') return 'const setLocale=()=>{}'
    if (dependency.endsWith('.vue')) return `const ${line.match(/^import\s+(\w+)/)[1]}={}`
    if (dependency === '@/router') return 'const router=globalThis.__authRouter'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const Plus=null,Delete=null,Search=null,Download=null'
    if (dependency === '@/utils/category') return 'const categoryTagType=()=>""'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}
globalThis.__authRouter = { push: (...args) => globalThis.__authFixture.router.push(...args) }
let pass = 0, fail = 0
async function test(name, body) { try { await body(); pass++; console.log(`PASS ${name}`) } catch (error) { fail++; console.error(`FAIL ${name}: ${error.stack}`) } }
try {
  const auth = await import(urls.auth), request = (await import(urls.request)).default, { useUserStore } = await import(urls.user)
  await import(urls.routerIndex)
  const Login = (await import(urls.Login)).default, List = (await import(urls.List)).default, Layout = (await import(urls.Layout)).default
  Login.render = List.render = Layout.render = () => h('div')
  function fixture(initial = 'A') {
    globalThis.localStorage = memory()
    auth.clearToken(); if (initial) auth.setToken(initial)
    const calls = [], messages = [], routes = [], downloads = [], handlers = new Map(), mounted = []
    const state = { calls, messages, routes, downloads, handlers, chat: { messages: ['current chat'], stop: () => Promise.resolve(false) }, router: { push: destination => { routes.push(destination); state.onNavigate?.(destination); return Promise.resolve() } } }
    globalThis.__authFixture = state
    globalThis.ElMessage = { error: x => messages.push(['error', x]), success: x => messages.push(['success', x]) }
    globalThis.document = { createElement: () => ({ click: () => downloads.push('click') }) }
    globalThis.window = { innerWidth: 1440, addEventListener: () => {}, removeEventListener: () => {} }
    const oldCreate = URL.createObjectURL, oldRevoke = URL.revokeObjectURL
    URL.createObjectURL = blob => { downloads.push(blob); return 'blob:synthetic' }; URL.revokeObjectURL = () => downloads.push('revoke')
    setActivePinia(createPinia())
    const store = useUserStore()
    request.defaults.adapter = async config => {
      const token = config.headers.get('Authorization'), body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      calls.push({ url: config.url, token, body })
      let data
      if (handlers.has(config.url)) data = await handlers.get(config.url)(config, body)
      else if (config.url === '/user/me') data = ok({ id: token === 'Bearer B' ? 2 : 1, username: token === 'Bearer B' ? 'B' : 'A', admin: token === 'Bearer B' })
      else if (config.url === '/user/login') data = ok(body.username)
      else if (config.url === '/knowledge/page') data = ok({ list: [], total: 0, page: 1, size: 12 })
      else if (config.url === '/knowledge/categories') data = ok([])
      else data = ok({ value: 7 })
      return { config, status: 200, statusText: 'OK', headers: new AxiosHeaders(data instanceof Blob ? { 'Content-Type': data.type } : {}), data }
    }
    function mount(component) { const app = renderer.createApp(component); app.mount({ children: [] }); mounted.push(app); return { app, state: app._instance.setupState } }
    return { ...state, store, mount, end() { mounted.forEach(app => app.unmount()); store.$dispose(); URL.createObjectURL = oldCreate; URL.revokeObjectURL = oldRevoke; delete globalThis.document; delete globalThis.window; delete globalThis.ElMessage } }
  }
  const settled = promise => promise.then(value => ({ value }), error => ({ error }))
  for (const shape of ['business401', 'http401', 'business500', 'network', 'timeout', 'json', 'blob']) {
    await test(`old ${shape} result cannot affect a newer session`, async () => {
      const t = fixture(), pending = deferred()
      try {
        t.handlers.set('/held', config => pending.promise.then(() => {
          if (shape === 'http401') throw new AxiosError('old unauthorized', 'ERR_BAD_REQUEST', config, null, { config, status: 401, data: {}, headers: new AxiosHeaders(), statusText: 'Unauthorized' })
          if (shape === 'network' || shape === 'timeout') throw new AxiosError('old failure', shape === 'timeout' ? 'ECONNABORTED' : 'ERR_NETWORK', config)
          if (shape === 'business401' || shape === 'business500') return { code: shape === 'business401' ? 401 : 500, message: 'old failure', data: null }
          return shape === 'blob' ? new Blob(['A-only export']) : ok({ privateValue: 'A' })
        }))
        const operation = settled(request.get('/held', shape === 'blob' ? { responseType: 'blob' } : {})); await turn()
        assert.equal(t.calls.at(-1).token, 'Bearer A'); auth.clearToken(); auth.setToken('B'); pending.resolve(); const result = await operation
        assert.equal(auth.getToken(), 'B'); assert.equal(axios.isCancel(result.error), true); assert.deepEqual(t.routes, []); assert.deepEqual(t.messages, [])
      } finally { t.end() }
    })
  }
  await test('logout and re-setting identical token still rejects old response', async () => {
    const t = fixture(), pending = deferred()
    try { t.handlers.set('/held', () => pending.promise); const old = settled(request.get('/held')); await turn(); auth.clearToken(); auth.setToken('A'); pending.resolve(ok('old')); assert.equal(axios.isCancel((await old).error), true); assert.equal(auth.getToken(), 'A') } finally { t.end() }
  })
  for (const shape of ['business401', 'http401']) await test(`current ${shape} clears storage and live Pinia identity`, async () => {
    const t = fixture()
    try {
      await t.store.ensureProfile(); assert.equal(t.store.id, 1)
      t.handlers.set('/fail', config => { if (shape === 'business401') return { code: 401, message: 'expired', data: null }; throw new AxiosError('expired', 'ERR_BAD_REQUEST', config, null, { config, status: 401, data: {}, headers: new AxiosHeaders(), statusText: 'Unauthorized' }) })
      const result = await settled(request.get('/fail')); assert.ok(result.error); assert.equal(auth.getToken(), null); assert.equal(t.store.token, ''); assert.equal(t.store.id, null); assert.equal(t.store.username, ''); assert.equal(t.store.isAdmin, false); assert.equal(localStorage.getItem('akb_username'), null); assert.deepEqual(t.routes, ['/login']); assert.equal(t.messages.length, 1)
    } finally { t.end() }
  })
  await test('current JSON/blob successes unwrap and current failures report', async () => {
    const t = fixture()
    try { assert.deepEqual(await request.get('/json'), ok({ value: 7 })); const blob = new Blob(['normal']); t.handlers.set('/blob', () => blob); assert.equal(await request.get('/blob', { responseType: 'blob' }), blob); t.handlers.set('/error', () => ({ code: 500, message: 'current error' })); assert.ok((await settled(request.get('/error'))).error); assert.deepEqual(t.messages, [['error', 'current error']]) } finally { t.end() }
  })
  await test('native token storage events advance auth context and ignore unrelated stores and keys', async () => {
    const t = fixture(), changes = []; const unsubscribe = auth.onAuthChange(context => changes.push(context))
    try {
      const prior = auth.getAuthContext()
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_username', storageArea: localStorage, newValue: 'B' }))
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: {}, newValue: 'B' }))
      assert.deepEqual(changes, [])
      localStorage.setItem('akb_token', 'B')
      localStorage.setItem('akb_username', 'account-a')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'A', newValue: 'B' }))
      assert.equal(changes.length, 1); assert.equal(changes[0].token, 'B'); assert.ok(changes[0].generation > prior.generation)
      localStorage.setItem('akb_token', 'C')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'B', newValue: 'C' }))
      assert.equal(changes.length, 2); assert.equal(changes.at(-1).token, 'C')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'A', newValue: 'B' }))
      assert.equal(changes.length, 2, 'delayed duplicate event for B must not roll back current token C')
      localStorage.setItem('akb_token', 'B')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'C', newValue: 'B' }))
      assert.equal(changes.length, 3); assert.equal(changes.at(-1).token, 'B')
      const oldContext = changes.at(-1)
      const beforeClear = auth.getAuthContext()
      localStorage.clear?.()
      localStorage.setItem('akb_token', 'B')
      localStorage.setItem('akb_username', 'restored-account')
      nativeStorageListeners.forEach(listener => listener({ key: null, storageArea: localStorage, oldValue: null, newValue: null }))
      assert.equal(changes.length, 4); assert.equal(changes[3].token, 'B'); assert.ok(changes[3].generation > beforeClear.generation)
      assert.equal(auth.isAuthContextCurrent(oldContext), false, 'clear followed by the same token must invalidate the previous owner')
      assert.equal(localStorage.getItem('akb_username'), 'restored-account', 'native bridge must not remove the shared username key')
    } finally { unsubscribe(); t.end() }
  })
  await test('actual List export cannot start a download after session changed and unmounted', async () => {
    const t = fixture(), pending = deferred()
    try { t.handlers.set('/knowledge/export', () => pending.promise); const list = t.mount(List); await turn(); const task = list.state.onExport(); await turn(); list.app.unmount(); t.store.logout(); auth.setToken('B'); pending.resolve(new Blob(['A only'])); await task; assert.deepEqual(t.downloads, []); assert.equal(auth.getToken(), 'B') } finally { t.end() }
  })
  await test('actual current List export creates and revokes one download', async () => {
    const t = fixture(), blob = new Blob(['A export'])
    try { t.handlers.set('/knowledge/export', () => blob); const list = t.mount(List); await list.state.onExport(); assert.deepEqual(t.downloads, [blob, 'click', 'revoke']) } finally { t.end() }
  })
  // R23: actual List entry + actual shared request/auth; only transport and DOM download are synthetic.
  for (const code of [500, 503, 401]) await test(`current JSON export ${code} reports once without downloading`, async () => {
    const t = fixture()
    try {
      t.handlers.set('/knowledge/export', () => new Blob([JSON.stringify({ code, message: `Export failed ${code}`, data: null })], { type: 'application/json;charset=UTF-8' }))
      const list = t.mount(List); await list.state.onExport()
      assert.deepEqual(t.downloads, []); assert.deepEqual(t.messages, [['error', `Export failed ${code}`]])
      assert.equal(auth.getToken(), code === 401 ? null : 'A'); assert.deepEqual(t.routes, code === 401 ? ['/login'] : [])
    } finally { t.end() }
  })
  await test('malformed current JSON export fails once without downloading', async () => {
    const t = fixture()
    try {
      t.handlers.set('/knowledge/export', () => new Blob(['{broken'], { type: 'application/json' }))
      const list = t.mount(List); await list.state.onExport()
      assert.deepEqual(t.downloads, []); assert.equal(t.messages.length, 1); assert.equal(t.messages[0][0], 'error'); assert.equal(auth.getToken(), 'A'); assert.deepEqual(t.routes, [])
    } finally { t.end() }
  })
  for (const text of ['', '{"code":500,"message":"这是正文 🔖","data":null}\r\n  ']) await test(`Markdown ${text ? 'JSON-looking UTF-8' : 'empty'} export preserves original Blob and bytes`, async () => {
    const t = fixture(), blob = new Blob([text], { type: 'text/markdown;charset=UTF-8' })
    try {
      t.handlers.set('/knowledge/export', () => blob); const list = t.mount(List); await list.state.onExport()
      assert.deepEqual(t.downloads, [blob, 'click', 'revoke']); assert.deepEqual(Buffer.from(await t.downloads[0].arrayBuffer()), Buffer.from(text)); assert.deepEqual(t.messages, [])
    } finally { t.end() }
  })
  await test('leaving List with the same auth cancels all pending exports and cannot download', async () => {
    const t = fixture(), pending = deferred(), signals = []; let tasks = []
    try {
      t.handlers.set('/knowledge/export', config => { signals.push(config.signal); return pending.promise })
      const list = t.mount(List); tasks = [list.state.onExport(), list.state.onExport()]; await turn(); assert.equal(signals.length, 2)
      list.app.unmount(); pending.resolve(new Blob(['old Markdown'], { type: 'text/markdown' })); await Promise.all(tasks)
      assert.ok(signals.every(signal => signal?.aborted)); assert.deepEqual(t.downloads, []); assert.deepEqual(t.messages, []); assert.equal(auth.getToken(), 'A')
    } finally { pending.resolve(new Blob(['old'])); await Promise.all(tasks); t.end() }
  })
  for (const change of ['unmount', 'new account', 'same-token generation']) await test(`JSON Blob reading ${change} cannot show old 401, navigate or download`, async () => {
    const t = fixture(), reader = deferred(); let readCount = 0, task
    const blob = new Blob(['{"code":401,"message":"old export 401","data":null}'], { type: 'application/json' })
    blob.text = () => { readCount++; return reader.promise }
    try {
      t.handlers.set('/knowledge/export', () => blob); const list = t.mount(List); task = list.state.onExport(); await turn()
      assert.equal(readCount, 1, 'JSON MIME must enter asynchronous decoding before ownership changes')
      if (change === 'unmount') list.app.unmount()
      else if (change === 'new account') auth.setToken('B')
      else auth.beginAuthAttempt()
      reader.resolve('{"code":401,"message":"old export 401","data":null}'); await task
      assert.equal(auth.getToken(), change === 'new account' ? 'B' : 'A'); assert.deepEqual(t.messages, []); assert.deepEqual(t.routes, []); assert.deepEqual(t.downloads, [])
    } finally { reader.resolve('{"code":401,"message":"old export 401","data":null}'); await task; t.end() }
  })
  await test('empty auth cannot start an export from actual List entry', async () => {
    const t = fixture('')
    try {
      t.handlers.set('/knowledge/export', () => new Blob(['anonymous'])); const list = t.mount(List); await list.state.onExport()
      assert.equal(t.calls.filter(call => call.url === '/knowledge/export').length, 0); assert.deepEqual(t.downloads, []); assert.deepEqual(t.messages, [])
    } finally { t.end() }
  })
  for (const outcome of ['success', 'failure']) await test(`old profile ${outcome} cannot overwrite new account profile`, async () => {
    const t = fixture(), pending = deferred(); let profiles = 0
    try {
      t.handlers.set('/user/me', () => ++profiles === 1 ? pending.promise : ok({ id: 2, username: 'B', admin: true }))
      const old = t.store.ensureProfile(); await turn(); t.store.logout(); await t.store.login({ username: 'B', password: 'synthetic' })
      if (outcome === 'success') pending.resolve(ok({ id: 1, username: 'A', admin: false })); else pending.reject(new Error('old failure'))
      await old; assert.equal(t.store.token, 'B'); assert.equal(t.store.id, 2); assert.equal(t.store.username, 'B'); assert.equal(t.store.isAdmin, true); assert.equal(localStorage.getItem('akb_username'), 'B')
    } finally { t.end() }
  })
  await test('same-session profile requests use last-started response, including old failure', async () => {
    const t = fixture(), first = deferred(), second = deferred(); let count = 0
    try { t.handlers.set('/user/me', () => ++count === 1 ? first.promise : second.promise); const old = t.store.ensureProfile(), latest = t.store.ensureProfile(); await turn(); second.resolve(ok({ id: 9, username: 'latest', admin: true })); await latest; first.reject(new Error('old error')); await old; assert.equal(t.store.id, 9); assert.equal(t.store.isAdmin, true) } finally { t.end() }
  })
  await test('logout followed by same-token login prevents old profile restoration', async () => {
    const t = fixture(), pending = deferred(); let count = 0
    try { t.handlers.set('/user/me', () => ++count === 1 ? pending.promise : ok({ id: 3, username: 'new A', admin: false })); const old = t.store.ensureProfile(); await turn(); t.store.logout(); await t.store.login({ username: 'A', password: 'synthetic' }); pending.resolve(ok({ id: 1, username: 'old A', admin: true })); await old; assert.equal(t.store.id, 3); assert.equal(t.store.username, 'new A'); assert.equal(t.store.isAdmin, false) } finally { t.end() }
  })
  await test('newly established session clears previous profile before new profile finishes', async () => {
    const t = fixture(), pending = deferred()
    try { await t.store.ensureProfile(); t.handlers.set('/user/me', () => pending.promise); const login = settled(t.store.login({ username: 'B', password: 'synthetic' })); await turn(); assert.equal(t.store.token, 'B'); assert.equal(t.store.id, null); assert.equal(t.store.isAdmin, false); pending.resolve(ok({ id: 2, username: 'B', admin: true })); assert.equal((await login).error, undefined) } finally { t.end() }
  })
  await test('current profile failure degrades admin and register still uses actual API', async () => {
    const t = fixture('B')
    try { await t.store.ensureProfile(); t.handlers.set('/user/me', () => { throw new Error('current offline') }); await t.store.ensureProfile(); assert.equal(t.store.isAdmin, false); await t.store.register({ username: 'synthetic', password: 'synthetic' }); assert.equal(t.calls.at(-1).url, '/user/register') } finally { t.end() }
  })
  await test('latest directly called login wins out of order', async () => {
    const t = fixture(''), a = deferred(), b = deferred()
    try { t.handlers.set('/user/login', (_c, body) => body.username === 'A' ? a.promise : b.promise); const old = settled(t.store.login({ username: 'A', password: 'synthetic' })); const latest = settled(t.store.login({ username: 'B', password: 'synthetic' })); await turn(); b.resolve(ok('B')); assert.equal((await latest).error, undefined); a.resolve(ok('A')); assert.equal(axios.isCancel((await old).error), true); assert.equal(t.store.token, 'B'); assert.equal(t.store.id, 2) } finally { t.end() }
  })
  await test('logout invalidates a pending direct login', async () => {
    const t = fixture(''), pending = deferred()
    try { t.handlers.set('/user/login', () => pending.promise); const login = settled(t.store.login({ username: 'A', password: 'synthetic' })); await turn(); t.store.logout(); pending.resolve(ok('A')); assert.equal(axios.isCancel((await login).error), true); assert.equal(auth.getToken(), null); assert.equal(t.store.id, null) } finally { t.end() }
  })
  await test('cancelling older login signal cannot cancel a newer attempt', async () => {
    const t = fixture(''), a = deferred(), b = deferred(), controller = new AbortController()
    try { t.handlers.set('/user/login', (_c, body) => body.username === 'A' ? a.promise : b.promise); const old = settled(t.store.login({ username: 'A', password: 'synthetic' }, { signal: controller.signal })); const latest = settled(t.store.login({ username: 'B', password: 'synthetic' })); await turn(); controller.abort(); b.resolve(ok('B')); await latest; a.resolve(ok('A')); assert.equal(axios.isCancel((await old).error), true); assert.equal(t.store.token, 'B') } finally { t.end() }
  })
  await test('Login locks before validation and during POST; repeated submits send one request', async () => {
    const t = fixture(''), validation = deferred(), pending = deferred(); let validations = 0
    try {
      t.handlers.set('/user/login', () => pending.promise); const view = t.mount(Login); view.state.formRef = { validate: () => { validations++; return validation.promise } }; view.state.form.username = 'A'; view.state.form.password = 'synthetic'
      const first = view.state.onSubmit(), repeat = view.state.onSubmit(); assert.equal(validations, 1); validation.resolve(true); await turn(); const third = view.state.onSubmit(); await turn(); assert.equal(t.calls.filter(x => x.url === '/user/login').length, 1); pending.resolve(ok('A')); await Promise.all([first, repeat, third]); assert.equal(t.routes.filter(x => x === '/knowledge').length, 1)
    } finally { validation.resolve(true); pending.resolve(ok('A')); await turn(); t.end() }
  })
  for (const phase of ['validate', 'POST', 'profile']) await test(`leaving Login while ${phase} waits cannot establish session or navigate`, async () => {
    const t = fixture(''), pending = deferred()
    try {
      if (phase === 'POST') t.handlers.set('/user/login', () => pending.promise)
      if (phase === 'profile') t.handlers.set('/user/me', () => pending.promise)
      const view = t.mount(Login); view.state.formRef = { validate: () => phase === 'validate' ? pending.promise : Promise.resolve(true) }; view.state.form.username = 'A'; view.state.form.password = 'synthetic'
      const submit = view.state.onSubmit(); await turn(); view.app.unmount(); pending.resolve(phase === 'POST' ? ok('A') : phase === 'profile' ? ok({ id: 1, username: 'A', admin: true }) : true); await submit
      assert.equal(auth.getToken(), null); assert.equal(t.store.token, ''); assert.deepEqual(t.routes, []); assert.deepEqual(t.messages, []); if (phase === 'validate') assert.equal(t.calls.length, 0)
    } finally { t.end() }
  })
  await test('normal Login failure unlocks for retry; successful navigation unmount preserves login', async () => {
    const t = fixture(''); let tries = 0
    try {
      t.handlers.set('/user/login', () => ++tries === 1 ? { code: 400, message: 'synthetic bad password' } : ok('B'))
      const view = t.mount(Login); view.state.formRef = { validate: () => Promise.resolve(true) }; view.state.form.username = 'B'; view.state.form.password = 'synthetic'
      const oldConsole = console.error; console.error = () => {}; try { await view.state.onSubmit() } finally { console.error = oldConsole }
      assert.equal(view.state.loading, false); assert.equal(t.calls.filter(x => x.url === '/user/login').length, 1)
      t.onNavigate = () => view.app.unmount(); globalThis.__authFixture.onNavigate = t.onNavigate
      await view.state.onSubmit(); assert.equal(auth.getToken(), 'B'); assert.equal(t.store.id, 2); assert.equal(t.routes.at(-1), '/knowledge'); assert.equal(t.calls.filter(x => x.url === '/user/login').length, 2)
    } finally { t.end() }
  })
  for (const kind of ['unauthorized', 'network']) await test(`Login profile ${kind} has distinct authenticated outcome`, async () => {
    const t = fixture('')
    try {
      t.handlers.set('/user/me', () => { if (kind === 'unauthorized') return { code: 401, message: 'profile expired' }; throw new Error('profile network unavailable') })
      const view = t.mount(Login); view.state.formRef = { validate: () => Promise.resolve(true) }; view.state.form.username = 'A'; view.state.form.password = 'synthetic'
      await view.state.onSubmit()
      assert.equal(auth.getToken(), kind === 'unauthorized' ? null : 'A'); assert.equal(t.store.token, kind === 'unauthorized' ? '' : 'A'); assert.equal(t.store.isAdmin, false)
      assert.equal(t.messages.filter(x => x[0] === 'success').length, kind === 'unauthorized' ? 0 : 1); assert.equal(t.routes.includes('/knowledge'), kind === 'network')
    } finally { t.end() }
  })
  await test('rejected validation unlocks without POST and permits a later valid submit', async () => {
    const t = fixture(''); let count = 0
    try {
      const view = t.mount(Login); view.state.formRef = { validate: () => ++count === 1 ? Promise.reject(false) : Promise.resolve(true) }; view.state.form.username = 'A'; view.state.form.password = 'synthetic'
      const oldConsole = console.error; console.error = () => {}; try { await view.state.onSubmit() } finally { console.error = oldConsole }
      assert.equal(view.state.loading, false); assert.equal(t.calls.length, 0); await view.state.onSubmit(); assert.equal(auth.getToken(), 'A')
    } finally { t.end() }
  })
  await test('old anonymous login 401 cannot invalidate a newer pending login', async () => {
    const t = fixture(''), a = deferred(), b = deferred()
    try {
      t.handlers.set('/user/login', (_config, body) => body.username === 'A' ? a.promise : b.promise)
      const old = settled(t.store.login({ username: 'A', password: 'synthetic' })), latest = settled(t.store.login({ username: 'B', password: 'synthetic' }))
      await turn(); a.resolve({ code: 401, message: 'old invalid credentials' }); const oldResult = await old
      b.resolve(ok('B')); const result = await latest
      assert.equal(axios.isCancel(oldResult.error), true); assert.equal(result.error, undefined); assert.equal(t.store.token, 'B'); assert.deepEqual(t.routes, []); assert.deepEqual(t.messages, [])
    } finally { t.end() }
  })
  await test('leaving Login also suppresses its late unauthorized response navigation', async () => {
    const t = fixture(''), pending = deferred()
    try {
      t.handlers.set('/user/login', () => pending.promise)
      const view = t.mount(Login); view.state.formRef = { validate: () => Promise.resolve(true) }; view.state.form.username = 'A'; view.state.form.password = 'synthetic'
      const task = view.state.onSubmit(); await turn(); view.app.unmount(); pending.resolve({ code: 401, message: 'old login unauthorized' }); await task
      assert.deepEqual(t.routes, []); assert.deepEqual(t.messages, []); assert.equal(auth.getToken(), null)
    } finally { t.end() }
  })
  for (const outcome of ['success', 'failure']) for (const change of ['B', 'unmount']) await test(`old Layout stop ${outcome} after ${change} cannot mutate current session/chat/UI`, async () => {
    const t = fixture(), stop = deferred()
    try {
      t.chat.stop = () => stop.promise
      const layout = t.mount(Layout); await turn(); const task = layout.state.onCommand('logout'); await turn()
      if (change === 'B') { auth.clearToken(); await t.store.login({ username: 'B', password: 'synthetic' }) }
      else layout.app.unmount()
      t.chat.messages = ['new chat']; const beforeIdentity = [t.store.token, t.store.id, t.store.username, t.store.isAdmin]
      if (outcome === 'success') stop.resolve(true); else stop.reject(new Error('old stop failed'))
      await task
      assert.deepEqual([t.store.token, t.store.id, t.store.username, t.store.isAdmin], beforeIdentity); assert.equal(auth.getToken(), change === 'B' ? 'B' : 'A'); assert.deepEqual(t.chat.messages, ['new chat']); assert.deepEqual(t.routes, []); assert.deepEqual(t.messages, [])
    } finally { t.end() }
  })
  for (const outcome of ['success', 'failure']) await test(`current Layout stop ${outcome} retains normal logout semantics`, async () => {
    const t = fixture()
    try {
      t.chat.stop = () => outcome === 'success' ? Promise.resolve(true) : Promise.reject(new Error('current stop failed'))
      const layout = t.mount(Layout); await turn(); await layout.state.onCommand('logout')
      assert.equal(auth.getToken(), outcome === 'success' ? null : 'A'); assert.equal(t.store.token, outcome === 'success' ? '' : 'A'); assert.deepEqual(t.chat.messages, outcome === 'success' ? [] : ['current chat']); assert.deepEqual(t.routes, outcome === 'success' ? ['/login'] : []); assert.equal(t.messages.length, 1); assert.equal(t.messages[0][0], outcome === 'success' ? 'success' : 'error')
    } finally { t.end() }
  })
  await test('Layout cross-tab switch A to admin B refreshes profile and closes mobile drawer', async () => {
    const t = fixture('A')
    try {
      const layout = t.mount(Layout); await turn()
      assert.equal(t.store.id, 1); assert.equal(t.store.username, 'A'); assert.equal(t.store.isAdmin, false)
      layout.state.mobileMenuVisible = true
      localStorage.setItem('akb_token', 'B')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'A', newValue: 'B' }))
      await turn()
      assert.equal(layout.state.mobileMenuVisible, false)
      assert.equal(t.calls.filter(c => c.url === '/user/me' && c.token === 'Bearer B').length, 1)
      assert.equal(t.store.id, 2); assert.equal(t.store.username, 'B'); assert.equal(t.store.isAdmin, true); assert.equal(localStorage.getItem('akb_username'), 'B')
    } finally { t.end() }
  })
  await test('Layout cross-tab switch admin B back to non-admin A downgrades isAdmin and updates profile', async () => {
    const t = fixture('B')
    try {
      const layout = t.mount(Layout); await turn()
      assert.equal(t.store.id, 2); assert.equal(t.store.username, 'B'); assert.equal(t.store.isAdmin, true)
      localStorage.setItem('akb_token', 'A')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'B', newValue: 'A' }))
      await turn()
      assert.equal(t.calls.filter(c => c.url === '/user/me' && c.token === 'Bearer A').length, 1)
      assert.equal(t.store.id, 1); assert.equal(t.store.username, 'A'); assert.equal(t.store.isAdmin, false); assert.equal(localStorage.getItem('akb_username'), 'A')
    } finally { t.end() }
  })
  await test('Layout cross-tab localStorage.clear followed by restored token re-fetches profile', async () => {
    const t = fixture('A')
    try {
      const layout = t.mount(Layout); await turn()
      assert.equal(t.store.id, 1); assert.equal(t.store.username, 'A')
      const before = t.calls.filter(c => c.url === '/user/me').length
      localStorage.clear()
      localStorage.setItem('akb_token', 'A')
      nativeStorageListeners.forEach(listener => listener({ key: null, storageArea: localStorage, oldValue: null, newValue: null }))
      await turn()
      assert.equal(t.calls.filter(c => c.url === '/user/me').length, before + 1)
      assert.equal(t.store.id, 1); assert.equal(t.store.username, 'A'); assert.equal(t.store.isAdmin, false)
      void layout
    } finally { t.end() }
  })
  await test('Layout cross-tab logout clears store without requesting /user/me or navigating', async () => {
    const t = fixture('A')
    try {
      const layout = t.mount(Layout); await turn()
      layout.state.mobileMenuVisible = true
      const before = t.calls.filter(c => c.url === '/user/me').length
      localStorage.removeItem('akb_token')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'A', newValue: null }))
      await turn()
      assert.equal(layout.state.mobileMenuVisible, false)
      assert.equal(t.store.token, ''); assert.equal(t.store.id, null); assert.equal(t.store.username, ''); assert.equal(t.store.isAdmin, false)
      assert.equal(t.calls.filter(c => c.url === '/user/me').length, before)
      assert.deepEqual(t.routes, [])
    } finally { t.end() }
  })
  await test('Layout unmount cleans up auth listener so later cross-tab switch sends zero /user/me', async () => {
    const t = fixture('A')
    try {
      const layout = t.mount(Layout); await turn()
      layout.app.unmount()
      const before = t.calls.filter(c => c.url === '/user/me').length
      localStorage.setItem('akb_token', 'B')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'A', newValue: 'B' }))
      await turn()
      assert.equal(t.calls.filter(c => c.url === '/user/me').length, before)
    } finally { t.end() }
  })
  await test('Layout rapid cross-tab switches A -> B -> C prevent stale B profile from overwriting C', async () => {
    const t = fixture('A'), pendingB = deferred()
    try {
      t.handlers.set('/user/me', config => {
        const token = config.headers.get('Authorization')
        if (token === 'Bearer B') return pendingB.promise
        if (token === 'Bearer C') return ok({ id: 3, username: 'C', admin: false })
        return ok({ id: 1, username: 'A', admin: false })
      })
      const layout = t.mount(Layout); await turn()
      assert.equal(t.store.id, 1); assert.equal(t.store.username, 'A')
      localStorage.setItem('akb_token', 'B')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'A', newValue: 'B' }))
      await turn()
      localStorage.setItem('akb_token', 'C')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'B', newValue: 'C' }))
      await turn()
      pendingB.resolve(ok({ id: 2, username: 'B', admin: true }))
      await turn()
      assert.equal(t.store.token, 'C'); assert.equal(t.store.id, 3); assert.equal(t.store.username, 'C'); assert.equal(t.store.isAdmin, false)
      assert.equal(localStorage.getItem('akb_username'), 'C')
      void layout
    } finally { pendingB.resolve(ok({ id: 2, username: 'B', admin: true })); t.end() }
  })
  await test('concurrent same-session ensureProfile awaits newer in-flight profile when Call #1 settles first', async () => {
    const t = fixture('B'), first = deferred(), second = deferred(); let count = 0
    try {
      t.handlers.set('/user/me', () => ++count === 1 ? first.promise : second.promise)
      const p1 = t.store.ensureProfile(), p2 = t.store.ensureProfile()
      let p1Done = false; p1.then(() => { p1Done = true })
      await turn()
      first.resolve(ok({ id: 1, username: 'stale', admin: false }))
      await turn()
      assert.equal(p1Done, false, 'Call #1 must wait for newer in-flight same-session ensureProfile')
      second.resolve(ok({ id: 2, username: 'B', admin: true }))
      await p1
      assert.equal(p1Done, true)
      assert.equal(t.store.isAdmin, true)
      assert.equal(t.store.id, 2)
      await p2
    } finally { first.resolve(ok({ id: 1, username: 'stale', admin: false })); second.resolve(ok({ id: 2, username: 'B', admin: true })); t.end() }
  })
  await test('concurrent ensureProfile returns cleanly on cross-account switch A -> B without waiting or overwriting B', async () => {
    const t = fixture('A'), pendingA = deferred(), pendingB = deferred()
    try {
      t.handlers.set('/user/me', config => config.headers.get('Authorization') === 'Bearer A' ? pendingA.promise : pendingB.promise)
      const p1 = t.store.ensureProfile(); await turn()
      auth.setToken('B')
      const p2 = t.store.ensureProfile()
      let p2Done = false; p2.then(() => { p2Done = true })
      await turn()
      pendingA.resolve(ok({ id: 1, username: 'A', admin: true }))
      await p1
      assert.equal(p2Done, false, 'Old Account A ensureProfile must not block waiting on Account B')
      assert.equal(t.store.token, 'B'); assert.equal(t.store.id, null); assert.equal(t.store.isAdmin, false)
      pendingB.resolve(ok({ id: 2, username: 'B', admin: true }))
      await p2
      assert.equal(t.store.id, 2); assert.equal(t.store.isAdmin, true)
    } finally { pendingA.resolve(ok({ id: 1, username: 'A', admin: true })); pendingB.resolve(ok({ id: 2, username: 'B', admin: true })); t.end() }
  })
  await test('real router.beforeEach on /admin with concurrent ensureProfile grants true to real admin', async () => {
    const t = fixture('B'), first = deferred(), second = deferred(); let count = 0
    try {
      t.handlers.set('/user/me', () => ++count === 1 ? first.promise : second.promise)
      const guard = globalThis.__routerBeforeEach({ name: 'admin', meta: { requiresAdmin: true } })
      await turn()
      const layoutCall = t.store.ensureProfile()
      await turn()
      first.resolve(ok({ id: 2, username: 'B', admin: true }))
      await turn()
      second.resolve(ok({ id: 2, username: 'B', admin: true }))
      const result = await guard
      await layoutCall
      assert.equal(result, true)
    } finally { first.resolve(ok({ id: 2, username: 'B', admin: true })); second.resolve(ok({ id: 2, username: 'B', admin: true })); t.end() }
  })
  await test('real router.beforeEach on /admin redirects to login when session logs out while ensureProfile is pending', async () => {
    const t = fixture('B'), pending = deferred()
    try {
      t.handlers.set('/user/me', () => pending.promise)
      const guard = globalThis.__routerBeforeEach({ name: 'admin', meta: { requiresAdmin: true } })
      await turn()
      auth.clearToken()
      pending.resolve(ok({ id: 2, username: 'B', admin: true }))
      const result = await guard
      assert.deepEqual(result, { name: 'login' })
    } finally { pending.resolve(ok({ id: 2, username: 'B', admin: true })); t.end() }
  })
  await test('real router.beforeEach on /admin re-fetches profile and redirects to knowledge on cross-tab switch B -> A', async () => {
    const t = fixture('B'), pendingB = deferred()
    try {
      t.handlers.set('/user/me', config => {
        const token = config.headers.get('Authorization')
        if (token === 'Bearer B') return pendingB.promise
        return ok({ id: 1, username: 'A', admin: false })
      })
      const guard = globalThis.__routerBeforeEach({ name: 'admin', meta: { requiresAdmin: true } })
      await turn()
      localStorage.setItem('akb_token', 'A')
      nativeStorageListeners.forEach(listener => listener({ key: 'akb_token', storageArea: localStorage, oldValue: 'B', newValue: 'A' }))
      pendingB.resolve(ok({ id: 2, username: 'B', admin: true }))
      const result = await guard
      assert.equal(t.calls.filter(c => c.url === '/user/me' && c.token === 'Bearer A').length, 1)
      assert.equal(t.store.id, 1); assert.equal(t.store.isAdmin, false)
      assert.deepEqual(result, { name: 'knowledge' })
    } finally { pendingB.resolve(ok({ id: 2, username: 'B', admin: true })); t.end() }
  })
} finally { for (const filename of Object.values(entries)) await rm(filename, { force: true }); delete globalThis.__authFixture; delete globalThis.__authRouter; delete globalThis.__routerBeforeEach; delete globalThis.localStorage }
console.log(`RESULT ${pass} passed; ${fail} failed`)
if (fail) process.exitCode = 1
