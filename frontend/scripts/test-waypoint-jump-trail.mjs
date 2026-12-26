// Tests jumpTrail store (breadcrumb recording, dedup, goBack, jumpToIndex, auth-change wipe).
import assert from 'node:assert/strict'
import { readFile, writeFile, mkdir, rm } from 'node:fs/promises'
import path from 'node:path'
import { pathToFileURL, fileURLToPath } from 'node:url'
import ts from 'typescript'
import { createPinia, setActivePinia } from 'pinia'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const out = path.join(root, 'node_modules/.cache/waypoint-jump-trail')
await mkdir(out, { recursive: true })

const files = { auth: 'src/utils/auth.ts', store: 'src/stores/jumpTrail.ts' }
const entries = Object.fromEntries(Object.keys(files).map(k => [k, path.join(out, `${k}-${process.pid}.mjs`)]))
const urls = Object.fromEntries(Object.entries(entries).map(([k, f]) => [k, pathToFileURL(f).href]))

for (const [k, rel] of Object.entries(files)) {
  let src = await readFile(path.join(root, rel), 'utf8')
  src = ts.transpileModule(src, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
  src = src.replace(/^import[^\n]+from ['"]([^'"]+)['"];?$/gm, (line, dep) => {
    if (dep === '@/utils/auth') return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(urls.auth))
    if (['vue', 'pinia'].includes(dep)) return line.replace(/['"][^'"]+['"];?$/, JSON.stringify(import.meta.resolve(dep)))
    throw new Error(`Uncontrolled import ${dep}`)
  })
  await writeFile(entries[k], src)
}

const mem = new Map()
globalThis.localStorage = {
  getItem: k => mem.get(k) ?? null,
  setItem: (k, v) => mem.set(k, String(v)),
  removeItem: k => mem.delete(k),
}

try {
  const auth = await import(urls.auth)
  const { useJumpTrailStore } = await import(urls.store)
  setActivePinia(createPinia())
  auth.setToken('USER_A')

  const store = useJumpTrailStore()
  assert.equal(store.canGoBack, false)

  // 1. Teleport across two files builds trail & enables back jump
  store.teleportToFile({ fileId: 10, fileName: 'MySQL.md', label: 'B+树页分裂', excerpt: '叶子节点写满分裂' })
  store.teleportToFile({ fileId: 20, fileName: 'OS.md', label: '磁盘预读', excerpt: '空间局部性原理' })
  assert.equal(store.trail.length, 2)
  assert.equal(store.canGoBack, true)
  assert.equal(store.previousStop?.label, 'B+树页分裂')
  assert.equal(store.previewTarget?.fileId, 20)

  // 2. Duplicate consecutive jump does not spam trail
  store.teleportToFile({ fileId: 20, fileName: 'OS.md', label: '磁盘预读', excerpt: '空间局部性原理' })
  assert.equal(store.trail.length, 2)

  // 3. goBack & goForward navigate symmetrically without duplicating stops
  const prev = store.goBack()
  assert.equal(prev?.fileId, 10)
  assert.equal(store.previewTarget?.fileId, 10)
  assert.equal(store.canGoBack, false)
  assert.equal(store.canGoForward, true)
  const fwd = store.goForward()
  assert.equal(fwd?.fileId, 20)
  assert.equal(store.canGoForward, false)
  assert.equal(store.canGoBack, true)

  // 4. notifyWaypointsChanged bumps reactive version for cross-view sync
  const v0 = store.waypointVersion
  store.notifyWaypointsChanged()
  assert.equal(store.waypointVersion, v0 + 1)

  // 5. jumpToIndex hops directly to stop 0 then back to stop 1
  store.jumpToIndex(0)
  assert.equal(store.previewTarget?.fileId, 10)
  store.jumpToIndex(1)
  assert.equal(store.previewTarget?.fileId, 20)
  assert.equal(store.canGoBack, true)

  // 6. Account switch clears trail & portal state completely (zero cross-user leakage)
  store.openPortal()
  assert.equal(store.portalOpen, true)
  auth.setToken('USER_B')
  assert.equal(store.trail.length, 0)
  assert.equal(store.portalOpen, false)
  assert.equal(store.previewTarget, null)

  console.log('PASS all 6 jumpTrail & waypoint teleport lifecycle assertions')
} finally {
  await rm(out, { recursive: true, force: true })
}
