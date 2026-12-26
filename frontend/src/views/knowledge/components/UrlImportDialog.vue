<template>
  <el-dialog
    :model-value="visible"
    :title="t('knowledge.importUrlTitle')"
    width="min(540px, 92vw)"
    @update:model-value="onVisibleChange"
  >
    <el-form label-position="top" @submit.prevent="onSubmit">
      <el-form-item :label="t('knowledge.importUrlField')" required>
        <el-input
          v-model="form.url"
          :placeholder="t('knowledge.importUrlPlaceholder')"
          clearable
          @input="errorHint = ''"
          @keyup.enter="onSubmit"
        />
        <p v-if="errorHint" class="url-error-hint" role="alert">{{ errorHint }}</p>
      </el-form-item>
      <el-form-item :label="t('knowledge.importUrlCustomTitle')">
        <el-input
          v-model="form.title"
          maxlength="100"
          show-word-limit
          :placeholder="t('knowledge.importUrlTitlePlaceholder')"
          @keyup.enter="onSubmit"
        />
      </el-form-item>
      <div class="url-import-notice">
        <p class="url-import-notice-title">{{ t('knowledge.importUrlNoticeTitle') }}</p>
        <p class="url-import-notice-desc">{{ t('knowledge.importUrlNoticeDesc') }}</p>
      </div>
    </el-form>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="importing" :disabled="importing" @click="onSubmit">
        {{ importing ? t('knowledge.importUrlSubmitting') : t('knowledge.importUrlSubmit') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { importUrlToKnowledge } from '@/api/modules/knowledge'
import { useI18n } from 'vue-i18n'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'

const props = defineProps<{ visible: boolean; knowledgeId: number }>()
const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void
  (e: 'imported'): void
}>()

const { t } = useI18n()
const importing = ref(false)
const errorHint = ref('')
const form = reactive({ url: '', title: '' })

interface ImportOp {
  knowledgeId: number
  context: ReturnType<typeof getAuthContext>
  session: number
}

let alive = true
let dialogSession = 0
let open = false
let activeSubmit: ImportOp | null = null

function resetDialogState() {
  form.url = ''
  form.title = ''
  errorHint.value = ''
  importing.value = false
}

function onVisibleChange(value: boolean) {
  if (!value) {
    open = false
    dialogSession += 1
    resetDialogState()
  }
  emit('update:visible', value)
}

watch(
  () => props.visible,
  (v) => {
    dialogSession += 1
    open = v
    resetDialogState()
  },
  { immediate: true, flush: 'sync' },
)

watch(
  () => props.knowledgeId,
  () => {
    dialogSession += 1
    activeSubmit = null
    resetDialogState()
  },
  { flush: 'sync' },
)

const unsubscribeAuth = onAuthChange(() => {
  if (!alive) return
  dialogSession += 1
  activeSubmit = null
  resetDialogState()
  if (open || props.visible) {
    open = false
    emit('update:visible', false)
  }
})

onBeforeUnmount(() => {
  alive = false
  dialogSession += 1
  activeSubmit = null
  resetDialogState()
  unsubscribeAuth()
})

async function onSubmit() {
  if (!alive || !open || !props.visible || importing.value) return
  const context = getAuthContext()
  if (!props.knowledgeId || !context.token) return

  const rawUrl = form.url.trim()
  if (!rawUrl) {
    errorHint.value = t('knowledge.importUrlRequired')
    ElMessage.warning(t('knowledge.importUrlRequired'))
    return
  }
  if (!/^https?:\/\/\S+$/i.test(rawUrl)) {
    errorHint.value = t('knowledge.importUrlInvalid')
    ElMessage.warning(t('knowledge.importUrlInvalid'))
    return
  }

  errorHint.value = ''
  const rawTitle = form.title.trim()
  const op: ImportOp = {
    knowledgeId: props.knowledgeId,
    context,
    session: dialogSession,
  }
  activeSubmit = op
  importing.value = true
  try {
    const res = await importUrlToKnowledge(op.knowledgeId, {
      url: rawUrl,
      title: rawTitle || undefined,
    })
    if (
      !alive ||
      activeSubmit !== op ||
      props.knowledgeId !== op.knowledgeId ||
      !isAuthContextCurrent(op.context)
    ) {
      return
    }
    const result = res?.data
    const importedTitle = result?.title || rawTitle || rawUrl
    const count = typeof result?.contentLength === 'number' ? result.contentLength : 0
    ElMessage.success(t('knowledge.importUrlSuccess', { title: importedTitle, count }))
    if (dialogSession === op.session && open && props.visible) {
      onVisibleChange(false)
    }
    emit('imported')
  } catch {
    // 拦截器已提示
  } finally {
    if (activeSubmit === op) {
      activeSubmit = null
      importing.value = false
    }
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.url-error-hint {
  margin: $space-1 0 0;
  font-size: $font-size-xs;
  line-height: 1.5;
  color: $color-danger;
}

.url-import-notice {
  margin-top: $space-2;
  padding: $space-3 $space-4;
  background: $color-bg;
  border: 1px solid var(--app-border-light, $color-border);
  border-left: 3px solid $color-secondary;
  border-radius: $radius-sm;
}

.url-import-notice-title {
  margin: 0 0 $space-1;
  font-size: $font-size-xs;
  font-weight: 600;
  color: $color-text;
}

.url-import-notice-desc {
  margin: 0;
  font-size: $font-size-xs;
  line-height: 1.6;
  color: $color-text-secondary;
}
</style>
