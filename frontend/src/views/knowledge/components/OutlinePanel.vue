<template>
  <div class="outline-panel">
    <el-drawer class="study-drawer" v-model="visible" :size="size" :destroy-on-close="true" :show-close="false">
      <template #header="{ titleId, titleClass, close }">
        <div class="op-header">
          <span
            :id="titleId"
            :class="titleClass"
            class="op-header-title"
            role="heading"
            aria-level="2"
          >
            {{ fileName || t('outline.title') }}
          </span>
          <div class="op-toolbar">
          <div class="op-layout-switch" role="group" :aria-label="t('outline.layoutLabel')">
            <el-button :type="studyMode === 'reading' ? 'primary' : 'default'" :aria-pressed="studyMode === 'reading'" @click="studyMode = 'reading'">{{ t('outline.readingMode') }}</el-button>
            <el-button :type="studyMode === 'focus' ? 'primary' : 'default'" :aria-pressed="studyMode === 'focus'" @click="studyMode = 'focus'">{{ t('outline.focusMode') }}</el-button>
          </div>
          <div class="op-secondary-controls">
          <AppearanceMenu />
          <el-button v-if="studyMode === 'focus'" class="op-directory-toggle" :aria-expanded="focusDirectory" @click="focusDirectory = !focusDirectory">{{ t('outline.directory') }}</el-button>
          <el-button
            class="op-size-toggle"
            size="small"
            text
            :icon="fullscreen ? Fold : FullScreen"
            @click="toggle"
          >
            {{ fullscreen ? t('common.halfscreen') : t('common.fullscreen') }}
          </el-button>
          <el-button class="el-drawer__close-btn op-close" text :icon="Close" :aria-label="t('outline.closeWorkspace')" @click="close" />
          </div>
          </div>
        </div>
      </template>
      <div v-if="treeLoading" class="op-state">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>{{ t('outline.loading') }}</span>
      </div>

      <!-- 失败态:请求异常(网络/权限/服务端错误),与真实空态严格分离 -->
      <div v-else-if="treeFailed" class="op-state">
        <el-empty :description="t('outline.loadFailed')">
          <el-button type="primary" @click="reloadTree">{{ t('common.retry') }}</el-button>
        </el-empty>
      </div>

      <!-- 真实空态:请求成功但该文件没有可用标题 -->
      <div v-else-if="!treeData.length" class="op-state">
        <el-empty :description="t('outline.empty')">
          <el-button
            type="primary"
            :loading="rebuilding"
            :disabled="activeFileId == null"
            @click="onRebuild"
          >
            {{ t('outline.rebuild') }}
          </el-button>
        </el-empty>
      </div>

      <div v-else class="op-body" :class="{ 'is-focus': studyMode === 'focus' }">
        <aside v-show="studyMode === 'reading' || focusDirectory" class="op-tree">
          <div class="op-tree-head">
            <span class="op-count">{{ t('outline.nodeCount', { n: totalCount }) }}</span>
            <el-button size="small" :icon="Refresh" :loading="rebuilding" @click="onRebuild">
              {{ t('outline.rebuild') }}
            </el-button>
          </div>
          <el-tree
            :data="treeData"
            :props="treeProps"
            node-key="id"
            highlight-current
            :expand-on-click-node="false"
            @node-click="onNodeClick"
          >
            <template #default="{ data }">
              <span class="op-node" :class="`lv-${data.level}`">
                <span class="op-node-label">{{ data.label }}</span>
                <span v-if="data.sourceChunkCount > 0" class="op-node-badge">
                  {{ data.sourceChunkCount }}
                </span>
              </span>
            </template>
          </el-tree>
        </aside>

        <section class="op-detail">
          <div v-if="activeNodeId == null" class="op-state subtle">
            <span>{{ t('outline.noSelection') }}</span>
          </div>

          <div v-else-if="detailLoading" class="op-state">
            <el-icon class="is-loading"><Loading /></el-icon>
            <span>{{ t('outline.detailLoading') }}</span>
          </div>

          <!-- 详情失败态 -->
          <div v-else-if="detailFailed" class="op-state">
            <el-empty :description="t('outline.detailFailed')">
              <el-button type="primary" @click="loadDetail(activeNodeId)">
                {{ t('common.retry') }}
              </el-button>
            </el-empty>
          </div>

          <template v-else-if="detail">
            <header class="op-detail-head">
              <div class="op-detail-head-row">
                <h3 class="op-detail-title">{{ detail.title || t('outline.title') }}</h3>
                <el-button size="small" plain @click="askVisible = true">
                  {{ t('chat.askChapter') }}
                </el-button>
              </div>
              <div class="op-detail-meta">
                <el-tag size="small" type="info" effect="plain">
                  {{ t('outline.level') }} {{ detail.level }}
                </el-tag>
                <span v-if="detail.headingPath" class="op-path">{{ detail.headingPath }}</span>
              </div>
            </header>

            <div class="op-workbench" :class="{ 'is-focus': studyMode === 'focus' }">
              <section v-for="area in studyAreas" :key="area" class="op-study-area" :class="`op-area-${area}`" :data-area="area" :aria-label="t(area === 'source' ? 'outline.sourceChunks' : 'outline.learningArea')">
                <template v-if="area === 'learning'">
            <ChapterSelfCheck
              :key="detail.id"
              :node-id="detail.id"
              :file-id="detail.fileId"
              :has-sources="detail.sourceChunks.length > 0"
              @open-source="openLearningSource"
            />

            <LearningRecordPractice
              :key="`record-${detail.id}`"
              :node-id="detail.id"
              :file-id="detail.fileId"
              :has-sources="detail.sourceChunks.length > 0"
              @open-source="openLearningSource"
            />

                </template>
                <template v-else>
            <div class="op-chunks">
              <div class="op-chunks-head">
                <span class="op-chunks-title">{{ t('outline.sourceChunks') }}</span>
                <span class="op-chunks-count">{{ detail.sourceChunks.length }}</span>
              </div>

              <!-- 真实空态:节点存在但其下无关联切片 -->
              <el-empty
                v-if="!detail.sourceChunks.length"
                :description="t('outline.chunkEmpty')"
                :image-size="72"
              />

              <div
                v-for="chunk in detail.sourceChunks"
                :key="chunk.chunkId"
                class="op-chunk"
                role="button"
                tabindex="0"
                @click="openSource(chunk.preview)"
                @keydown.enter.prevent="openSource(chunk.preview)"
              >
                <span class="op-chunk-head">
                  <span class="op-chunk-index">{{ t('outline.chunkIndexLabel', { n: chunk.chunkIndex }) }}</span>
                  <span class="op-chunk-len">{{ t('outline.chunkLength', { n: chunk.contentLength }) }}</span>
                </span>
                <span class="op-chunk-preview">{{ chunk.preview || t('upload.noContent') }}</span>
                <span class="op-chunk-footer">
                  <span class="op-chunk-action">{{ t('outline.viewOriginal') }}</span>
                  <button
                    v-if="waypointsProvider && chunk.preview"
                    type="button"
                    class="op-chunk-pin"
                    @click.stop="pinChunk(chunk.preview)"
                  >
                    {{ t('waypoint.pinSelected') }}
                  </button>
                </span>
              </div>
            </div>                </template>
              </section>
            </div>
          </template>
          <!-- 兜底:详情接口成功但 data=null,避免右侧整块空白无提示 -->
          <div v-else class="op-state">
            <el-empty :description="t('outline.chunkEmpty')">
              <el-button type="primary" @click="loadDetail(activeNodeId)">
                {{ t('common.retry') }}
              </el-button>
            </el-empty>
          </div>
        </section>
      </div>
    </el-drawer>

    <!-- 复用 B-112 原文预览:点击溯源项打开该文件原文(不改 FilePreview 既有契约) -->
    <FilePreview ref="previewRef" />
    <ContextualAskDrawer
      v-model:visible="askVisible"
      :knowledge-id="activeKnowledgeId"
      :file-id="activeFileId"
      :file-name="fileName"
      :chapter-title="detail?.title || undefined"
      :heading-path="detail?.headingPath || undefined"
      :excerpt="detail?.sourceChunks?.[0]?.preview || undefined"
      @open-source="openSourceFromRef"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, inject, onBeforeUnmount, ref, watch } from 'vue'
import axios from 'axios'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { useI18n } from 'vue-i18n'
import { Close, Fold, FullScreen, Loading, Refresh } from '@element-plus/icons-vue'
import { getOutlineNodeDetail, getOutlineTree, rebuildOutline } from '@/api/outline'
import type { OutlineNodeDetailVO, OutlineNodeVO } from '@/api/outline'
import FilePreview from './FilePreview.vue'
import ContextualAskDrawer from '@/features/chat/ContextualAskDrawer.vue'
import ChapterSelfCheck from '@/features/learning/ChapterSelfCheck.vue'
import LearningRecordPractice from '@/features/learning/LearningRecordPractice.vue'
import type { LearningSource } from '@/api/learning'
import AppearanceMenu from '@/components/AppearanceMenu.vue'
import { useDrawerSize } from '@/composables/useDrawerSize'

/**
 * B-114 文档大纲面板:左侧标题树导航 + 右侧节点详情与 source_chunks 溯源。
 * 用法:const outline = ref(); outline.value.open({ id, fileName })  (与 FilePreview 同一套 open 约定)
 * 空态语义:treeFailed / detailFailed 为"请求失败";无标题 / 无切片为"真实空",两者分开渲染。
 */
const { t } = useI18n()
const userStore = useUserStore()
const waypointsProvider = inject<{
  pinForFile: (opts: { fileId: number; excerpt: string }) => void
} | null>('aikb-waypoints-provider', null)
let alive = true
let sessionGeneration = 0
let treeController: AbortController | null = null
let detailController: AbortController | null = null
const openConfirms = new Set<symbol>()

// 半屏/全屏由用户决定:桌面默认半屏、移动端默认全屏,偏好持久化、与原文预览共享
const { fullscreen, size, toggle } = useDrawerSize('min(1360px, 96vw)')

interface OutlineTreeNode extends OutlineNodeVO {
  label: string
  children: OutlineTreeNode[]
}

const studyMode = ref<'reading' | 'focus'>('reading')
const focusDirectory = ref(false)
const studyAreas = computed(() => studyMode.value === 'reading' ? ['source', 'learning'] : ['learning', 'source'])

const visible = ref(false)
const activeFileId = ref<number | null>(null)
const activeKnowledgeId = ref<number | null>(null)
const askVisible = ref(false)
const fileName = ref('')

const treeLoading = ref(false)
const treeFailed = ref(false)
const treeData = ref<OutlineTreeNode[]>([])
const totalCount = ref(0)
const treeSeq = ref(0)

const activeNodeId = ref<number | null>(null)
const detailLoading = ref(false)
const detailFailed = ref(false)
const detail = ref<OutlineNodeDetailVO | null>(null)
const detailSeq = ref(0)

const rebuilding = ref(false)
const previewRef = ref<InstanceType<typeof FilePreview> | null>(null)

const treeProps = {
  label: 'label',
  children: 'children',
}

/** 后端返回先序平坦列表,按 parentId 组装成 el-tree 需要的树 */
function buildTree(nodes: OutlineNodeVO[]): OutlineTreeNode[] {
  const map = new Map<number, OutlineTreeNode>()
  const roots: OutlineTreeNode[] = []
  for (const n of nodes) {
    map.set(n.id, {
      ...n,
      label: n.title || n.headingPath || `#${n.nodeIndex}`,
      children: [],
    })
  }
  for (const n of nodes) {
    const node = map.get(n.id)
    if (!node) continue
    const parent = n.parentId != null ? map.get(n.parentId) : undefined
    if (parent) {
      parent.children.push(node)
    } else {
      roots.push(node)
    }
  }
  return roots
}

function open(file: { id: number; fileName?: string; knowledgeId?: number | null }) {
  if (!alive) return
  invalidateSession()
  activeFileId.value = file.id
  activeKnowledgeId.value = file.knowledgeId ?? null
  fileName.value = file.fileName || `#${file.id}`
  visible.value = true
  resetDetail()
  void loadTree(file.id)
}

function abortTree() {
  treeController?.abort()
  treeController = null
}

function abortDetail() {
  detailController?.abort()
  detailController = null
}

function closeOwnedConfirm() {
  if (!openConfirms.size) return
  openConfirms.clear()
  if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
}

/** 每次打开都是新会话，包括关闭后重开同一文件。 */
function invalidateSession() {
  abortTree()
  closeOwnedConfirm()
  sessionGeneration += 1
  treeSeq.value += 1
  resetDetail()
  askVisible.value = false
  activeFileId.value = null
  activeKnowledgeId.value = null
  treeData.value = []
  totalCount.value = 0
  treeLoading.value = false
  treeFailed.value = false
  rebuilding.value = false
}

function currentSession() {
  return {
    generation: sessionGeneration,
    fileId: activeFileId.value,
    token: userStore.token,
    auth: getAuthContext(),
  }
}

function isCurrent(session: ReturnType<typeof currentSession>) {
  return alive && visible.value && session.generation === sessionGeneration
    && session.fileId === activeFileId.value && session.token === userStore.token
    && isAuthContextCurrent(session.auth)
}

function handleAuthChange() {
  askVisible.value = false
  activeKnowledgeId.value = null
  if (visible.value) visible.value = false
  else invalidateSession()
}

watch(visible, (open) => { if (!open) invalidateSession() }, { flush: 'sync' })
watch(() => userStore.token, handleAuthChange, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(handleAuthChange)
onBeforeUnmount(() => { alive = false; unsubscribeAuth(); invalidateSession() })

/** 切换节点时递增序号,丢弃在途响应。 */
function resetDetail() {
  abortDetail()
  detailSeq.value += 1
  activeNodeId.value = null
  detail.value = null
  detailLoading.value = false
  detailFailed.value = false
}

async function loadTree(fileId: number) {
  const session = currentSession()
  if (!isCurrent(session) || session.fileId !== fileId) return
  abortTree()
  const controller = new AbortController()
  treeController = controller
  const seq = ++treeSeq.value
  treeLoading.value = true
  treeFailed.value = false
  try {
    const res = await getOutlineTree(fileId, controller.signal)
    if (!isCurrent(session) || seq !== treeSeq.value) return
    const vo = res.data
    const nodes = (vo?.nodes || []) as OutlineNodeVO[]
    treeData.value = buildTree(nodes)
    totalCount.value = vo?.nodeCount ?? nodes.length
  } catch (error) {
    if (axios.isCancel(error) || controller.signal.aborted || !isCurrent(session) || seq !== treeSeq.value) return
    treeData.value = []
    totalCount.value = 0
    treeFailed.value = true
    ElMessage.error(t('outline.loadFailed'))
  } finally {
    if (treeController === controller) treeController = null
    if (isCurrent(session) && seq === treeSeq.value) {
      treeLoading.value = false
    }
  }
}

function reloadTree() {
  const id = activeFileId.value
  if (id == null) {
    treeFailed.value = true
    return
  }
  resetDetail()
  void loadTree(id)
}

function onNodeClick(data: OutlineTreeNode) {
  void loadDetail(data.id)
}

async function loadDetail(nodeId: number | null) {
  const session = currentSession()
  if (nodeId == null || !isCurrent(session)) return
  abortDetail()
  const controller = new AbortController()
  detailController = controller
  const seq = ++detailSeq.value
  activeNodeId.value = nodeId
  detailLoading.value = true
  detailFailed.value = false
  detail.value = null
  try {
    const res = await getOutlineNodeDetail(nodeId, controller.signal)
    if (!isCurrent(session) || seq !== detailSeq.value) return
    const vo = res.data
    detail.value = vo ? { ...vo, sourceChunks: vo.sourceChunks || [] } : null
  } catch (error) {
    if (axios.isCancel(error) || controller.signal.aborted || !isCurrent(session) || seq !== detailSeq.value) return
    detailFailed.value = true
    ElMessage.error(t('outline.detailFailed'))
  } finally {
    if (detailController === controller) detailController = null
    if (isCurrent(session) && seq === detailSeq.value) {
      detailLoading.value = false
    }
  }
}

async function onRebuild() {
  const session = currentSession()
  const id = session.fileId
  if (id == null || !isCurrent(session) || rebuilding.value) return
  // 确认框也属于本次操作，等待确认期间即锁定，避免重复确认/POST。
  rebuilding.value = true
  try {
    const confirmToken = Symbol('outline-rebuild-confirm')
    openConfirms.add(confirmToken)
    try {
      await ElMessageBox.confirm(t('outline.rebuildConfirm'), t('outline.rebuild'), { type: 'warning' })
    } catch {
      return
    } finally {
      openConfirms.delete(confirmToken)
    }
    if (!isCurrent(session)) return
    const res = await rebuildOutline(id)
    if (!isCurrent(session)) return
    const n = res.data ?? 0
    ElMessage.success(t('outline.rebuildSuccess', { n }))
    resetDetail()
    await loadTree(id)
  } catch {
    // 拦截器已提示
  } finally {
    if (isCurrent(session)) rebuilding.value = false
  }
}

function stripPreviewEllipsis(preview: string): string {
  return preview.endsWith('...') ? preview.slice(0, -3).trimEnd() : preview
}

/** 打开溯源项:携带切片预览精准滚动高亮对应段落(修复原版只跳文档顶部的问题) */
function openSource(preview?: string | null) {
  const id = activeFileId.value ?? detail.value?.fileId ?? null
  if (id == null) return
  const cleanPreview = preview ? stripPreviewEllipsis(preview) : ''
  previewRef.value?.open({
    id,
    fileName: fileName.value,
    locate: cleanPreview ? { content: cleanPreview, query: detail.value?.title || '' } : undefined,
  })
}

function pinChunk(preview: string) {
  const id = activeFileId.value ?? detail.value?.fileId ?? null
  if (id == null || !waypointsProvider) return
  const cleanPreview = stripPreviewEllipsis(preview)
  if (!cleanPreview) return
  waypointsProvider.pinForFile({ fileId: id, excerpt: cleanPreview })
}

function openLearningSource(source: LearningSource) {
  previewRef.value?.open({
    id: source.fileId,
    fileName: source.fileName || fileName.value,
    locate: { content: source.content, query: '' },
  })
}

function openSourceFromRef(refItem: { fileId?: number; fileName?: string; content: string }) {
  if (!refItem.fileId) return
  previewRef.value?.open({
    id: refItem.fileId,
    fileName: refItem.fileName || fileName.value,
    locate: refItem.content ? { content: refItem.content, query: detail.value?.title || '' } : undefined,
  })
}

defineExpose({ open })
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.op-header {
  display: flex;
  align-items: center;
  gap: $space-2;
  min-width: 0;
  width: 100%;
}

.op-header-title {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.op-size-toggle {
  flex-shrink: 0;
}

.op-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: $space-2;
  min-height: 240px;
  height: 100%;
  color: $color-text-secondary;

  &.subtle {
    font-size: $font-size-sm;
  }
}

.op-body {
  display: flex;
  gap: $space-3;
  height: 100%;
  min-height: 340px;
}

.op-tree {
  display: flex;
  flex: 0 0 280px;
  flex-direction: column;
  min-width: 0;
  padding-right: $space-2;
  border-right: 1px solid $color-border;

  .op-tree-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: $space-2;
    margin-bottom: $space-2;

    .op-count {
      color: $color-text-secondary;
      font-size: $font-size-xs;
    }
  }

  :deep(.el-tree) {
    flex: 1;
    overflow: auto;
  }
}

.op-node {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-2;
  width: 100%;
  min-width: 0;

  .op-node-label {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .op-node-badge {
    flex-shrink: 0;
    min-width: 18px;
    padding: 0 5px;
    border-radius: $radius-sm;
    background: $color-bg;
    color: $color-text-secondary;
    font-size: $font-size-xs;
    line-height: 18px;
    text-align: center;
  }

  &.lv-1 .op-node-label {
    font-weight: 600;
  }
}

.op-detail {
  flex: 1;
  min-width: 0;
  overflow: auto;
}

.op-detail-head {
  margin-bottom: $space-3;

  .op-detail-head-row {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: $space-2;
    margin-bottom: $space-1;
  }

  .op-detail-title {
    margin: 0;
    font-size: $font-size-md;
    line-height: 1.4;
  }

  .op-detail-meta {
    display: flex;
    align-items: center;
    gap: $space-2;
    min-width: 0;
  }

  .op-path {
    min-width: 0;
    overflow: hidden;
    color: $color-text-secondary;
    font-size: $font-size-xs;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.op-chunks {
  .op-chunks-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: $space-2;

    .op-chunks-title {
      font-weight: 600;
    }

    .op-chunks-count {
      color: $color-text-secondary;
      font-size: $font-size-xs;
    }
  }
}

.op-chunk {
  display: block;
  width: 100%;
  margin-bottom: $space-2;
  padding: $space-2 $space-3;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
  text-align: left;
  cursor: pointer;
  transition: border-color $transition-fast, box-shadow $transition-fast;

  &:hover {
    border-color: $color-primary;
    box-shadow: $shadow-card;
  }

  &:focus-visible {
    outline: 2px solid $color-primary;
    outline-offset: 2px;
  }

  .op-chunk-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: $space-2;
  }

  .op-chunk-index {
    color: $color-primary;
    font-size: $font-size-xs;
    font-weight: 600;
  }

  .op-chunk-len {
    color: $color-text-secondary;
    font-size: $font-size-xs;
  }

  .op-chunk-preview {
    display: block;
    margin: $space-1 0;
    color: $color-text;
    font-size: $font-size-sm;
    line-height: 1.6;
    word-break: break-word;
  }

  .op-chunk-action {
    color: $color-primary;
    font-size: $font-size-xs;
  }
}

@media (max-width: $bp-md) {
  .op-body {
    flex-direction: column;
  }

  .op-tree {
    flex: 0 0 auto;
    max-height: 240px;
    padding-right: 0;
    padding-bottom: $space-2;
    border-right: none;
    border-bottom: 1px solid $color-border;
  }
}

:deep(.el-drawer__header) { margin-bottom: 0; padding: 16px 20px; border-bottom: 1px solid $color-border; }
:deep(.el-drawer__body) { padding: 20px; background: $color-bg; }
.op-header { flex-wrap: wrap; gap: 10px; }
.op-header-title { flex: 1 1 180px; white-space: normal; overflow: visible; overflow-wrap: anywhere; font-size: 16px; line-height: 1.7; }
.op-layout-switch { display: flex; gap: 4px; padding: 3px; border: 1px solid $color-border; border-radius: 5px; background: $color-bg-card; }
.op-layout-switch :deep(.el-button), .op-directory-toggle, .op-size-toggle { min-height: 44px; margin-left: 0; }
.op-layout-switch :deep(.el-button) { padding-inline: 14px; }
.op-body { height: auto; min-height: 100%; align-items: start; gap: 20px; }
.op-tree { flex: 0 0 180px; position: sticky; top: 0; }
.op-tree :deep(.el-tree-node__content) { min-height: 44px; border-radius: 5px; padding-right: 8px; }
.op-tree :deep(.el-tree-node.is-current > .el-tree-node__content) { background: $color-primary-light; color: $color-primary; font-weight: 600; }
.op-tree :deep(.el-tree) { background: transparent; }
.op-node-label { line-height: 1.7; }
.op-detail { overflow: visible; min-width: 0; }
.op-detail-head { padding-bottom: 16px; border-bottom: 1px solid $color-border; margin-bottom: 20px; }
.op-detail-head .op-detail-title { font-family: $font-family-display; font-weight: 600; font-size: 22px; line-height: 1.45; letter-spacing: -0.015em; color: $color-text; }
.op-workbench { display: grid; grid-template-columns: minmax(220px, .8fr) minmax(320px, 1.2fr); gap: 20px; align-items: start; }
.op-study-area { min-width: 0; }
.op-workbench.is-focus { grid-template-columns: minmax(320px, 1.2fr) minmax(220px, .8fr); }
.op-area-source { background: $color-bg-card; padding: 20px; border: 1px solid var(--app-border-light); border-radius: $radius-md; box-shadow: $shadow-card; }
.op-area-learning :deep(.chapter-self-check) { border: 0; border-bottom: 1px solid $color-border; padding: 0 0 20px; background: transparent; }
.op-area-learning :deep(.learning-record-practice) { border: 0; padding: 0; }
.op-area-learning :deep(h4) { font-size: 16px; font-weight: 600; }
.op-area-learning :deep(.el-button) { min-height: 44px; min-width: 44px; margin-left: 0; white-space: normal; height: auto; line-height: 1.5; }
.op-area-learning :deep(.record-head), .op-area-learning :deep(.record-actions), .op-area-learning :deep(.self-check-head) { gap: 10px; }
.op-chunk { padding: 14px 0; background: transparent; border-inline: 0; border-radius: 0; }
.op-chunk:last-child { border-bottom: 0; padding-bottom: 0; margin-bottom: 0; }
.op-chunk .op-chunk-preview { font-size: 15px; line-height: 1.8; }
.op-chunk .op-chunk-footer { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.op-chunk .op-chunk-action { display: inline-flex; min-height: 36px; align-items: center; }
.op-chunk .op-chunk-pin { padding: 3px 9px; border: 1px solid rgba(135, 91, 26, 0.35); border-radius: 4px; background: rgba(135, 91, 26, 0.08); color: $color-accent; font-size: 12px; cursor: pointer; &:hover { background: rgba(135, 91, 26, 0.16); } }
.op-workbench.is-focus .op-area-learning :deep(.el-textarea__inner) { min-height: 210px !important; }
@media (max-width: 1150px) { .op-tree { flex-basis: 170px; } .op-workbench, .op-workbench.is-focus { grid-template-columns: minmax(0, 1fr); gap: 20px; } }

.op-header-title { flex: 1 1 190px; }
.op-toolbar { display: flex; align-items: center; flex-wrap: wrap; gap: 16px; }
.op-secondary-controls { display: flex; align-items: center; gap: 6px; border-left: 1px solid $color-border; padding-left: 14px; }
.op-secondary-controls :deep(.el-button) { min-width: 44px; min-height: 44px; margin: 0; }
.op-secondary-controls .op-close { position: static; font-size: 16px; }
@media (max-width: 768px) {
  :deep(.el-drawer__header) { padding: 12px 14px; }
  :deep(.el-drawer__body) { padding: 14px 12px; }
  .op-header { gap: 8px; align-items: center; }
  .op-toolbar { display: contents; }
  .op-header-title { order: 1; flex: 1 1 96px; min-width: 0; font-size: 15px; font-weight: 600; line-height: 1.4; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .op-secondary-controls { order: 2; border-left: 0; padding-left: 0; width: auto; flex-shrink: 0; gap: 4px; justify-content: flex-end; }
  .op-size-toggle { display: none; }
  .op-layout-switch { order: 3; flex: 1 0 100%; }
  .op-layout-switch :deep(.el-button) { flex: 1; }
  .op-directory-toggle { padding-inline: 10px; }
  .op-tree { position: static; width: 100%; max-height: 200px; }
  .op-detail { width: 100%; }
  .op-detail-head .op-detail-title { font-size: 21px; }
  .op-chunk .op-chunk-preview { font-size: 16px; }
  .op-area-source { padding: 16px; }
  .op-area-learning :deep(.record-question), .op-area-learning :deep(.record-saved-answer), .op-area-learning :deep(.record-reference p), .op-area-learning :deep(.record-sources p), .op-area-learning :deep(.self-check-answer p), .op-area-learning :deep(.el-textarea__inner) { font-size: 16px; }
}
</style>
