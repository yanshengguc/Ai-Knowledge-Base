<template>
  <section class="chapter-self-check" :aria-label="t('learning.title')" :aria-busy="loading">
    <div class="self-check-head">
      <h4>{{ t('learning.title') }}</h4>
      <el-button
        v-if="hasSources"
        type="primary"
        size="small"
        :loading="loading"
        @click="generate"
      >
        {{ result ? t('learning.another') : failed ? t('common.retry') : t('learning.generate') }}
      </el-button>
    </div>

    <p v-if="!hasSources" class="self-check-hint">{{ t('learning.empty') }}</p>
    <template v-else>
      <p class="self-check-hint">{{ t('learning.thinkFirst') }}</p>
      <p v-if="loading" class="self-check-status" role="status">{{ t('learning.generating') }}</p>
      <p v-if="failed" class="self-check-error" role="alert">{{ errorMessage }}</p>

      <template v-if="result">
        <p class="self-check-question">{{ result.question }}</p>
        <el-button
          size="small"
          :aria-expanded="answerVisible"
          @click="answerVisible = !answerVisible"
        >
          {{ answerVisible ? t('learning.hideAnswer') : t('learning.showAnswer') }}
        </el-button>

        <div v-if="answerVisible" class="self-check-answer">
          <h5>{{ t('learning.referenceAnswer') }}</h5>
          <p>{{ result.referenceAnswer }}</p>
          <p class="self-check-hint">{{ t('learning.checkSource') }}</p>
        </div>

        <div class="self-check-sources">
          <el-button
            v-for="source in result.sources"
            :key="source.chunkId"
            size="small"
            text
            @click="emit('openSource', source)"
          >
            {{ t('learning.openSource') }}
            <span v-if="result.sources.length > 1" class="self-check-source-index">
              {{ source.chunkIndex != null ? `#${source.chunkIndex}` : `#${source.chunkId}` }}
            </span>
          </el-button>
        </div>
      </template>
    </template>
  </section>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import { generateChapterSelfCheck } from '@/api/learning'
import type { LearningSelfCheck, LearningSource } from '@/api/learning'

const props = defineProps<{ nodeId: number; fileId: number; hasSources: boolean }>()
const emit = defineEmits<{ (event: 'openSource', source: LearningSource): void }>()
const { t } = useI18n()
const userStore = useUserStore()
const loading = ref(false)
const failed = ref(false)
const errorMessage = ref('')
const result = ref<LearningSelfCheck | null>(null)
const answerVisible = ref(false)
let requestSeq = 0
let disposed = false
let sessionContext: AuthContext = getAuthContext()
const unsubscribeAuth = onAuthChange(() => { if (!disposed) reset() })

function reset() {
  requestSeq += 1
  sessionContext = getAuthContext()
  loading.value = false
  failed.value = false
  errorMessage.value = ''
  result.value = null
  answerVisible.value = false
}

function current(seq: number, context: AuthContext) {
  if (disposed || seq !== requestSeq) return false
  if (!isAuthContextCurrent(context)) { reset(); return false }
  return true
}

function onAuthStorage(event: StorageEvent) {
  if (event.storageArea !== localStorage) return
  if ((event.key === 'akb_token' || event.key === null) && !isAuthContextCurrent(sessionContext)) reset()
}

watch(() => [props.nodeId, props.fileId, props.hasSources, userStore.token], reset, { flush: 'sync' })
onMounted(() => window.addEventListener('storage', onAuthStorage))
onBeforeUnmount(() => {
  disposed = true
  unsubscribeAuth()
  requestSeq += 1
  window.removeEventListener('storage', onAuthStorage)
})

async function generate() {
  if (loading.value || !props.hasSources) return
  if (!sessionContext.token || !isAuthContextCurrent(sessionContext)) { reset(); return }
  const context = sessionContext
  const nodeId = props.nodeId
  const fileId = props.fileId
  const seq = ++requestSeq
  loading.value = true
  failed.value = false
  result.value = null
  answerVisible.value = false
  try {
    const { data } = await generateChapterSelfCheck(nodeId)
    if (!current(seq, context)) return
    if (!data || data.nodeId !== nodeId || data.fileId !== fileId
      || !data.question?.trim() || !data.referenceAnswer?.trim()
      || !data.sources?.length || data.sources.some((source) => source.fileId !== fileId)) {
      throw new Error(t('learning.invalidResult'))
    }
    result.value = data
  } catch (error) {
    if (!current(seq, context)) return
    failed.value = true
    errorMessage.value = error instanceof Error ? error.message : t('learning.failed')
  } finally {
    if (current(seq, context)) loading.value = false
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.chapter-self-check {
  margin-bottom: $space-6;
  padding: $space-4;
  border-left: 3px solid $color-primary;
  background: $color-bg;
  color: $color-text;
}

.self-check-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: $space-2;

  h4 { margin: 0; font-size: $font-size-sm; }
}

.self-check-hint, .self-check-status {
  margin: $space-2 0;
  font-size: $font-size-xs;
  color: $color-text-secondary;
  line-height: 1.7;
}

.self-check-question {
  margin: $space-4 0;
  font-size: $font-size-md;
  font-weight: 600;
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.self-check-answer {
  margin-top: $space-3;
  padding-top: $space-3;
  border-top: 1px solid $color-border;

  h5 { margin: 0; font-size: $font-size-sm; }
  p { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; font-size: $font-size-sm; }
  .self-check-hint { font-size: $font-size-xs; }
}

.self-check-sources {
  display: flex;
  flex-wrap: wrap;
  gap: $space-1;
  margin-top: $space-2;
}

.self-check-source-index { margin-left: $space-1; }
.self-check-error { color: $color-danger; font-size: $font-size-sm; overflow-wrap: anywhere; }
</style>
