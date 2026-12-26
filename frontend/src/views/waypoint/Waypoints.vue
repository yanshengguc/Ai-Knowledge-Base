<template>
  <div class="waypoints-page">
    <div class="wp-header">
      <div class="wp-heading">
        <h2>{{ t('waypoint.pageTitle') }}</h2>
        <p class="wp-sub">{{ t('waypoint.pageSummary', { total: items.length, chains: chainCount }) }}</p>
      </div>
      <div class="wp-header-actions">
        <el-button size="small" :disabled="!items.length" @click="onExportMarkdown">
          {{ t('waypoint.exportMarkdown') }}
        </el-button>
        <el-button size="small" :icon="Search" @click="jumpTrail.openPortal()">
          {{ t('portal.openButton') }}
        </el-button>
        <el-button size="small" :icon="Refresh" :disabled="loading" @click="loadWaypoints">
          {{ t('graph.refresh') }}
        </el-button>
      </div>
    </div>

    <!-- 已串联的跨书任务链总览(直观呈现 A → B → C 跨文档学习路线) -->
    <section v-if="connectedChains.length" class="wp-chains-box">
      <div class="wp-chains-head">
        <span class="wp-chains-title">{{ t('waypoint.chainsTitle') }}</span>
        <span class="wp-chains-hint">{{ t('waypoint.chainsHint') }}</span>
      </div>
      <div class="wp-chains-list">
        <div v-for="(chain, ci) in connectedChains" :key="ci" class="wp-chain-row">
          <template v-for="(step, si) in chain" :key="`${ci}-${step.id}`">
            <span v-if="si > 0" class="wp-chain-arrow" aria-hidden="true">→</span>
            <button
              type="button"
              class="wp-chain-step"
              :class="`tag-${step.tag}`"
              @click="teleportChainStep(chain, si)"
            >
              <span class="wp-chain-step-idx">{{ si + 1 }}</span>
              <span class="wp-chain-step-body">
                <span class="wp-chain-step-title">{{ step.title }}</span>
                <span class="wp-chain-step-file">{{ step.fileName || `#${step.fileId}` }}</span>
              </span>
            </button>
          </template>
        </div>
      </div>
    </section>

    <div class="wp-controls">
      <div class="wp-filter-pills" role="tablist" :aria-label="t('waypoint.filterLabel')">
        <button
          v-for="pill in tagPills"
          :key="pill.value"
          type="button"
          class="wp-pill"
          :class="{ active: activeTag === pill.value }"
          @click="activeTag = pill.value"
        >
          {{ pill.label }}
        </button>
      </div>
      <el-input
        v-model="keyword"
        clearable
        size="small"
        :prefix-icon="Search"
        :placeholder="t('waypoint.searchPlaceholder')"
        class="wp-search"
      />
    </div>

    <div v-if="loading" class="wp-list">
      <el-skeleton v-for="i in 4" :key="i" animated class="wp-skeleton" :rows="2" />
    </div>

    <div v-else-if="loadError" class="wp-empty">
      <el-empty :description="t('waypoint.loadFailed')">
        <el-button type="primary" @click="loadWaypoints">{{ t('common.retry') }}</el-button>
      </el-empty>
    </div>

    <div v-else-if="filteredItems.length === 0" class="wp-empty">
      <el-empty :description="items.length === 0 ? t('waypoint.emptyGuide') : t('waypoint.noMatch')">
        <el-button v-if="items.length === 0" type="primary" @click="router.push('/knowledge')">
          {{ t('waypoint.goPickMaterial') }}
        </el-button>
        <el-button v-else @click="resetFilters">{{ t('knowledge.clearFilters') }}</el-button>
      </el-empty>
    </div>

    <div v-else class="wp-list">
      <article
        v-for="wp in filteredItems"
        :key="wp.id"
        class="wp-card"
        :class="`accent-${wp.tag}`"
      >
        <div class="wp-card-top">
          <div class="wp-card-title-row">
            <span class="wp-badge" :class="`tag-${wp.tag}`">{{ tagLabel(wp.tag) }}</span>
            <h3 class="wp-card-title">{{ wp.title }}</h3>
          </div>
          <div class="wp-card-ops">
            <el-button size="small" type="primary" plain @click="teleportHere(wp)">
              {{ t('waypoint.jumpHere') }}
            </el-button>
            <el-button size="small" text @click="locateOnMap(wp)">
              {{ t('waypoint.locateInMap') }}
            </el-button>
            <el-button size="small" text :icon="Edit" @click="openEdit(wp)">
              {{ t('waypoint.editShort') }}
            </el-button>
            <el-button size="small" text type="danger" :icon="Delete" @click="onDelete(wp)">
              {{ t('common.delete') }}
            </el-button>
          </div>
        </div>

        <p class="wp-card-excerpt">{{ wp.excerpt }}</p>
        <p v-if="wp.note" class="wp-card-note">{{ wp.note }}</p>

        <div class="wp-card-foot">
          <div class="wp-source-meta">
            <button
              type="button"
              class="wp-link-btn"
              @click="router.push(`/knowledge/${wp.knowledgeId}`)"
            >
              {{ wp.knowledgeTitle || `#${wp.knowledgeId}` }}
            </button>
            <span class="wp-slash">/</span>
            <span class="wp-file-name">{{ wp.fileName || `#${wp.fileId}` }}</span>
          </div>

          <button
            v-if="wp.targetWaypointId && wp.targetFileId"
            type="button"
            class="wp-chain-btn"
            @click="teleportTarget(wp)"
          >
            <span class="wp-chain-label">{{ t('waypoint.linkedNext') }}</span>
            <span class="wp-chain-target">{{ wp.targetTitle || `#${wp.targetWaypointId}` }}</span>
            <span class="wp-chain-file">({{ wp.targetFileName || `#${wp.targetFileId}` }})</span>
          </button>
        </div>
      </article>
    </div>

    <WaypointPinDialog
      v-model:visible="editVisible"
      :edit-target="editingItem"
      @saved="onSaved"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Delete, Edit, Refresh, Search } from '@element-plus/icons-vue'
import { deleteWaypoint, listWaypoints } from '@/api/modules/waypoint'
import { useJumpTrailStore } from '@/stores/jumpTrail'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import WaypointPinDialog from '@/features/waypoint/WaypointPinDialog.vue'
import type { WaypointVO } from '@/types/api'

const router = useRouter()
const { t } = useI18n()
const jumpTrail = useJumpTrailStore()

const items = ref<WaypointVO[]>([])
const loading = ref(false)
const loadError = ref(false)
const activeTag = ref('all')
const keyword = ref('')
const editVisible = ref(false)
const editingItem = ref<WaypointVO | null>(null)

let alive = true
let controller: AbortController | null = null
const openConfirms = new Set<symbol>()
const deleting = new Map<number, symbol>()

function closeOwnedConfirm() {
  if (!openConfirms.size) return
  openConfirms.clear()
  if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
}

const tagPills = computed(() => [
  { value: 'all', label: t('waypoint.tags.all') },
  { value: 'concept', label: t('waypoint.tags.concept') },
  { value: 'pitfall', label: t('waypoint.tags.pitfall') },
  { value: 'prerequisite', label: t('waypoint.tags.prerequisite') },
  { value: 'exam', label: t('waypoint.tags.exam') },
])

const chainCount = computed(() => items.value.filter(w => !!w.targetWaypointId).length)

/** 自动把相连的跳转点拼成跨文档路线链(防环、优先从无入度起点展开) */
const connectedChains = computed<WaypointVO[][]>(() => {
  const byId = new Map(items.value.map(w => [w.id, w]))
  const incoming = new Set<number>()
  for (const w of items.value) {
    if (w.targetWaypointId && byId.has(w.targetWaypointId)) incoming.add(w.targetWaypointId)
  }
  const starts = items.value.filter(w => w.targetWaypointId && byId.has(w.targetWaypointId) && !incoming.has(w.id))
  const covered = new Set<number>()
  const chains: WaypointVO[][] = []

  const walk = (start: WaypointVO) => {
    const seq: WaypointVO[] = []
    const localSeen = new Set<number>()
    let cur: WaypointVO | undefined = start
    while (cur && !localSeen.has(cur.id)) {
      seq.push(cur)
      localSeen.add(cur.id)
      covered.add(cur.id)
      cur = cur.targetWaypointId ? byId.get(cur.targetWaypointId) : undefined
    }
    if (seq.length >= 2) chains.push(seq)
  }

  for (const s of starts) walk(s)
  // 若存在闭环链，也按首次出现展开一次
  for (const w of items.value) {
    if (w.targetWaypointId && byId.has(w.targetWaypointId) && !covered.has(w.id)) {
      walk(w)
    }
  }
  return chains.slice(0, 6)
})

const filteredItems = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return items.value.filter((w) => {
    if (activeTag.value !== 'all' && w.tag !== activeTag.value) return false
    if (!q) return true
    return w.title.toLowerCase().includes(q)
      || w.excerpt.toLowerCase().includes(q)
      || (w.note || '').toLowerCase().includes(q)
      || (w.fileName || '').toLowerCase().includes(q)
      || (w.knowledgeTitle || '').toLowerCase().includes(q)
      || (w.targetTitle || '').toLowerCase().includes(q)
  })
})

function tagLabel(tag: string) {
  const key = `waypoint.tags.${tag}`
  const val = t(key)
  return val === key ? tag : val
}

function resetFilters() {
  activeTag.value = 'all'
  keyword.value = ''
}

async function loadWaypoints() {
  if (!alive) return
  controller?.abort()
  const context = getAuthContext()
  if (!context.token) {
    items.value = []
    loading.value = false
    loadError.value = false
    return
  }
  const op = new AbortController()
  controller = op
  loading.value = true
  loadError.value = false
  try {
    const res = await listWaypoints(undefined, op.signal)
    if (!alive || controller !== op || op.signal.aborted || !isAuthContextCurrent(context)) return
    items.value = res.data || []
  } catch {
    if (!alive || controller !== op || op.signal.aborted || !isAuthContextCurrent(context)) return
    loadError.value = true
  } finally {
    if (controller === op) {
      controller = null
      loading.value = false
    }
  }
}

function sanitizeMermaidLabel(value: string): string {
  return value.replace(/[\r\n]+/g, ' ').replace(/["\[\]]/g, '\'').trim()
}

function buildWaypointsMarkdown(): string {
  const today = new Date().toISOString().slice(0, 10)
  const lines: string[] = [
    `# ${t('waypoint.exportTitle')}`,
    '',
    t('waypoint.exportMeta', { date: today, total: items.value.length, chains: chainCount.value }),
    '',
  ]

  if (connectedChains.value.length) {
    lines.push(`## ${t('waypoint.chainsTitle')}`, '')
    lines.push('```mermaid', 'flowchart LR')
    const declared = new Set<number>()
    const edges = new Set<string>()
    for (const chain of connectedChains.value) {
      for (let i = 0; i < chain.length; i++) {
        const step = chain[i]
        if (!declared.has(step.id)) {
          declared.add(step.id)
          const label = sanitizeMermaidLabel(`${step.title} (${step.fileName || `#${step.fileId}`})`)
          lines.push(`  W${step.id}["${label}"]`)
        }
        if (i > 0) {
          const prev = chain[i - 1]
          const edgeKey = `${prev.id}->${step.id}`
          if (!edges.has(edgeKey)) {
            edges.add(edgeKey)
            lines.push(`  W${prev.id} --> W${step.id}`)
          }
        }
      }
    }
    lines.push('```', '')
    for (const chain of connectedChains.value) {
      lines.push(`- ${chain.map(step => `${step.title} (${step.fileName || `#${step.fileId}`})`).join(' -> ')}`)
    }
    lines.push('')
  }

  lines.push(`## ${t('waypoint.exportAllSection')}`, '')
  const order = ['concept', 'pitfall', 'prerequisite', 'exam']
  const groups = new Map<string, WaypointVO[]>()
  for (const tag of order) groups.set(tag, [])
  for (const wp of items.value) {
    const key = wp.tag || 'concept'
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(wp)
  }

  for (const [tag, list] of groups.entries()) {
    if (!list.length) continue
    lines.push(`### ${tagLabel(tag)} (${list.length})`, '')
    for (const wp of list) {
      lines.push(`#### ${wp.title}`)
      lines.push(`- **${t('waypoint.exportSource')}**: ${wp.knowledgeTitle || `#${wp.knowledgeId}`} / ${wp.fileName || `#${wp.fileId}`}`)
      if (wp.excerpt) {
        lines.push('', `> ${wp.excerpt.replace(/\r?\n/g, '\n> ')}`)
      }
      if (wp.note) {
        lines.push('', `- **${t('waypoint.noteLabel')}**: ${wp.note}`)
      }
      if (wp.targetWaypointId) {
        lines.push(`- **${t('waypoint.linkedNext')}**: ${wp.targetTitle || `#${wp.targetWaypointId}`} (${wp.targetFileName || `#${wp.targetFileId}`})`)
      }
      lines.push('')
    }
  }
  return lines.join('\n')
}

function onExportMarkdown() {
  if (!items.value.length) return
  const md = buildWaypointsMarkdown()
  const blob = new Blob([md], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `waypoints-${new Date().toISOString().slice(0, 10)}.md`
  a.click()
  URL.revokeObjectURL(url)
  ElMessage.success(t('waypoint.exportSuccess'))
}

function teleportHere(wp: WaypointVO) {
  jumpTrail.teleportToFile({
    fileId: wp.fileId,
    fileName: wp.fileName,
    label: wp.title,
    excerpt: wp.excerpt,
    query: wp.title,
    waypointId: wp.id,
  })
}

function teleportTarget(wp: WaypointVO) {
  if (!wp.targetFileId) return
  // 先记录出发锚点，再瞬移至下一跳，方便一键回跳
  jumpTrail.recordStop({
    label: wp.title,
    fileId: wp.fileId,
    fileName: wp.fileName,
    excerpt: wp.excerpt,
    query: wp.title,
    waypointId: wp.id,
  })
  jumpTrail.teleportToFile({
    fileId: wp.targetFileId,
    fileName: wp.targetFileName || undefined,
    label: wp.targetTitle || `#${wp.targetWaypointId}`,
    excerpt: wp.targetExcerpt || undefined,
    query: wp.targetTitle || '',
    waypointId: wp.targetWaypointId || undefined,
  })
}

function teleportChainStep(chain: WaypointVO[], index: number) {
  const step = chain[index]
  if (!step) return
  if (index > 0) {
    const prev = chain[index - 1]
    jumpTrail.recordStop({
      label: prev.title,
      fileId: prev.fileId,
      fileName: prev.fileName,
      excerpt: prev.excerpt,
      query: prev.title,
      waypointId: prev.id,
    })
  }
  teleportHere(step)
}

function locateOnMap(wp: WaypointVO) {
  router.push({ path: '/graph', query: { focus: `f-${wp.fileId}` } })
}

function openEdit(wp: WaypointVO) {
  editingItem.value = wp
  editVisible.value = true
}

function onSaved() {
  jumpTrail.notifyWaypointsChanged()
}

async function onDelete(wp: WaypointVO) {
  if (!alive || deleting.has(wp.id)) return
  const context = getAuthContext()
  if (!context.token) return
  const lock = Symbol('wp-delete-lock')
  deleting.set(wp.id, lock)
  const confirmToken = Symbol('wp-delete-confirm')
  openConfirms.add(confirmToken)
  try {
    try {
      await ElMessageBox.confirm(t('waypoint.deleteConfirm', { name: wp.title }), t('common.confirm'), { type: 'warning' })
    } finally {
      openConfirms.delete(confirmToken)
    }
    if (!alive || !isAuthContextCurrent(context)) return
    await deleteWaypoint(wp.id)
    if (!alive || !isAuthContextCurrent(context)) return
    ElMessage.success(t('knowledge.deleteSuccess'))
    jumpTrail.notifyWaypointsChanged()
  } catch {
    // 取消或已提示
  } finally {
    if (deleting.get(wp.id) === lock) deleting.delete(wp.id)
  }
}

watch(() => jumpTrail.waypointVersion, () => {
  if (alive) void loadWaypoints()
})

const unsubAuth = onAuthChange((ctx) => {
  if (!alive) return
  controller?.abort()
  controller = null
  closeOwnedConfirm()
  deleting.clear()
  items.value = []
  loading.value = false
  loadError.value = false
  editVisible.value = false
  editingItem.value = null
  if (ctx.token) void loadWaypoints()
})

onMounted(() => { void loadWaypoints() })
onBeforeUnmount(() => {
  alive = false
  controller?.abort()
  controller = null
  closeOwnedConfirm()
  deleting.clear()
  unsubAuth()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.waypoints-page {
  max-width: 1120px;
  margin: 0 auto;
}

.wp-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: $space-3;
  padding-bottom: $space-4;
  border-bottom: 1px solid var(--app-border-light);
  margin-bottom: $space-4;

  h2 {
    font-family: $font-family-serif;
    font-size: 22px;
    font-weight: 600;
    color: $color-text;
    line-height: 1.3;
  }
}

.wp-sub {
  margin-top: $space-1;
  font-size: $font-size-xs;
  color: $color-text-secondary;
  font-variant-numeric: tabular-nums;
}

.wp-header-actions {
  display: flex;
  gap: $space-2;
}

.wp-chains-box {
  margin-bottom: $space-4;
  padding: $space-3 $space-4;
  border: 1px solid rgba(135, 91, 26, 0.3);
  border-radius: $radius-sm;
  background: rgba(135, 91, 26, 0.05);
}

.wp-chains-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: $space-2;
  margin-bottom: $space-2;
}

.wp-chains-title {
  font-size: 12px;
  font-weight: 600;
  color: $color-accent;
}

.wp-chains-hint {
  font-size: 11px;
  color: $color-text-muted;
}

.wp-chains-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.wp-chain-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.wp-chain-arrow {
  color: $color-accent;
  font-weight: 600;
  font-size: 13px;
}

.wp-chain-step {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 10px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: $color-bg-card;
  color: $color-text;
  text-align: left;
  cursor: pointer;

  &:hover {
    border-color: $color-accent;
  }
}

.wp-chain-step-idx {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: rgba(135, 91, 26, 0.14);
  color: $color-accent;
  font-size: 11px;
  font-weight: 600;
  flex-shrink: 0;
}

.wp-chain-step-body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.wp-chain-step-title {
  font-size: 12px;
  font-weight: 600;
  line-height: 1.3;
}

.wp-chain-step-file {
  font-size: 11px;
  color: $color-text-muted;
  line-height: 1.25;
}

.wp-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: $space-3;
  margin-bottom: $space-4;
}

.wp-filter-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.wp-pill {
  padding: 5px 12px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: $color-bg-card;
  color: $color-text-secondary;
  font-size: $font-size-xs;
  cursor: pointer;

  &.active {
    border-color: $color-primary;
    background: $color-primary;
    color: $color-on-primary;
    font-weight: 500;
  }
}

.wp-search {
  width: min(280px, 100%);
}

.wp-list {
  display: flex;
  flex-direction: column;
  gap: $space-3;
}

.wp-skeleton {
  padding: $space-4;
  background: $color-bg-card;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
}

.wp-empty {
  padding: $space-12 0;
}

.wp-card {
  padding: $space-4 $space-4 $space-3;
  background: $color-bg-card;
  border: 1px solid var(--app-border-light);
  border-left: 3px solid $color-primary;
  border-radius: $radius-sm;

  &.accent-pitfall { border-left-color: $color-danger; }
  &.accent-prerequisite { border-left-color: $color-accent; }
  &.accent-exam { border-left-color: $color-success; }
}

.wp-card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: $space-3;
  flex-wrap: wrap;
}

.wp-card-title-row {
  display: flex;
  align-items: center;
  gap: $space-2;
  min-width: 0;
  flex: 1;
}

.wp-badge {
  flex-shrink: 0;
  padding: 2px 7px;
  border-radius: 3px;
  font-size: 11px;
  font-weight: 500;
  background: $color-primary-light;
  color: $color-primary;

  &.tag-pitfall { background: rgba(161, 57, 48, 0.1); color: $color-danger; }
  &.tag-prerequisite { background: rgba(135, 91, 26, 0.12); color: $color-accent; }
  &.tag-exam { background: rgba(52, 113, 75, 0.12); color: $color-success; }
}

.wp-card-title {
  margin: 0;
  font-family: $font-family-serif;
  font-size: 16px;
  font-weight: 600;
  color: $color-text;
}

.wp-card-ops {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.wp-card-excerpt {
  margin: $space-2 0 0;
  padding: $space-2 $space-3;
  background: $color-muted;
  border-radius: 4px;
  font-size: 13px;
  line-height: 1.65;
  color: $color-text;
}

.wp-card-note {
  margin: $space-2 0 0;
  font-size: $font-size-xs;
  color: $color-text-secondary;
  line-height: 1.5;
}

.wp-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: $space-2;
  margin-top: $space-3;
  padding-top: $space-2;
  border-top: 1px solid var(--app-border-light);
  font-size: $font-size-xs;
}

.wp-source-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  color: $color-text-secondary;
  min-width: 0;
}

.wp-link-btn {
  border: 0;
  background: transparent;
  padding: 0;
  color: $color-primary;
  font: inherit;
  cursor: pointer;

  &:hover { text-decoration: underline; }
}

.wp-slash {
  color: $color-text-muted;
}

.wp-file-name {
  color: $color-text-secondary;
}

.wp-chain-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border: 1px solid rgba(135, 91, 26, 0.4);
  border-radius: 4px;
  background: rgba(135, 91, 26, 0.08);
  color: $color-accent;
  font-size: $font-size-xs;
  cursor: pointer;

  &:hover {
    background: rgba(135, 91, 26, 0.16);
  }
}

.wp-chain-label {
  font-weight: 600;
}

.wp-chain-file {
  color: $color-text-secondary;
}
</style>
