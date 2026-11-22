// Real Pinia store + controlled HTTP boundary; no real model/provider calls.
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import { pathToFileURL, fileURLToPath } from 'node:url'
import path from 'node:path'
import ts from 'typescript'
import { createPinia, setActivePinia } from 'pinia'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const directory = path.join(root, 'node_modules/.cache/chat-cancellation')
await mkdir(directory, { recursive: true })
const entry = path.join(directory, `store-${process.pid}.mjs`)
const source = (await readFile(path.join(root, 'src/stores/chat.ts'), 'utf8'))
  .replace(/import \{ chat as apiChat, clearChat as apiClearChat \} from[^\n]+/, 'const apiChat = () => Promise.reject(); const apiClearChat = () => globalThis.__clearSpy()')
  .replace(/import \{[^}]+\} from ['"]@\/utils\/auth['"];?/, 'const getToken = () => globalThis.__authContext.token; const getAuthContext = () => ({ ...globalThis.__authContext }); const isAuthContextCurrent = context => context.token === globalThis.__authContext.token && context.generation === globalThis.__authContext.generation')
  .replaceAll("import.meta.env.VITE_API_BASE", "undefined")
await writeFile(entry, ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText)
const turn = () => new Promise(resolve => setImmediate(resolve))
const json = data => new Response(JSON.stringify({ code: 200, data }), { headers: { 'Content-Type': 'application/json' } })
const deferred = () => { let resolve, reject; const promise = new Promise((r, j) => { resolve = r; reject = j }); return { promise, resolve, reject } }
let sequence = 0
async function store() { setActivePinia(createPinia()); return (await import(`${pathToFileURL(entry).href}?case=${++sequence}`)).useChatStore() }
let failures = 0
async function test(name, body) {
  try { await body(); console.log(`PASS ${name}`) }
  catch (error) { failures++; console.error(`FAIL ${name}: ${error.message}`) }
}

try {
  globalThis.__authContext = { token: 'fixture-token', generation: 1 }
  await test('auth owner reset detaches the old run, cancels with its captured token, and keeps new busy state', async () => {
    const cancelled = deferred(), calls = []; let oldStream, newStream; globalThis.__authContext = { token: 'A', generation: 1 }
    globalThis.fetch = async (url, options) => {
      calls.push({ url: String(url), options })
      if (String(url).endsWith('/runs')) return json({ runId: options.headers.Authorization.endsWith('A') ? 'old-A' : 'new-B' })
      if (String(url).endsWith('/cancel')) return cancelled.promise
      if (options.headers.Authorization.endsWith('A')) return new Response(new ReadableStream({ start(controller) { oldStream = controller; options.signal.addEventListener('abort', () => controller.error(new DOMException('Stopped', 'AbortError')), { once: true }) } }), { headers: { 'Content-Type': 'text/event-stream' } })
      return new Response(new ReadableStream({ start(controller) { newStream = controller } }), { headers: { 'Content-Type': 'text/event-stream' } })
    }
    const chat = await store(); chat.syncAuthContext(); const old = chat.sendStream('A question'); await turn(); assert.ok(oldStream)
    globalThis.__authContext = { token: 'B', generation: 2 }; const next = chat.sendStream('B question'); await turn()
    assert.deepEqual(chat.messages.map(message => message.content), ['B question', '']); assert.equal(chat.messages.some(message => message.content.includes('A question')), false); assert.equal(chat.sending, true)
    assert.equal(calls.find(c => c.url.endsWith('/cancel')).options.headers.Authorization, 'Bearer A')
    cancelled.resolve(json({ status: 'stopped' })); newStream.enqueue(new TextEncoder().encode('event:token\ndata:B answer\n\nevent:refs\ndata:[]\n\n')); newStream.close(); await Promise.all([old, next]);
    assert.equal(chat.messages.at(-1).content, 'B answer'); assert.equal(chat.sending, false)
  })
  await test('old clear cancellation acknowledgement cannot clear or report failure into the new account', async () => {
    for (const rejectAck of [false, true]) {
      const ack = deferred(), calls = [], clearCalls = []; let bStream; globalThis.__clearSpy = () => { clearCalls.push(globalThis.__authContext.token); return Promise.resolve() }; globalThis.__authContext = { token: 'A', generation: 10 }
      globalThis.fetch = async (url, options) => {
        const address = String(url); calls.push({ address, options })
        if (address.endsWith('/runs')) return json({ runId: options.headers.Authorization.endsWith('A') ? 'A-clear' : 'B-live' })
        if (address.endsWith('/cancel')) return ack.promise
        if (address.endsWith('/clear')) return json({ cleared: true })
        if (options.headers.Authorization.endsWith('A')) return new Response(new ReadableStream({ start(controller) { options.signal.addEventListener('abort', () => controller.error(new DOMException('Stopped', 'AbortError')), { once: true }) } }), { headers: { 'Content-Type': 'text/event-stream' } })
        return new Response(new ReadableStream({ start(controller) { bStream = controller } }), { headers: { 'Content-Type': 'text/event-stream' } })
      }
      const chat = await store(); const oldSend = chat.sendStream('A private'); await turn();
      const clearing = chat.clear(); await turn();
      globalThis.__authContext = { token: 'B', generation: 11 }; const newSend = chat.sendStream('B private'); await turn()
      assert.equal(chat.sending, true); assert.equal(chat.messages[0].content, 'B private')
      if (rejectAck) ack.reject(new Error('old A cancel failed')); else ack.resolve(json({ status: 'stopped' }))
      await clearing; await turn()
      assert.deepEqual(clearCalls, [], 'stale A clear must not call backend as B')
      assert.equal(chat.sending, true); assert.equal(chat.messages[0].content, 'B private')
      assert.equal(calls.find(call => call.address.endsWith('/cancel')).options.headers.Authorization, 'Bearer A')
      assert.equal(calls.filter(call => call.address.endsWith('/cancel')).length, 1)
      // End the synthetic B stream without waiting for a real provider.
      bStream.enqueue(new TextEncoder().encode('event:token\\ndata:B answer\\n\\nevent:refs\\ndata:[]\\n\\n')); bStream.close()
      globalThis.__authContext = { token: 'C', generation: 12 }; chat.syncAuthContext();
      await Promise.all([oldSend, newSend])
    }
  })
  await test('current account clear reaches the clear API spy once', async () => {
    globalThis.__authContext = { token: 'B', generation: 20 }; const clearCalls = []
    globalThis.__clearSpy = () => { clearCalls.push(globalThis.__authContext.token); return Promise.resolve() }
    const chat = await store(); chat.messages = [{ id: 'b', role: 'user', content: 'B private' }]; await chat.clear()
    assert.deepEqual(clearCalls, ['B']); assert.deepEqual(chat.messages, []); assert.equal(chat.sending, false)
  })
  await test('late A clear response cannot clear the new B messages or busy state', async () => {
    const pendingClear = deferred(), clearCalls = []; globalThis.__authContext = { token: 'A', generation: 30 }
    globalThis.__clearSpy = () => { clearCalls.push(globalThis.__authContext.token); return pendingClear.promise }
    const chat = await store(); chat.messages = [{ id: 'a', role: 'user', content: 'A private' }]
    const clearing = chat.clear(); await turn(); assert.deepEqual(clearCalls, ['A'])
    globalThis.__authContext = { token: 'B', generation: 31 }; chat.syncAuthContext()
    chat.messages = [{ id: 'b', role: 'user', content: 'B private' }]; chat.sending = true
    pendingClear.resolve(); await clearing
    assert.deepEqual(clearCalls, ['A']); assert.equal(chat.messages[0].content, 'B private'); assert.equal(chat.sending, true)
  })
  await test('stop explicitly cancels the owned backend run and preserves partial text', async () => {
    const calls = []; let stream
    globalThis.fetch = async (url, options) => {
      calls.push({ url, options })
      if (String(url).endsWith('/runs')) return json({ runId: 'run-a' })
      if (String(url).endsWith('/cancel')) return json({ status: 'stopped' })
      const body = new ReadableStream({ start(controller) {
        stream = controller
        options.signal.addEventListener('abort', () => controller.error(new DOMException('Stopped', 'AbortError')), { once: true })
      } })
      return new Response(body, { headers: { 'Content-Type': 'text/event-stream' } })
    }
    const chat = await store(); const sending = chat.sendStream('q', false, true)
    await turn(); stream.enqueue(new TextEncoder().encode('event:token\ndata:partial\n\n')); await turn()
    assert.equal(await chat.stop(), true); await sending
    assert.equal(calls.filter(call => call.url.endsWith('/runs/run-a/cancel')).length, 1)
    assert.notEqual(calls.at(-1).options.signal, calls.find(call => call.url.endsWith('/stream')).options.signal)
    assert.equal(calls.at(-1).options.signal.aborted, false, 'cancel request must survive abort of SSE')
    assert.equal(chat.messages[1].content, 'partial'); assert.equal(chat.messages[1].stopped, true)
    assert.equal(chat.sending, false)
  })

  await test('stop before reservation resolves cancels that run without starting SSE', async () => {
    const reserved = deferred(); const calls = []
    globalThis.fetch = async (url, options) => {
      calls.push({ url, options })
      if (String(url).endsWith('/runs')) return reserved.promise
      return json({ status: 'stopped' })
    }
    const chat = await store(); const sending = chat.sendStream('q')
    await turn(); const stopping = chat.stop()
    reserved.resolve(json({ runId: 'run-early' })); await stopping; await sending
    assert.equal(calls.filter(call => call.url.endsWith('/stream')).length, 0)
    assert.equal(calls.filter(call => call.url.endsWith('/runs/run-early/cancel')).length, 1)
    assert.equal(chat.messages[1].stopped, true)
  })

  await test('new message waits for cancellation acknowledgement before creating another run', async () => {
    const cancelled = deferred(); const calls = []; let reservations = 0; let oldStream
    globalThis.fetch = async (url, options) => {
      calls.push(String(url))
      if (String(url).endsWith('/runs')) return json({ runId: `run-${++reservations}` })
      if (String(url).endsWith('/cancel')) return cancelled.promise
      if (reservations === 1) return new Response(new ReadableStream({ start(controller) {
        oldStream = controller
        options.signal.addEventListener('abort', () => controller.error(new DOMException('Stopped', 'AbortError')), { once: true })
      } }), { headers: { 'Content-Type': 'text/event-stream' } })
      return new Response('event:token\ndata:new answer\n\nevent:refs\ndata:[]\n\n', { headers: { 'Content-Type': 'text/event-stream' } })
    }
    const chat = await store(); const old = chat.sendStream('old'); await turn()
    assert.ok(oldStream)
    const next = chat.sendStream('correction'); await turn()
    assert.equal(reservations, 1)
    cancelled.resolve(json({ status: 'stopped' })); await next; await old
    assert.equal(reservations, 2); assert.equal(chat.messages.at(-1).content, 'new answer')
    assert.equal(chat.messages[1].stopped, true); assert.equal(chat.sending, false)
  })
  await test('unexpected EOF is an error rather than a successful answer', async () => {
    globalThis.fetch = async url => String(url).endsWith('/runs') ? json({ runId: 'eof' })
      : String(url).endsWith('/cancel') ? json({ status: 'stopped' })
      : new Response('event:token\ndata:partial\n\n', { headers: { 'Content-Type': 'text/event-stream' } })
    const chat = await store(); await chat.sendStream('q')
    assert.equal(chat.messages[1].error, true); assert.equal(chat.messages[1].content, 'partial')
  })

  await test('backend stop event is displayed as stopped and never appended as answer text', async () => {
    globalThis.fetch = async url => String(url).endsWith('/runs') ? json({ runId: 'remote' })
      : new Response('event:token\ndata:partial\n\nevent:stopped\ndata:stopped\n\n', { headers: { 'Content-Type': 'text/event-stream' } })
    const chat = await store(); await chat.sendStream('q')
    assert.equal(chat.messages[1].stopped, true); assert.equal(chat.messages[1].content, 'partial')
  })
  await test('token events preserve multiline content and every non-formatting whitespace character', async () => {
    const wire = 'event:token\r\ndata:  first  \r\ndata: \tindented\r\ndata: \r\ndata:   雪 last \t\r\n\r\nevent:tool\r\ndata: {"step":1,"tool":"search"}\r\n\r\nevent:token\r\ndata:[DONE]\r\n\r\nevent:refs\r\ndata:[]\r\n\r\n'
    globalThis.fetch = async (url) => String(url).endsWith('/runs') ? json({ runId: 'fidelity' })
      : new Response(new ReadableStream({ start(controller) {
        const bytes = new TextEncoder().encode(wire)
        for (let offset = 0; offset < bytes.length; offset += 3) controller.enqueue(bytes.slice(offset, offset + 3))
        controller.close()
      } }), { headers: { 'Content-Type': 'text/event-stream' } })
    const chat = await store(); await chat.sendStream('q')
    assert.equal(chat.messages[1].content, ' first  \n\tindented\n\n  雪 last \t')
    assert.deepEqual(chat.messages[1].references, [])
    assert.deepEqual(chat.messages[1].toolCalls, [{ step: 1, tool: 'search' }])
    assert.equal(chat.messages[1].error, false)
  })
  await test('unresponsive cancellation times out and keeps the stop retry available', async () => {
    const originalTimeout = AbortSignal.timeout
    AbortSignal.timeout = () => originalTimeout(1)
    try {
      globalThis.fetch = async (url, options) => {
        if (String(url).endsWith('/runs')) return json({ runId: 'timeout' })
        if (String(url).endsWith('/cancel')) return new Promise((resolve, reject) => {
          if (options.signal) options.signal.addEventListener('abort', () => reject(options.signal.reason), { once: true })
        })
        return new Response(new ReadableStream({ start(controller) {
          options.signal.addEventListener('abort', () => controller.error(new DOMException('Stopped', 'AbortError')), { once: true })
        } }), { headers: { 'Content-Type': 'text/event-stream' } })
      }
      const chat = await store(); const sending = chat.sendStream('q'); await turn()
      const stopping = chat.stop()
      const outcome = await Promise.race([
        stopping.then(() => 'success', () => 'failed'),
        new Promise(resolve => setTimeout(() => resolve('missing-timeout'), 80)),
      ])
      assert.equal(outcome, 'failed'); await sending
      assert.equal(chat.sending, true); assert.equal(chat.messages[1].stopped, false)
    } finally { AbortSignal.timeout = originalTimeout }
  })
} finally { await rm(entry, { force: true }) }
if (failures) process.exitCode = 1
