<template>
  <section class="review-page" :aria-busy="statusLoading || listLoading || detailLoading">
    <header class="review-header">
      <div>
        <h1>{{ t('learning.reviewTitle') }}</h1>
        <p class="review-hint">{{ t('learning.reviewExplain') }}</p>
      </div>
      <el-button :disabled="statusLoading || listLoading" @click="refreshReviews">
        {{ t('learning.reviewRefresh') }}
      </el-button>
    </header>

    <p v-if="statusLoading || listLoading" class="review-hint" role="status">{{ t('learning.reviewLoading') }}</p>
    <div v-if="!statusLoading && unavailable" class="review-message">
      <p class="review-hint">{{ t('learning.reviewUnavailable') }}</p>
      <el-button size="small" @click="initialize">{{ t('learning.reviewRetry') }}</el-button>
    </div>
    <div v-if="listError" class="review-message" role="alert">
      <p>{{ listError }}</p>
      <el-button size="small" @click="refreshReviews">{{ t('learning.reviewRetry') }}</el-button>
    </div>
    <p v-if="!statusLoading && !listLoading && !unavailable && !listError && !reviews.length" class="review-hint">
      {{ t('learning.reviewEmpty') }}
    </p>

    <div v-if="reviews.length || selectedItem" class="review-layout" :class="{ 'review-layout--single': !reviews.length }">
      <nav v-if="reviews.length" class="review-list" :aria-label="t('learning.reviewTitle')">
        <el-button
          v-for="item in reviews"
          :key="item.recordId"
          class="review-list-item"
          :aria-current="selectedItem?.recordId === item.recordId ? 'true' : undefined"
          @click="openReview(item)"
        >
          <span class="review-list-title">{{ t('learning.reviewItem', { id: item.recordId }) }} · {{ item.title }}</span>
          <span class="review-list-file">{{ item.fileName }}</span>
          <span class="review-list-time">{{ t('learning.reviewDueAt') }}：{{ displayTime(item.dueAt) }}</span>
        </el-button>
      </nav>

      <article v-if="selectedItem" class="review-detail">
        <p v-if="detailLoading" class="review-hint" role="status">{{ t('learning.reviewOpenLoading') }}</p>
        <div v-if="openError" class="review-message" role="alert">
          <p>{{ openError }}</p>
          <el-button size="small" @click="retryOpen">{{ t('learning.reviewRetry') }}</el-button>
        </div>

        <template v-if="selectedRecord">
          <div class="review-detail-head">
            <div>
              <h2>{{ selectedRecord.title }}</h2>
              <p class="review-list-file">{{ selectedItem.fileName }}</p>
            </div>
            <div class="review-times">
              <span>{{ t('learning.reviewLastAnsweredAt') }}：{{ displayTime(selectedItem.lastAnsweredAt) }}</span>
              <span>{{ t('learning.reviewDueAt') }}：{{ displayTime(selectedItem.dueAt) }}</span>
            </div>
          </div>

          <p class="review-question">{{ selectedRecord.question }}</p>
          <p v-if="selectedRecord.sourceState === 'changed'" class="review-source-warning" role="status">
            {{ t('learning.reviewSourceChanged') }}
          </p>

          <div class="review-actions">
            <el-button size="small" @click="answerVisible = !answerVisible">
              {{ answerVisible ? t('learning.reviewHideAnswer') : t('learning.reviewShowAnswer') }}
            </el-button>
            <el-button size="small" :disabled="referenceLoading" @click="toggleExplanation">
              {{ referenceLoading ? t('learning.reviewExplanationLoading') : explanationVisible ? t('learning.reviewHideExplanation') : t('learning.reviewShowExplanation') }}
            </el-button>
            <el-button size="small" @click="attemptsVisible = !attemptsVisible">
              {{ attemptsVisible ? t('learning.reviewHideAttempts') : t('learning.reviewAttempts') }}
            </el-button>
          </div>

          <p v-if="savedMessage" class="review-saved" role="status">{{ t('learning.reviewSaved') }}</p>
          <div v-if="savedMessage" class="review-actions">
            <el-button size="small" type="primary"
              :disabled="listLoading || !!listError || detailLoading || referenceLoading || !nextReview"
              @click="openNextReview">
              {{ t('learning.reviewNext') }}
            </el-button>
            <p v-if="!listLoading && !listError && !reviews.length" class="review-hint" role="status">
              {{ t('learning.reviewFinished') }}
            </p>
          </div>
          <p v-if="referenceError" class="review-message" role="alert">
            {{ referenceError }}
            <el-button size="small" @click="toggleExplanation">{{ t('learning.reviewRetry') }}</el-button>
          </p>
          <p v-if="answerVisible" class="review-old-answer">{{ selectedRecord.answer }}</p>
          <div v-if="explanationVisible" class="review-explanation">
            <p class="review-hint">{{ t('learning.reviewExplanationHistory') }}</p>
            <p v-if="selectedRecord.referenceAnswer">{{ selectedRecord.referenceAnswer }}</p>
            <p v-else class="review-hint">{{ t('learning.reviewExplanationEmpty') }}</p>
            <LearningCriteria :key="selectedRecord.id" :state="selectedRecord.criteriaState" :criteria="selectedRecord.criteria" :sources="selectedRecord.sources" />
            <LearningFeedback :key="selectedRecord.id" :record="selectedRecord" />
            <p class="review-hint">{{ t('learning.checkSource') }}</p>
            <details>
              <summary>{{ t('learning.recordsSources') }}</summary>
              <div v-for="source in selectedRecord.sources" :key="`${source.fileId}:${source.chunkId}`">
                <p class="review-hint">{{ source.fileName }} · #{{ source.chunkId }}</p>
                <p>{{ source.content }}</p>
              </div>
            </details>
          </div>

          <LearningAnswerAttempts
            :key="`${selectedRecord.userId}:${selectedRecord.id}`"
            :record="selectedRecord"
            :hide-history="!attemptsVisible"
            @saved="onAnswerSaved"
          />
        </template>
      </article>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import {
  getLearningAttemptsStatus, getLearningRecord, listDueLearningReviews, revealLearningRecordReference,
} from '@/api/learning'
import type { LearningAnswerAttempt, LearningRecord, LearningReviewItem } from '@/api/learning'
import LearningAnswerAttempts from '@/features/learning/LearningAnswerAttempts.vue'
import LearningCriteria from '@/features/learning/LearningCriteria.vue'
import LearningFeedback from '@/features/learning/LearningFeedback.vue'

const { t } = useI18n()
const userStore = useUserStore()
const reviews = ref<LearningReviewItem[]>([])
const selectedItem = ref<LearningReviewItem | null>(null)
const selectedRecord = ref<LearningRecord | null>(null)
const statusLoading = ref(false)
const listLoading = ref(false)
const detailLoading = ref(false)
const referenceLoading = ref(false)
const statusReady = ref(false)
const unavailable = ref(false)
const listError = ref('')
const openError = ref('')
const referenceError = ref('')
const answerVisible = ref(false)
const explanationVisible = ref(false)
const attemptsVisible = ref(false)
const savedMessage = ref(false)
const nextReview = computed(() => reviews.value.find(item => item.recordId !== selectedItem.value?.recordId))
let statusSeq = 0
let listSeq = 0
let openSeq = 0
let referenceSeq = 0
let disposed = false
let sessionContext: AuthContext = getAuthContext()

type ReadChannel = 'status' | 'list' | 'detail'
const reads = new Map<ReadChannel, AbortController>()

function startRead(channel: ReadChannel) {
  reads.get(channel)?.abort()
  const controller = new AbortController()
  reads.set(channel, controller)
  return controller.signal
}

function cancelReads() {
  for (const controller of reads.values()) controller.abort()
  reads.clear()
}

const unsubscribeAuth = onAuthChange((context) => {
  const hadReads = reads.size > 0
  cancelReads()
  referenceSeq += 1
  referenceLoading.value = false
  referenceError.value = ''
  if (!disposed && (hadReads || !context.token || (!sessionContext.token && !!context.token))) {
    void initialize()
  }
})

function displayTime(value: string) {
  return value.replace('T', ' ')
}

function validReview(item: LearningReviewItem): boolean {
  return !!item && Number.isSafeInteger(item.recordId) && item.recordId > 0
    && Number.isSafeInteger(item.knowledgeId) && item.knowledgeId > 0
    && Number.isSafeInteger(item.fileId) && item.fileId > 0
    && typeof item.fileName === 'string' && typeof item.title === 'string' && typeof item.question === 'string'
    && typeof item.lastAnsweredAt === 'string' && typeof item.dueAt === 'string'
}

function validRecord(record: LearningRecord, item: LearningReviewItem): boolean {
  return !!record && record.id === item.recordId && record.fileId === item.fileId
    && Number.isSafeInteger(record.userId) && record.userId > 0
    && typeof record.question === 'string' && record.question.trim().length > 0
    && record.answer !== null && typeof record.answer === 'string'
    && Array.isArray(record.sources) && record.sources.length > 0
}

function authCurrent(context: AuthContext) {
  if (isAuthContextCurrent(context)) return true
  if (!isAuthContextCurrent(sessionContext)) void initialize()
  return false
}

function resetSelection() {
  selectedItem.value = null
  selectedRecord.value = null
  detailLoading.value = false
  referenceLoading.value = false
  openError.value = ''
  referenceError.value = ''
  answerVisible.value = false
  explanationVisible.value = false
  attemptsVisible.value = false
  savedMessage.value = false
}

async function initialize() {
  cancelReads()
  const context = getAuthContext()
  sessionContext = context
  const seq = ++statusSeq
  listSeq += 1
  openSeq += 1
  referenceSeq += 1
  reviews.value = []
  statusReady.value = false
  statusLoading.value = false
  listLoading.value = false
  unavailable.value = false
  listError.value = ''
  resetSelection()
  if (!context.token) return

  statusLoading.value = true
  const signal = startRead('status')
  try {
    const { data } = await getLearningAttemptsStatus(signal)
    if (signal.aborted || disposed || seq !== statusSeq || !authCurrent(context)) return
    statusReady.value = true
    unavailable.value = data !== true
    if (!unavailable.value) await loadReviews()
  } catch (error) {
    if (!signal.aborted && !disposed && seq === statusSeq && authCurrent(context)) {
      listError.value = error instanceof Error ? error.message : t('learning.reviewLoadFailed')
    }
  } finally {
    if (seq === statusSeq) reads.delete('status')
    if (!disposed && seq === statusSeq && isAuthContextCurrent(context)) statusLoading.value = false
  }
}

async function loadReviews() {
  const context = sessionContext
  if (!isAuthContextCurrent(context)) {
    void initialize()
    return
  }
  const seq = ++listSeq
  const signal = startRead('list')
  listLoading.value = true
  listError.value = ''
  try {
    const { data } = await listDueLearningReviews(signal)
    if (signal.aborted || disposed || seq !== listSeq || !authCurrent(context)) return
    if (!Array.isArray(data) || data.some((item) => !validReview(item))) throw new Error(t('learning.reviewLoadFailed'))
    reviews.value = data.slice(0, 20)
  } catch (error) {
    if (!signal.aborted && !disposed && seq === listSeq && authCurrent(context)) {
      listError.value = error instanceof Error ? error.message : t('learning.reviewLoadFailed')
    }
  } finally {
    if (seq === listSeq) reads.delete('list')
    if (!disposed && seq === listSeq && isAuthContextCurrent(context)) listLoading.value = false
  }
}

function refreshReviews() {
  if (statusLoading.value || listLoading.value || disposed) return
  if (!isAuthContextCurrent(sessionContext)) {
    void initialize()
    return
  }
  if (!statusReady.value || unavailable.value) void initialize()
  else void loadReviews()
}

async function openReview(item: LearningReviewItem) {
  if (disposed) return
  if (!isAuthContextCurrent(sessionContext)) {
    void initialize()
    return
  }
  const seq = ++openSeq
  const signal = startRead('detail')
  referenceSeq += 1
  selectedItem.value = item
  selectedRecord.value = null
  detailLoading.value = true
  referenceLoading.value = false
  openError.value = ''
  referenceError.value = ''
  answerVisible.value = false
  explanationVisible.value = false
  attemptsVisible.value = false
  savedMessage.value = false
  const context = sessionContext
  try {
    const { data } = await getLearningRecord(item.recordId, signal)
    if (signal.aborted || disposed || seq !== openSeq || selectedItem.value?.recordId !== item.recordId || !authCurrent(context)) return
    if (!validRecord(data, item)) throw new Error(t('learning.reviewRecordInvalid'))
    selectedRecord.value = data
  } catch (error) {
    if (!signal.aborted && !disposed && seq === openSeq && selectedItem.value?.recordId === item.recordId && authCurrent(context)) {
      openError.value = error instanceof Error ? error.message : t('learning.reviewOpenFailed')
    }
  } finally {
    if (seq === openSeq) reads.delete('detail')
    if (!disposed && seq === openSeq && selectedItem.value?.recordId === item.recordId && isAuthContextCurrent(context)) detailLoading.value = false
  }
}

function retryOpen() {
  if (selectedItem.value) void openReview(selectedItem.value)
}

function openNextReview() {
  if (!savedMessage.value || listLoading.value || listError.value || detailLoading.value || referenceLoading.value) return
  if (nextReview.value) void openReview(nextReview.value)
}

async function toggleExplanation() {
  const item = selectedItem.value
  const record = selectedRecord.value
  if (!item || !record || referenceLoading.value) return
  if (!isAuthContextCurrent(sessionContext)) {
    void initialize()
    return
  }
  if (explanationVisible.value) {
    explanationVisible.value = false
    return
  }
  if (record.referenceRevealed) {
    explanationVisible.value = true
    return
  }
  const seq = ++referenceSeq
  const context = sessionContext
  referenceLoading.value = true
  referenceError.value = ''
  try {
    const { data } = await revealLearningRecordReference(record.id)
    if (disposed || seq !== referenceSeq || selectedItem.value?.recordId !== item.recordId || !authCurrent(context)) return
    if (!validRecord(data, item) || data.userId !== record.userId || !data.referenceRevealed || typeof data.referenceAnswer !== 'string') {
      throw new Error(t('learning.reviewExplanationFailed'))
    }
    selectedRecord.value = data
    explanationVisible.value = true
  } catch (error) {
    if (!disposed && seq === referenceSeq && selectedItem.value?.recordId === item.recordId && authCurrent(context)) {
      referenceError.value = error instanceof Error ? error.message : t('learning.reviewExplanationFailed')
    }
  } finally {
    if (!disposed && seq === referenceSeq && selectedItem.value?.recordId === item.recordId && isAuthContextCurrent(context)) referenceLoading.value = false
  }
}

function onAnswerSaved(attempt: LearningAnswerAttempt) {
  if (disposed || !selectedRecord.value || attempt.recordId !== selectedRecord.value.id || !authCurrent(sessionContext)) return
  savedMessage.value = true
  void loadReviews()
}

function onAuthStorage(event: StorageEvent) {
  if (event.storageArea !== localStorage) return
  // A clear ends the previous session even if the same token was already restored.
  if (!isAuthContextCurrent(sessionContext)
    && ((event.key === null && sessionContext.token) || event.key === 'akb_token')) {
    void initialize()
  }
}

watch(() => userStore.token, (value) => {
  if ((value || null) !== sessionContext.token) void initialize()
})
onMounted(() => {
  window.addEventListener('storage', onAuthStorage)
  void initialize()
})
onBeforeUnmount(() => {
  disposed = true
  unsubscribeAuth()
  cancelReads()
  statusSeq += 1
  listSeq += 1
  openSeq += 1
  referenceSeq += 1
  window.removeEventListener('storage', onAuthStorage)
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;
.review-page { max-width: 1100px; margin: 0 auto; }
.review-header, .review-detail-head { display: flex; flex-wrap: wrap; align-items: flex-start; justify-content: space-between; gap: $space-3; }
.review-header { padding-bottom: $space-4; border-bottom: 1px solid var(--app-border-light); margin-bottom: $space-4; h1 { margin: 0; font-family: $font-family-display; font-size: 22px; font-weight: 600; letter-spacing: -0.015em; } }
.review-hint, .review-list-file, .review-list-time, .review-times { color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; }
.review-layout { display: grid; grid-template-columns: minmax(220px, 300px) minmax(0, 1fr); gap: $space-4; align-items: start; }
.review-layout--single { grid-template-columns: minmax(0, 1fr); }
.review-list { display: grid; gap: $space-2; }
.review-list-item { display: flex; flex-direction: column; align-items: flex-start; height: auto; margin: 0; padding: $space-3; white-space: normal; text-align: left; background: $color-bg-card; border: 1px solid var(--app-border-light); border-radius: $radius-sm; box-shadow: $shadow-card; transition: border-color $transition-fast, background-color $transition-fast; }
.review-list-item :deep(> span) { display: flex; flex-direction: column; align-items: flex-start; gap: $space-1; width: 100%; }
.review-list-item[aria-current='true'] { background: $color-primary-light; border-color: $color-primary; }
.review-list-title { width: 100%; overflow-wrap: anywhere; font-size: $font-size-sm; }
.review-list-file, .review-list-time { width: 100%; overflow-wrap: anywhere; }
.review-detail { min-width: 0; padding: $space-6; background: $color-bg-card; border: 1px solid var(--app-border-light); border-radius: $radius-md; box-shadow: $shadow-card; }
.review-detail-head h2 { margin: 0; font-size: $font-size-md; }
.review-times { display: grid; overflow-wrap: anywhere; }
.review-question, .review-old-answer, .review-explanation p { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }
.review-question { margin: $space-4 0; font-size: $font-size-sm; font-weight: 600; }
.review-old-answer, .review-explanation { padding: $space-3 $space-4; background: $color-bg; border: 1px solid var(--app-border-light); border-radius: $radius-sm; }
.review-explanation { margin-top: $space-3; }
.review-source-warning, .review-saved { padding: $space-2; background: $color-primary-light; color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; }
.review-actions { display: flex; flex-wrap: wrap; gap: $space-2; }
.review-message { margin: $space-3 0; color: $color-danger; font-size: $font-size-sm; overflow-wrap: anywhere; }
.review-message .el-button { margin-left: $space-2; }
@media (max-width: 720px) { .review-layout { grid-template-columns: minmax(0, 1fr); } .review-detail { padding: $space-4; } }
</style>
