// Actual Review.vue and ChapterSelfCheck.vue SFCs, real auth, request, learning API, user store, and Pinia.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import ts from 'typescript'
import { parse, compileScript, compileTemplate } from '@vue/compiler-sfc'
import { createRenderer, defineComponent, h, ref, nextTick } from 'vue'
import { createPinia, setActivePinia } from 'pinia'
import { AxiosHeaders, CanceledError } from 'axios'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.resolve(process.env.LEARNING_REVIEW_SELFCHECK_OUTPUT_DIR || path.join(root, 'node_modules/.cache/learning-review-selfcheck-lifecycle'))
await mkdir(out, { recursive: true })

const paths = {
  auth: 'src/utils/auth.ts',
  request: 'src/api/request.ts',
  learning: 'src/api/learning.ts',
  userApi: 'src/api/modules/user.ts',
  user: 'src/stores/user.ts',
  Review: 'src/views/learning/Review.vue',
  ChapterSelfCheck: 'src/features/learning/ChapterSelfCheck.vue',
}
const entries = Object.fromEntries(Object.keys(paths).map(name => [name, path.join(out, `${name}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([name, filename]) => [name, pathToFileURL(filename).href]))
const aliases = {
  '@/utils/auth': 'auth',
  '@/api/request': 'request',
  '@/api/learning': 'learning',
  '@/api/modules/user': 'userApi',
  '@/stores/user': 'user',
}
const stubComponents = new Set([
  '@/features/learning/LearningAnswerAttempts.vue',
  '@/features/learning/LearningCriteria.vue',
  '@/features/learning/LearningFeedback.vue',
  '@/features/learning/FilePreview.vue',
  './LearningAnswerAttempts.vue',
  './LearningCriteria.vue',
  './LearningFeedback.vue',
  './FilePreview.vue',
])

for (const [name, relative] of Object.entries(paths)) {
  const filename = path.join(root, relative)
  let source = await readFile(filename, 'utf8')
  if (relative.endsWith('.vue')) {
    const descriptor = parse(source).descriptor
    const script = compileScript(descriptor, { id: `actual-learning-review-selfcheck-${name}` })
    const template = compileTemplate({
      source: descriptor.template.content,
      filename,
      id: `actual-learning-review-selfcheck-${name}`,
      compilerOptions: { bindingMetadata: script.bindings },
    })
    if (template.errors.length) throw new Error(JSON.stringify(template.errors))
    source = script.content.replace('export default', 'const __component =') + '\n' + template.code + '\n__component.render=render;export default __component'
  }
  source = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } })
    .outputText
    .replaceAll('import.meta.env.VITE_API_BASE', 'undefined')
  source = source.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dependency) => {
    if (aliases[dependency]) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls[aliases[dependency]]))
    if (['vue', 'axios', 'pinia'].includes(dependency)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dependency)))
    if (dependency === '@/router') return 'const router={push:p=>globalThis.__reviewSelfCheckFixture?.routes.push(p)}'
    if (dependency === 'vue-i18n') return 'const useI18n=()=>({t:(key,params)=>params?.id!==undefined?`${key}:${params.id}`:params&&Object.keys(params).length?`${key}:${JSON.stringify(params)}`:key})'
    if (stubComponents.has(dependency)) {
      const match = line.match(/^import\s+(\w+)/)
      return `const ${match[1]}={render:()=>null}`
    }
    throw new Error(`Uncontrolled import ${dependency}`)
  })
  await writeFile(entries[name], source)
}

const memory = () => {
  const map = new Map()
  return {
    getItem: k => map.get(k) ?? null,
    setItem: (k, v) => map.set(k, String(v)),
    removeItem: k => map.delete(k),
    clear: () => map.clear(),
  }
}
globalThis.localStorage = memory()
globalThis.sessionStorage = memory()
globalThis.window = new EventTarget()

const deferred = () => {
  let resolve, reject
  const promise = new Promise((a, b) => { resolve = a; reject = b })
  return { promise, resolve, reject }
}
const ok = data => ({ code: 200, message: 'success', data })
async function turn() {
  for (let i = 0; i < 40; i++) await Promise.resolve()
  await nextTick()
}

function detach(node) {
  if (node.parent) {
    const index = node.parent.children.indexOf(node)
    if (index >= 0) node.parent.children.splice(index, 1)
    node.parent = null
  }
}
const renderer = createRenderer({
  createElement: type => ({ type, children: [], props: {}, parent: null }),
  insert(node, parent, anchor) {
    detach(node)
    const index = anchor ? parent.children.indexOf(anchor) : -1
    parent.children.splice(index < 0 ? parent.children.length : index, 0, node)
    node.parent = parent
  },
  remove: detach,
  setElementText: (node, text) => { node.text = text; node.children = [] },
  createText: text => ({ type: '#text', text, children: [], props: {} }),
  setText: (node, text) => { node.text = text },
  createComment: text => ({ type: '#comment', text, children: [], props: {} }),
  setComment: () => {},
  parentNode: node => node.parent,
  nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1],
  patchProp: (node, key, _old, value) => { node.props[key] = value },
})

const ButtonUI = defineComponent({ inheritAttrs: false, setup: (_props, { attrs, slots }) => () => h('button', attrs, slots.default?.()) })

function collectNodes(node, found = []) {
  if (!node) return found
  found.push(node)
  if (Array.isArray(node.children)) node.children.forEach(child => collectNodes(child, found))
  return found
}
function collectText(node) {
  if (!node) return ''
  if (node.type === '#text') return node.text || ''
  if (typeof node.text === 'string') return node.text
  return (node.children || []).map(collectText).join('')
}

function awaitWithAbort(promise, signal, config) {
  if (signal?.aborted) return Promise.reject(new CanceledError('Aborted', config))
  if (!signal) return promise
  return new Promise((resolve, reject) => {
    const onAbort = () => reject(new CanceledError('Aborted', config))
    signal.addEventListener('abort', onAbort, { once: true })
    promise.then(
      val => { signal.removeEventListener('abort', onAbort); resolve(val) },
      err => { signal.removeEventListener('abort', onAbort); reject(err) },
    )
  })
}

let passed = 0, failed = 0
async function test(name, body) {
  try {
    await body()
    passed++
    console.log(`PASS ${name}`)
  } catch (error) {
    failed++
    console.error(`FAIL ${name}: ${error.stack}`)
  }
}

try {
  const auth = await import(urls.auth)
  const request = (await import(urls.request)).default
  const { useUserStore } = await import(urls.user)
  const Review = (await import(urls.Review)).default
  const ChapterSelfCheck = (await import(urls.ChapterSelfCheck)).default

  const makeRecord = (id = 501, overrides = {}) => ({
    id,
    userId: 1,
    nodeId: 11,
    fileId: 101,
    title: `Review ${id}`,
    question: `Question ${id}`,
    answer: `Answer ${id}`,
    referenceRevealed: false,
    answeredAfterReveal: null,
    referenceAnswer: null,
    sources: [{ fileId: 101, chunkId: 1000 + id, chunkIndex: 0, fileName: 'Study.md', content: 'Source chunk', hash: 'h1' }],
    sourceState: 'current',
    criteriaState: 'legacy',
    criteria: null,
    createdAt: '2026-11-22T08:00:00',
    answeredAt: '2026-11-22T09:00:00',
    ...overrides,
  })

  const makeReviewItem = (id = 501, overrides = {}) => ({
    recordId: id,
    knowledgeId: 1,
    fileId: 101,
    fileName: 'Study.md',
    title: `Review ${id}`,
    question: `Question ${id}`,
    lastAnsweredAt: '2026-11-22T09:00:00',
    dueAt: '2026-11-23T09:00:00',
    ...overrides,
  })

  async function createBaseFixture(options = {}) {
    globalThis.localStorage = memory()
    globalThis.sessionStorage = memory()
    if (options.token === null) auth.clearToken()
    else auth.setToken(options.token ?? 'A')
    setActivePinia(createPinia())
    const user = useUserStore()
    const dueIds = options.dueIds ?? [501]
    const state = {
      calls: [],
      messages: [],
      routes: [],
      held: [],
      plans: new Map(),
      records: new Map(dueIds.map(id => [id, makeRecord(id)])),
      dueIds,
      reviewOverrides: options.reviewOverrides ?? {},
      root: { type: 'root', children: [], props: {} },
      unmounted: false,
      app: null,
    }
    globalThis.__reviewSelfCheckFixture = state
    globalThis.ElMessage = {
      success: value => state.messages.push(['success', value]),
      warning: value => state.messages.push(['warning', value]),
      error: value => state.messages.push(['error', value]),
    }
    state.hold = key => {
      const p = deferred()
      const queue = state.plans.get(key) || []
      queue.push(p)
      state.plans.set(key, queue)
      state.held.push(p)
      return p
    }
    if (options.hold) {
      for (const key of options.hold) state.hold(key)
    }
    request.defaults.adapter = async config => {
      const url = config.url
      const method = config.method.toLowerCase()
      const key = `${method} ${url}`
      state.calls.push({ key, method, url, config })
      const plan = state.plans.get(key)?.shift()
      if (plan) {
        plan.config = config
        const replacement = await awaitWithAbort(plan.promise, config.signal, config)
        if (replacement !== 'default') {
          return { config, data: replacement, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
        }
      } else if (config.signal?.aborted) {
        throw new CanceledError('Aborted', config)
      }
      let wire
      const recordMatch = url.match(/^\/learning\/records\/(\d+)(\/reveal)?$/)
      const rateMatch = url.match(/^\/learning\/review\/(\d+)\/rate$/)
      if (key === 'get /learning/records/attempts/status') {
        wire = ok(true)
      } else if (key === 'get /learning/review') {
        wire = ok(state.dueIds.map(id => makeReviewItem(id, state.reviewOverrides[id] || {})))
      } else if (rateMatch && method === 'post') {
        const id = Number(rateMatch[1])
        const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
        wire = ok({
          recordId: id,
          easeFactor: 2.5,
          intervalDays: body.rating === 'easy' ? 23 : body.rating === 'good' ? 15 : body.rating === 'hard' ? 8 : 1,
          repetitions: body.rating === 'again' ? 0 : 4,
          lastRating: body.rating,
          nextReviewAt: '2026-12-08T09:00:00',
          updatedAt: '2026-11-23T09:05:00',
        })
      } else if (recordMatch && !recordMatch[2] && method === 'get') {
        const rec = state.records.get(Number(recordMatch[1]))
        wire = rec ? ok({ ...rec }) : { code: 404, message: 'Not found', data: null }
      } else if (recordMatch?.[2] === '/reveal' && method === 'post') {
        const id = Number(recordMatch[1])
        const updated = { ...state.records.get(id), referenceRevealed: true, referenceAnswer: 'Recorded explanation' }
        state.records.set(id, updated)
        wire = ok({ ...updated })
      } else if (key === 'post /learning/self-check') {
        const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
        wire = ok({
          nodeId: body.nodeId,
          fileId: 101,
          title: `Chapter ${body.nodeId}`,
          question: `Self-check question ${body.nodeId}`,
          referenceAnswer: `Self-check answer ${body.nodeId}`,
          sources: [{ fileId: 101, chunkId: 2001, chunkIndex: 0, content: 'Source chunk' }],
        })
      } else {
        throw new Error(`Uncontrolled API ${key}`)
      }
      return { config, data: wire, status: 200, statusText: 'OK', headers: new AxiosHeaders() }
    }
    state.count = key => state.calls.filter(c => c.key === key).length
    state.buttons = () => collectNodes(state.root).filter(n => n.type === 'button')
    state.findButton = text => state.buttons().find(b => collectText(b).includes(text))
    state.hasText = text => collectText(state.root).includes(text)
    state.mountComponent = async (component, propsFactory) => {
      state.app = renderer.createApp(propsFactory
        ? defineComponent({ setup: () => () => h(component, propsFactory()) })
        : component)
      state.app.component('el-button', ButtonUI)
      state.app.mount(state.root)
      await turn()
      state.component = () => propsFactory ? state.app._instance.subTree.component : state.app._instance
      state.setupState = () => state.component().setupState
    }
    state.end = async () => {
      if (!state.unmounted && state.app) {
        state.app.unmount()
        state.unmounted = true
      }
      state.held.forEach(p => p.resolve('default'))
      await turn()
      user.$dispose()
      delete globalThis.ElMessage
      delete globalThis.__reviewSelfCheckFixture
    }
    return state
  }

  async function reviewFixture(options = {}) {
    const t = await createBaseFixture(options)
    await t.mountComponent(Review)
    t.review = t.setupState()
    t.openItem = async (index = 0) => {
      const items = t.buttons().filter(b => b.props.class === 'review-list-item')
      assert.ok(items[index], `Expected review item button at index ${index}`)
      const op = Promise.resolve(items[index].props.onClick?.())
      await turn()
      return op
    }
    t.clickButton = async text => {
      const btn = t.findButton(text)
      assert.ok(btn, `Expected button containing "${text}"`)
      const op = Promise.resolve(btn.props.onClick?.())
      await turn()
      return op
    }
    return t
  }

  async function selfCheckFixture(options = {}) {
    const t = await createBaseFixture(options)
    t.nodeId = ref(options.nodeId ?? 11)
    t.fileId = ref(options.fileId ?? 101)
    t.hasSources = ref(options.hasSources ?? true)
    await t.mountComponent(ChapterSelfCheck, () => ({
      nodeId: t.nodeId.value,
      fileId: t.fileId.value,
      hasSources: t.hasSources.value,
    }))
    t.selfCheck = t.setupState()
    t.clickGenerate = async () => {
      const btn = t.findButton('learning.generate') || t.findButton('learning.another') || t.findButton('common.retry')
      assert.ok(btn, 'Expected generate button')
      const op = Promise.resolve(btn.props.onClick?.())
      await turn()
      return op
    }
    return t
  }

  await test('1. Review.vue: same-token auth.setToken("A") while openReview() is in-flight aborts old detail GET and cleanly resets/reloads', async () => {
    const t = await reviewFixture()
    try {
      assert.equal(t.count('get /learning/records/attempts/status'), 1)
      assert.equal(t.review.reviews.length, 1)
      const heldDetail = t.hold('get /learning/records/501')
      const items = t.buttons().filter(b => b.props.class === 'review-list-item')
      const openOp = Promise.resolve(items[0].props.onClick?.())
      await turn()
      assert.equal(t.review.selectedItem?.recordId, 501)
      assert.equal(t.review.detailLoading, true)
      assert.equal(heldDetail.config.signal.aborted, false)

      auth.setToken('A')
      await turn()
      heldDetail.resolve('default')
      await openOp
      await turn()

      assert.equal(heldDetail.config.signal.aborted, true, 'old detail GET must be aborted')
      assert.equal(t.review.selectedItem, null, 'selectedItem must reset instead of staying stuck blank')
      assert.equal(t.review.selectedRecord, null)
      assert.equal(t.review.openError, '')
      assert.equal(t.review.detailLoading, false)
      assert.equal(t.count('get /learning/records/attempts/status'), 2, 'session reload must re-run initialize()')
      assert.equal(t.count('get /learning/review'), 2)
      assert.equal(t.review.statusReady, true)
      assert.equal(t.review.reviews.length, 1)
    } finally { await t.end() }
  })

  await test('2. Review.vue: same-token auth.setToken("A") while initialize() status GET is in-flight re-initializes cleanly and loads reviews', async () => {
    const heldStatus = []
    const t = await reviewFixture({ hold: ['get /learning/records/attempts/status'] })
    try {
      assert.equal(t.count('get /learning/records/attempts/status'), 1)
      assert.equal(t.review.statusLoading, true)
      const firstStatus = t.held[0]
      heldStatus.push(firstStatus)
      assert.equal(firstStatus.config.signal.aborted, false)

      auth.setToken('A')
      await turn()
      firstStatus.resolve('default')
      await turn()

      assert.equal(firstStatus.config.signal.aborted, true, 'in-flight status GET must be aborted')
      assert.equal(t.count('get /learning/records/attempts/status'), 2, 'must re-run initialize() after same-token replacement')
      assert.equal(t.count('get /learning/review'), 1)
      assert.equal(t.review.statusReady, true)
      assert.equal(t.review.statusLoading, false)
      assert.equal(t.review.listLoading, false)
      assert.equal(t.review.unavailable, false)
      assert.equal(t.review.listError, '')
      assert.equal(t.review.reviews.length, 1)
      assert.equal(t.hasText('learning.reviewEmpty'), false, 'must NOT render false reviewEmpty')
    } finally { await t.end() }
  })

  await test('3. Review.vue: same-token auth.setToken("A") while loadReviews() is in-flight re-initializes cleanly and populates reviews', async () => {
    const t = await reviewFixture({ hold: ['get /learning/review'] })
    try {
      assert.equal(t.count('get /learning/records/attempts/status'), 1)
      assert.equal(t.count('get /learning/review'), 1)
      assert.equal(t.review.statusReady, true)
      assert.equal(t.review.listLoading, true)
      const firstList = t.held[0]
      assert.equal(firstList.config.signal.aborted, false)

      auth.setToken('A')
      await turn()
      firstList.resolve('default')
      await turn()

      assert.equal(firstList.config.signal.aborted, true, 'in-flight review list GET must be aborted')
      assert.equal(t.count('get /learning/records/attempts/status'), 2)
      assert.equal(t.count('get /learning/review'), 2)
      assert.equal(t.review.statusReady, true)
      assert.equal(t.review.listLoading, false)
      assert.equal(t.review.reviews.length, 1)
      assert.equal(t.hasText('learning.reviewEmpty'), false, 'must NOT render false reviewEmpty')
    } finally { await t.end() }
  })

  await test('4. Review.vue: toggleExplanation() rejects late reveal response after beginAuthAttempt()/setToken("A") and rejects wrong-userId or malformed payload', async () => {
    // 4a: beginAuthAttempt() while reveal is in-flight
    {
      const t = await reviewFixture()
      try {
        await t.openItem(0)
        const heldReveal = t.hold('post /learning/records/501/reveal')
        const revealBtn = t.findButton('learning.reviewShowExplanation')
        const op = Promise.resolve(revealBtn.props.onClick?.())
        await turn()
        assert.equal(t.review.referenceLoading, true)

        auth.beginAuthAttempt()
        heldReveal.resolve('default')
        await op
        await turn()

        assert.equal(t.review.referenceError, '', 'stale auth-generation reveal must not surface error')
        assert.equal(t.review.explanationVisible, false)
        assert.equal(t.review.referenceLoading, false)
        assert.equal(t.review.selectedRecord, null, 'stale auth-generation reveal must clear selection via initialize()')
        assert.equal(t.count('get /learning/records/attempts/status'), 2, 'beginAuthAttempt during reveal must re-initialize')
      } finally { await t.end() }
    }

    // 4b: same-token auth.setToken('A') while reveal is in-flight
    {
      const t = await reviewFixture()
      try {
        await t.openItem(0)
        const heldReveal = t.hold('post /learning/records/501/reveal')
        const revealBtn = t.findButton('learning.reviewShowExplanation')
        const op = Promise.resolve(revealBtn.props.onClick?.())
        await turn()

        auth.setToken('A')
        await turn()
        heldReveal.resolve('default')
        await op
        await turn()

        assert.equal(t.review.referenceError, '')
        assert.equal(t.review.explanationVisible, false)
        assert.equal(t.review.referenceLoading, false)
        assert.equal(t.review.selectedRecord?.referenceRevealed, false)
        assert.equal(t.review.selectedRecord?.referenceAnswer, null)
      } finally { await t.end() }
    }

    // 4c: wrong-userId reveal payload and malformed reveal payload
    for (const badPayload of [
      makeRecord(501, { userId: 2, referenceRevealed: true, referenceAnswer: 'Cross-user leak' }),
      makeRecord(501, { userId: 1, answer: null, referenceRevealed: true, referenceAnswer: 'Malformed answer' }),
    ]) {
      const t = await reviewFixture()
      try {
        await t.openItem(0)
        const heldReveal = t.hold('post /learning/records/501/reveal')
        const revealBtn = t.findButton('learning.reviewShowExplanation')
        const op = Promise.resolve(revealBtn.props.onClick?.())
        await turn()

        heldReveal.resolve(ok(badPayload))
        await op
        await turn()

        assert.equal(t.review.referenceError, 'learning.reviewExplanationFailed')
        assert.equal(t.review.explanationVisible, false)
        assert.equal(t.review.referenceLoading, false)
        assert.equal(t.review.selectedRecord?.userId, 1, 'must not overwrite selectedRecord with mismatched userId')
        assert.equal(t.review.selectedRecord?.referenceRevealed, false)
        assert.equal(t.review.selectedRecord?.referenceAnswer, null)
      } finally { await t.end() }
    }
  })

  await test('5. Review.vue: cross-tab logout (auth.clearToken()) cancels in-flight reads, clears reviews and selection, and emits ZERO anonymous API requests', async () => {
    const t = await reviewFixture({ dueIds: [501, 502] })
    try {
      await t.openItem(0)
      assert.equal(t.review.selectedRecord?.id, 501)
      const heldDetail = t.hold('get /learning/records/502')
      const items = t.buttons().filter(b => b.props.class === 'review-list-item')
      const openOp = Promise.resolve(items[1].props.onClick?.())
      await turn()
      assert.equal(t.review.selectedItem?.recordId, 502)
      assert.equal(heldDetail.config.signal.aborted, false)

      const callsAtLogout = t.calls.length
      auth.clearToken()
      await turn()
      heldDetail.resolve('default')
      await openOp
      await turn()

      assert.equal(heldDetail.config.signal.aborted, true)
      assert.equal(t.review.reviews.length, 0)
      assert.equal(t.review.selectedItem, null)
      assert.equal(t.review.selectedRecord, null)
      assert.equal(t.review.detailLoading, false)
      assert.equal(t.review.statusLoading, false)
      assert.equal(t.review.listLoading, false)
      assert.equal(t.calls.length, callsAtLogout, 'logout must emit ZERO anonymous API requests')
    } finally { await t.end() }
  })

  await test('6. Review.vue: positive control — normal mount, openReview, and toggleExplanation reveal reference answer cleanly', async () => {
    const t = await reviewFixture()
    try {
      assert.equal(t.review.statusReady, true)
      assert.equal(t.review.reviews.length, 1)
      assert.equal(t.hasText('learning.reviewEmpty'), false)

      // Unrelated storage key and sessionStorage events must NOT trigger initialize()
      const unrelated = new Event('storage')
      Object.assign(unrelated, { key: 'unrelated_key', storageArea: localStorage, newValue: 'x' })
      window.dispatchEvent(unrelated)
      const sessionEv = new Event('storage')
      Object.assign(sessionEv, { key: 'akb_token', storageArea: sessionStorage, newValue: 'B' })
      window.dispatchEvent(sessionEv)
      await turn()
      assert.equal(t.count('get /learning/records/attempts/status'), 1)

      await t.openItem(0)
      assert.equal(t.review.selectedItem?.recordId, 501)
      assert.equal(t.review.selectedRecord?.id, 501)
      assert.equal(t.review.detailLoading, false)
      assert.equal(t.review.openError, '')

      await t.clickButton('learning.reviewShowExplanation')
      assert.equal(t.review.explanationVisible, true)
      assert.equal(t.review.referenceError, '')
      assert.equal(t.review.selectedRecord?.referenceRevealed, true)
      assert.equal(t.review.selectedRecord?.referenceAnswer, 'Recorded explanation')
      assert.ok(t.hasText('Recorded explanation'))
    } finally { await t.end() }
  })

  await test('7. ChapterSelfCheck.vue: same-token auth.setToken("A") AND auth.beginAuthAttempt() while POST /learning/self-check is in-flight reject late response', async () => {
    // 7a: same-token auth.setToken('A')
    {
      const t = await selfCheckFixture()
      try {
        const heldPost = t.hold('post /learning/self-check')
        const op = t.clickGenerate()
        assert.equal(t.selfCheck.loading, true)

        auth.setToken('A')
        await turn()
        heldPost.resolve('default')
        await op
        await turn()

        assert.equal(t.selfCheck.result, null)
        assert.equal(t.selfCheck.loading, false)
        assert.equal(t.selfCheck.failed, false)
        assert.equal(t.selfCheck.errorMessage, '')
      } finally { await t.end() }
    }

    // 7b: auth.beginAuthAttempt()
    {
      const t = await selfCheckFixture()
      try {
        const heldPost = t.hold('post /learning/self-check')
        const op = t.clickGenerate()
        assert.equal(t.selfCheck.loading, true)

        auth.beginAuthAttempt()
        heldPost.resolve('default')
        await op
        await turn()

        assert.equal(t.selfCheck.result, null)
        assert.equal(t.selfCheck.loading, false)
        assert.equal(t.selfCheck.failed, false)
        assert.equal(t.selfCheck.errorMessage, '')
      } finally { await t.end() }
    }
  })

  await test('8. ChapterSelfCheck.vue: positive control — normal generate() populates valid result, and synchronous props.nodeId change resets immediately (flush: "sync") even before nextTick()', async () => {
    const t = await selfCheckFixture()
    try {
      await t.clickGenerate()
      assert.equal(t.selfCheck.loading, false)
      assert.equal(t.selfCheck.failed, false)
      assert.equal(t.selfCheck.result?.nodeId, 11)
      assert.equal(t.selfCheck.result?.question, 'Self-check question 11')
      assert.ok(t.hasText('Self-check question 11'))

      // Mutate props.nodeId synchronously on component instance and verify immediate reset before nextTick() (flush: 'sync')
      t.component().props.nodeId = 12
      assert.equal(t.selfCheck.result, null, 'props.nodeId change must reset result synchronously before nextTick()')
      assert.equal(t.selfCheck.loading, false)
      assert.equal(t.selfCheck.failed, false)
      await turn()
      assert.equal(t.selfCheck.result, null)

      // Also verify parent reactive prop update resets cleanly
      t.nodeId.value = 12
      await turn()
      await t.clickGenerate()
      assert.equal(t.selfCheck.result?.nodeId, 12)
      t.nodeId.value = 13
      await turn()
      assert.equal(t.selfCheck.result, null)
    } finally { await t.end() }
  })

  await test('9. Review.vue: same-tick auth.clearToken(); auth.setToken("A") during in-flight read resets and reloads cleanly without false reviewEmpty', async () => {
    const t = await reviewFixture({ dueIds: [501] })
    try {
      const heldDetail = t.hold('get /learning/records/501')
      const items = t.buttons().filter(b => b.props.class === 'review-list-item')
      const openOp = Promise.resolve(items[0].props.onClick?.())
      await turn()
      assert.equal(t.review.detailLoading, true)
      assert.equal(heldDetail.config.signal.aborted, false)

      auth.clearToken()
      auth.setToken('A')
      await turn()
      heldDetail.resolve('default')
      await openOp
      await turn()

      assert.equal(heldDetail.config.signal.aborted, true, 'in-flight detail GET must be aborted')
      assert.equal(t.count('get /learning/records/attempts/status'), 2, 'must re-initialize after same-tick clearToken + setToken')
      assert.equal(t.count('get /learning/review'), 2, 'must reload due reviews after same-tick clearToken + setToken')
      assert.equal(t.review.statusReady, true)
      assert.equal(t.review.reviews.length, 1)
      assert.equal(t.hasText('learning.reviewEmpty'), false, 'must NOT render false reviewEmpty after same-tick clearToken + setToken')
    } finally { await t.end() }
  })

  await test('10. Review.vue: same-tab localStorage token change during in-flight toggleExplanation() (success & failure) clears referenceLoading and re-initializes', async () => {
    for (const outcome of ['success', 'failure']) {
      const t = await reviewFixture({ dueIds: [501] })
      try {
        await t.openItem(0)
        const heldReveal = t.hold('post /learning/records/501/reveal')
        const revealBtn = t.findButton('learning.reviewShowExplanation')
        const op = Promise.resolve(revealBtn.props.onClick?.())
        await turn()
        assert.equal(t.review.referenceLoading, true)

        // Same-tab raw localStorage mutation emits no storage event and no onAuthChange
        localStorage.setItem('akb_token', 'B')
        heldReveal.resolve(outcome === 'success' ? 'default' : { code: 503, message: 'Old account reveal failed' })
        await op
        await turn()

        assert.equal(t.review.referenceLoading, false, `referenceLoading must clear on same-tab token change (${outcome})`)
        assert.equal(t.review.referenceError, '', `stale reveal error must not surface (${outcome})`)
        assert.equal(t.review.explanationVisible, false)
        assert.equal(t.review.selectedRecord, null, `old account selectedRecord must be cleared (${outcome})`)
        assert.equal(t.count('get /learning/records/attempts/status'), 2, `must re-initialize for token B (${outcome})`)
      } finally { await t.end() }
    }
  })

  await test('11. Review.vue: auth.beginAuthAttempt() during in-flight loadReviews() and openReview() rejects stale response and re-initializes cleanly', async () => {
    // 11a: during openReview()
    {
      const t = await reviewFixture({ dueIds: [501] })
      try {
        const heldDetail = t.hold('get /learning/records/501')
        const items = t.buttons().filter(b => b.props.class === 'review-list-item')
        const openOp = Promise.resolve(items[0].props.onClick?.())
        await turn()
        assert.equal(t.review.detailLoading, true)

        auth.beginAuthAttempt()
        heldDetail.resolve('default')
        await openOp
        await turn()

        assert.equal(t.review.selectedRecord, null, 'stale detail response after beginAuthAttempt must not commit')
        assert.equal(t.review.detailLoading, false)
        assert.equal(t.count('get /learning/records/attempts/status'), 2, 'must re-initialize after beginAuthAttempt')
        assert.equal(t.review.reviews.length, 1)
      } finally { await t.end() }
    }

    // 11b: during loadReviews()
    {
      const t = await reviewFixture({ dueIds: [501], hold: ['get /learning/review'] })
      try {
        assert.equal(t.review.listLoading, true)
        const firstList = t.held[0]

        auth.beginAuthAttempt()
        firstList.resolve(ok([makeReviewItem(999)]))
        await turn()

        assert.equal(t.count('get /learning/records/attempts/status'), 2, 'must re-initialize after beginAuthAttempt during loadReviews')
        assert.equal(t.review.listLoading, false)
        assert.deepEqual(t.review.reviews.map(r => r.recordId), [501], 'stale list response from previous auth generation must not commit')
      } finally { await t.end() }
    }
  })

  await test('12. Review.vue: SM-2 stage badge, self-rating preview & submission, and askInChat navigation work without blocking reviewNext', async () => {
    const t = await reviewFixture({
      dueIds: [501, 502],
      reviewOverrides: {
        501: { intervalDays: 7, repetitions: 3, lastRating: 'good', scheduleAvailable: true },
        502: { scheduleAvailable: false },
      },
    })
    try {
      assert.ok(t.hasText('learning.reviewStage:{"round":3,"days":7}'), 'stage badge must render in list')
      await t.openItem(0)
      assert.equal(t.hasText('learning.reviewRatePrompt'), false, 'rating panel must stay hidden before answer saved')

      t.review.onAnswerSaved({ id: 9, recordId: 501, requestId: 'req-1', answer: 'ans', answeredAfterReveal: false, answeredAt: '2026-11-23T09:01:00' })
      await turn()
      assert.ok(t.hasText('learning.reviewRatePrompt'), 'rating panel must show when savedMessage && scheduleAvailable')
      assert.ok(t.hasText('learning.reviewRateAgain:{"days":1}'))
      assert.ok(t.hasText('learning.reviewRateHard:{"days":8}'))
      assert.ok(t.hasText('learning.reviewRateGood:{"days":15}'))
      assert.ok(t.hasText('learning.reviewRateEasy:{"days":23}'))

      const nextBtn = t.findButton('learning.reviewNext')
      assert.ok(nextBtn && !nextBtn.props.disabled, 'reviewNext must stay enabled before and during self-rating')

      await t.clickButton('learning.reviewRateGood')
      assert.equal(t.count('post /learning/review/501/rate'), 1)
      assert.equal(t.review.ratingResult?.intervalDays, 15)
      assert.equal(t.review.selectedItem?.intervalDays, 15)
      assert.equal(t.review.selectedItem?.repetitions, 4)
      assert.equal(t.review.selectedItem?.lastRating, 'good')
      assert.ok(t.hasText('learning.reviewNextScheduled:{"days":15,"date":"2026-12-08 09:00:00"}'))

      await t.clickButton('learning.reviewAskChat')
      assert.equal(t.routes.length, 1)
      assert.equal(t.routes[0].path, '/chat')
      assert.equal(t.routes[0].query.knowledgeId, '1')
      assert.ok(t.routes[0].query.q.includes('Question 501'))
    } finally { await t.end() }
  })

  await test('13. Review.vue: switching item or auth change while rateLearningReview is in-flight discards late response and resets rating state', async () => {
    // 13a: switch item mid-rate
    {
      const t = await reviewFixture({
        dueIds: [501, 502],
        reviewOverrides: {
          501: { intervalDays: 3, repetitions: 1, scheduleAvailable: true },
          502: { intervalDays: 1, repetitions: 0, scheduleAvailable: true },
        },
      })
      try {
        await t.openItem(0)
        t.review.onAnswerSaved({ id: 9, recordId: 501, requestId: 'req-1', answer: 'ans', answeredAfterReveal: false, answeredAt: '2026-11-23T09:01:00' })
        await turn()

        const heldRate = t.hold('post /learning/review/501/rate')
        const rateBtn = t.findButton('learning.reviewRateGood')
        const rateOp = Promise.resolve(rateBtn.props.onClick?.())
        await turn()
        assert.equal(t.review.ratingLoading, true)

        await t.openItem(1)
        assert.equal(t.review.selectedItem?.recordId, 502)
        assert.equal(t.review.ratingLoading, false)
        assert.equal(t.review.ratingResult, null)

        heldRate.resolve('default')
        await rateOp
        await turn()
        assert.equal(t.review.ratingResult, null, 'late rate response from old item must be discarded')
        assert.equal(t.review.selectedItem?.intervalDays, 1, 'new item schedule must not be overwritten')
      } finally { await t.end() }
    }

    // 13b: auth change mid-rate
    {
      const t = await reviewFixture({
        dueIds: [501],
        reviewOverrides: {
          501: { intervalDays: 3, repetitions: 1, scheduleAvailable: true },
        },
      })
      try {
        await t.openItem(0)
        t.review.onAnswerSaved({ id: 9, recordId: 501, requestId: 'req-1', answer: 'ans', answeredAfterReveal: false, answeredAt: '2026-11-23T09:01:00' })
        await turn()

        const heldRate = t.hold('post /learning/review/501/rate')
        const rateBtn = t.findButton('learning.reviewRateEasy')
        const rateOp = Promise.resolve(rateBtn.props.onClick?.())
        await turn()
        assert.equal(t.review.ratingLoading, true)

        auth.setToken('B')
        await turn()
        heldRate.resolve('default')
        await rateOp
        await turn()
        assert.equal(t.review.ratingLoading, false)
        assert.equal(t.review.ratingResult, null, 'late rate response after auth change must be discarded')
      } finally { await t.end() }
    }
  })
} finally {
  await rm(out, { recursive: true, force: true })
}

console.log(`SUMMARY: ${passed} passed, ${failed} failed`)
if (failed > 0) process.exit(1)
