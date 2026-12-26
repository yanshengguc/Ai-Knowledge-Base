<template>
  <div v-if="detail" class="detail">
    <div class="detail-header">
      <el-button :icon="ArrowLeft" text @click="router.push('/knowledge')">{{ t('common.back') }}</el-button>
      <h2>{{ detail.title }}</h2>
      <el-tag v-if="detail.category" size="small" effect="plain">{{ detail.category }}</el-tag>
      <el-button type="primary" text :icon="Edit" @click="editVisible = true">{{ t('knowledge.edit') }}</el-button>
      <el-button type="success" text :icon="EditPen" @click="noteVisible = true">{{ t('knowledge.createNote') }}</el-button>
      <el-button text @click="urlImportVisible = true">{{ t('knowledge.importUrl') }}</el-button>
      <el-button text @click="router.push({ path: '/graph', query: { focus: `k-${detail.id}` } })">{{ t('nav.graph') }}</el-button>
      <el-button text @click="askVisible = true">{{ t('chat.askBook') }}</el-button>
    </div>

    <div class="detail-workspace">
      <section class="detail-reading" :aria-label="t('knowledge.bodyTitle')">
        <div class="detail-section-head"><h3>{{ t('knowledge.bodyTitle') }}</h3><p>{{ t('knowledge.bodyHint') }}</p></div>
    <div ref="detailContentRef" class="detail-content markdown-body" v-html="renderMarkdown(detail.content || t('upload.noContent'))" />
      </section>
      <aside class="detail-materials" :aria-label="t('knowledge.materialsTitle')">
        <div class="detail-section-head"><h3>{{ t('knowledge.materialsTitle') }}</h3><p>{{ t('knowledge.materialsHint') }}</p></div>
    <!-- 已有文件列表(删除后通知父级同步列表与上传轮询) -->
    <FileListPanel
      :key="`${userStore.token}:${detail.id}`"
      :knowledge-id="detail.id"
      :files="fileList"
      :load-error="fileListLoadFailed"
      @deleted="onFileDeleted"
      @retry="loadFileList"
      @changed="loadFileList"
    />

    <!-- 本书自定义跳转点(置于高频阅读区，首屏即可一键传送原文或跨书下一跳) -->
    <section v-if="waypointsProvider" class="book-waypoints" :aria-label="t('knowledge.bookWaypointsTitle')">
      <div class="bw-head">
        <div class="bw-head-left">
          <h3>{{ t('knowledge.bookWaypointsTitle') }}</h3>
          <span class="bw-count">{{ bookWaypoints.length }}</span>
        </div>
        <button type="button" class="bw-manage-btn" @click="router.push('/waypoints')">
          {{ t('knowledge.bookWaypointsManage') }}
        </button>
      </div>
      <p v-if="!bookWaypoints.length" class="bw-empty">{{ t('knowledge.bookWaypointsEmpty') }}</p>
      <ul v-else class="bw-list">
        <li v-for="wp in bookWaypoints" :key="wp.id" class="bw-item" :class="`tag-${wp.tag}`">
          <button type="button" class="bw-jump" @click="waypointsProvider.teleport(wp)">
            <span class="bw-top">
              <span class="bw-badge" :class="`tag-${wp.tag}`">{{ waypointTagLabel(wp.tag) }}</span>
              <span class="bw-title">{{ wp.title }}</span>
            </span>
            <span class="bw-meta">{{ wp.fileName || `#${wp.fileId}` }}</span>
          </button>
          <button
            v-if="wp.targetWaypointId && wp.targetFileId"
            type="button"
            class="bw-next"
            @click="waypointsProvider.teleportTarget(wp)"
          >
            {{ t('waypoint.linkedNext') }}: {{ wp.targetTitle || `#${wp.targetWaypointId}` }}
          </button>
        </li>
      </ul>
    </section>

    <!-- 文件上传(选择/校验/轮询内聚,处理完成通知父级刷新列表) -->
    <FileUploadPanel ref="uploadPanelRef" :knowledge-id="detail.id" @file-processed="loadFileList" />
      </aside>
    </div>
  </div>
  <el-skeleton v-else-if="!loadFailed" animated :rows="6" />
  <!-- 加载失败(权限不足/不存在):给明确反馈 + 出口,不再永远骨架屏 -->
  <div v-else class="detail-error">
    <el-empty :description="t('knowledge.loadFailed')" />
    <div class="detail-error-actions">
      <el-button @click="router.push('/knowledge')">{{ t('common.back') }}</el-button>
      <el-button type="primary" @click="loadDetail">{{ t('common.retry') }}</el-button>
    </div>
  </div>

  <!-- 编辑弹窗(保存后父级刷新详情) -->
  <EditKnowledgeDialog v-if="detail" v-model:visible="editVisible" :detail="detail" @saved="reloadDetail" />

  <!-- 新建笔记弹窗(写优先:内容同步向量化,立刻可检索) -->
  <NoteCreateDialog v-if="detail" v-model:visible="noteVisible" :knowledge-id="detail.id" @created="loadFileList" />

  <!-- 网页导入弹窗(抓取正文转 Markdown 并同步索引/建大纲) -->
  <UrlImportDialog v-if="detail" v-model:visible="urlImportVisible" :knowledge-id="detail.id" @imported="loadFileList" />

  <!-- P2-2 共享上下文研习抽屉 -->
  <ContextualAskDrawer
    v-if="detail"
    v-model:visible="askVisible"
    :knowledge-id="detail.id"
    :knowledge-title="detail.title"
  />

  <!-- B-110 选中文本 → 在知识库定位 -->
  <SelectionLocateButton
    :visible="selVisible"
    :x="selX"
    :top="selTop"
    :bottom="selBottom"
    :text="selText"
    @locate="onLocate"
  />
  <KnowledgeLocatePanel ref="locatePanelRef" />
</template>

<script setup lang="ts">
import { inject, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Edit, EditPen } from '@element-plus/icons-vue'
import { getFileList, getKnowledgeDetail } from '@/api/modules/knowledge'
import type { FileVO, KnowledgeDetailVO, WaypointVO } from '@/types/api'
import { useI18n } from 'vue-i18n'
import FileListPanel from './components/FileListPanel.vue'
import FileUploadPanel from './components/FileUploadPanel.vue'
import EditKnowledgeDialog from './components/EditKnowledgeDialog.vue'
import NoteCreateDialog from './components/NoteCreateDialog.vue'
import UrlImportDialog from './components/UrlImportDialog.vue'
import ContextualAskDrawer from '@/features/chat/ContextualAskDrawer.vue'
import { renderMarkdown } from '@/utils/markdown'
import SelectionLocateButton from '@/features/locate/SelectionLocateButton.vue'
import KnowledgeLocatePanel from '@/features/locate/KnowledgeLocatePanel.vue'
import { useTextSelection } from '@/composables/useTextSelection'

// 父组件只负责:详情/文件列表数据持有 + 子组件编排(弹窗开合、事件路由)
const userStore = useUserStore()
let loadGeneration = 0
let alive = true
let detailController: AbortController | null = null
let fileListController: AbortController | null = null
const route = useRoute()
const router = useRouter()
const { t } = useI18n()

interface WaypointsProviderBridge {
  listByKnowledge: (knowledgeId: number, signal?: AbortSignal) => Promise<WaypointVO[]>
  teleport: (wp: WaypointVO) => void
  teleportTarget: (wp: WaypointVO) => void
  pinForFile: (opts: { fileId: number; excerpt: string }) => void
}
const waypointsProvider = inject<WaypointsProviderBridge | null>('aikb-waypoints-provider', null)
const waypointVersion = inject<Ref<number> | null>('aikb-waypoint-version', null)
const bookWaypoints = ref<WaypointVO[]>([])
let waypointController: AbortController | null = null

function waypointTagLabel(tag: string) {
  const key = `waypoint.tags.${tag}`
  const val = t(key)
  return val === key ? tag : val
}

async function loadBookWaypoints() {
  if (!waypointsProvider) return
  const context = getAuthContext()
  if (!alive || !context.token || !detail.value || detail.value.id !== Number(route.params.id)) return
  waypointController?.abort()
  const ctrl = new AbortController()
  waypointController = ctrl
  const id = detail.value.id, generation = loadGeneration
  try {
    const list = await waypointsProvider.listByKnowledge(id, ctrl.signal)
    if (!alive || waypointController !== ctrl || ctrl.signal.aborted
      || generation !== loadGeneration || !isAuthContextCurrent(context) || detail.value?.id !== id) return
    bookWaypoints.value = list
  } catch {
    if (waypointController === ctrl) bookWaypoints.value = []
  } finally {
    if (waypointController === ctrl) waypointController = null
  }
}

if (waypointVersion) {
  watch(waypointVersion, () => {
    if (alive && detail.value) void loadBookWaypoints()
  })
}

const detail = ref<KnowledgeDetailVO | null>(null)
const fileList = ref<FileVO[]>([])
const fileListLoadFailed = ref(false)
const loadFailed = ref(false)
const editVisible = ref(false)
const noteVisible = ref(false)
const urlImportVisible = ref(false)
const askVisible = ref(false)
const uploadPanelRef = ref<InstanceType<typeof FileUploadPanel> | null>(null)
const detailContentRef = ref<HTMLElement | null>(null)
const locatePanelRef = ref<InstanceType<typeof KnowledgeLocatePanel> | null>(null)

// B-110 仅在知识正文(.detail-content)内选中文本时浮现定位按钮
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
    return !!el?.closest('.detail-content') && (detailContentRef.value?.contains(node) ?? false)
  },
})

function onLocate(text: string) {
  clearSelection()
  void locatePanelRef.value?.locate(text)
}

async function loadFileList() {
  const context = getAuthContext()
  if (!alive || !context.token || !detail.value || detail.value.id !== Number(route.params.id)) return
  fileListController?.abort()
  const controller = new AbortController()
  fileListController = controller
  const id = detail.value.id, generation = loadGeneration
  const current = () => alive && fileListController === controller && !controller.signal.aborted
    && generation === loadGeneration && isAuthContextCurrent(context)
    && detail.value?.id === id && Number(route.params.id) === id
  fileListLoadFailed.value = false
  try {
    const res = await getFileList(id, controller.signal)
    if (!current()) return
    fileList.value = res.data || []
  } catch {
    if (!current()) return
    fileList.value = []
    fileListLoadFailed.value = true
  } finally {
    if (fileListController === controller) fileListController = null
  }
}

async function reloadDetail() { await fetchDetail(true) }

function onFileDeleted(fileId: number) {
  fileList.value = fileList.value.filter((x) => x.id !== fileId)
  // 删除的若是轮询中的文件,停掉轮询并清空上传状态
  uploadPanelRef.value?.resetIf(fileId)
  if (fileListController) {
    fileListController.abort()
    fileListController = null
    void loadFileList()
  }
}

async function loadDetail() { await fetchDetail(false) }

async function fetchDetail(background: boolean) {
  if (!alive) return
  detailController?.abort()
  fileListController?.abort()
  const id = Number(route.params.id), context = getAuthContext(), generation = ++loadGeneration
  const preserveLoaded = background && detail.value?.id === id
  if (!id || !context.token) {
    detail.value = null
    fileList.value = []
    loadFailed.value = true
    return
  }
  const controller = new AbortController()
  detailController = controller
  const current = () => alive && detailController === controller && !controller.signal.aborted
    && generation === loadGeneration && isAuthContextCurrent(context) && Number(route.params.id) === id
  loadFailed.value = false
  try {
    const res = await getKnowledgeDetail(id, controller.signal)
    if (!current()) return
    detail.value = res.data
    // 加载已有文件列表与本书跳转点(刷新后仍显示);次级列表失败不阻断详情展示
    await loadFileList()
    void loadBookWaypoints()
  } catch {
    if (!current()) return
    // A saved background refresh must not unmount a different, unsaved dialog draft.
    if (preserveLoaded && detail.value?.id === id) return
    detail.value = null
    // 拦截器已提示;标记失败退出骨架屏,否则权限不足时永远加载中
    loadFailed.value = true
  } finally {
    if (detailController === controller) detailController = null
  }
}

function resetReads() {
  loadGeneration += 1
  detailController?.abort()
  fileListController?.abort()
  waypointController?.abort()
  detail.value = null
  fileList.value = []
  bookWaypoints.value = []
  fileListLoadFailed.value = false
  editVisible.value = false
  noteVisible.value = false
  urlImportVisible.value = false
  askVisible.value = false
  void loadDetail()
}
watch(() => route.params.id, resetReads, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(context => {
  if (alive && isAuthContextCurrent(context)) resetReads()
})
onBeforeUnmount(() => {
  alive = false
  loadGeneration += 1
  detailController?.abort()
  fileListController?.abort()
  waypointController?.abort()
  unsubscribeAuth()
})
onMounted(loadDetail)
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.detail {
  max-width: 1240px;
  margin: 0 auto;
}

.detail-error {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: $space-4;
  padding-top: $space-12;
}

.detail-error-actions {
  display: flex;
  gap: $space-3;
}

.detail-header {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: $space-3;
  margin-bottom: $space-4;

  h2 {
    font-size: $font-size-lg;
    flex: 1;
    min-width: 0;
    overflow-wrap: anywhere;
  }
}

.detail-content {
  background: $color-bg-card;
  border-radius: $radius-md;
  padding: $space-6;
  line-height: 1.8;
  box-shadow: $shadow-card;
}

.markdown-body {
  word-break: break-word;

  :deep(p) { margin: 0 0 10px; &:last-child { margin-bottom: 0; } }
  :deep(ul), :deep(ol) { padding-left: 1.4em; margin: 0 0 10px; }
  :deep(li) { margin: 3px 0; }
  :deep(pre) {
    background: $color-bg;
    border: 1px solid $color-border;
    border-radius: $radius-sm;
    padding: $space-3;
    overflow-x: auto;
    font-size: $font-size-xs;
    margin: 0 0 10px;
  }
  :deep(code) {
    font-family: $font-family-mono;
    background: $color-bg;
    border: 1px solid $color-border;
    border-radius: 3px;
    padding: 1px 4px;
    font-size: 0.92em;
  }
  :deep(pre code) { background: transparent; border: none; padding: 0; }
  :deep(h1), :deep(h2), :deep(h3), :deep(h4) { font-weight: 600; margin: 14px 0 8px; line-height: 1.4; }
  :deep(h1) { font-size: 1.4em; }
  :deep(h2) { font-size: 1.2em; padding-bottom: $space-1; border-bottom: 1px solid $color-border; }
  :deep(h3) { font-size: 1.05em; }
  :deep(h4) { font-size: 1em; color: $color-text-secondary; }
  :deep(blockquote) {
    border-left: 3px solid $color-primary;
    background: $color-primary-light;
    padding: $space-2 $space-3;
    color: $color-text-secondary;
    margin: 0 0 10px;
    border-radius: 0 $radius-sm $radius-sm 0;
  }
  :deep(a) { color: $color-primary; text-decoration: none; &:hover { text-decoration: underline; } }
  :deep(table) { width: 100%; border-collapse: collapse; margin: 0 0 10px; font-size: $font-size-sm; }
  :deep(th), :deep(td) { border: 1px solid $color-border; padding: 6px 10px; text-align: left; }
  :deep(th) { background: $color-bg; font-weight: 600; }
  :deep(tbody tr:nth-child(even)) { background: $color-bg; }
  :deep(hr) { border: none; border-top: 1px solid $color-border; margin: $space-4 0; }
  :deep(img) { max-width: 100%; }
  :deep(.hljs-comment), :deep(.hljs-quote) { color: $color-text-muted; font-style: italic; }
  :deep(.hljs-keyword), :deep(.hljs-selector-tag), :deep(.hljs-literal), :deep(.hljs-section), :deep(.hljs-doctag), :deep(.hljs-type), :deep(.hljs-name) { color: $color-primary; }
  :deep(.hljs-string), :deep(.hljs-attr), :deep(.hljs-template-tag), :deep(.hljs-template-variable), :deep(.hljs-addition) { color: $color-success; }
  :deep(.hljs-number), :deep(.hljs-symbol), :deep(.hljs-bullet), :deep(.hljs-meta), :deep(.hljs-link) { color: $color-accent; }
  :deep(.hljs-title), :deep(.hljs-built_in), :deep(.hljs-variable), :deep(.hljs-selector-id), :deep(.hljs-selector-class) { color: $color-secondary; }
  :deep(.hljs-deletion) { color: $color-danger; }
}

.detail-header { margin-bottom: 24px; padding-bottom: 16px; border-bottom: 1px solid $color-border; }
.detail-header h2 { font-family: $font-family-display; font-weight: 600; font-size: 24px; line-height: 1.45; letter-spacing: -0.015em; color: $color-text; }
.detail-header :deep(.el-button) { min-height: 44px; margin-left: 0; padding-inline: 12px; border-radius: $radius-sm; }
.detail-workspace { display: grid; grid-template-columns: minmax(0, 1.15fr) minmax(340px, .85fr); gap: 24px; align-items: start; }
.detail-reading, .detail-materials { min-width: 0; }
.detail-section-head { margin-bottom: 14px; h3 { font-size: 15px; font-weight: 600; color: $color-text; margin-bottom: 4px; } p { color: $color-text-secondary; font-size: 13px; line-height: 1.65; } }
.detail-content { min-height: 260px; background: $color-bg-card; border: 1px solid var(--app-border-light); border-radius: $radius-md; padding: 24px 28px; font-size: 15px; line-height: 1.8; box-shadow: $shadow-card; }
.detail-materials { border-left: 1px solid var(--app-border-light); padding-left: 24px; }
.detail-materials :deep(.upload-section) { margin-top: 0; margin-bottom: 20px; padding: 0 0 20px; background: transparent; border: 0; border-bottom: 1px solid var(--app-border-light); border-radius: 0; box-shadow: none; }
.detail-materials :deep(.upload-section:last-child) { border-bottom: 0; padding-bottom: 0; margin-bottom: 0; }
.detail-materials :deep(.el-button) { min-height: 44px; }
.detail-materials :deep(.el-upload__tip) { color: $color-text-secondary; }
.book-waypoints { margin: 0 0 20px; padding: 0 0 20px; border-bottom: 1px solid var(--app-border-light); }
.bw-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; }
.bw-head-left { display: inline-flex; align-items: center; gap: 6px; h3 { margin: 0; font-size: 14px; font-weight: 600; color: $color-text; } }
.bw-count { padding: 1px 6px; border-radius: 3px; background: $color-muted; font-size: 11px; color: $color-text-secondary; font-variant-numeric: tabular-nums; }
.bw-manage-btn { border: 0; background: transparent; color: $color-primary; font-size: 12px; cursor: pointer; padding: 2px 4px; &:hover { text-decoration: underline; } }
.bw-empty { margin: 0; font-size: 12px; color: $color-text-muted; line-height: 1.6; }
.bw-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 8px; }
.bw-item { padding: 8px 10px; border: 1px solid var(--app-border-light); border-left: 3px solid $color-primary; border-radius: 4px; background: $color-bg-card; &.tag-pitfall { border-left-color: $color-danger; } &.tag-prerequisite { border-left-color: $color-accent; } &.tag-exam { border-left-color: $color-success; } }
.bw-jump { display: flex; flex-direction: column; gap: 3px; width: 100%; border: 0; background: transparent; padding: 0; text-align: left; cursor: pointer; }
.bw-top { display: flex; align-items: center; gap: 6px; min-width: 0; }
.bw-badge { flex-shrink: 0; padding: 1px 6px; border-radius: 3px; font-size: 11px; background: $color-primary-light; color: $color-primary; &.tag-pitfall { background: rgba(161, 57, 48, 0.1); color: $color-danger; } &.tag-prerequisite { background: rgba(135, 91, 26, 0.12); color: $color-accent; } &.tag-exam { background: rgba(52, 113, 75, 0.12); color: $color-success; } }
.bw-title { font-size: 13px; font-weight: 600; color: $color-text; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.bw-meta { font-size: 11px; color: $color-text-muted; }
.bw-next { margin-top: 6px; padding: 2px 8px; border: 1px solid rgba(135, 91, 26, 0.35); border-radius: 3px; background: rgba(135, 91, 26, 0.08); color: $color-accent; font-size: 11px; cursor: pointer; &:hover { background: rgba(135, 91, 26, 0.16); } }
@media (max-width: 1100px) { .detail-materials { border-left: 0; border-top: 1px solid $color-border; padding-left: 0; padding-top: 24px; } .detail-workspace { grid-template-columns: minmax(0, 1fr); gap: 24px; } }
@media (max-width: 768px) {
  .detail-header { gap: 6px 4px; margin-bottom: 16px; padding-bottom: 12px; align-items: center; }
  .detail-header > :deep(.el-button) { min-height: 44px; min-width: 44px; margin-left: 0; }
  .detail-header > :deep(.el-button:first-child) { order: 0; margin-right: auto; padding-inline: 6px 10px; }
  .detail-header > :deep(.el-button:not(:first-child)) { order: 1; padding-inline: 8px; }
  .detail-header h2 { flex: 1 0 100%; order: 2; font-size: 21px; line-height: 1.4; margin-top: 6px; }
  .detail-header > :deep(.el-tag) { order: 3; }
  .detail-content { padding: 16px; font-size: 16px; }
  .detail-section-head p { font-size: 14px; }
}
</style>
