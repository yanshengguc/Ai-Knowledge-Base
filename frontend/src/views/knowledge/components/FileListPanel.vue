<template>
  <div class="upload-section">
    <h3>{{ t('upload.fileList') }}</h3>
    <div v-if="loadError" class="file-empty-state">
      <el-empty :description="t('upload.fileListLoadFailed')">
        <el-button type="primary" @click="emit('retry')">{{ t('common.retry') }}</el-button>
      </el-empty>
    </div>
    <div v-else-if="!files.length" class="file-empty-state">
      <el-empty :description="t('upload.emptyFileList')" />
    </div>
    <template v-else>
    <div v-for="f in files" :key="f.id" class="file-row" :class="{ 'is-processing': f.status === 'PROCESSING' }">
      <span class="file-name">
        <button
          v-if="f.status === 'SUCCESS'"
          type="button"
          class="file-name-btn"
          @click="previewRef?.open({ id: f.id, fileName: f.fileName })"
        >
          {{ f.fileName }}
        </button>
        <span v-else>{{ f.fileName }}</span>
        <!-- AI 来源标记:自增强循环防线——检索命中时可分辨内容出处 -->
        <el-tag v-if="isAiSourced(f)" size="small" type="warning" effect="plain" class="ai-tag">AI</el-tag>
        <el-tag v-else-if="isWebSourced(f)" size="small" type="info" effect="plain" class="web-tag">WEB</el-tag>
      </span>
      <div class="file-right">
        <!-- FAILED 时悬浮显示后端落库的失败原因(如:扫描件无文字层) -->
        <Tip v-if="f.status === 'FAILED' && f.errorMsg" :content="f.errorMsg">
          <el-tag size="small" type="danger" effect="light">{{ fileStatusLabel(f.status) }}</el-tag>
        </Tip>
        <el-tag v-else size="small" :type="fileTagType(f.status)" effect="light">{{ fileStatusLabel(f.status) }}</el-tag>
        <Tip v-if="f.status === 'FAILED' || f.status === 'PROCESSING'" :content="f.indexRetryAllowed ? t(f.status === 'PROCESSING' ? 'upload.recoverIndexHint' : 'upload.retryIndexHint') : (f.indexRetryReason || t('upload.retryIndexUnavailable'))">
          <el-button size="small" :aria-label="t(f.status === 'PROCESSING' ? 'upload.recoverIndex' : 'upload.retryIndex')" :loading="retryStates[f.id]?.busy"
            :disabled="!f.indexRetryAllowed || retryStates[f.id]?.busy || (retryStates[f.id]?.paused && f.status !== 'PROCESSING')" @click="retryIndex(f)">
            {{ t(f.status === 'PROCESSING' ? 'upload.recoverIndex' : 'upload.retryIndex') }}
          </el-button>
        </Tip>
        <template v-if="retryStates[f.id]?.paused">
          <span role="status">{{ t('upload.retryIndexPaused') }}</span>
          <el-button size="small" @click="requeryIndex(f.id)">{{ t('upload.retryIndexRequery') }}</el-button>
        </template>
        <!-- B-114 大纲导航:仅 md 文件,独立入口,不改动原文预览按钮语义 -->
        <Tip v-if="isMarkdownFile(f)" :content="t('outline.entry')">
          <el-button
            class="outline-btn"
            size="small"
            :icon="List"
            :aria-label="t('outline.entry')"
            @click="outlineRef?.open({ id: f.id, fileName: f.fileName, knowledgeId: props.knowledgeId ?? f.knowledgeId })"
          >{{ t('outline.entry') }}</el-button>
        </Tip>
        <!-- B-112 在线预览:md 直接看原文,pdf/docx 后端不返回内容由抽屉提示不支持 -->
        <Tip :content="t('filePreview.viewOriginal')">
          <el-button
            class="preview-btn"
            size="small"
            circle
            :icon="View"
            :aria-label="t('filePreview.viewOriginal')"
            @click="previewRef?.open({ id: f.id, fileName: f.fileName })"
          />
        </Tip>
        <!-- 处理中禁删:状态机未到终态,此时删会留下孤儿 chunk/向量 -->
        <Tip :content="f.status === 'PROCESSING' ? t('upload.deleteBlockedProcessing') : t('common.delete')">
          <el-button
            class="delete-btn"
            size="small"
            circle
            :icon="Delete"
            :aria-label="t('upload.deleteFile', { name: f.fileName })"
            :disabled="f.status === 'PROCESSING' || isDeleting(f.id)"
            @click="onDeleteFile(f)"
          />
        </Tip>
      </div>
    </div>
    </template>

    <FilePreview ref="previewRef" />
    <OutlinePanel ref="outlineRef" />
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, shallowReactive, watch } from 'vue'
import { Delete, List, View } from '@element-plus/icons-vue'
import { deleteFile, getFileById, retryFileIndex } from '@/api/modules/knowledge'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import { useFileIndexRetry } from './useFileIndexRetry'
import type { FileVO } from '@/types/api'
import { useI18n } from 'vue-i18n'
import FilePreview from './FilePreview.vue'
import OutlinePanel from './OutlinePanel.vue'
import Tip from '@/components/Tip.vue'

// 文件列表:展示 + 预览 + 删除。列表数据由父级持有(上传完成/笔记创建后父级刷新传入)
const props = defineProps<{ files: FileVO[]; knowledgeId?:number; loadError?: boolean }>()
const emit = defineEmits<{
  (e: 'deleted', fileId: number): void
  (e: 'retry'): void
  (e: 'changed'): void
}>()
const { t } = useI18n()
const userStore = useUserStore()
const { states: retryStates, retry: retryIndex, requery: requeryIndex } = useFileIndexRetry({
  scope: () => `${userStore.token}:${props.knowledgeId}`,
  post: async id => (await retryFileIndex(id)).data,
  get: async id => (await getFileById(id)).data,
  refresh: () => emit('changed'),
})
const previewRef = ref<InstanceType<typeof FilePreview> | null>(null)
const outlineRef = ref<InstanceType<typeof OutlinePanel> | null>(null)

function fileStatusLabel(status?: string) {
  if (status === 'SUCCESS') return t('upload.success')
  if (status === 'FAILED') return t('upload.failed')
  return t('upload.processing')
}
function fileTagType(status?: string) {
  if (status === 'SUCCESS') return 'success'
  if (status === 'FAILED') return 'danger'
  return 'warning'
}

// 仅 Markdown 文件提供大纲入口(后端大纲层只对 md 生效)
function isMarkdownFile(f: FileVO) {
  return (!!f.fileType && f.fileType.includes('markdown')) || (f.fileName || '').toLowerCase().endsWith('.md')
}

// AI 来源:后端把来源编码进 fileType(text/markdown;source=ai-chat)
function isAiSourced(f: FileVO) {
  return !!f.fileType && f.fileType.includes('source=ai-chat')
}

// 网页导入来源:后端把来源编码进 fileType(text/markdown;source=web-import)
function isWebSourced(f: FileVO) {
  return !!f.fileType && f.fileType.includes('source=web-import')
}

let alive = true
let scopeGeneration = 0
interface DeleteOp {
  context: AuthContext
  generation: number
  knowledgeId: number | undefined
}
const deleting = shallowReactive(new Map<number, DeleteOp>())
const openConfirms = new Set<DeleteOp>()

function isDeleteCurrent(op: DeleteOp) {
  return alive &&
    op.generation === scopeGeneration &&
    op.knowledgeId === props.knowledgeId &&
    isAuthContextCurrent(op.context)
}

function isDeleting(id: number) {
  const op = deleting.get(id)
  return !!op && isDeleteCurrent(op)
}

function invalidateDeletes() {
  scopeGeneration += 1
  if (openConfirms.size > 0) {
    openConfirms.clear()
    if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
  }
  deleting.clear()
}

watch(() => props.knowledgeId, invalidateDeletes, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(invalidateDeletes)
onBeforeUnmount(() => {
  alive = false
  unsubscribeAuth()
  invalidateDeletes()
})

async function onDeleteFile(f: FileVO) {
  const context = getAuthContext()
  if (!alive || !context.token || f.status === 'PROCESSING' || isDeleting(f.id)) return
  const op: DeleteOp = { context, generation: scopeGeneration, knowledgeId: props.knowledgeId }
  deleting.set(f.id, op)
  openConfirms.add(op)
  try {
    try {
      await ElMessageBox.confirm(t('upload.deleteConfirm', { name: f.fileName }), t('upload.title'), {
        type: 'warning',
      })
    } finally {
      openConfirms.delete(op)
    }
    if (deleting.get(f.id) !== op || !isDeleteCurrent(op)) return
    const currentRow = props.files.find(x => x.id === f.id)
    if (!currentRow || currentRow.status === 'PROCESSING') return
    await deleteFile(f.id)
    if (deleting.get(f.id) !== op || !isDeleteCurrent(op)) return
    ElMessage.success(t('upload.deleteSuccess'))
    // 从列表移除与"是否在轮询"的判断由父级协调(列表数据归父级)
    emit('deleted', f.id)
  } catch {
    // 用户取消或失败,拦截器已提示
  } finally {
    if (deleting.get(f.id) === op) deleting.delete(f.id)
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.upload-section {
  margin-top: $space-6;
  background: $color-bg-card;
  border-radius: $radius-md;
  padding: $space-6;
  box-shadow: $shadow-card;

  h3 {
    font-size: 14px;
    font-weight: 600;
    color: $color-text;
    margin-bottom: $space-3;
  }
}

.file-empty-state {
  padding: $space-4 0;
}

.file-row {
  display: flex;
  align-items: flex-start;
  flex-direction: column;
  gap: 10px;
  padding: 12px 14px;
  margin-bottom: 10px;
  background: $color-bg-card;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  box-shadow: $shadow-card;
  transition: border-color $transition-fast;

  &:last-child {
    margin-bottom: 0;
  }

  &:hover {
    border-color: $color-border;
  }

  .file-name {
    font-weight: 500;
    font-size: 14px;
    line-height: 1.55;
    color: $color-text;
    white-space: normal;
    overflow: visible;
    overflow-wrap: anywhere;
    margin-right: 0;
    flex: 1;

    .ai-tag,
    .web-tag {
      margin-left: $space-1;
    }

    .file-name-btn {
      border: 0;
      padding: 0;
      background: transparent;
      color: inherit;
      font: inherit;
      line-height: inherit;
      text-align: left;
      overflow-wrap: anywhere;
      cursor: pointer;
      transition: color $transition-fast;

      &:hover {
        color: $color-primary;
        text-decoration: underline;
      }

      &:focus-visible {
        outline: 2px solid $color-primary;
        outline-offset: 2px;
        border-radius: 2px;
      }
    }
  }

  .file-right {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    min-width: 0;
    gap: 8px;
    flex-shrink: 0;
  }

  .file-right :deep(.el-button) {
    min-height: 44px;
    min-width: 44px;
    margin-left: 0;
  }

  .outline-btn {
    border-color: var(--app-primary-light-7);
    background: $color-primary-light;
    color: $color-primary;
    font-weight: 500;

    &:hover {
      border-color: $color-primary;
    }
  }

  // 删除按钮保持可见,触屏和键盘用户无需依赖悬停
  .delete-btn {
    margin-left: 0;
  }

  &:focus-within .delete-btn:not(:disabled) {
    outline: 2px solid $color-primary;
    outline-offset: 2px;
  }

  &.is-processing {
    opacity: 1;
  }
}
</style>
