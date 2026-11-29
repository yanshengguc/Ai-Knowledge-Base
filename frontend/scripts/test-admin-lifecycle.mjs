// Actual Admin SFC behavior, real auth/request/store/i18n, synthetic transport only.
// Install at frontend/scripts/test-admin-lifecycle.mjs, or pass frontendRoot as argv[2].
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { createRequire } from 'node:module'
import { fileURLToPath, pathToFileURL } from 'node:url'

const root = path.resolve(process.argv[2] || path.join(path.dirname(fileURLToPath(import.meta.url)), '..'))
const require = createRequire(path.join(root, 'package.json'))
const ts = require('typescript')
const { parse, compileScript } = require('@vue/compiler-sfc')
const { createRenderer, nextTick } = await import(pathToFileURL(require.resolve('vue')).href)
const { createPinia } = await import(pathToFileURL(require.resolve('pinia')).href)
const output = path.resolve(process.env.ADMIN_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/admin-lifecycle'))
await mkdir(output, { recursive: true })
const sources = {
  auth: 'src/utils/auth.ts', request: 'src/api/request.ts',
  api: 'src/api/modules/admin.ts', userApi: 'src/api/modules/user.ts',
  store: 'src/stores/user.ts', view: 'src/views/admin/Admin.vue',
  zh: 'src/locales/zh.ts', en: 'src/locales/en.ts', i18n: 'src/i18n.ts',
}
const files = Object.fromEntries(Object.keys(sources).map(key => [key, path.join(output, `${key}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(files).map(([key, value]) => [key, pathToFileURL(value).href]))
const aliases = {
  '@/utils/auth': 'auth', '@/api/request': 'request', '@/api/modules/admin': 'api',
  '@/api/modules/user': 'userApi', '@/stores/user': 'store',
  '@/locales/zh': 'zh', '@/locales/en': 'en',
}
const storage = new Map()
globalThis.localStorage = {
  getItem: key => storage.get(key) ?? null,
  setItem: (key, value) => storage.set(key, String(value)),
  removeItem: key => storage.delete(key),
}
const listeners = new Map()
globalThis.window = {
  performance: globalThis.performance,
  addEventListener(type, listener) {
    if (!listeners.has(type)) listeners.set(type, new Set())
    listeners.get(type).add(listener)
  },
  removeEventListener: (type, listener) => listeners.get(type)?.delete(listener),
}
function otherTabToken(token) {
  const oldValue = localStorage.getItem('akb_token')
  localStorage.setItem('akb_token', token)
  for (const listener of listeners.get('storage') || []) {
    listener({ key: 'akb_token', oldValue, newValue: token, storageArea: localStorage })
  }
}
function deferred() {
  let resolve, reject
  const promise = new Promise((a, b) => { resolve = a; reject = b })
  return { promise, resolve, reject }
}
async function turn() {
  for (let i = 0; i < 60; i++) await Promise.resolve()
  await nextTick()
}
const settled = promise => promise.then(value => ({ value }), error => ({ error }))
const ok = data => ({ code: 200, data })
const row = { id: 2, username: 'synthetic-target', role: 'user' }
const renderer = createRenderer({
  createElement: () => ({}), insert() {}, remove() {}, createText: () => ({}),
  createComment: () => ({}), setText() {}, setComment() {}, setElementText() {},
  parentNode() {}, nextSibling() {}, patchProp() {},
})
let failures = 0
let count = 0
try {
  for (const [key, relative] of Object.entries(sources)) {
    const sourceRoot = process.env.ADMIN_LIFECYCLE_SOURCE_BEFORE && ['view', 'api'].includes(key) ? process.env.ADMIN_LIFECYCLE_SOURCE_BEFORE : root
    let source = await readFile(path.join(sourceRoot, relative), 'utf8')
    if (key === 'view') source = compileScript(parse(source).descriptor, { id: 'actual-admin' }).content
    source = ts.transpileModule(source, {
      compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext },
    }).outputText.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
    source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
      if (dependency === '@/router') return 'const router={push:()=>Promise.resolve()}'
      if (dependency === 'vue-router') return 'const useRouter=()=>({push:value=>{globalThis.__adminRoutes.push(value);return Promise.resolve()}})'
      if (dependency === '@element-plus/icons-vue') return 'const Refresh={},Search={}'
      const url = aliases[dependency] ? urls[aliases[dependency]]
        : pathToFileURL(dependency === 'axios'
          ? path.join(root, 'node_modules/axios/index.js') : require.resolve(dependency)).href
      return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(url))
    })
    await writeFile(files[key], source)
  }
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const api = await import(urls.api)
  const { useUserStore } = await import(urls.store)
  const Admin = (await import(urls.view)).default
  const i18n = (await import(urls.i18n)).default
  Admin.render = () => null // Presentation is not part of this setup behavior test.

  async function fixture(token = 'synthetic-account-A', { profile = { id: 1, username: 'synthetic-admin', admin: true } } = {}) {
    if (token) auth.setToken(token)
    else auth.clearToken()
    const calls = [], messages = [], pending = [], boxes = [], routes = []
    globalThis.__adminRoutes = routes
    let held = false, closedBoxes = 0, unmounted = false
    let records = Array.from({ length: 11 }, (_, index) => ({ ...row, id: index + 2 }))
    globalThis.ElMessage = {
      success: value => messages.push(['success', value]),
      error: value => messages.push(['error', value]),
    }
    function box() {
      const result = deferred()
      result.closed = false
      boxes.push(result)
      return result.promise
    }
    globalThis.ElMessageBox = {
      confirm: box, prompt: box,
      close() {
        closedBoxes += 1
        for (const entry of boxes) entry.closed = true
        // A closed old window may still resolve later: never auto-reject here.
      },
    }
    request.defaults.adapter = async config => {
      calls.push(config)
      let data
      if (config.url === '/user/me') data = profile
      else if (config.url === '/admin/overview') data = { fileStatus: { SUCCESS: 1, FAILED: 2, PROCESSING: 3, CUSTOM: 4 } }
      else if (config.method === 'get' && config.url === '/admin/users') {
        const start = (config.params.page - 1) * config.params.size
        data = { list: records.slice(start, start + config.params.size), total: records.length }
      } else if (['patch', 'put', 'delete'].includes(config.method)) {
        data = null
      } else throw new Error(`Unexpected synthetic endpoint: ${config.method} ${config.url}`)
      if (held && config.url !== '/user/me') {
        const gate = deferred()
        pending.push({ ...gate, config })
        data = await gate.promise
      }
      if (config.method === 'delete') records = records.filter(user => user.id !== Number(config.url.split('/').at(-1)))
      return { data: ok(data), config, status: 200, statusText: 'OK', headers: {} }
    }
    const pinia = createPinia()
    const store = useUserStore(pinia)
    await store.ensureProfile()
    assert.equal(store.token, token || '')
    assert.equal(store.id, token ? profile.id : null)
    assert.equal(store.isAdmin, !!token && !!profile.admin)
    const app = renderer.createApp(Admin)
    app.use(pinia)
    app.use(i18n)
    app.mount({})
    await turn()
    const unmount = () => {
      if (!unmounted) { unmounted = true; app.unmount() }
    }
    return {
      vm: app._instance.setupState, calls, messages, pending, boxes, store, routes,
      get closedBoxes() { return closedBoxes },
      hold() { held = true },
      writes: () => calls.filter(config => config.method !== 'get'),
      unmount,
      async end() {
        unmount()
        // Cleanup can start a stale follow-up request; release those too.
        for (let index = 0; index < pending.length; index++) {
          pending[index].resolve({ list: [], total: 0 })
          await turn()
        }
        boxes.forEach(entry => entry.reject('cancel'))
        await turn()
        store.$dispose()
      },
    }
  }
  async function test(name, body, token, options) {
    count += 1
    const fixtureState = await fixture(token, options)
    try {
      await body(fixtureState)
      console.log(`PASS ${name}`)
    } catch (error) {
      failures += 1
      console.log(`FAIL ${name}\n${error.stack}`)
    } finally {
      await fixtureState.end()
    }
  }

  for (const endpoint of ['overview', 'users']) {
    await test(`${endpoint} API forwards a direct AbortSignal`, async f => {
      const controller = new AbortController()
      if (endpoint === 'overview') await api.getAdminOverview(controller.signal)
      else await api.getAdminUsers({ page: 1, size: 10 }, controller.signal)
      assert.equal(f.calls.at(-1).signal, controller.signal)
    })
  }
  await test('superseding a GET aborts its transport', async f => {
    f.hold()
    const older = settled(f.vm.loadUsers())
    const newer = settled(f.vm.loadUsers())
    await turn()
    assert.equal(f.pending[0].config.signal?.aborted, true)
    f.pending[0].resolve({ list: [], total: 0 })
    f.pending[1].resolve({ list: [row], total: 1 })
    await Promise.all([older, newer])
  })
  await test('newest search/page snapshot wins and owns busy state', async f => {
    f.hold()
    f.vm.keyword = 'old'
    const older = settled(f.vm.loadUsers())
    f.vm.keyword = 'new'
    f.vm.page = 2
    const newer = settled(f.vm.loadUsers())
    await turn()
    f.pending[1].resolve({ list: [{ ...row, id: 33 }], total: 21 })
    await newer
    assert.equal(f.vm.users[0].id, 33, 'new response must commit')
    assert.equal(f.vm.usersLoading, false, 'current response releases busy state')
    f.pending[0].resolve({ list: [row], total: 11 })
    await older
    assert.equal(f.vm.users[0].id, 33, 'older response must not overwrite it')
    assert.equal(f.vm.total, 21)
  })
  await test('older completion leaves current GET busy', async f => {
    f.hold()
    const older = settled(f.vm.loadUsers())
    const newer = settled(f.vm.loadUsers())
    await turn()
    f.pending[0].resolve({ list: [row], total: 1 })
    await older
    assert.equal(f.vm.usersLoading, true)
    f.pending[1].resolve({ list: [row], total: 1 })
    await newer
    assert.equal(f.vm.usersLoading, false)
  })
  await test('unmount aborts pending users and overview GETs', async f => {
    f.hold()
    const users = settled(f.vm.loadUsers())
    const overview = settled(f.vm.loadOverview())
    await turn()
    f.unmount()
    assert.equal(f.pending[0].config.signal?.aborted, true)
    assert.equal(f.pending[1].config.signal?.aborted, true)
    f.pending[0].resolve({ list: [{ id: 99 }], total: 1 })
    f.pending[1].resolve({ fileStatus: { CUSTOM: 99 } })
    await Promise.all([users, overview])
    assert.notEqual(f.vm.users[0]?.id, 99)
    assert.notEqual(f.vm.overview?.fileStatus?.CUSTOM, 99)
  })
  await test('delete sole final-page user falls back and loads prior page', async f => {
    f.vm.page = 2
    await f.vm.loadUsers()
    const target = f.vm.users[0]
    const operation = f.vm.onDeleteUser(target)
    f.boxes[0].resolve()
    await operation
    assert.equal(f.vm.page, 1)
    assert.equal(f.vm.total, 10)
    assert.equal(f.vm.users.length, 10)
  })

  for (const action of ['onChangeRole', 'onResetPassword', 'onDeleteUser']) {
    await test(`${action}: closed old-account dialog cannot submit`, async f => {
      const operation = f.vm[action](row)
      otherTabToken('synthetic-account-B')
      await turn()
      assert.equal(f.store.token, 'synthetic-account-B')
      assert.equal(f.store.isAdmin, false)
      const wasClosed = f.closedBoxes > 0 && f.boxes[0].closed
      f.boxes[0].resolve({ value: 'synthetic-password' })
      await operation
      assert.equal(f.writes().length, 0, 'late old-dialog resolution must not submit')
      assert.equal(wasClosed, true, 'session change must close the old window')
    })
    await test(`${action}: current confirmation commits and reports once`, async f => {
      const operation = f.vm[action](row)
      f.boxes[0].resolve({ value: 'synthetic-password' })
      await operation
      assert.equal(f.writes().length, 1)
      assert.equal(f.messages.filter(([kind]) => kind === 'success').length, 1)
      assert.equal(f.messages.filter(([kind]) => kind === 'error').length, 0)
    })
    await test(`${action}: submitted response belongs to departed view`, async f => {
      f.hold()
      const operation = f.vm[action](row)
      f.boxes[0].resolve({ value: 'synthetic-password' })
      await turn()
      assert.equal(f.writes().length, 1)
      f.unmount()
      f.pending[0].resolve(null)
      await turn()
      assert.deepEqual(f.messages, [])
      assert.equal(f.pending.length, 1, 'departed operation must not reload')
      await operation
    })
  }
  await test('submitted old-account response is rejected by real interceptor', async f => {
    f.hold()
    const operation = f.vm.onResetPassword(row)
    f.boxes[0].resolve({ value: 'synthetic-password' })
    await turn()
    otherTabToken('synthetic-account-B')
    f.pending[0].resolve(null)
    await operation
    assert.deepEqual(f.messages, [])
  })
  await test('cancelled confirmation does not write; self identity is correct', async f => {
    assert.equal(f.vm.isSelf({ id: 1 }), true)
    assert.equal(f.vm.isSelf(row), false)
    const operation = f.vm.onDeleteUser(row)
    f.boxes[0].reject('cancel')
    await operation
    assert.equal(f.writes().length, 0)
  })
  await test('three known statuses react to real zh/en locale; unknown stays raw', async f => {
    const keys = { SUCCESS: 'success', FAILED: 'failed', PROCESSING: 'processing' }
    const actual = []
    const expected = []
    for (const language of ['zh', 'en']) {
      i18n.global.locale.value = language
      await turn()
      for (const [status, suffix] of Object.entries(keys)) {
        actual.push([language, status, f.vm.statusList.find(item => item.key === status).label])
        expected.push([language, status, i18n.global.t(`upload.${suffix}`)])
      }
      assert.equal(f.vm.statusList.find(item => item.key === 'CUSTOM').label, 'CUSTOM')
      assert.equal(f.vm.statusList.find(item => item.key === 'CUSTOM').tag, 'info')
    }
    assert.deepEqual(actual, expected)
  })
  await test('overview replacement owns result independently of users', async f => {
    f.hold()
    const older = settled(f.vm.loadOverview()), newer = settled(f.vm.loadOverview()), users = settled(f.vm.loadUsers())
    await turn()
    assert.equal(f.pending[0].config.signal?.aborted, true)
    assert.equal(f.pending[1].config.signal?.aborted, false)
    f.pending[1].resolve({ userCount: 42 }); await newer
    f.pending[0].resolve({ userCount: 1 }); await older
    assert.equal(f.vm.overview.userCount, 42)
    f.pending[2].resolve({ list: [], total: 0 }); await users
  })
  await test('latest full refresh owns loading and current failure still exposes retry', async f => {
    f.hold()
    const old = f.vm.loadAll(), current = f.vm.loadAll(); await turn()
    f.pending[0].resolve({}); f.pending[1].resolve({ list: [], total: 0 }); await old
    assert.equal(f.vm.loading, true)
    f.pending[2].reject({ config: f.pending[2].config, message: 'synthetic failure' })
    f.pending[3].resolve({ list: [], total: 0 }); await current
    assert.equal(f.vm.loadError, true); assert.equal(f.vm.loading, false)
    const retry = f.vm.loadAll(); await turn()
    f.pending[4].resolve({}); f.pending[5].resolve({ list: [row], total: 1 }); await retry
    assert.equal(f.vm.loadError, false); assert.equal(f.vm.users.length, 1)
  })
  await test('search and paging current errors never escape as unhandled promises', async f => {
    const unhandled = []; const handler = error => unhandled.push(error)
    process.on('unhandledRejection', handler)
    try {
      f.hold(); f.vm.onSearch(); await turn()
      f.pending[0].reject({ config: f.pending[0].config }); await new Promise(resolve => setImmediate(resolve))
      f.vm.onPageChange(2); await turn()
      f.pending[1].reject({ config: f.pending[1].config }); await new Promise(resolve => setImmediate(resolve))
      assert.deepEqual(unhandled, []); assert.equal(f.vm.usersLoading, false)
    } finally { process.off('unhandledRejection', handler) }
  })
  await test('server total fallback preserves applied search and programmatic page event does not rerequest', async f => {
    f.vm.keyword = 'applied'; f.vm.page = 2; await f.vm.loadUsers()
    f.vm.keyword = 'unsubmitted typing'
    const operation = f.vm.onDeleteUser(f.vm.users[0]); f.boxes[0].resolve(); await operation
    const latest = f.calls.filter(call => call.url === '/admin/users').slice(-2)
    assert.deepEqual(latest.map(call => [call.params.page, call.params.keyword]), [[2, 'applied'], [1, 'applied']])
    const count = f.calls.length; f.vm.onPageChange(1); await turn(); assert.equal(f.calls.length, count)
  })
  for (const change of ['same-token', 'logout', 'unmount']) await test(`${change} invalidates pending box and page-owned admin state`, async f => {
    f.hold(); const read = settled(f.vm.loadUsers()), operation = f.vm.onDeleteUser(row); await turn()
    if (change === 'same-token') auth.setToken('synthetic-account-A')
    if (change === 'logout') auth.clearToken()
    if (change === 'unmount') f.unmount()
    assert.equal(f.pending[0].config.signal?.aborted, true); assert.equal(f.boxes[0].closed, true)
    assert.equal(f.vm.overview, null); assert.deepEqual(f.vm.users, []); assert.equal(f.vm.total, 0)
    f.boxes[0].resolve(); await operation; assert.equal(f.writes().length, 0)
    f.pending[0].resolve({ list: [row], total: 1 }); await read
    if (change !== 'unmount') assert.deepEqual(f.routes, [change === 'logout' ? '/login' : '/knowledge'])
    const count = f.calls.length; await f.vm.loadAll(); await f.vm.onDeleteUser(row); assert.equal(f.calls.length, count)
  })
  await test('unmount never closes a message box belonging to another page after own confirmation settled', async f => {
    const operation = f.vm.onResetPassword(row); f.boxes[0].resolve({ value: 'password' }); await operation
    const other = globalThis.ElMessageBox.confirm(); f.unmount()
    assert.equal(f.closedBoxes, 0); f.boxes[1].resolve(); await other
  })
  await test('empty initial session issues zero admin reads or writes and opens no confirmation', async f => {
    await f.vm.loadAll(); await f.vm.loadOverview(); await f.vm.loadUsers()
    for (const action of ['onChangeRole', 'onResetPassword', 'onDeleteUser']) {
      const operation = f.vm[action](row); assert.deepEqual(f.boxes, [], 'empty session cannot open a box'); await operation
    }
    assert.deepEqual(f.calls, []); assert.deepEqual(f.boxes, []); assert.equal(f.vm.usersLoading, false)
  }, '')
  await test('native clear with restored same token revokes page; stale token storage event cannot revoke it', async f => {
    const stale = { key: 'akb_token', newValue: 'obsolete', storageArea: localStorage }
    for (const listener of listeners.get('storage') || []) listener(stale)
    assert.deepEqual(f.routes, []); assert.ok(f.vm.overview)
    const operation = f.vm.onDeleteUser(row)
    storage.clear(); localStorage.setItem('akb_token', 'synthetic-account-A')
    for (const listener of listeners.get('storage') || []) listener({ key: null, storageArea: localStorage })
    f.boxes[0].resolve(); await operation
    assert.equal(f.writes().length, 0); assert.equal(f.vm.overview, null); assert.deepEqual(f.routes, ['/knowledge'])
  })
  await test('all self operations are blocked before confirmation', async f => {
    for (const action of ['onChangeRole', 'onResetPassword', 'onDeleteUser']) {
      const operation = f.vm[action]({ ...row, id: 1 }); assert.deepEqual(f.boxes, [], 'self action cannot open a box'); await operation
    }
    assert.deepEqual(f.boxes, []); assert.deepEqual(f.writes(), [])
  })
  await test('lazy-chunk TOCTOU non-admin switch redirects to /knowledge with zero admin reads or writes', async f => {
    assert.deepEqual(f.calls.filter(c => c.url !== '/user/me'), [])
    assert.deepEqual(f.routes, ['/knowledge'])
    await f.vm.loadAll()
    const operation = f.vm.onDeleteUser(row)
    assert.deepEqual(f.boxes, [])
    await operation
    assert.deepEqual(f.calls.filter(c => c.url !== '/user/me'), [])
  }, 'synthetic-non-admin', { profile: { id: 2, username: 'non-admin', admin: false } })
  await test('lazy-chunk TOCTOU empty token redirects to /login with zero API calls and zero boxes', async f => {
    assert.deepEqual(f.calls, [])
    assert.deepEqual(f.boxes, [])
    assert.deepEqual(f.routes, ['/login'])
  }, '')
  console.log(`RESULT tests=${count} failures=${failures}`)
  process.exitCode = failures ? 1 : 0
} finally {
  // Only exact process-owned files are removed; the shared cache directory survives.
  await Promise.all(Object.values(files).map(filename => rm(filename, { force: true })))
}
