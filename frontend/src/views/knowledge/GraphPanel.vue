<template>
  <div class="graph-page">
    <div v-if="props.showHeader" class="graph-header">
      <div class="graph-heading">
        <h2 class="graph-title">{{ t('nav.graph') }}</h2>
        <span class="graph-sub">{{ t('graph.subtitle') }}</span>
      </div>
      <div class="graph-header-actions">
        <button
          v-if="nextQuest"
          type="button"
          class="next-quest-pill"
          :class="`kind-${nextQuest.kind}`"
          @click="triggerNextQuest"
        >
          <span class="nq-dot" aria-hidden="true" />
          <span class="nq-text">{{ nextQuest.label }}</span>
        </button>
        <el-button size="small" @click="router.push('/waypoints')">
          {{ t('graph.openWaypoints') }}
        </el-button>
        <el-button class="refresh-btn" size="small" :icon="Refresh" :disabled="loading" @click="loadGraph">
          {{ t('graph.refresh') }}
        </el-button>
      </div>
    </div>

    <div class="graph-body" :class="{ 'has-selection': selected }">
      <el-card shadow="never" class="graph-card">
        <div class="graph-toolbar">
          <div class="quest-filters">
            <button
              v-for="f in filterOptions"
              :key="f.value"
              type="button"
              class="quest-filter-pill"
              :class="{ active: activeFilter === f.value }"
              @click="setFilter(f.value)"
            >
              <span>{{ f.label }}</span>
              <span v-if="f.count != null" class="pill-count">{{ f.count }}</span>
            </button>
          </div>
          <div class="toolbar-meta">
            <div v-if="hasData" class="graph-search-wrap">
              <input
                :value="nodeSearch"
                type="search"
                class="graph-search-input"
                :placeholder="t('graph.searchNode')"
                @input="nodeSearch = ($event.target as HTMLInputElement).value"
                @keydown.enter.prevent="onSearchEnter"
              />
              <div v-if="searchSuggestions.length" class="graph-search-menu">
                <button
                  v-for="item in searchSuggestions"
                  :key="item.id"
                  type="button"
                  class="graph-search-item"
                  @click="pickSearchNode(item)"
                >
                  <span class="gsi-name">{{ item.name }}</span>
                  <span class="gsi-kind">{{ item.type === 'knowledge' ? t('graph.knowledgeNode') : t('graph.fileNode') }}</span>
                </button>
              </div>
            </div>
            <div v-if="hasData" class="layout-switch" role="group">
              <button
                type="button"
                class="layout-btn"
                :class="{ active: layoutMode === 'force' }"
                @click="setLayout('force')"
              >
                {{ t('graph.layoutForce') }}
              </button>
              <button
                type="button"
                class="layout-btn"
                :class="{ active: layoutMode === 'circular' }"
                @click="setLayout('circular')"
              >
                {{ t('graph.layoutCircular') }}
              </button>
            </div>
            <el-button v-if="!props.showHeader" size="small" :icon="Refresh" :disabled="loading" @click="loadGraph">
              {{ t('graph.refresh') }}
            </el-button>
          </div>
        </div>
        <div v-if="loading" class="graph-loading">
          <el-icon class="is-loading"><Loading /></el-icon>
          <span>{{ t('graph.loading') }}</span>
        </div>
        <div v-else-if="loadFailed" class="graph-empty">
          <el-empty :description="t('graph.loadFailed')">
            <el-button type="primary" @click="loadGraph">{{ t('graph.retry') }}</el-button>
          </el-empty>
        </div>
        <div v-else-if="!hasData" class="graph-empty">
          <el-empty :description="t('graph.empty')" />
        </div>
        <div class="chart-stage">
          <div v-show="hasData && !loading && !loadFailed" ref="chartRef" class="chart-container" />
          <div v-if="hasData && !loading && !loadFailed && filterEmptyMessage" class="filter-empty-overlay">
            <p class="filter-empty-text">{{ filterEmptyMessage }}</p>
            <el-button size="small" type="primary" plain @click="setFilter('all')">
              {{ t('graph.resetFilter') }}
            </el-button>
          </div>
          <div v-if="hasData && !loading && !loadFailed && !filterEmptyMessage" class="canvas-hud">
            <div class="hud-left">
              <span class="hud-summary">{{ t('graph.summaryLine', questSummary) }}</span>
              <button
                v-if="scopedBookName"
                type="button"
                class="hud-scope-chip"
                @click="clearBookScope"
              >
                <span>{{ t('graph.scopedBanner', { name: scopedBookName }) }}</span>
                <span aria-hidden="true">×</span>
              </button>
            </div>
            <div class="zoom-controls">
              <button type="button" class="zoom-btn" :title="t('graph.zoomIn')" @click="adjustZoom(1.25)">+</button>
              <button type="button" class="zoom-btn" :title="t('graph.zoomOut')" @click="adjustZoom(0.8)">−</button>
              <button type="button" class="zoom-btn reset" :title="t('graph.resetView')" @click="resetViewport">{{ t('graph.resetView') }}</button>
            </div>
          </div>
        </div>
      </el-card>

      <el-card v-if="selected" shadow="never" class="side-card">
        <template #header>
          <div class="side-header">
            <el-icon class="side-icon">
              <Collection v-if="selected.type === 'knowledge'" />
              <Document v-else />
            </el-icon>
            <span class="side-title" :title="selected.name">{{ selected.name }}</span>
            <button
              type="button"
              class="side-close"
              :aria-label="t('graph.closeInspector')"
              @click="selected = null"
            >
              ×
            </button>
          </div>
        </template>
        <div class="side-body">
          <div class="side-row">
            <span class="side-label">{{ t('graph.nodeType') }}</span>
            <el-tag size="small" :type="selected.type === 'knowledge' ? 'primary' : 'info'" effect="plain">
              {{ selected.type === 'knowledge' ? t('graph.knowledgeNode') : t('graph.fileNode') }}
            </el-tag>
          </div>
          <div v-if="selected.questState" class="side-row">
            <span class="side-label">{{ t('graph.questProgress') }}</span>
            <span class="quest-state-badge" :class="`state-${selected.questState}`">
              {{ questStateLabel(selected.questState) }}
            </span>
          </div>
          <div v-if="selected.recordCount" class="side-row">
            <span class="side-label">{{ t('graph.recordMeta', { a: selected.answeredCount || 0, r: selected.recordCount }) }}</span>
            <span class="side-value side-num">{{ Math.round(((selected.answeredCount || 0) / selected.recordCount) * 100) }}%</span>
          </div>
          <div v-if="selected.type === 'file' && selected.status" class="side-row">
            <span class="side-label">{{ t('graph.status') }}</span>
            <el-tag size="small" :type="statusTagType(selected.status)" effect="plain">{{ statusLabel(selected.status) }}</el-tag>
          </div>
          <div v-if="selectedCategory" class="side-row">
            <span class="side-label">{{ t('graph.category') }}</span>
            <span class="side-value">{{ selectedCategory }}</span>
          </div>
          <div v-if="selected.waypointCount" class="side-row">
            <span class="side-label">{{ t('graph.waypointCount') }}</span>
            <span class="side-value side-num">{{ selected.waypointCount }}</span>
          </div>
          <div class="side-row">
            <span class="side-label">{{ t('graph.relatedCount') }}</span>
            <span class="side-value side-num">{{ relatedCount(selected.id) }}</span>
          </div>

          <div v-if="linkedTargets.length" class="side-quests">
            <div class="side-quests-title">{{ t('graph.nextQuests') }}</div>
            <div class="side-quests-list">
              <button
                v-for="item in linkedTargets"
                :key="item.key"
                type="button"
                class="side-quest-btn"
                :class="{ 'is-waypoint': item.edgeType === 'waypoint' }"
                @click="focusOrOpenTarget(item)"
              >
                <span class="sq-name">{{ item.label || item.node.name }}</span>
                <span class="sq-kind">{{ item.dirLabel }}</span>
              </button>
            </div>
          </div>

          <div class="side-actions">
            <el-button
              v-if="selected.type === 'file'"
              type="primary"
              size="small"
              :icon="View"
              @click="openOriginal"
            >
              {{ t('filePreview.viewOriginal') }}
            </el-button>
            <el-button :type="selected.type === 'knowledge' ? 'primary' : 'default'" size="small" @click="goDetail">
              {{ selected.type === 'knowledge' ? t('graph.openTree') : t('graph.viewDetail') }}
            </el-button>
            <el-button
              size="small"
              plain
              @click="toggleBookScope(selected.group)"
            >
              {{ scopedGroup === selected.group ? t('graph.exitFocusBook') : t('graph.focusBook') }}
            </el-button>
            <el-button
              v-if="selected.questState === 'due' || (selected.dueCount || 0) > 0"
              size="small"
              type="danger"
              plain
              @click="router.push('/review')"
            >
              {{ t('graph.goReview') }}
            </el-button>
          </div>
        </div>
      </el-card>
    </div>

    <div class="graph-legend">
      <span class="legend-item">
        <span class="legend-shape shape-knowledge" />{{ t('graph.knowledgeNode') }}
      </span>
      <span class="legend-item">
        <span class="legend-dot dot-mastered" />{{ t('graph.questState.mastered') }}
      </span>
      <span class="legend-item">
        <span class="legend-dot dot-due" />{{ t('graph.questState.due') }}
      </span>
      <span class="legend-item">
        <span class="legend-dot dot-unexplored" />{{ t('graph.questState.unexplored') }}
      </span>
      <span class="legend-item">
        <span class="legend-line line-structure" />{{ t('graph.structureEdge') }}
      </span>
      <span class="legend-item">
        <span class="legend-line line-similar" />{{ t('graph.similarEdge') }}
      </span>
      <span class="legend-item">
        <span class="legend-line line-waypoint" />{{ t('graph.waypointEdge') }}
      </span>
    </div>

    <FilePreview ref="previewRef" />
  </div>
</template>

<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue'
import { isCancel } from 'axios'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { Collection, Document, Loading, Refresh, View } from '@element-plus/icons-vue'
import * as echarts from 'echarts/core'
import { GraphChart } from 'echarts/charts'
import { TooltipComponent, LegendComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { EChartsType } from 'echarts/core'
import { getKnowledgeGraph } from '@/api/modules/graph'
import type { GraphEdgeVO, GraphNodeVO } from '@/types/api'
import FilePreview from './components/FilePreview.vue'
import { getAuthContext, getToken, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { useTheme } from '@/composables/useTheme'

/** /graph 页使用；showHeader仅控制展示；focusNodeId 可由外部直达定位具体节点。 */
const props = withDefaults(defineProps<{ showHeader?: boolean; focusNodeId?: string }>(), {
  showHeader: true,
  focusNodeId: '',
})
const waypointVersion = inject<Ref<number> | null>('aikb-waypoint-version', null)

echarts.use([GraphChart, TooltipComponent, LegendComponent, CanvasRenderer])

const { t } = useI18n()
const router = useRouter()
const { theme } = useTheme()

const THEME_GRAPH_COLORS = {
  paper: { label: '#536059', structure: '#8191a7', similar: '#314b73', waypoint: '#875b1a' },
  white: { label: '#526078', structure: '#98acca', similar: '#315a94', waypoint: '#875b1a' },
  mist: { label: '#506457', structure: '#98b0a1', similar: '#356349', waypoint: '#875b1a' },
} as const

type GraphFilter = 'all' | 'due' | 'mastered' | 'unexplored' | 'waypoint'
type GraphLayout = 'force' | 'circular'
const activeFilter = ref<GraphFilter>('all')
const layoutMode = ref<GraphLayout>('force')
const nodeSearch = ref('')
const currentZoom = ref(1)
const scopedGroup = ref<number | null>(null)

const filterOptions = computed<Array<{ value: GraphFilter; label: string; count?: number }>>(() => [
  { value: 'all', label: t('graph.filterAll'), count: nodes.value.length || undefined },
  { value: 'due', label: t('graph.filterDue'), count: fileNodes.value.filter(n => n.questState === 'due').length || undefined },
  { value: 'mastered', label: t('graph.filterMastered'), count: fileNodes.value.filter(n => n.questState === 'mastered').length || undefined },
  { value: 'unexplored', label: t('graph.filterUnexplored'), count: fileNodes.value.filter(n => !n.questState || n.questState === 'unexplored').length || undefined },
  { value: 'waypoint', label: t('graph.filterWaypoint'), count: edges.value.filter(e => e.type === 'waypoint').length || undefined },
])

const loading = ref(false)
const loadFailed = ref(false)
const nodes = ref<GraphNodeVO[]>([])
const edges = ref<GraphEdgeVO[]>([])
const selected = ref<GraphNodeVO | null>(null)
interface GraphLoad { context: ReturnType<typeof getAuthContext>; controller: AbortController }
let alive = true
let activeLoad: GraphLoad | null = null

const chartRef = ref<HTMLDivElement>()
let chart: EChartsType | null = null
let resizeHandler: (() => void) | null = null
let resizeObserver: ResizeObserver | null = null

function current(load: GraphLoad) {
  return alive && activeLoad === load && !load.controller.signal.aborted && isAuthContextCurrent(load.context)
}

function cancelLoad() {
  const old = activeLoad
  activeLoad = null
  old?.controller.abort()
}

function disposeChart() {
  if (resizeHandler) window.removeEventListener('resize', resizeHandler)
  resizeHandler = null
  resizeObserver?.disconnect()
  resizeObserver = null
  chart?.dispose()
  chart = null
}

function clearGraph() {
  cancelLoad()
  nodes.value = []
  edges.value = []
  selected.value = null
  scopedGroup.value = null
  activeFilter.value = 'all'
  nodeSearch.value = ''
  currentZoom.value = 1
  loading.value = false
  loadFailed.value = false
  disposeChart()
}

const unsubscribeAuth = onAuthChange((context) => {
  if (!alive) return
  clearGraph()
  if (context.token) void loadGraph()
})

watch(theme, () => {
  if (alive && hasData.value && !loading.value && chart) {
    renderChart()
  }
})

/** 低饱和矿物色盘（与暖纸/浅雾绿协调，避免彩虹糖果色气泡） */
const PALETTE = [
  '#2F4D73', '#3A6A58', '#9E6327', '#3A7178',
  '#6B4E6B', '#8B423A', '#556270', '#6E7342',
]

const QUEST_BORDER_COLORS: Record<string, string> = {
  mastered: '#34714b',
  due: '#a13930',
  in_progress: '#875b1a',
  unexplored: '#9aa4a0',
}

const knowledgeNodes = computed(() => nodes.value.filter((n) => n.type === 'knowledge'))
const fileNodes = computed(() => nodes.value.filter((n) => n.type === 'file'))
const hasData = computed(() => nodes.value.length > 0)

const questSummary = computed(() => ({
  mastered: fileNodes.value.filter(n => n.questState === 'mastered').length,
  total: fileNodes.value.length,
  due: fileNodes.value.filter(n => n.questState === 'due').length,
  links: edges.value.filter(e => e.type === 'waypoint').length,
}))

const selectedCategory = computed(() => {
  if (!selected.value) return ''
  const k = knowledgeNodes.value.find((x) => x.group === selected.value?.group)
  return k?.category || k?.name || ''
})

function questStateLabel(state?: string) {
  if (!state) return ''
  return t(`graph.questState.${state}`)
}

const searchSuggestions = computed(() => {
  const q = nodeSearch.value.trim().toLowerCase()
  if (!q) return []
  return nodes.value
    .filter(n => n.name.toLowerCase().includes(q) || (n.category || '').toLowerCase().includes(q))
    .slice(0, 6)
})

const scopedBookName = computed(() => {
  if (scopedGroup.value == null) return ''
  return knowledgeNodes.value.find(k => k.group === scopedGroup.value)?.name || ''
})

/** 智能推荐下一步任务(优先待复习 > 研习中 > 未探索)，强化任务书推进感 */
const nextQuest = computed<{ kind: 'due' | 'continue' | 'start'; node: GraphNodeVO; label: string } | null>(() => {
  const short = (s: string) => (s.length > 14 ? `${s.slice(0, 14)}…` : s)
  const dueNode = fileNodes.value.find(n => n.questState === 'due')
  if (dueNode) return { kind: 'due', node: dueNode, label: t('graph.nextQuestDue', { name: short(dueNode.name) }) }
  const progNode = fileNodes.value.find(n => n.questState === 'in_progress')
  if (progNode) return { kind: 'continue', node: progNode, label: t('graph.nextQuestContinue', { name: short(progNode.name) }) }
  const unexpNode = fileNodes.value.find(n => !n.questState || n.questState === 'unexplored')
  if (unexpNode) return { kind: 'start', node: unexpNode, label: t('graph.nextQuestStart', { name: short(unexpNode.name) }) }
  return null
})

function triggerNextQuest() {
  const q = nextQuest.value
  if (!q) return
  scopedGroup.value = null
  if (activeFilter.value !== 'all') activeFilter.value = 'all'
  selected.value = q.node
  if (chart) renderChart()
  highlightNodeOnChart(q.node.id)
}

function toggleBookScope(group: number) {
  scopedGroup.value = scopedGroup.value === group ? null : group
  if (alive && hasData.value && !loading.value && chart) {
    renderChart()
  }
}

function clearBookScope() {
  scopedGroup.value = null
  if (alive && hasData.value && !loading.value && chart) {
    renderChart()
  }
}

const filteredGraph = computed(() => {
  let baseNodes = nodes.value
  let baseEdges = edges.value

  // 单书聚焦模式:保留当前书目及其下文件，以及直接相连的跨书自定义传送链/相似桥接节点
  if (scopedGroup.value != null) {
    const ownedIds = new Set(baseNodes.filter(n => n.group === scopedGroup.value).map(n => n.id))
    const keepIds = new Set(ownedIds)
    const keptEdges: GraphEdgeVO[] = []
    for (const e of baseEdges) {
      if (ownedIds.has(e.source) || ownedIds.has(e.target)) {
        keepIds.add(e.source)
        keepIds.add(e.target)
        keptEdges.push(e)
      }
    }
    baseNodes = baseNodes.filter(n => keepIds.has(n.id))
    baseEdges = keptEdges
  }

  const filter = activeFilter.value
  if (filter === 'all') {
    return { nodes: baseNodes, edges: baseEdges, emptyKey: '' }
  }
  if (filter === 'waypoint') {
    const wpEdges = baseEdges.filter(e => e.type === 'waypoint')
    if (!wpEdges.length) return { nodes: [] as GraphNodeVO[], edges: [] as GraphEdgeVO[], emptyKey: 'graph.filterEmptyWaypoint' }
    const linkedIds = new Set<string>()
    wpEdges.forEach(e => { linkedIds.add(e.source); linkedIds.add(e.target) })
    return { nodes: baseNodes.filter(n => linkedIds.has(n.id)), edges: wpEdges, emptyKey: '' }
  }
  const matchedIds = new Set(
    baseNodes
      .filter(n => (n.questState || 'unexplored') === filter)
      .map(n => n.id),
  )
  if (!matchedIds.size) {
    const map: Record<string, string> = {
      due: 'graph.filterEmptyDue',
      mastered: 'graph.filterEmptyMastered',
      unexplored: 'graph.filterEmptyUnexplored',
    }
    return { nodes: [] as GraphNodeVO[], edges: [] as GraphEdgeVO[], emptyKey: map[filter] || '' }
  }
  const visibleNodes = baseNodes.filter(
    n => matchedIds.has(n.id) || (n.type === 'knowledge' && baseNodes.some(f => f.group === n.group && matchedIds.has(f.id))),
  )
  const vSet = new Set(visibleNodes.map(n => n.id))
  return {
    nodes: visibleNodes,
    edges: baseEdges.filter(e => vSet.has(e.source) && vSet.has(e.target)),
    emptyKey: '',
  }
})

const filterEmptyMessage = computed(() => (filteredGraph.value.emptyKey ? t(filteredGraph.value.emptyKey) : ''))

interface LinkedTargetItem {
  key: string
  node: GraphNodeVO
  edgeType: string
  label?: string
  dirLabel: string
  locateExcerpt?: string
  locateTitle?: string
}

/** 选中节点的关联传送目标(自定义跳转链优先置顶并携带目标摘录,点击直达原文高亮) */
const linkedTargets = computed<LinkedTargetItem[]>(() => {
  const cur = selected.value
  if (!cur) return []
  const byId = new Map(nodes.value.map(n => [n.id, n]))
  const items: LinkedTargetItem[] = []
  const seen = new Set<string>()
  for (const e of edges.value) {
    if (e.source !== cur.id && e.target !== cur.id) continue
    const outgoing = e.source === cur.id
    const otherId = outgoing ? e.target : e.source
    const other = byId.get(otherId)
    if (!other) continue
    const k = `${e.type}:${outgoing ? 'out' : 'in'}:${other.id}:${e.label || ''}`
    if (seen.has(k)) continue
    seen.add(k)
    const dirLabel = e.type === 'waypoint'
      ? (outgoing ? `→ ${t('graph.dirOut')}` : `← ${t('graph.dirIn')}`)
      : e.type === 'similar'
        ? `≈ ${t('graph.dirSimilar')}`
        : `↳ ${t('graph.dirStructure')}`
    const locateExcerpt = e.type === 'waypoint' ? (outgoing ? e.targetExcerpt : e.sourceExcerpt) : undefined
    const locateTitle = e.type === 'waypoint' ? (outgoing ? e.targetTitle : e.sourceTitle) : undefined
    items.push({ key: k, node: other, edgeType: e.type, label: e.label, dirLabel, locateExcerpt, locateTitle })
  }
  items.sort((a, b) => (a.edgeType === 'waypoint' ? -1 : b.edgeType === 'waypoint' ? 1 : 0))
  return items.slice(0, 8)
})

function setFilter(next: GraphFilter) {
  activeFilter.value = next
  if (alive && hasData.value && !loading.value && chart) {
    renderChart()
  }
}

function setLayout(next: GraphLayout) {
  if (layoutMode.value === next) return
  layoutMode.value = next
  currentZoom.value = 1
  if (alive && hasData.value && !loading.value && chart) {
    renderChart()
  }
}

function highlightNodeOnChart(nodeId: string) {
  const visible = filteredGraph.value.nodes
  const idx = visible.findIndex(n => n.id === nodeId)
  if (idx >= 0 && chart) {
    chart.dispatchAction?.({ type: 'downplay', seriesIndex: 0 })
    chart.dispatchAction?.({ type: 'highlight', seriesIndex: 0, dataIndex: idx })
  }
}

function pickSearchNode(target: GraphNodeVO) {
  nodeSearch.value = ''
  let needRerender = false
  if (scopedGroup.value != null && target.group !== scopedGroup.value) {
    scopedGroup.value = null
    needRerender = true
  }
  if (activeFilter.value !== 'all' && !filteredGraph.value.nodes.some(n => n.id === target.id)) {
    activeFilter.value = 'all'
    needRerender = true
  }
  if (needRerender && chart) renderChart()
  selected.value = target
  highlightNodeOnChart(target.id)
}

function onSearchEnter() {
  const first = searchSuggestions.value[0]
  if (first) pickSearchNode(first)
}

function adjustZoom(factor: number) {
  if (!chart) return
  currentZoom.value = Math.min(3.5, Math.max(0.45, Number((currentZoom.value * factor).toFixed(2))))
  chart.setOption({ series: [{ zoom: currentZoom.value }] })
}

function resetViewport() {
  currentZoom.value = 1
  if (alive && hasData.value && !loading.value && chart) {
    renderChart()
  }
}

function applyFocusProp() {
  if (!props.focusNodeId || !nodes.value.length) return
  const target = nodes.value.find(n => n.id === props.focusNodeId)
  if (!target) return
  if (activeFilter.value !== 'all' && !filteredGraph.value.nodes.some(n => n.id === target.id)) {
    activeFilter.value = 'all'
  }
  selected.value = target
  highlightNodeOnChart(target.id)
}

watch(() => props.focusNodeId, () => {
  applyFocusProp()
})

if (waypointVersion) {
  watch(waypointVersion, () => {
    if (alive && getToken()) void loadGraph()
  })
}

function focusOrOpenTarget(item: LinkedTargetItem) {
  selected.value = item.node
  highlightNodeOnChart(item.node.id)
  if (item.node.type === 'file') {
    const fileId = Number.parseInt(item.node.id.slice(2), 10)
    if (!Number.isNaN(fileId)) {
      previewRef.value?.open({
        id: fileId,
        fileName: item.node.name,
        locate: item.locateExcerpt
          ? { content: item.locateExcerpt, query: item.locateTitle || item.node.name }
          : undefined,
      })
    }
  }
}

/** 邻居数:结构边 + 相似边(点击节点侧栏展示关联度) */
function relatedCount(id: string): number {
  return edges.value.filter((e) => e.source === id || e.target === id).length
}

function statusLabel(status?: string): string {
  if (status === 'SUCCESS') return t('upload.success')
  if (status === 'FAILED') return t('upload.failed')
  return t('upload.processing')
}

function statusTagType(status?: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'SUCCESS') return 'success'
  if (status === 'PROCESSING') return 'warning'
  if (status === 'FAILED') return 'danger'
  return 'info'
}

function goDetail() {
  const node = selected.value
  if (!node) return

  if (node.type === 'knowledge') {
    router.push({ path: '/tree', query: { knowledgeId: String(node.group) } })
    return
  }

  router.push(`/knowledge/${node.group}`)
}

/** B-112: 文件节点侧栏"查看原文"——节点 id 形如 "f-65",解析出数字文件 id */
const previewRef = ref<InstanceType<typeof FilePreview> | null>(null)

function openOriginal() {
  const node = selected.value
  if (!node || node.type !== 'file') return
  const fileId = Number.parseInt(node.id.slice(2), 10)
  if (Number.isNaN(fileId)) {
    ElMessage.error(t('filePreview.loadFailed'))
    return
  }
  previewRef.value?.open({ id: fileId, fileName: node.name })
}

async function loadGraph() {
  if (!alive) return
  cancelLoad()
  if (!getToken()) { clearGraph(); return }
  const operation: GraphLoad = { context: getAuthContext(), controller: new AbortController() }
  activeLoad = operation
  loading.value = true
  loadFailed.value = false
  try {
    const res = await getKnowledgeGraph(operation.controller.signal)
    if (!current(operation)) return

    const vo = res.data
    nodes.value = vo?.nodes ?? []
    edges.value = vo?.edges ?? []
    selected.value = null
    loading.value = false
    await nextTick()
    if (current(operation)) {
      renderChart()
      applyFocusProp()
    }
  } catch (error) {
    if (!current(operation) || isCancel(error)) return

    loadFailed.value = true
    ElMessage.error(t('graph.loadFailed'))
  } finally {
    if (alive && activeLoad === operation) {
      // Login attempts can change the auth generation without a set/clear notification.
      if (!isAuthContextCurrent(operation.context)) clearGraph()
      else { activeLoad = null; loading.value = false }
    }
  }
}

function renderChart() {
  if (!chartRef.value) return
  if (!chart) {
    chart = echarts.init(chartRef.value)
    resizeHandler = () => chart?.resize()
    window.addEventListener('resize', resizeHandler)
    resizeObserver = new ResizeObserver(() => chart?.resize())
    resizeObserver.observe(chartRef.value)
    chart.on('click', (params) => {
      const p = params as unknown as {
        dataType?: string
        data?: { node?: GraphNodeVO; type?: string; target?: string }
      }
      if (p.data?.node) {
        selected.value = p.data.node
        return
      }
      // 点击金色自定义传送链边 → 直接聚焦到目标文件节点
      if (p.dataType === 'edge' && p.data?.type === 'waypoint' && p.data.target) {
        const dest = nodes.value.find(n => n.id === p.data?.target)
        if (dest) {
          selected.value = dest
          highlightNodeOnChart(dest.id)
        }
      }
    })
    chart.on('dblclick', (params) => {
      const node = (params as unknown as { data?: { node?: GraphNodeVO } }).data?.node
      if (!node) return
      selected.value = node
      if (node.type === 'file') {
        openOriginal()
      } else {
        router.push(`/knowledge/${node.group}`)
      }
    })
  }

  const palette = THEME_GRAPH_COLORS[theme.value] ?? THEME_GRAPH_COLORS.paper

  // 条目 → category 索引(配色/图例)
  const categories = knowledgeNodes.value.map((k, i) => ({
    name: k.name,
    itemStyle: { color: PALETTE[i % PALETTE.length] },
  }))
  const catIndex = new Map<number, number>()
  knowledgeNodes.value.forEach((k, i) => catIndex.set(k.group, i))

  const visibleNodes = filteredGraph.value.nodes
  const visibleEdges = filteredGraph.value.edges

  const chartNodes = visibleNodes.map((n) => {
    const qState = n.questState || 'unexplored'
    const borderColor = QUEST_BORDER_COLORS[qState] || QUEST_BORDER_COLORS.unexplored
    const hasWaypoints = (n.waypointCount || 0) > 0
    return {
      ...n,
      node: n,
      category: catIndex.get(n.group) ?? 0,
      symbol: n.type === 'knowledge' ? 'roundRect' : (hasWaypoints ? 'diamond' : 'circle'),
      symbolSize: n.type === 'knowledge' ? [38, 26] : (hasWaypoints ? 20 : 14),
      itemStyle: {
        borderColor,
        borderWidth: qState === 'mastered' || qState === 'due' ? 2.5 : (n.type === 'knowledge' ? 1.5 : 1),
        borderType: qState === 'unexplored' && n.type === 'file' ? ('dashed' as const) : ('solid' as const),
      },
      label: {
        show: visibleNodes.length <= 24 || n.type === 'knowledge' || hasWaypoints,
        position: 'bottom' as const,
        distance: 6,
        fontSize: n.type === 'knowledge' ? 12 : 11,
        color: palette.label,
        formatter: (p: { name: string }) =>
          p.name.length > 14 ? p.name.slice(0, 14) + '…' : p.name,
      },
    }
  })

  const chartEdges = visibleEdges.map((e) => ({
    ...e,
    symbol: e.type === 'waypoint' ? ['none', 'arrow'] : ['none', 'none'],
    symbolSize: e.type === 'waypoint' ? [4, 9] : 0,
    lineStyle:
      e.type === 'structure'
        ? { color: palette.structure, width: 1.4, type: 'solid' as const, curveness: 0 }
        : e.type === 'waypoint'
          ? { color: palette.waypoint, width: 2.3, type: 'solid' as const, opacity: 0.9, curveness: 0.24 }
          : {
              color: palette.similar,
              width: 0.8 + e.weight * 2.0,
              type: 'dashed' as const,
              opacity: 0.32 + e.weight * 0.45,
              curveness: 0.16,
            },
  }))

  chart.setOption({
    animation: false,
    aria: { enabled: true },
    tooltip: {
      formatter: (p: { dataType?: string; data?: { node?: GraphNodeVO; label?: string; type?: string } }) => {
        if (p.dataType === 'edge' && p.data?.label) {
          return `${echarts.format.encodeHTML(p.data.label)}<br/><span style="opacity:.75;font-size:11px">${echarts.format.encodeHTML(t('graph.edgeClickHint'))}</span>`
        }
        const n = p.data?.node
        if (!n) return ''
        const lines = [echarts.format.encodeHTML(n.name)]
        const parts: string[] = []
        if (n.questState) parts.push(questStateLabel(n.questState))
        if (n.recordCount) parts.push(t('graph.recordMeta', { a: n.answeredCount || 0, r: n.recordCount }))
        if (n.waypointCount) parts.push(`${t('graph.waypointCount')}: ${n.waypointCount}`)
        if (parts.length) lines.push(`<span style="opacity:.85;font-size:12px">${echarts.format.encodeHTML(parts.join(' · '))}</span>`)
        if (n.type === 'file') lines.push(`<span style="opacity:.65;font-size:11px">${echarts.format.encodeHTML(t('graph.dblClickHint'))}</span>`)
        return lines.join('<br/>')
      },
    },
    legend: categories.length
      ? [{ data: categories.map((c) => c.name), type: 'scroll', bottom: 8, icon: 'circle', textStyle: { color: palette.label } }]
      : [],
    series: [
      {
        type: 'graph',
        layout: layoutMode.value,
        circular: { rotateLabel: false },
        roam: true,
        zoom: currentZoom.value,
        draggable: true,
        data: chartNodes,
        links: chartEdges,
        categories,
        force: {
          repulsion: 520,
          edgeLength: [105, 190],
          gravity: 0.08,
          layoutAnimation: true,
        },
        emphasis: {
          // Obsidian 式邻居高亮:点击后聚焦相邻节点,其余淡出
          focus: 'adjacency',
          lineStyle: { width: 3 },
        },
        scaleLimit: { min: 0.4, max: 4 },
      },
    ],
  }, true)
}

onMounted(loadGraph)
onBeforeUnmount(() => {
  alive = false
  cancelLoad()
  unsubscribeAuth()
  disposeChart()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.graph-page {
  width: 100%;
  max-width: 1200px;
  margin: 0 auto;
}

.graph-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: $space-4;
  padding-bottom: $space-4;
  border-bottom: 1px solid var(--app-border-light);
  margin-bottom: $space-4;

  .graph-heading {
    min-width: 0;
  }

  .graph-title {
    margin: 0;
    font-family: $font-family-serif;
    font-size: 22px;
    font-weight: 600;
    letter-spacing: -0.01em;
    line-height: 1.35;
  }

  .graph-sub {
    display: block;
    margin-top: $space-1;
    color: $color-text-secondary;
    font-size: $font-size-xs;
    line-height: 1.5;
  }

  .graph-header-actions {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: $space-2;
    flex-shrink: 0;
  }

  .next-quest-pill {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 5px 11px;
    border: 1px solid rgba(52, 113, 75, 0.35);
    border-radius: 4px;
    background: rgba(52, 113, 75, 0.08);
    color: $color-success;
    font-size: 12px;
    font-weight: 500;
    cursor: pointer;

    .nq-dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: currentColor;
    }

    &.kind-due {
      border-color: rgba(161, 57, 48, 0.4);
      background: rgba(161, 57, 48, 0.08);
      color: $color-danger;
    }

    &.kind-continue {
      border-color: rgba(135, 91, 26, 0.4);
      background: rgba(135, 91, 26, 0.08);
      color: $color-accent;
    }

    &:hover {
      filter: brightness(0.95);
    }
  }

  .refresh-btn {
    flex-shrink: 0;
  }
}

.graph-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr);

  &.has-selection {
    grid-template-columns: minmax(0, 1fr) minmax(260px, 300px);
  }
  gap: $space-4;
  align-items: stretch;
}

.graph-card {
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--app-border-light);
  border-radius: 5px;
  box-shadow: none;

  :deep(.el-card__body) {
    padding: 0;
  }
}

.graph-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: $space-2;
  min-height: 44px;
  padding: $space-2 $space-3;
  border-bottom: 1px solid var(--app-border-light);
  background: $color-bg-card;
}

.quest-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.quest-filter-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 12px;
  cursor: pointer;

  .pill-count {
    font-size: 11px;
    font-variant-numeric: tabular-nums;
    opacity: 0.72;
  }

  &.active {
    border-color: $color-primary;
    background: $color-primary;
    color: $color-on-primary;
    font-weight: 500;
  }
}

.toolbar-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: $space-2;
}

.graph-search-wrap {
  position: relative;
}

.graph-search-input {
  width: 170px;
  height: 28px;
  padding: 0 10px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: $color-bg;
  color: $color-text;
  font-size: 12px;
  outline: none;

  &:focus {
    border-color: $color-primary;
    background: $color-bg-card;
  }
}

.graph-search-menu {
  position: absolute;
  top: calc(100% + 4px);
  right: 0;
  z-index: 20;
  min-width: 220px;
  padding: 4px;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
  box-shadow: $shadow-pop;
}

.graph-search-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  padding: 6px 8px;
  border: 0;
  border-radius: 3px;
  background: transparent;
  color: $color-text;
  font-size: 12px;
  text-align: left;
  cursor: pointer;

  &:hover {
    background: $color-primary-light;
  }
}

.gsi-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.gsi-kind {
  flex-shrink: 0;
  font-size: 11px;
  color: $color-text-muted;
}

.layout-switch {
  display: inline-flex;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  overflow: hidden;
}

.layout-btn {
  padding: 3px 9px;
  border: 0;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 12px;
  cursor: pointer;

  &.active {
    background: $color-primary-light;
    color: $color-primary;
    font-weight: 600;
  }
}

.chart-stage {
  position: relative;
}

.filter-empty-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: $space-3;
  background: rgba(252, 251, 247, 0.88);
  padding: $space-6;
  text-align: center;
}

.filter-empty-text {
  margin: 0;
  max-width: 380px;
  font-size: $font-size-sm;
  color: $color-text-secondary;
  line-height: 1.6;
}

.canvas-hud {
  position: absolute;
  left: 12px;
  right: 12px;
  top: 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-2;
  pointer-events: none;
}

.hud-left {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.hud-summary {
  padding: 3px 9px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: rgba(252, 251, 247, 0.9);
  font-size: 11px;
  color: $color-text-secondary;
  font-variant-numeric: tabular-nums;
  pointer-events: auto;
}

.hud-scope-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 9px;
  border: 1px solid $color-primary;
  border-radius: 4px;
  background: $color-primary-light;
  color: $color-primary;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  pointer-events: auto;
}

.zoom-controls {
  display: inline-flex;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: rgba(252, 251, 247, 0.92);
  overflow: hidden;
  pointer-events: auto;
}

.zoom-btn {
  min-width: 28px;
  height: 26px;
  padding: 0 7px;
  border: 0;
  border-left: 1px solid var(--app-border-light);
  background: transparent;
  color: $color-text-secondary;
  font-size: 13px;
  cursor: pointer;

  &:first-child { border-left: 0; }
  &:hover { background: $color-muted; color: $color-text; }
  &.reset { font-size: 11px; }
}

.chart-container {
  width: 100%;
  min-width: 0;
  height: clamp(420px, 64vh, 640px);
  background-color: $color-bg-card;
  background-image: radial-gradient(var(--app-border-light) 1px, transparent 1px);
  background-size: 20px 20px;
}

.graph-loading,
.graph-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  height: clamp(400px, 62vh, 620px);
  gap: $space-2;
  color: $color-text-secondary;
}

.side-card {
  width: auto;
  min-width: 0;
  height: fit-content;
  flex-shrink: 0;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-md;
  box-shadow: $shadow-card;

  .side-header {
    display: flex;
    align-items: center;
    gap: $space-2;
    min-width: 0;

    .side-icon {
      color: $color-primary;
    }

    .side-title {
      flex: 1;
      font-weight: 600;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .side-close {
      flex-shrink: 0;
      width: 24px;
      height: 24px;
      border: 0;
      border-radius: 4px;
      background: transparent;
      color: $color-text-muted;
      font-size: 16px;
      line-height: 1;
      cursor: pointer;

      &:hover {
        background: $color-muted;
        color: $color-text;
      }
    }
  }

  .side-body {
    display: flex;
    flex-direction: column;
    gap: $space-3;
  }

  .side-row {
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: $space-2;

    .side-label {
      color: $color-text-secondary;
      font-size: $font-size-sm;
      flex-shrink: 0;
    }

    .side-value {
      font-size: $font-size-sm;
      text-align: right;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }

  .side-num {
    font-variant-numeric: tabular-nums;
    font-weight: 600;
  }

  .quest-state-badge {
    padding: 2px 8px;
    border-radius: 3px;
    font-size: 12px;
    font-weight: 600;
    background: $color-muted;
    color: $color-text-secondary;

    &.state-mastered { background: rgba(52, 113, 75, 0.14); color: $color-success; }
    &.state-due { background: rgba(161, 57, 48, 0.12); color: $color-danger; }
    &.state-in_progress { background: rgba(135, 91, 26, 0.12); color: $color-accent; }
  }

  .side-quests {
    padding-top: $space-2;
    border-top: 1px solid var(--app-border-light);
  }

  .side-quests-title {
    font-size: 11px;
    font-weight: 600;
    color: $color-text-muted;
    margin-bottom: 6px;
  }

  .side-quests-list {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  .side-quest-btn {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 6px;
    width: 100%;
    padding: 6px 8px;
    border: 1px solid var(--app-border-light);
    border-radius: 4px;
    background: $color-bg;
    color: $color-text;
    font-size: 12px;
    text-align: left;
    cursor: pointer;

    &:hover { border-color: $color-primary; }

    &.is-waypoint {
      border-color: rgba(135, 91, 26, 0.45);
      background: rgba(135, 91, 26, 0.07);
    }
  }

  .sq-name {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    min-width: 0;
  }

  .sq-kind {
    flex-shrink: 0;
    font-size: 11px;
    color: $color-text-muted;
  }

  .side-actions {
    display: flex;
    flex-wrap: wrap;
    gap: $space-2;

    :deep(.el-button) {
      margin-left: 0;
    }
  }
}

.graph-legend {
  display: flex;
  gap: $space-4;
  margin-top: $space-3;
  padding: 0 $space-2;
  flex-wrap: wrap;

  .legend-item {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    color: $color-text-secondary;
    font-size: $font-size-xs;
  }

  .legend-shape {
    width: 13px;
    height: 9px;
    border-radius: 2px;
    background: $color-primary;
  }

  .legend-dot {
    width: 10px;
    height: 10px;
    border-radius: 50%;
  }

  .dot-mastered { background: $color-success; }
  .dot-due { background: $color-danger; }
  .dot-unexplored { background: transparent; border: 1.5px dashed $color-text-muted; }

  .legend-line {
    display: inline-block;
    width: 22px;
    height: 0;
  }

  .line-structure {
    border-top: 2px solid var(--app-primary-light-5, #8191a7);
  }

  .line-similar {
    border-top: 2px dashed $color-primary;
  }

  .line-waypoint {
    border-top: 2.5px solid $color-accent;
  }
}

@media (max-width: $bp-md) {
  .graph-header {
    flex-direction: column;
    gap: $space-3;

    .refresh-btn {
      align-self: flex-start;
    }
  }

  .graph-body,
  .graph-body.has-selection {
    grid-template-columns: minmax(0, 1fr);
  }

  .chart-container {
    height: clamp(320px, 58vh, 480px);
  }

  .graph-loading,
  .graph-empty {
    height: clamp(320px, 58vh, 480px);
  }

  .side-card {
    width: 100%;
  }
}

@media (max-width: $bp-sm) {
  .graph-toolbar {
    align-items: flex-start;

    .graph-hint {
      white-space: normal;
    }
  }

  .chart-container {
    height: 340px;
  }

  .graph-loading,
  .graph-empty {
    height: 340px;
  }
}
</style>
