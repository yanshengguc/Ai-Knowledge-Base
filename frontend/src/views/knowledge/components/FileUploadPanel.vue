<template>
  <div class="upload-section">
    <h3>{{ t('upload.title') }}</h3>
    <el-upload
      :auto-upload="false"
      :disabled="uploadLocked"
      :show-file-list="false"
      accept=".pdf,.docx,.md"
      :on-change="onFileChange"
      drag
    >
      <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
      <div class="el-upload__text">{{ t('upload.dragText') }}<em>{{ t('upload.clickSelect') }}</em></div>
      <template #tip>
        <div class="el-upload__tip">{{ t('upload.formatHint') }},{{ t('upload.sizeHint') }}</div>
      </template>
    </el-upload>
    <p v-if="uploadLocked" class="upload-locked-hint" role="status">
      {{ uploading ? t('upload.lockedUploading') : t('upload.lockedProcessing') }}
    </p>

    <!-- 已选文件反馈:拖拽/选择后立即可见(否则用户不知道选没选上) -->
    <div v-if="selectedFile" class="selected-file">
      <span class="name">{{ selectedFile.name }}</span>
      <span class="size">{{ (selectedFile.size / 1024).toFixed(1) }} KB</span>
      <el-button text size="small" :icon="Close" :disabled="uploading" @click="selectedFile = null" />
    </div>
    <div class="upload-actions">
      <el-button
        type="primary"
        :loading="uploading"
        :disabled="uploading || !selectedFile"
        style="margin-top: 12px"
        @click="onUpload"
      >
        {{ t('upload.uploadAndProcess') }}
      </el-button>
      <el-tag v-if="uploadedFile" :type="fileStatusType" effect="light" class="file-status">
        {{ fileStatusText }}
      </el-tag>
      <el-progress v-if="uploading" :percentage="uploadProgress" class="upload-progress" />
    </div>
    <el-alert
      v-if="pollingError"
      :title="pollingErrorText"
      type="warning"
      :closable="false"
      show-icon
      class="polling-alert"
    >
      <template #default>
        <el-button size="small" type="primary" plain @click="retryPolling">
          {{ t('upload.retryProcessing') }}
        </el-button>
      </template>
    </el-alert>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import axios from 'axios'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import { Close, UploadFilled } from '@element-plus/icons-vue'
import { getFileById, uploadFile } from '@/api/modules/knowledge'
import type { FileVO } from '@/types/api'
import { useI18n } from 'vue-i18n'

// 上传面板:文件选择/校验/上传 + 处理状态轮询,全部内聚;
// 处理完成(成功或失败)通知父级刷新文件列表
const props = defineProps<{ knowledgeId: number }>()
const emit = defineEmits<{ (e: 'file-processed'): void }>()
const { t } = useI18n()
const userStore = useUserStore()
interface UploadRun {
  generation: number
  knowledgeId: number
  token: string
  auth: AuthContext
  fileId?: number
  polling: boolean
}
let alive = true
let generation = 0
let activeRun: UploadRun | null = null

const selectedFile = ref<File | null>(null)
const uploading = ref(false)
const uploadProgress = ref(0)
const uploadedFile = ref<FileVO | null>(null)
const pollingError = ref(false)
const pollingTimedOut = ref(false)
let pollTimer: number | undefined
let pollController: AbortController | null = null
let pollingFailures = 0
let pollingDeadline = 0

const POLL_INTERVAL_MS = 2000
const MAX_POLL_FAILURES = 3
const POLL_TIMEOUT_MS = 5 * 60 * 1000

const fileStatusText = computed(() => {
  if (!uploadedFile.value) return ''
  const st = uploadedFile.value.status
  if (st === 'SUCCESS') return t('upload.success')
  if (st === 'FAILED') return t('upload.failed')
  if (pollingError.value) return t('upload.processingCheckFailed')
  return t('upload.processing') + '...'
})
const fileStatusType = computed(() => {
  const st = uploadedFile.value?.status
  if (st === 'SUCCESS') return 'success'
  if (st === 'FAILED' || pollingError.value) return 'danger'
  return 'warning'
})
const pollingErrorText = computed(() =>
  pollingTimedOut.value ? t('upload.processingTimeout') : t('upload.processingCheckFailedHint')
)
// 仅"上传请求中/后台处理中"锁定;处理完成后允许继续选新文件(原来 !!uploadedFile 会永久禁用)
const uploadLocked = computed(() => uploading.value || uploadedFile.value?.status === 'PROCESSING')

/** 父级删除文件时调用:若删除的正是轮询中的文件,停止轮询并清空状态 */
function resetIf(fileId: number) {
  if (uploadedFile.value?.id === fileId || activeRun?.fileId === fileId) invalidateRun()
}
defineExpose({ resetIf })

function abortPoll() {
  pollController?.abort()
  pollController = null
}

function isCurrent(run: UploadRun) {
  return alive && activeRun === run && run.generation === generation
    && run.knowledgeId === props.knowledgeId && run.token === userStore.token
    && isAuthContextCurrent(run.auth)
}

function invalidateRun() {
  generation += 1
  activeRun = null
  stopPolling()
  selectedFile.value = null
  uploading.value = false
  uploadProgress.value = 0
  uploadedFile.value = null
  pollingError.value = false
  pollingTimedOut.value = false
}

watch(() => [props.knowledgeId, userStore.token], invalidateRun, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(invalidateRun)
onBeforeUnmount(() => { alive = false; unsubscribeAuth(); invalidateRun() })

function startPolling(run: UploadRun) {
  if (!isCurrent(run) || run.fileId == null || run.polling) return
  stopPolling()
  pollingError.value = false
  pollingTimedOut.value = false
  pollingFailures = 0
  pollingDeadline = Date.now() + POLL_TIMEOUT_MS
  schedulePoll(run, POLL_INTERVAL_MS)
}

function schedulePoll(run: UploadRun, delay: number) {
  if (!isCurrent(run)) return
  pollTimer = window.setTimeout(() => {
    if (!isCurrent(run)) return
    pollTimer = undefined
    void pollOnce(run)
  }, delay)
}

async function pollOnce(run: UploadRun) {
  const fileId = run.fileId
  if (!isCurrent(run) || run.polling || fileId == null || uploadedFile.value?.id !== fileId) return
  if (Date.now() >= pollingDeadline) {
    pollingTimedOut.value = true
    pollingError.value = true
    return
  }

  run.polling = true
  abortPoll()
  const controller = new AbortController()
  pollController = controller
  try {
    const res = await getFileById(fileId, controller.signal)
    if (!isCurrent(run)) return
    uploadedFile.value = res.data
    pollingFailures = 0
    if (res.data.status === 'SUCCESS' || res.data.status === 'FAILED') {
      stopPolling()
      if (res.data.status === 'SUCCESS') ElMessage.success(t('upload.docSuccess'))
      else ElMessage.error(t('upload.docFailed'))
      activeRun = null
      emit('file-processed')
      return
    }
  } catch (error) {
    if (axios.isCancel(error) || controller.signal.aborted || !isCurrent(run)) return
    pollingFailures += 1
    if (pollingFailures >= MAX_POLL_FAILURES) {
      pollingError.value = true
      return
    }
    // 网络抖动时退避重试,避免固定间隔持续打满接口;成功后恢复正常间隔
  } finally {
    if (pollController === controller) pollController = null
    if (isCurrent(run)) run.polling = false
  }
  schedulePoll(run, POLL_INTERVAL_MS * 2 ** Math.max(0, pollingFailures - 1))
}

function retryPolling() {
  const run = activeRun
  if (!run || !isCurrent(run) || !pollingError.value) return
  startPolling(run)
}

function stopPolling() {
  abortPoll()
  if (pollTimer !== undefined) {
    window.clearTimeout(pollTimer)
    pollTimer = undefined
  }
}

// 与后端 FileServiceImpl 白名单保持一致(accept 只过滤选择器,拖拽文件靠这里的校验兜底)
const ALLOWED_EXTS = ['pdf', 'docx', 'md']

function onFileChange(file: any) {
  if (!alive) return
  const raw = file.raw as File
  if (!raw) return
  const ext = raw.name.split('.').pop()?.toLowerCase()
  if (!ext || !ALLOWED_EXTS.includes(ext)) {
    ElMessage.error(t('upload.formatHint'))
    return
  }
  if (raw.size > 20 * 1024 * 1024) {
    ElMessage.error(t('upload.sizeError'))
    return
  }
  invalidateRun()
  selectedFile.value = raw
}

async function onUpload() {
  const auth = getAuthContext()
  if (!alive || !userStore.token || !auth.token || uploading.value || !selectedFile.value || uploadedFile.value?.status === 'PROCESSING') return
  const file = selectedFile.value
  const run: UploadRun = { generation: ++generation, knowledgeId: props.knowledgeId, token: userStore.token, auth, polling: false }
  stopPolling()
  activeRun = run
  uploading.value = true
  uploadedFile.value = null // 开始新一轮,清掉上一次的状态显示
  pollingError.value = false
  pollingTimedOut.value = false
  try {
    uploadProgress.value = 0
    const res = await uploadFile(run.knowledgeId, file, (p) => { if (isCurrent(run)) uploadProgress.value = p })
    if (!isCurrent(run)) return
    const fileId = (res.data as FileVO)?.id
    if (!fileId) {
      ElMessage.error(t('upload.uploadResponseInvalid'))
      return
    }
    ElMessage.success(t('upload.uploadSuccess'))
    selectedFile.value = null // 上传请求已受理,清空选中;连续传文件时无需手动移除上一个
    uploadedFile.value = { id: fileId, status: 'PROCESSING' }
    run.fileId = fileId
    startPolling(run)
  } catch {
    // 请求拦截器负责展示服务端错误,保留已选文件以便用户重试
  } finally {
    if (isCurrent(run)) uploading.value = false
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

  :deep(.el-upload-dragger) {
    padding: 18px 16px;
    border: 1px dashed $color-border;
    border-radius: $radius-sm;
    background: $color-bg-card;
    transition: border-color $transition-fast, background-color $transition-fast;

    &:hover {
      border-color: $color-primary;
      background: $color-primary-light;
    }
  }

  :deep(.el-icon--upload) {
    font-size: 28px;
    margin-bottom: 6px;
    color: $color-primary;
  }

  :deep(.el-upload__text) {
    font-size: 13px;
    line-height: 1.5;
    color: $color-text-secondary;

    em {
      color: $color-primary;
      font-style: normal;
      font-weight: 600;
    }
  }

  :deep(.el-upload__tip) {
    margin-top: 6px;
    font-size: 12px;
    color: $color-text-secondary;
  }
}

.upload-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: $space-3;

  .file-status {
    margin-top: 12px;
  }
}

.upload-progress {
  width: 200px;
}

.polling-alert {
  margin-top: $space-3;
}

.upload-locked-hint {
  margin: $space-2 0 0;
  padding: 6px 10px;
  border: 1px solid var(--app-border-light);
  border-left: 3px solid $color-accent;
  border-radius: $radius-sm;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: $font-size-xs;
  line-height: 1.5;
}

.selected-file {
  display: flex;
  align-items: center;
  gap: $space-2;
  margin-top: $space-2;
  padding: $space-1 $space-3;
  background: $color-bg;
  border: 1px dashed $color-border;
  border-radius: $radius-sm;
  font-size: $font-size-sm;

  .name {
    color: $color-text;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .size {
    color: $color-text-muted;
    flex-shrink: 0;
  }
}
</style>
