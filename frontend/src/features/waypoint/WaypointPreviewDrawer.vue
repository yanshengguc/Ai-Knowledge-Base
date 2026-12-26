<template>
  <FilePreview ref="previewRef" direct>
    <template #header-actions>
      <el-button
        v-if="jumpTrail.canGoBack && jumpTrail.previousStop"
        size="small"
        text
        type="primary"
        :icon="ArrowLeft"
        class="wp-back-btn"
        @click="jumpTrail.goBack()"
      >
        {{ t('waypoint.backToPrev', { name: shortLabel(jumpTrail.previousStop.label) }) }}
      </el-button>
      <el-button
        v-if="jumpTrail.canGoForward && jumpTrail.nextStop"
        size="small"
        text
        type="primary"
        class="wp-back-btn"
        @click="jumpTrail.goForward()"
      >
        {{ t('waypoint.forwardToNext', { name: shortLabel(jumpTrail.nextStop.label) }) }}
      </el-button>
      <button
        type="button"
        class="wp-rail-toggle"
        :class="{ active: railOpen }"
        :aria-pressed="railOpen"
        @click="toggleRail"
      >
        <el-icon aria-hidden="true"><Flag /></el-icon>
        <span>{{ t('waypoint.railToggle') }}</span>
        <span class="wp-rail-toggle-badge">{{ fileWaypoints.length }}</span>
      </button>
    </template>

    <template #side-rail="{ fileId, fileName, jumpTo }">
      <aside v-show="railOpen" class="wp-rail" :aria-label="t('waypoint.railTitle')">
        <div class="wp-rail-head">
          <div class="wp-rail-head-left">
            <span class="wp-rail-title">{{ t('waypoint.railTitle') }}</span>
            <span class="wp-rail-count">{{ fileWaypoints.length }}</span>
          </div>
          <button
            type="button"
            class="wp-rail-add"
            @click="openManualCreate"
          >
            + {{ t('waypoint.railNew') }}
          </button>
        </div>

        <p v-if="!fileWaypoints.length" class="wp-rail-empty">
          {{ t('waypoint.railEmpty') }}
        </p>

        <ul v-else class="wp-rail-list">
          <li
            v-for="wp in fileWaypoints"
            :key="wp.id"
            class="wp-rail-item"
            :class="[`tag-${wp.tag}`, { active: activeWaypointId === wp.id }]"
          >
            <button
              type="button"
              class="wp-rail-jump"
              @click="onJumpInFile(wp, jumpTo)"
            >
              <span class="wp-rail-name">{{ wp.title }}</span>
              <span v-if="wp.note" class="wp-rail-note">{{ wp.note }}</span>
            </button>

            <div class="wp-rail-actions">
              <button
                v-if="wp.targetWaypointId && wp.targetFileId"
                type="button"
                class="wp-rail-link"
                :title="t('waypoint.teleportNext', { name: wp.targetTitle || '' })"
                @click="onTeleportNext(wp, fileName)"
              >
                {{ t('waypoint.linkedNext') }}: {{ shortLabel(wp.targetTitle || `#${wp.targetWaypointId}`) }}
              </button>
              <button
                type="button"
                class="wp-rail-mini-btn"
                @click="openEdit(wp)"
              >
                {{ t('waypoint.editShort') }}
              </button>
              <button
                type="button"
                class="wp-rail-mini-btn danger"
                @click="onRemove(wp, fileId)"
              >
                {{ t('common.delete') }}
              </button>
            </div>
          </li>
        </ul>
      </aside>
    </template>
  </FilePreview>

  <!-- 原文抽屉内划词浮标：钉为跳转点 + 跨库定位 -->
  <Teleport to="body">
    <div
      v-if="selVisible && currentFileId"
      class="preview-selection-bar"
      :style="selectionBarStyle"
      @mousedown.prevent
    >
      <button type="button" class="preview-sel-btn primary" @click="onPinSelection">
        <el-icon aria-hidden="true"><Flag /></el-icon>
        <span>{{ t('waypoint.pinSelected') }}</span>
      </button>
      <button type="button" class="preview-sel-btn" @click="onLocateSelection">
        <el-icon aria-hidden="true"><Aim /></el-icon>
        <span>{{ t('locate.entry') }}</span>
      </button>
    </div>
  </Teleport>

  <WaypointPinDialog
    v-model:visible="pinDialogVisible"
    :file-id="currentFileId"
    :excerpt="pinExcerpt"
    :edit-target="editingWaypoint"
    @saved="onWaypointSaved"
  />
  <KnowledgeLocatePanel ref="locatePanelRef" />
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Aim, ArrowLeft, Flag } from '@element-plus/icons-vue'
import FilePreview, { type FilePreviewLocate, type FilePreviewOpenOptions } from '@/views/knowledge/components/FilePreview.vue'
import WaypointPinDialog from './WaypointPinDialog.vue'
import KnowledgeLocatePanel from '@/features/locate/KnowledgeLocatePanel.vue'
import { deleteWaypoint, listWaypoints } from '@/api/modules/waypoint'
import { useJumpTrailStore } from '@/stores/jumpTrail'
import { useTextSelection } from '@/composables/useTextSelection'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { WaypointVO } from '@/types/api'

const { t } = useI18n()
const jumpTrail = useJumpTrailStore()

const previewRef = ref<InstanceType<typeof FilePreview> | null>(null)
const locatePanelRef = ref<InstanceType<typeof KnowledgeLocatePanel> | null>(null)
const currentFileId = ref<number | null>(null)
const fileWaypoints = ref<WaypointVO[]>([])
const activeWaypointId = ref<number | null>(null)
const pinDialogVisible = ref(false)
const pinExcerpt = ref('')
const editingWaypoint = ref<WaypointVO | null>(null)
const railOpen = ref(true)
let railManualOverride = false

function toggleRail() {
  railManualOverride = true
  railOpen.value = !railOpen.value
}

let wpController: AbortController | null = null
let alive = true
const openConfirms = new Set<symbol>()
const deleting = new Map<number, symbol>()

function closeOwnedConfirm() {
  if (!openConfirms.size) return
  openConfirms.clear()
  if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
}

const {
  visible: selVisible,
  x: selX,
  top: selTop,
  bottom: selBottom,
  text: selText,
  clearSelection,
} = useTextSelection({
  isWithin: (node) => {
    const el = node.nodeType === Node.ELEMENT_NODE ? (node as Element) : node.parentElement
    return !!el?.closest('.markdown-preview')
  },
})

const selectionBarStyle = computed(() => {
  const showBelow = selTop.value < 60
  const left = Math.min(Math.max(selX.value, 120), Math.max(120, window.innerWidth - 120))
  return {
    left: `${left}px`,
    top: `${showBelow ? selBottom.value + 8 : selTop.value - 8}px`,
    transform: showBelow ? 'translate(-50%, 0)' : 'translate(-50%, -100%)',
  }
})

function shortLabel(s: string) {
  return s.length > 14 ? `${s.slice(0, 14)}…` : s
}

async function fetchFileWaypoints(fileId: number | null) {
  wpController?.abort()
  wpController = null
  const ctx = getAuthContext()
  if (!alive || !fileId || !ctx.token || currentFileId.value !== fileId) {
    fileWaypoints.value = []
    return
  }
  const ctrl = new AbortController()
  wpController = ctrl
  try {
    const res = await listWaypoints({ fileId }, ctrl.signal)
    if (!alive || wpController !== ctrl || ctrl.signal.aborted
      || !isAuthContextCurrent(ctx) || currentFileId.value !== fileId) {
      return
    }
    fileWaypoints.value = res.data || []
    if (!railManualOverride) {
      railOpen.value = fileWaypoints.value.length > 0 || window.innerWidth >= 1024
    }
  } catch {
    if (wpController === ctrl) fileWaypoints.value = []
  } finally {
    if (wpController === ctrl) wpController = null
  }
}

watch(
  () => previewRef.value?.visible,
  (vis, prevVis) => {
    if (prevVis && !vis) {
      wpController?.abort()
      wpController = null
      activeWaypointId.value = null
      currentFileId.value = null
      fileWaypoints.value = []
      closeOwnedConfirm()
    }
  },
  { flush: 'sync' },
)

function open(opts: FilePreviewOpenOptions & { waypointId?: number }) {
  const sameOpenFile = Boolean(
    previewRef.value?.visible
    && previewRef.value?.activeFileId === opts.id
    && opts.locate,
  )
  currentFileId.value = opts.id
  activeWaypointId.value = opts.waypointId ?? null
  if (sameOpenFile && opts.locate) {
    // 已打开同一份文档时零网络请求即时滚动并替换高亮，彻底避免闪屏
    previewRef.value?.jumpTo(opts.locate)
    return
  }
  previewRef.value?.open(opts)
  void fetchFileWaypoints(opts.id)
}

watch(
  () => jumpTrail.previewTarget,
  (target) => {
    if (!target) return
    open({
      id: target.fileId,
      fileName: target.fileName,
      locate: target.locate,
      waypointId: target.waypointId,
    })
  },
)

watch(
  () => jumpTrail.pinRequest,
  (req) => {
    if (!req) return
    currentFileId.value = req.fileId
    editingWaypoint.value = null
    pinExcerpt.value = req.excerpt
    pinDialogVisible.value = true
  },
)

function onJumpInFile(wp: WaypointVO, jumpTo: (locate: FilePreviewLocate) => boolean) {
  activeWaypointId.value = wp.id
  jumpTo({ content: wp.excerpt, query: wp.title })
  jumpTrail.recordStop({
    label: wp.title,
    fileId: wp.fileId,
    fileName: wp.fileName,
    excerpt: wp.excerpt,
    query: wp.title,
    waypointId: wp.id,
  })
}

function onTeleportNext(wp: WaypointVO, currentFileName?: string) {
  if (!wp.targetFileId) return
  jumpTrail.recordStop({
    label: wp.title,
    fileId: wp.fileId,
    fileName: wp.fileName || currentFileName,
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

function onPinSelection() {
  const text = selText.value.trim()
  if (!text || !currentFileId.value) return
  clearSelection()
  editingWaypoint.value = null
  pinExcerpt.value = text
  pinDialogVisible.value = true
}

function onLocateSelection() {
  const text = selText.value.trim()
  if (!text) return
  clearSelection()
  void locatePanelRef.value?.locate(text)
}

function openManualCreate() {
  if (!currentFileId.value) return
  editingWaypoint.value = null
  pinExcerpt.value = ''
  pinDialogVisible.value = true
}

function openEdit(wp: WaypointVO) {
  editingWaypoint.value = wp
  pinExcerpt.value = wp.excerpt
  pinDialogVisible.value = true
}

function onWaypointSaved() {
  railOpen.value = true
  void fetchFileWaypoints(currentFileId.value)
  jumpTrail.notifyWaypointsChanged()
}

async function onRemove(wp: WaypointVO, fileId: number | null) {
  if (!alive || deleting.has(wp.id)) return
  const context = getAuthContext()
  if (!context.token) return
  const lock = Symbol('wp-drawer-delete-lock')
  deleting.set(wp.id, lock)
  const confirmToken = Symbol('wp-drawer-delete-confirm')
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
    if (activeWaypointId.value === wp.id) activeWaypointId.value = null
    void fetchFileWaypoints(fileId)
    jumpTrail.notifyWaypointsChanged()
  } catch {
    // 取消或已提示
  } finally {
    if (deleting.get(wp.id) === lock) deleting.delete(wp.id)
  }
}

const unsubAuth = onAuthChange(() => {
  if (!alive) return
  wpController?.abort()
  wpController = null
  closeOwnedConfirm()
  deleting.clear()
  currentFileId.value = null
  fileWaypoints.value = []
  activeWaypointId.value = null
  pinDialogVisible.value = false
  editingWaypoint.value = null
  pinExcerpt.value = ''
  clearSelection()
})

onBeforeUnmount(() => {
  alive = false
  wpController?.abort()
  wpController = null
  closeOwnedConfirm()
  deleting.clear()
  unsubAuth()
})

defineExpose({ open })
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.wp-back-btn {
  flex-shrink: 0;
}

.wp-rail-toggle {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 12px;
  cursor: pointer;
  flex-shrink: 0;

  &.active {
    border-color: $color-primary;
    background: $color-primary-light;
    color: $color-primary;
    font-weight: 500;
  }
}

.wp-rail-toggle-badge {
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  opacity: 0.8;
}

.wp-rail {
  width: 218px;
  flex-shrink: 0;
  position: sticky;
  top: 0;
  padding: $space-3;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  background: $color-bg;
}

.wp-rail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding-bottom: $space-2;
  margin-bottom: $space-2;
  border-bottom: 1px solid var(--app-border-light);
}

.wp-rail-head-left {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.wp-rail-add {
  padding: 2px 7px;
  border: 1px solid var(--app-border-light);
  border-radius: 4px;
  background: $color-bg-card;
  color: $color-primary;
  font-size: 11px;
  font-weight: 500;
  cursor: pointer;

  &:hover {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.wp-rail-title {
  font-size: $font-size-xs;
  font-weight: 600;
  color: $color-text;
}

.wp-rail-count {
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: $color-text-muted;
}

.wp-rail-empty {
  margin: 0;
  font-size: $font-size-xs;
  color: $color-text-muted;
  line-height: 1.55;
}

.wp-rail-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: $space-2;
}

.wp-rail-item {
  padding: $space-2;
  background: $color-bg-card;
  border: 1px solid var(--app-border-light);
  border-left: 3px solid $color-primary;
  border-radius: 4px;

  &.tag-pitfall { border-left-color: $color-danger; }
  &.tag-prerequisite { border-left-color: $color-accent; }
  &.tag-exam { border-left-color: $color-success; }
  &.active { border-color: $color-primary; }
}

.wp-rail-jump {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  border: 0;
  padding: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.wp-rail-name {
  font-size: $font-size-xs;
  font-weight: 600;
  color: $color-text;
  line-height: 1.4;
}

.wp-rail-note {
  font-size: 11px;
  color: $color-text-muted;
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.wp-rail-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 6px;
  padding-top: 4px;
  border-top: 1px dashed var(--app-border-light);
}

.wp-rail-link {
  width: 100%;
  padding: 3px 6px;
  border: 1px solid rgba(135, 91, 26, 0.35);
  border-radius: 3px;
  background: rgba(135, 91, 26, 0.08);
  color: $color-accent;
  font-size: 11px;
  text-align: left;
  cursor: pointer;

  &:hover { background: rgba(135, 91, 26, 0.16); }
}

.wp-rail-mini-btn {
  border: 0;
  padding: 0;
  background: transparent;
  color: $color-text-muted;
  font-size: 11px;
  cursor: pointer;

  &:hover { color: $color-primary; }
  &.danger:hover { color: $color-danger; }
}

.preview-selection-bar {
  position: fixed;
  z-index: 3200;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border: 1px solid $color-border;
  border-radius: 6px;
  background: $color-bg-card;
  box-shadow: $shadow-pop;
}

.preview-sel-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 10px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: $color-text;
  font-size: $font-size-xs;
  font-weight: 500;
  cursor: pointer;

  &:hover { background: $color-hover; }
  &.primary {
    background: $color-primary;
    color: $color-on-primary;
  }
}

@media (max-width: $bp-md) {
  .wp-rail {
    width: 100%;
    position: static;
  }
}
</style>
