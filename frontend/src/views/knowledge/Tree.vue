<template>
  <div class="tree-page">
    <div class="tree-header">
      <div class="tree-heading">
        <h2 class="tree-title">{{ t('nav.tree') }}</h2>
        <span class="tree-sub">{{ t('tree.subtitle') }}</span>
      </div>
      <div class="tree-header-actions">
        <el-button size="small" @click="router.push('/graph')">
          {{ t('nav.graph') }}
        </el-button>
        <el-button size="small" @click="router.push('/waypoints')">
          {{ t('nav.waypoints') }}
        </el-button>
      </div>
    </div>

    <el-card shadow="never" class="tree-card">
      <div class="tree-toolbar">
        <span class="tree-hint">{{ t('tree.expandHint') }}</span>
        <div class="tree-toolbar-right">
          <input
            :value="filterKeyword"
            type="search"
            class="tree-filter-input"
            :placeholder="t('graph.searchNode')"
            @input="onFilterInput(($event.target as HTMLInputElement).value)"
          />
          <el-button size="small" :icon="Refresh" @click="refreshTree">
            {{ t('tree.refresh') }}
          </el-button>
        </div>
      </div>
      <el-tree
        ref="treeRef"
        :key="treeKey"
        :props="treeProps"
        :load="loadNode"
        :filter-node-method="filterTreeNode"
        lazy
        node-key="key"
        :empty-text="t('tree.empty')"
        :expand-on-click-node="false"
        highlight-current
        @node-click="onNodeClick"
      >
        <template #default="{ data }">
          <span v-if="data.type === 'error'" class="tree-node error-node">
            <el-icon class="node-icon"><WarningFilled /></el-icon>
            <span class="node-label">{{ data.label }}</span>
            <el-button link type="danger" size="small" @click.stop="retryNode(data)">
              {{ t('common.retry') }}
            </el-button>
          </span>
          <span v-else class="tree-node" :class="{ root: data.type === 'knowledge' }">
            <el-icon class="node-icon" :class="{ 'file-icon': data.type === 'file' }">
              <Collection v-if="data.type === 'knowledge'" />
              <Document v-else />
            </el-icon>
            <span class="node-label">{{ data.label }}</span>
            <el-tag
              v-if="data.type === 'file' && data.status"
              size="small"
              :type="statusTagType(data.status)"
              class="node-tag"
            >
              {{ statusLabel(data.status) }}
            </el-tag>
          </span>
        </template>
      </el-tree>
    </el-card>

    <FilePreview ref="previewRef" />
  </div>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { isCancel } from 'axios'
import { getAuthContext, getToken, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { Collection, Document, Refresh, WarningFilled } from '@element-plus/icons-vue'
import { getKnowledgeList2, getFileList } from '@/api/modules/knowledge'
import type { KnowledgeVO, FileVO } from '@/types/api'
import FilePreview from './components/FilePreview.vue'

const treeKey = ref(0)
const rootNodes = ref<TreeNode[]>([])
const rootLoaded = ref(false)

interface TreeNode {
  key: string
  label: string
  type: 'knowledge' | 'file' | 'error'
  knowledgeId?: number
  fileId?: number
  status?: string
  isLeaf?: boolean
  retryKnowledgeId?: number
}

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const previewRef = ref<InstanceType<typeof FilePreview> | null>(null)

type TreeNodeRef = {
  loaded?: boolean
  loadData: (callback?: () => void) => void
  expand: () => void
}

type TreeRef = {
  setCurrentKey: (key: string, shouldAutoExpandParent?: boolean) => void
  getNode: (key: string) => TreeNodeRef | undefined
  filter?: (value: string) => void
}

const treeRef = ref<TreeRef | null>(null)
const filterKeyword = ref('')

function filterTreeNode(value: string, data: TreeNode) {
  if (!value) return true
  return (data.label || '').toLowerCase().includes(value.toLowerCase())
}

function onFilterInput(val: string) {
  filterKeyword.value = val
  treeRef.value?.filter?.(val.trim())
}

function queryKnowledgeId(): number | null {
  const raw = route.query.knowledgeId
  const value = Array.isArray(raw) ? raw[0] : raw
  const id = Number(value)
  return Number.isInteger(id) && id > 0 ? id : null
}

async function focusKnowledgeNode(nodes: TreeNode[] = rootNodes.value) {
  const focus = ++focusSequence
  const generation = treeGeneration
  const context = getAuthContext()
  const knowledgeId = queryKnowledgeId()
  const current = () => alive && loadEnabled && rootLoaded.value && generation === treeGeneration
    && focus === focusSequence && isAuthContextCurrent(context) && knowledgeId === queryKnowledgeId()
  if (knowledgeId == null || !current()) return

  const target = nodes.find((node) => node.knowledgeId === knowledgeId)
  if (!target) {
    ElMessage.warning(t('tree.knowledgeNotFound'))
    return
  }

  await nextTick()
  if (!current()) return
  const tree = treeRef.value
  tree?.setCurrentKey(target.key, true)
  if (current() && tree === treeRef.value) tree?.getNode(target.key)?.expand()
}

watch(() => route.query.knowledgeId, () => {
  void focusKnowledgeNode()
})

const treeProps = {
  label: 'label',
  isLeaf: (data: TreeNode) => data.isLeaf === true,
}

interface TreeRequest {
  generation: number
  context: ReturnType<typeof getAuthContext>
  controller: AbortController
  reject?: () => void
}
let alive = true
let loadEnabled = !!getToken()
let treeGeneration = 0
let focusSequence = 0
const pending = new Set<TreeRequest>()

function currentRequest(operation: TreeRequest) {
  return alive && loadEnabled && operation.generation === treeGeneration && pending.has(operation)
    && !operation.controller.signal.aborted && isAuthContextCurrent(operation.context)
}

function invalidateTree() {
  treeGeneration += 1
  focusSequence += 1
  for (const operation of pending) {
    operation.controller.abort()
    operation.reject?.()
  }
  pending.clear()
  rootNodes.value = []
  rootLoaded.value = false
}

const unsubscribeAuth = onAuthChange((context) => {
  if (!alive) return
  loadEnabled = !!context.token
  filterKeyword.value = ''
  invalidateTree()
  treeKey.value += 1
})
onBeforeUnmount(() => {
  alive = false
  loadEnabled = false
  invalidateTree()
  unsubscribeAuth()
})

/** 懒加载:每棵树拥有其根与各节点请求;兄弟节点可独立并发。 */
async function loadNode(node: unknown, resolve: (data: TreeNode[]) => void, reject?: () => void) {
  const n = node as { level: number; data?: TreeNode }
  if (!alive) { reject?.(); return }
  // Auth invalidation remounts an empty tree without authorizing an automatic GET.
  if (!loadEnabled) {
    if (n.level === 0) resolve([])
    else reject?.()
    return
  }
  const operation: TreeRequest = { generation: treeGeneration, context: getAuthContext(), controller: new AbortController(), reject }
  pending.add(operation)
  try {
    if (n.level === 0) {
      const res = await getKnowledgeList2(operation.controller.signal)
      if (!currentRequest(operation)) { reject?.(); return }
      const list = (res.data || []) as KnowledgeVO[]
      const nodes = list.map((k) => ({
        key: `k-${k.id}`,
        label: k.title,
        type: 'knowledge' as const,
        knowledgeId: k.id,
      }))
      rootNodes.value = nodes
      rootLoaded.value = true
      resolve(nodes)
      if (currentRequest(operation)) void focusKnowledgeNode(nodes)
    } else if (n.data?.type === 'knowledge' && n.data.knowledgeId != null) {
      const knowledgeId = n.data.knowledgeId
      const res = await getFileList(knowledgeId, operation.controller.signal)
      if (!currentRequest(operation)) { reject?.(); return }
      const files = (res.data || []) as FileVO[]
      resolve(files.map((f) => ({
        key: `f-${f.id}`,
        label: f.fileName || `#${f.id}`,
        type: 'file' as const,
        knowledgeId,
        fileId: f.id,
        status: f.status,
        isLeaf: true,
      })))
    } else if (currentRequest(operation)) {
      resolve([])
    }
  } catch (error) {
    if (!currentRequest(operation) || isCancel(error)) { reject?.(); return }
    const errorKey = n.level === 0
      ? 'tree-load-error'
      : `file-list-load-error-${n.data?.knowledgeId ?? 'unknown'}`
    ElMessage.error(t('tree.loadFailed'))
    resolve([{
      key: errorKey,
      label: t('tree.nodeLoadFailed'),
      type: 'error' as const,
      retryKnowledgeId: n.data?.knowledgeId,
      isLeaf: true,
    }])
  } finally {
    pending.delete(operation)
  }
}

function refreshTree() {
  filterKeyword.value = ''
  invalidateTree()
  loadEnabled = !!getToken()
  treeKey.value += 1
}

function retryNode(data: TreeNode) {
  if (data.retryKnowledgeId == null) {
    refreshTree()
    return
  }

  const parent = treeRef.value?.getNode(`k-${data.retryKnowledgeId}`)
  if (!parent) {
    refreshTree()
    return
  }

  parent.loaded = false
  parent.loadData(() => parent.expand())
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

/** 知识节点点击进详情;文件节点点击直接预览原文(B-112,9/21 PO:点击对应位置看原文) */
function onNodeClick(data: TreeNode) {
  if (data.type === 'error') {
    retryNode(data)
    return
  }
  if (data.fileId != null) {
    previewRef.value?.open({ id: data.fileId, fileName: data.label })
    return
  }
  if (data.knowledgeId != null) {
    router.push(`/knowledge/${data.knowledgeId}`)
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.tree-page {
  width: 100%;
  max-width: 1200px;
  margin: 0 auto;
  padding-bottom: $space-6;
}

.tree-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: $space-4;
  padding-bottom: $space-4;
  border-bottom: 1px solid var(--app-border-light);
  margin-bottom: $space-4;

  .tree-heading {
    min-width: 0;
  }

  .tree-title {
    margin: 0;
    font-family: $font-family-display;
    font-size: 22px;
    font-weight: 600;
    letter-spacing: -0.015em;
    line-height: 1.35;
  }

  .tree-sub {
    display: block;
    margin-top: $space-1;
    color: $color-text-secondary;
    font-size: $font-size-sm;
    line-height: 1.5;
  }

  .tree-header-actions {
    display: flex;
    align-items: center;
    gap: $space-2;
    flex-shrink: 0;
  }
}

.tree-card {
  min-height: 360px;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-md;
  box-shadow: $shadow-card;

  :deep(.el-card__body) {
    min-height: 360px;
    padding: $space-3;
  }

  .tree-toolbar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: $space-3;
    min-height: 36px;
    margin-bottom: $space-3;
    padding-bottom: $space-3;
    border-bottom: 1px solid var(--app-border-light);

    .tree-hint {
      min-width: 0;
      overflow: hidden;
      color: $color-text-secondary;
      font-size: $font-size-xs;
      line-height: 1.4;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .tree-toolbar-right {
      display: flex;
      align-items: center;
      gap: $space-2;
      flex-shrink: 0;
    }

    .tree-filter-input {
      width: 180px;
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
  }

  :deep(.el-tree) {
    width: 100%;
  }

  :deep(.el-tree-node__content) {
    width: 100%;
    height: 36px;
    border-radius: 5px;
    transition: background-color $transition-fast;
  }
}

.tree-node {
  display: flex;
  align-items: center;
  gap: $space-2;
  width: 100%;
  min-width: 0;
  padding-right: $space-2;

  .node-icon {
    color: $color-primary;
    flex-shrink: 0;

    &.file-icon {
      color: $color-secondary;
    }
  }

  .node-label {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .node-tag {
    flex-shrink: 0;
  }

  &.root .node-label {
    font-weight: 600;
  }

  &.error-node {
    color: $color-danger;

    .node-icon {
      color: $color-danger;
    }
  }
}

@media (max-width: $bp-md) {
  .tree-card .tree-toolbar {
    align-items: flex-start;

    .tree-hint {
      white-space: normal;
    }
  }
}
</style>
