// Real Axios interceptors, auth, user API, Pinia user store and Register.vue script-setup.
// Network, storage, navigation and ElMessage are the only replaced boundaries.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript } from '@vue/compiler-sfc'
import { createPinia, setActivePinia } from 'pinia'
import { createRenderer, h, nextTick } from 'vue'
import axios, { AxiosError, AxiosHeaders } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.REGISTER_LIFECYCLE_OUTPUT_DIR || path.join(root, 'node_modules/.cache/register-lifecycle'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  userApi: 'src/api/modules/user.ts',
  user: 'src/stores/user.ts',
  Register: 'src/views/auth/Register.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '@/api/modules/user': 'userApi',
  '@/stores/user': 'user',
}
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))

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
globalThis.window = { addEventListener: () => {}, removeEventListener: () => {}, innerWidth: 1440 }

const deferred = () => {
  let resolve, reject
  const promise = new Promise((a, b) => { resolve = a; reject = b })
  return { promise, resolve, reject }
}
async function turn() {
  for (let i = 0; i < 25; i++) await Promise.resolve()
  await nextTick()
}
const ok = (data = null) => ({ code: 200, message: 'success', data })
const settled = promise => promise.then(value => ({ value }), error => ({ error }))

const renderer = createRenderer({
  createElement: type => ({ type, children: [] }),
  insert: (n, p) => p.children.push(n),
  remove: () => {},
  setElementText: () => {},
  createText: text => ({ text }),
  setText: () => {},
  createComment: () => ({}),
  setComment: () => {},
  parentNode: () => null,
  nextSibling: () => null,
  patchProp: () => {},
})

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    source = compileScript(parse(source).descriptor, { id: `actual-register-${name}` }).content
  }
  source = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext },
  }).outputText
  source = source.replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'pinia', 'axios'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === 'vue-router') return 'const useRouter=()=>globalThis.__registerFixture.router'
    if (dependency === '@/router') return 'const router=globalThis.__registerRouter'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:key=>key})'
    if (dependency === '@element-plus/icons-vue') return 'const User=null,Lock=null,Avatar=null'
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}

globalThis.__registerRouter = { push: (...args) => globalThis.__registerFixture.router.push(...args) }

const unhandled = []
const onUnhandled = reason => unhandled.push(reason)
process.on('unhandledRejection', onUnhandled)

let pass = 0, fail = 0
async function test(name, body) {
  try {
    await body()
    pass++
    console.log(`PASS ${name}`)
  } catch (error) {
    fail++
    console.error(`FAIL ${name}: ${error.stack}`)
  }
}

try {
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const { useUserStore } = await import(urls.user)
  const Register = (await import(urls.Register)).default
  Register.render = () => h('div')

  function fixture() {
    globalThis.localStorage = memory()
    auth.clearToken()
    const calls = [], messages = [], routes = [], handlers = new Map(), mounted = []
    const state = {
      calls,
      messages,
      routes,
      handlers,
      router: {
        push: destination => {
          routes.push(destination)
          return Promise.resolve()
        },
      },
    }
    globalThis.__registerFixture = state
    globalThis.ElMessage = {
      error: x => messages.push(['error', x]),
      success: x => messages.push(['success', x]),
    }
    globalThis.window = { innerWidth: 1440, addEventListener: () => {}, removeEventListener: () => {} }
    setActivePinia(createPinia())
    const store = useUserStore()

    request.defaults.adapter = async config => {
      const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
      const record = { url: config.url, method: config.method, body, signal: config.signal, config }
      calls.push(record)
      let data
      if (handlers.has(config.url)) data = await handlers.get(config.url)(config, body, record)
      else if (config.url === '/user/register') data = ok(null)
      else data = ok(null)
      return {
        config,
        status: 200,
        statusText: 'OK',
        headers: new AxiosHeaders(),
        data,
      }
    }

    function mount(component = Register) {
      const app = renderer.createApp(component)
      app.mount({ children: [] })
      mounted.push(app)
      return { app, state: app._instance.setupState }
    }

    return {
      ...state,
      store,
      mount,
      end() {
        mounted.forEach(app => app.unmount())
        store.$dispose()
        delete globalThis.ElMessage
      },
    }
  }

  await test('1. validation rejection resolves onSubmit cleanly without unhandledRejection, sends zero POST, and restores loading === false', async () => {
    const t = fixture()
    const unhandledBefore = unhandled.length
    try {
      let validateCalls = 0
      const view = t.mount()
      view.state.formRef = {
        validate: () => {
          validateCalls += 1
          return Promise.reject(new Error('validation failed'))
        },
      }
      view.state.form.username = ''
      view.state.form.password = ''

      const submitPromise = view.state.onSubmit()
      await turn()
      assert.equal(unhandled.length, unhandledBefore, 'validation rejection must not emit unhandledRejection')
      await submitPromise
      assert.equal(validateCalls, 1)
      assert.equal(view.state.loading, false)
      assert.equal(t.calls.filter(c => c.url === '/user/register').length, 0)
      assert.deepEqual(t.messages, [])
      assert.deepEqual(t.routes, [])
    } finally {
      t.end()
    }
  })

  await test('2. double-submit while formRef.validate() is pending invokes validate() once and POST /user/register once', async () => {
    const t = fixture()
    const validation = deferred()
    try {
      let validateCalls = 0
      const view = t.mount()
      view.state.formRef = {
        validate: () => {
          validateCalls += 1
          return validation.promise
        },
      }
      view.state.form.username = 'alice'
      view.state.form.password = 'secret123'
      view.state.form.confirmPassword = 'secret123'

      const first = view.state.onSubmit()
      const second = view.state.onSubmit()
      assert.equal(validateCalls, 1, 'validate() must only be called once while pending')
      assert.equal(view.state.loading, true)

      validation.resolve(true)
      await Promise.all([first, second])
      assert.equal(t.calls.filter(c => c.url === '/user/register').length, 1)
      assert.equal(view.state.loading, false)
      assert.deepEqual(t.routes, ['/login'])
    } finally {
      validation.resolve(true)
      await turn()
      t.end()
    }
  })

  await test('3. double-submit while POST /user/register is pending sends only ONE POST /user/register', async () => {
    const t = fixture()
    const pending = deferred()
    try {
      t.handlers.set('/user/register', () => pending.promise)
      const view = t.mount()
      view.state.formRef = { validate: () => Promise.resolve(true) }
      view.state.form.username = 'alice'
      view.state.form.password = 'secret123'
      view.state.form.confirmPassword = 'secret123'

      const first = view.state.onSubmit()
      await turn()
      assert.equal(t.calls.filter(c => c.url === '/user/register').length, 1)
      assert.equal(view.state.loading, true)

      const second = view.state.onSubmit()
      await turn()
      assert.equal(t.calls.filter(c => c.url === '/user/register').length, 1)

      pending.resolve(ok(null))
      await Promise.all([first, second])
      assert.equal(t.calls.filter(c => c.url === '/user/register').length, 1)
      assert.equal(view.state.loading, false)
      assert.deepEqual(t.routes, ['/login'])
    } finally {
      pending.resolve(ok(null))
      await turn()
      t.end()
    }
  })

  await test('4. unmount while formRef.validate() is pending prevents POST /user/register, toast, and navigation', async () => {
    const t = fixture()
    const validation = deferred()
    try {
      const view = t.mount()
      view.state.formRef = { validate: () => validation.promise }
      view.state.form.username = 'alice'
      view.state.form.password = 'secret123'
      view.state.form.confirmPassword = 'secret123'

      const task = view.state.onSubmit()
      await turn()
      view.app.unmount()

      validation.resolve(true)
      await task
      assert.equal(t.calls.filter(c => c.url === '/user/register').length, 0)
      assert.deepEqual(t.messages, [])
      assert.deepEqual(t.routes, [])
    } finally {
      validation.resolve(true)
      await turn()
      t.end()
    }
  })

  await test('5. unmount while POST /user/register is pending aborts signal and ignores late resolution', async () => {
    const t = fixture()
    const pending = deferred()
    try {
      t.handlers.set('/user/register', () => pending.promise)
      const view = t.mount()
      view.state.formRef = { validate: () => Promise.resolve(true) }
      view.state.form.username = 'alice'
      view.state.form.password = 'secret123'
      view.state.form.confirmPassword = 'secret123'

      const task = view.state.onSubmit()
      await turn()
      const registerCall = t.calls.find(c => c.url === '/user/register')
      assert.ok(registerCall, 'expected POST /user/register to be in-flight')
      assert.equal(registerCall.signal?.aborted, false, 'signal must not be aborted before unmount')

      view.app.unmount()
      assert.equal(registerCall.signal?.aborted, true, 'unmount must abort activeSubmit signal')

      pending.resolve(ok(null))
      await task
      assert.deepEqual(t.messages, [])
      assert.deepEqual(t.routes, [])
    } finally {
      pending.resolve(ok(null))
      await turn()
      t.end()
    }
  })

  await test('6. userStore.register forwards signal and rejects with axios.isCancel on pre-aborted or in-flight abort', async () => {
    const t = fixture()
    try {
      // 6a. Already aborted signal -> immediate CanceledError, zero POST
      const preAborted = new AbortController()
      preAborted.abort()
      const preResult = await settled(t.store.register({ username: 'a', password: 'secret123' }, { signal: preAborted.signal }))
      assert.equal(axios.isCancel(preResult.error), true)
      assert.equal(t.calls.length, 0)

      // 6b. Forwards { signal } to request.post('/user/register', data, { signal })
      const okController = new AbortController()
      await t.store.register({ username: 'a', password: 'secret123' }, { signal: okController.signal })
      assert.equal(t.calls.length, 1)
      assert.equal(t.calls[0].url, '/user/register')
      assert.equal(t.calls[0].method, 'post')
      assert.equal(t.calls[0].signal, okController.signal)

      // 6c. Aborted while in-flight -> rejects with axios.isCancel(err) === true
      const inflightController = new AbortController()
      const pending = deferred()
      t.handlers.set('/user/register', () => pending.promise)
      const inflight = settled(t.store.register({ username: 'b', password: 'secret123' }, { signal: inflightController.signal }))
      await turn()
      inflightController.abort()
      pending.resolve(ok(null))
      const inflightResult = await inflight
      assert.equal(axios.isCancel(inflightResult.error), true)
    } finally {
      t.end()
    }
  })

  for (const kind of ['business400', 'http500']) {
    await test(`7. API error (${kind}) restores loading === false, preserves fields, emits zero success/navigation, and allows retry`, async () => {
      const t = fixture()
      try {
        let attempt = 0
        t.handlers.set('/user/register', config => {
          attempt += 1
          if (attempt === 1) {
            if (kind === 'business400') return { code: 400, message: '用户名已存在', data: null }
            throw new AxiosError('Internal Server Error', 'ERR_BAD_RESPONSE', config, null, {
              config,
              status: 500,
              statusText: 'Internal Server Error',
              headers: new AxiosHeaders(),
              data: { message: '服务器异常' },
            })
          }
          return ok(null)
        })

        const view = t.mount()
        view.state.formRef = { validate: () => Promise.resolve(true) }
        view.state.form.username = 'bob'
        view.state.form.nickname = 'Bobby'
        view.state.form.password = 'secret123'
        view.state.form.confirmPassword = 'secret123'

        await view.state.onSubmit()
        assert.equal(view.state.loading, false)
        assert.equal(view.state.form.username, 'bob')
        assert.equal(view.state.form.nickname, 'Bobby')
        assert.equal(view.state.form.password, 'secret123')
        assert.equal(view.state.form.confirmPassword, 'secret123')
        assert.equal(t.messages.filter(m => m[0] === 'success').length, 0)
        assert.equal(t.messages.filter(m => m[0] === 'error').length, 1)
        assert.deepEqual(t.routes, [])

        // Retry succeeds
        await view.state.onSubmit()
        assert.equal(view.state.loading, false)
        assert.equal(t.calls.filter(c => c.url === '/user/register').length, 2)
        assert.deepEqual(t.messages.filter(m => m[0] === 'success'), [['success', 'auth.registerSuccess']])
        assert.deepEqual(t.routes, ['/login'])
      } finally {
        t.end()
      }
    })
  }

  await test('8. valid submit omits blank nickname (nickname: undefined), shows auth.registerSuccess, and navigates to /login', async () => {
    const t = fixture()
    try {
      const view = t.mount()
      view.state.formRef = { validate: () => Promise.resolve(true) }
      view.state.form.username = 'charlie'
      view.state.form.nickname = ''
      view.state.form.password = 'secret123'
      view.state.form.confirmPassword = 'secret123'

      await view.state.onSubmit()
      assert.equal(view.state.loading, false)
      assert.equal(t.calls.length, 1)
      assert.equal(t.calls[0].url, '/user/register')
      assert.equal(t.calls[0].body.username, 'charlie')
      assert.equal(t.calls[0].body.password, 'secret123')
      assert.equal('nickname' in t.calls[0].body, false, 'blank nickname must serialize as omitted / undefined')
      assert.deepEqual(t.messages, [['success', 'auth.registerSuccess']])
      assert.deepEqual(t.routes, ['/login'])
    } finally {
      t.end()
    }
  })

  assert.equal(unhandled.length, 0, `Unexpected unhandledRejections: ${unhandled.map(String).join(', ')}`)
} finally {
  process.off('unhandledRejection', onUnhandled)
  for (const filename of Object.values(entries)) await rm(filename, { force: true })
  delete globalThis.__registerFixture
  delete globalThis.__registerRouter
  delete globalThis.localStorage
  delete globalThis.window
}

console.log(`RESULT ${pass} passed; ${fail} failed`)
if (fail) process.exitCode = 1
