<template>
  <el-dialog
    :model-value="jumpTrail.portalOpen"
    :show-close="false"
    width="min(620px, 92vw)"
    class="quick-portal-dialog"
    append-to-body
    @update:model-value="(val: boolean) => val ? jumpTrail.openPortal() : jumpTrail.closePortal()"
    @opened="onOpened"
  >
    <div class="portal-shell" @keydown="onKeydown">
      <div class="portal-search">
        <el-icon class="portal-search-icon"><Search /></el-icon>
        <input
          ref="inputRef"
          v-model="query"
          type="text"
          class="portal-input"
          :placeholder="t('portal.placeholder')"
        />
        <kbd class="portal-kbd">ESC</kbd>
      </div>

      <div class="portal-body">
        <div v-if="loading" class="portal-empty">{{ t('portal.loading') }}</div>

        <template v-else>
          <!-- 自定义跳转点 -->
          <section v-if="matchedWaypoints.length" class="portal-section">
            <div class="portal-section-title">{{ t('portal.waypointsGroup') }}</div>
            <button
              v-for="wp in matchedWaypoints"
              :key="`wp-${wp.id}`"
              type="button"
              class="portal-item"
              :class="{ active: activeKey === `wp-${wp.id}` }"
              @mouseenter="activeKey = `wp-${wp.id}`"
              @click="teleportWaypoint(wp)"
            >
              <span class="portal-tag" :class="`tag-${wp.tag}`">{{ tagLabel(wp.tag) }}</span>
              <span class="portal-item-main">
                <span class="portal-item-title">
                  <template v-for="(seg, si) in highlightText(wp.title)" :key="si">
                    <mark v-if="seg.hit" class="portal-hit">{{ seg.text }}</mark>
                    <span v-else>{{ seg.text }}</span>
                  </template>
                </span>
                <span class="portal-item-sub">
                  {{ wp.fileName || `#${wp.fileId}` }}
                  <template v-if="wp.targetTitle">
                    <span class="portal-chain-sep">/</span>
                    {{ t('portal.nextStop', { name: wp.targetTitle }) }}
                  </template>
                </span>
              </span>
            </button>
          </section>

          <!-- 最近跳转足迹 -->
          <section v-if="!query.trim() && jumpTrail.trail.length" class="portal-section">
            <div class="portal-section-title">{{ t('portal.recentTrail') }}</div>
            <button
              v-for="(stop, idx) in recentTrail"
              :key="stop.id"
              type="button"
              class="portal-item"
              :class="{ active: activeKey === `trail-${idx}` }"
              @mouseenter="activeKey = `trail-${idx}`"
              @click="teleportTrail(idx)"
            >
              <span class="portal-tag tag-trail">{{ t('portal.trailBadge') }}</span>
              <span class="portal-item-main">
                <span class="portal-item-title">{{ stop.label }}</span>
                <span class="portal-item-sub">{{ stop.fileName || `#${stop.fileId}` }}</span>
              </span>
            </button>
          </section>

          <!-- 书目直达 -->
          <section v-if="matchedBooks.length" class="portal-section">
            <div class="portal-section-title">{{ t('portal.booksGroup') }}</div>
            <div
              v-for="book in matchedBooks"
              :key="`book-${book.id}`"
              class="portal-item-row"
              :class="{ active: activeKey === `book-${book.id}` }"
              @mouseenter="activeKey = `book-${book.id}`"
            >
              <button
                type="button"
                class="portal-item"
                @click="goRoute(`/knowledge/${book.id}`)"
              >
                <span class="portal-tag tag-book">{{ book.category || t('knowledge.uncategorized') }}</span>
                <span class="portal-item-main">
                  <span class="portal-item-title">
                    <template v-for="(seg, si) in highlightText(book.title)" :key="si">
                      <mark v-if="seg.hit" class="portal-hit">{{ seg.text }}</mark>
                      <span v-else>{{ seg.text }}</span>
                    </template>
                  </span>
                </span>
              </button>
              <button
                type="button"
                class="portal-map-btn"
                @click="goRoute(`/graph?focus=k-${book.id}`)"
              >
                {{ t('portal.mapLocate') }}
              </button>
              <button
                type="button"
                class="portal-ask-btn"
                @click="goRoute(`/chat?knowledgeId=${book.id}`)"
              >
                {{ t('portal.askBook') }}
              </button>
            </div>
          </section>

          <!-- 工作台快捷入口 -->
          <section v-if="matchedShortcuts.length" class="portal-section">
            <div class="portal-section-title">{{ t('portal.viewsGroup') }}</div>
            <button
              v-for="sc in matchedShortcuts"
              :key="sc.path"
              type="button"
              class="portal-item"
              :class="{ active: activeKey === `sc-${sc.path}` }"
              @mouseenter="activeKey = `sc-${sc.path}`"
              @click="goRoute(sc.path)"
            >
              <span class="portal-item-main">
                <span class="portal-item-title">{{ sc.label }}</span>
              </span>
            </button>
          </section>

          <div
            v-if="!matchedWaypoints.length && (!!query.trim() || !recentTrail.length) && !matchedBooks.length && !matchedShortcuts.length"
            class="portal-empty"
          >
            {{ t('portal.noMatches') }}
          </div>
        </template>
      </div>

      <div class="portal-footer" aria-hidden="true">
        <span><kbd>↑</kbd><kbd>↓</kbd> 选择</span>
        <span><kbd>Enter</kbd> 传送</span>
        <span><kbd>ESC</kbd> 关闭</span>
      </div>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Search } from '@element-plus/icons-vue'
import { listWaypoints } from '@/api/modules/waypoint'
import { getKnowledgePage } from '@/api/modules/knowledge'
import { useJumpTrailStore } from '@/stores/jumpTrail'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { splitByQuery } from '@/utils/highlight'
import type { KnowledgeVO, WaypointVO } from '@/types/api'

const router = useRouter()
const { t } = useI18n()
const jumpTrail = useJumpTrailStore()

const inputRef = ref<HTMLInputElement | null>(null)
const query = ref('')
const loading = ref(false)
const waypoints = ref<WaypointVO[]>([])
const books = ref<KnowledgeVO[]>([])
const activeKey = ref('')

interface PortalLoad {
  controller: AbortController
  context: ReturnType<typeof getAuthContext>
}

let alive = true
let activeLoad: PortalLoad | null = null

const shortcuts = computed(() => [
  { path: '/knowledge', label: t('nav.knowledge') },
  { path: '/graph', label: t('nav.graph') },
  { path: '/waypoints', label: t('nav.waypoints') },
  { path: '/tree', label: t('nav.tree') },
  { path: '/review', label: t('nav.review') },
  { path: '/memory', label: t('nav.memory') },
  { path: '/chat', label: t('nav.chat') },
])

const recentTrail = computed(() => jumpTrail.trail.slice().reverse().slice(0, 5))

const matchedWaypoints = computed(() => {
  const q = query.value.trim().toLowerCase()
  const list = q
    ? waypoints.value.filter(w =>
      w.title.toLowerCase().includes(q)
      || w.excerpt.toLowerCase().includes(q)
      || (w.fileName || '').toLowerCase().includes(q)
      || (w.note || '').toLowerCase().includes(q)
      || (w.targetTitle || '').toLowerCase().includes(q))
    : waypoints.value
  return list.slice(0, 8)
})

const matchedBooks = computed(() => {
  const q = query.value.trim().toLowerCase()
  const list = q
    ? books.value.filter(b =>
      b.title.toLowerCase().includes(q) || (b.category || '').toLowerCase().includes(q))
    : books.value
  return list.slice(0, 5)
})

const matchedShortcuts = computed(() => {
  const q = query.value.trim().toLowerCase()
  if (!q) return shortcuts.value
  return shortcuts.value.filter(s => s.label.toLowerCase().includes(q) || s.path.includes(q))
})

type PortalAction = { key: string; run: () => void }
const flatActions = computed<PortalAction[]>(() => {
  const items: PortalAction[] = []
  matchedWaypoints.value.forEach(wp => items.push({ key: `wp-${wp.id}`, run: () => teleportWaypoint(wp) }))
  if (!query.value.trim()) {
    recentTrail.value.forEach((_, idx) => items.push({ key: `trail-${idx}`, run: () => teleportTrail(idx) }))
  }
  matchedBooks.value.forEach(b => items.push({ key: `book-${b.id}`, run: () => goRoute(`/knowledge/${b.id}`) }))
  matchedShortcuts.value.forEach(sc => items.push({ key: `sc-${sc.path}`, run: () => goRoute(sc.path) }))
  return items
})

watch(flatActions, (list) => {
  if (!list.some(item => item.key === activeKey.value)) {
    activeKey.value = list[0]?.key || ''
  }
})

function tagLabel(tag: string) {
  const key = `waypoint.tags.${tag}`
  const localized = t(key)
  return localized === key ? tag : localized
}

function highlightText(text: string) {
  const q = query.value.trim()
  return q ? splitByQuery(text, q) : [{ text, hit: false }]
}

function resetPortalState() {
  const old = activeLoad
  activeLoad = null
  old?.controller.abort()
  waypoints.value = []
  books.value = []
  query.value = ''
  activeKey.value = ''
  loading.value = false
}

function isLoadCurrent(load: PortalLoad) {
  return alive && jumpTrail.portalOpen && activeLoad === load
    && !load.controller.signal.aborted && isAuthContextCurrent(load.context)
}

async function loadData() {
  const old = activeLoad
  activeLoad = null
  old?.controller.abort()

  const ctx = getAuthContext()
  if (!alive || !jumpTrail.portalOpen || !ctx.token) {
    waypoints.value = []
    books.value = []
    loading.value = false
    return
  }

  const ctrl = new AbortController()
  const load: PortalLoad = { controller: ctrl, context: ctx }
  activeLoad = load
  loading.value = true
  try {
    const [wpRes, kbRes] = await Promise.allSettled([
      listWaypoints(undefined, ctrl.signal),
      getKnowledgePage({ page: 1, size: 30 }, ctrl.signal),
    ])
    if (!isLoadCurrent(load)) return
    waypoints.value = wpRes.status === 'fulfilled' ? (wpRes.value.data || []) : []
    books.value = kbRes.status === 'fulfilled' ? (kbRes.value.data?.list || []) : []
  } finally {
    if (activeLoad === load) {
      activeLoad = null
      if (!isAuthContextCurrent(load.context)) {
        waypoints.value = []
        books.value = []
        query.value = ''
        activeKey.value = ''
      }
      loading.value = false
    }
  }
}

watch(
  () => jumpTrail.portalOpen,
  (open) => {
    if (!open) resetPortalState()
  },
  { flush: 'sync' },
)

const unsubAuth = onAuthChange(() => {
  if (!alive) return
  resetPortalState()
})

onBeforeUnmount(() => {
  alive = false
  unsubAuth()
  resetPortalState()
})

function onOpened() {
  if (!alive || !jumpTrail.portalOpen) return
  query.value = ''
  void loadData()
  void nextTick(() => inputRef.value?.focus())
}

function teleportWaypoint(wp: WaypointVO) {
  jumpTrail.closePortal()
  jumpTrail.teleportToFile({
    fileId: wp.fileId,
    fileName: wp.fileName,
    label: wp.title,
    excerpt: wp.excerpt,
    query: wp.title,
    waypointId: wp.id,
  })
}

function teleportTrail(reversedIdx: number) {
  const realIdx = jumpTrail.trail.length - 1 - reversedIdx
  jumpTrail.closePortal()
  jumpTrail.jumpToIndex(realIdx)
}

function goRoute(path: string) {
  jumpTrail.closePortal()
  void router.push(path)
}

function onKeydown(e: KeyboardEvent) {
  const list = flatActions.value
  if (!list.length) return
  if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
    e.preventDefault()
    const idx = list.findIndex(item => item.key === activeKey.value)
    const next = e.key === 'ArrowDown'
      ? (idx + 1) % list.length
      : (idx - 1 + list.length) % list.length
    activeKey.value = list[next].key
  } else if (e.key === 'Enter') {
    e.preventDefault()
    const target = list.find(item => item.key === activeKey.value) || list[0]
    target?.run()
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.portal-shell {
  margin: -16px -16px -12px;
}

.portal-search {
  display: flex;
  align-items: center;
  gap: $space-2;
  padding: $space-3 $space-4;
  border-bottom: 1px solid var(--app-border-light);
}

.portal-search-icon {
  color: $color-text-muted;
  font-size: 16px;
}

.portal-input {
  flex: 1;
  border: 0;
  outline: none;
  background: transparent;
  color: $color-text;
  font-size: 15px;
  font-family: inherit;
}

.portal-kbd {
  padding: 2px 6px;
  border: 1px solid $color-border;
  border-radius: 4px;
  font-family: $font-family-mono;
  font-size: 11px;
  color: $color-text-muted;
  background: $color-muted;
}

.portal-body {
  max-height: min(52vh, 390px);
  overflow-y: auto;
  padding: $space-2;
}

.portal-footer {
  display: flex;
  align-items: center;
  gap: $space-4;
  padding: $space-2 $space-4;
  border-top: 1px solid var(--app-border-light);
  background: $color-muted;
  font-size: 11px;
  color: $color-text-muted;

  kbd {
    display: inline-block;
    padding: 1px 5px;
    margin-right: 4px;
    border: 1px solid $color-border;
    border-radius: 3px;
    background: $color-bg-card;
    font-family: $font-family-mono;
    font-size: 10px;
    color: $color-text-secondary;
  }
}

.portal-section {
  margin-bottom: $space-2;
}

.portal-section-title {
  padding: $space-1 $space-2;
  font-size: 11px;
  font-weight: 600;
  color: $color-text-muted;
}

.portal-item {
  display: flex;
  align-items: center;
  gap: $space-2;
  width: 100%;
  padding: 8px $space-3;
  border: 0;
  border-radius: $radius-sm;
  background: transparent;
  color: $color-text;
  text-align: left;
  cursor: pointer;

  &.active {
    background: $color-primary-light;
  }
}

.portal-item-row {
  display: flex;
  align-items: center;
  gap: 6px;
  border-radius: $radius-sm;

  &.active {
    background: $color-primary-light;
  }

  .portal-item {
    flex: 1;
    min-width: 0;
  }
}

.portal-map-btn,
.portal-ask-btn {
  flex-shrink: 0;
  padding: 2px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: 3px;
  background: $color-bg-card;
  color: $color-text-secondary;
  font-size: 11px;
  cursor: pointer;

  &:hover {
    border-color: $color-primary;
    color: $color-primary;
  }
}

.portal-ask-btn {
  margin-right: 8px;
}

.portal-hit {
  background: rgba(135, 91, 26, 0.2);
  color: inherit;
  border-radius: 2px;
  padding: 0 1px;
}

.portal-tag {
  flex-shrink: 0;
  padding: 2px 7px;
  border-radius: 3px;
  font-size: 11px;
  font-weight: 500;
  background: $color-muted;
  color: $color-text-secondary;

  &.tag-concept { background: $color-primary-light; color: $color-primary; }
  &.tag-pitfall { background: rgba(161, 57, 48, 0.1); color: $color-danger; }
  &.tag-prerequisite { background: rgba(135, 91, 26, 0.12); color: $color-accent; }
  &.tag-exam { background: rgba(52, 113, 75, 0.12); color: $color-success; }
}

.portal-item-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.portal-item-title {
  font-size: $font-size-sm;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.portal-item-sub {
  font-size: $font-size-xs;
  color: $color-text-muted;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.portal-chain-sep {
  margin: 0 5px;
  color: $color-accent;
}

.portal-empty {
  padding: $space-8 0;
  text-align: center;
  color: $color-text-muted;
  font-size: $font-size-sm;
}
</style>
