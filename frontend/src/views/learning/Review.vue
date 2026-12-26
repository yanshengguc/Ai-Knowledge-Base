<template>
  <section class="review-page" :aria-busy="statusLoading || listLoading || detailLoading">
    <header class="review-header">
      <div>
        <div class="review-title-row">
          <h1>{{ t('learning.reviewTitle') }}</h1>
          <span v-if="!statusLoading && !listLoading && !unavailable && !listError" class="review-queue-badge">
            {{ t('learning.reviewQueueCount', { n: reviews.length }) }}
          </span>
        </div>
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
    <div
      v-if="!statusLoading && !listLoading && !unavailable && !listError && !reviews.length && !selectedItem"
      class="review-empty-card"
    >
      <p class="review-empty-title">{{ t('learning.reviewEmptyTitle') }}</p>
      <p class="review-hint">{{ t('learning.reviewEmpty') }}</p>
      <div class="review-actions">
        <el-button size="small" type="primary" @click="router.push('/knowledge')">
          {{ t('learning.reviewGoKnowledge') }}
        </el-button>
        <el-button size="small" @click="router.push('/graph')">
          {{ t('learning.reviewGoGraph') }}
        </el-button>
      </div>
    </div>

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
          <span v-if="item.intervalDays != null || item.repetitions != null" class="review-stage-badge">
            {{ t('learning.reviewStage', { round: item.repetitions ?? 0, days: item.intervalDays ?? 1 }) }}
          </span>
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
              <div class="review-detail-title-row">
                <h2>{{ selectedRecord.title }}</h2>
                <span v-if="selectedIndex >= 0" class="review-progress-badge">
                  {{ t('learning.reviewProgress', { current: selectedIndex + 1, total: reviews.length }) }}
                </span>
                <span
                  v-if="selectedItem.intervalDays != null || selectedItem.repetitions != null"
                  class="review-stage-badge"
                >
                  {{ t('learning.reviewStage', { round: selectedItem.repetitions ?? 0, days: selectedItem.intervalDays ?? 1 }) }}
                </span>
              </div>
              <p class="review-list-file">
                <span>{{ selectedItem.fileName }}</span>
                <button
                  v-if="previewPortal"
                  type="button"
                  class="review-open-source"
                  @click="openReviewSource(selectedItem.fileId, selectedItem.fileName)"
                >
                  {{ t('filePreview.viewOriginal') }}
                </button>
                <el-button
                  size="small"
                  text
                  class="review-ask-chat"
                  @click="askInChat"
                >
                  {{ t('learning.reviewAskChat') }}
                </el-button>
              </p>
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
          <p class="review-shortcut-hint">{{ t('learning.reviewShortcutHint') }}</p>

          <p v-if="savedMessage" class="review-saved" role="status">{{ t('learning.reviewSaved') }}</p>
          <div v-if="savedMessage && selectedItem?.scheduleAvailable === true" class="review-rate-panel">
            <span class="review-rate-label">{{ t('learning.reviewRatePrompt') }}</span>
            <div class="review-rate-actions">
              <el-button
                v-for="opt in ratingOptions"
                :key="opt.rating"
                size="small"
                :type="ratingResult?.recordId === selectedItem.recordId && selectedItem.lastRating === opt.rating ? 'primary' : undefined"
                :disabled="ratingLoading"
                @click="submitRating(opt.rating)"
              >
                {{ opt.label }}
              </el-button>
            </div>
            <p v-if="ratingError" class="review-rate-error" role="alert">{{ ratingError }}</p>
            <p v-if="ratingResult && ratingResult.recordId === selectedItem.recordId" class="review-rate-result" role="status">
              {{ t('learning.reviewNextScheduled', { days: ratingResult.intervalDays, date: displayTime(ratingResult.nextReviewAt) }) }}
            </p>
          </div>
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
              <div v-for="source in selectedRecord.sources" :key="`${source.fileId}:${source.chunkId}`" class="review-source-item">
                <p class="review-hint review-source-head">
                  <span>{{ source.fileName }} · #{{ source.chunkId }}</span>
                  <button
                    v-if="previewPortal"
                    type="button"
                    class="review-open-source"
                    @click="openReviewSource(source.fileId, source.fileName || selectedItem.fileName, source.content, selectedRecord.title)"
                  >
                    {{ t('learning.openSource') }}
                  </button>
                </p>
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
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import router from '@/router'
import { useUserStore } from '@/stores/user'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import {
  getLearningAttemptsStatus, getLearningRecord, listDueLearningReviews, rateLearningReview, revealLearningRecordReference,
} from '@/api/learning'
import type {
  LearningAnswerAttempt, LearningRecord, LearningReviewItem, LearningReviewSchedule, ReviewRating,
} from '@/api/learning'
import LearningAnswerAttempts from '@/features/learning/LearningAnswerAttempts.vue'
import LearningCriteria from '@/features/learning/LearningCriteria.vue'
import LearningFeedback from '@/features/learning/LearningFeedback.vue'

const { t } = useI18n()
const previewPortal = inject<((opts: {
  id: number
  fileName?: string
  locate?: { content: string; query: string }
}) => void) | null>('aikb-preview-portal', null)

function openReviewSource(fileId: number, fileName?: string | null, content?: string, query?: string) {
  if (!previewPortal || !fileId) return
  previewPortal({
    id: fileId,
    fileName: fileName || undefined,
    locate: content ? { content, query: query || fileName || '' } : undefined,
  })
}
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
const ratingLoading = ref(false)
const ratingError = ref('')
const ratingResult = ref<LearningReviewSchedule | null>(null)
const nextReview = computed(() => reviews.value.find(item => item.recordId !== selectedItem.value?.recordId))
const selectedIndex = computed(() => {
  if (!selectedItem.value) return -1
  return reviews.value.findIndex(item => item.recordId === selectedItem.value?.recordId)
})
let statusSeq = 0
let listSeq = 0
let openSeq = 0
let referenceSeq = 0
let rateSeq = 0
interface ActiveRate {
  seq: number
  openSeq: number
  recordId: number
  context: AuthContext
}
let activeRate: ActiveRate | null = null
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
  rateSeq += 1
  activeRate = null
  referenceLoading.value = false
  referenceError.value = ''
  ratingLoading.value = false
  ratingError.value = ''
  ratingResult.value = null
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
  rateSeq += 1
  activeRate = null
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
  ratingLoading.value = false
  ratingError.value = ''
  ratingResult.value = null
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
  rateSeq += 1
  activeRate = null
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
  ratingLoading.value = false
  ratingError.value = ''
  ratingResult.value = null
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

function previewIntervalDays(item: LearningReviewItem, rating: ReviewRating, easeFactor = 2.5): number {
  const prevInterval = item.intervalDays ?? 0
  const prevReps = item.repetitions ?? 0
  let days: number
  if (rating === 'again') {
    days = 1
  } else if (rating === 'hard') {
    days = Math.max(1, Math.round(Math.max(1, prevInterval) * 1.2))
  } else if (rating === 'good') {
    if (prevReps === 0) days = 1
    else if (prevReps === 1) days = 3
    else if (prevReps === 2) days = 7
    else if (prevReps === 3) days = 15
    else days = Math.max(1, Math.round(prevInterval * easeFactor))
  } else {
    if (prevReps === 0) days = 4
    else days = Math.max(4, Math.round(Math.max(1, prevInterval) * easeFactor * 1.3))
  }
  return Math.min(365, Math.max(1, days))
}

const ratingOptions = computed(() => {
  const item = selectedItem.value
  if (!item) return []
  const ease = ratingResult.value?.recordId === item.recordId && typeof ratingResult.value.easeFactor === 'number'
    ? ratingResult.value.easeFactor
    : 2.5
  return [
    { rating: 'again' as const, label: t('learning.reviewRateAgain', { days: previewIntervalDays(item, 'again', ease) }) },
    { rating: 'hard' as const, label: t('learning.reviewRateHard', { days: previewIntervalDays(item, 'hard', ease) }) },
    { rating: 'good' as const, label: t('learning.reviewRateGood', { days: previewIntervalDays(item, 'good', ease) }) },
    { rating: 'easy' as const, label: t('learning.reviewRateEasy', { days: previewIntervalDays(item, 'easy', ease) }) },
  ]
})

async function submitRating(rating: ReviewRating) {
  const item = selectedItem.value
  if (!item || item.scheduleAvailable !== true || ratingLoading.value || disposed) return
  if (!isAuthContextCurrent(sessionContext)) {
    void initialize()
    return
  }
  const op: ActiveRate = {
    seq: ++rateSeq,
    openSeq,
    recordId: item.recordId,
    context: sessionContext,
  }
  activeRate = op
  ratingLoading.value = true
  ratingError.value = ''
  try {
    const { data } = await rateLearningReview(item.recordId, rating)
    if (
      disposed
      || activeRate !== op
      || op.seq !== rateSeq
      || op.openSeq !== openSeq
      || selectedItem.value?.recordId !== op.recordId
      || !authCurrent(op.context)
    ) return
    if (!data || data.recordId !== op.recordId || typeof data.intervalDays !== 'number' || typeof data.nextReviewAt !== 'string') {
      throw new Error(t('learning.reviewRateFailed'))
    }
    ratingResult.value = data
    if (selectedItem.value && selectedItem.value.recordId === op.recordId) {
      selectedItem.value = {
        ...selectedItem.value,
        intervalDays: data.intervalDays,
        repetitions: data.repetitions,
        lastRating: data.lastRating,
      }
    }
    const idx = reviews.value.findIndex(r => r.recordId === op.recordId)
    if (idx >= 0) {
      reviews.value[idx] = {
        ...reviews.value[idx],
        intervalDays: data.intervalDays,
        repetitions: data.repetitions,
        lastRating: data.lastRating,
      }
    }
  } catch (error) {
    if (
      !disposed
      && activeRate === op
      && op.seq === rateSeq
      && op.openSeq === openSeq
      && selectedItem.value?.recordId === op.recordId
      && authCurrent(op.context)
    ) {
      ratingError.value = error instanceof Error ? error.message : t('learning.reviewRateFailed')
    }
  } finally {
    if (
      !disposed
      && activeRate === op
      && op.seq === rateSeq
      && op.openSeq === openSeq
      && selectedItem.value?.recordId === op.recordId
      && isAuthContextCurrent(op.context)
    ) {
      ratingLoading.value = false
      activeRate = null
    } else if (activeRate === op) {
      activeRate = null
    }
  }
}

function askInChat() {
  const item = selectedItem.value
  const record = selectedRecord.value
  if (!item || !record) return
  const qText = `${record.title ? `${record.title}：` : ''}${record.question}`.slice(0, 1800)
  void router.push({
    path: '/chat',
    query: {
      knowledgeId: String(item.knowledgeId),
      q: qText,
    },
  })
}

function onAuthStorage(event: StorageEvent) {
  if (event.storageArea !== localStorage) return
  // A clear ends the previous session even if the same token was already restored.
  if (!isAuthContextCurrent(sessionContext)
    && ((event.key === null && sessionContext.token) || event.key === 'akb_token')) {
    void initialize()
  }
}

function isEditableTarget(target: EventTarget | null): boolean {
  if (!target || typeof target !== 'object') return false
  const el = target as { tagName?: string; isContentEditable?: boolean }
  if (el.isContentEditable) return true
  const tag = el.tagName?.toUpperCase()
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT'
}

function onReviewKeydown(event: KeyboardEvent) {
  if (disposed || event.defaultPrevented) return
  if (event.ctrlKey || event.metaKey || event.altKey) return
  if (isEditableTarget(event.target)) return
  if (!selectedRecord.value) return

  const key = event.key?.toLowerCase()
  if (key === 'n') {
    if (savedMessage.value && !listLoading.value && !listError.value && !detailLoading.value && !referenceLoading.value && nextReview.value) {
      event.preventDefault()
      openNextReview()
    }
  } else if (key === 'a') {
    event.preventDefault()
    answerVisible.value = !answerVisible.value
  } else if (key === 'e') {
    if (!referenceLoading.value) {
      event.preventDefault()
      void toggleExplanation()
    }
  }
}

watch(() => userStore.token, (value) => {
  if ((value || null) !== sessionContext.token) void initialize()
})
onMounted(() => {
  window.addEventListener('storage', onAuthStorage)
  window.addEventListener('keydown', onReviewKeydown)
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
  rateSeq += 1
  activeRate = null
  window.removeEventListener('storage', onAuthStorage)
  window.removeEventListener('keydown', onReviewKeydown)
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;
.review-page { max-width: 1100px; margin: 0 auto; }
.review-header, .review-detail-head { display: flex; flex-wrap: wrap; align-items: flex-start; justify-content: space-between; gap: $space-3; }
.review-header { padding-bottom: $space-4; border-bottom: 1px solid var(--app-border-light); margin-bottom: $space-4; h1 { margin: 0; font-family: $font-family-display; font-size: 22px; font-weight: 600; letter-spacing: -0.015em; } }
.review-title-row { display: flex; flex-wrap: wrap; align-items: center; gap: $space-2; }
.review-queue-badge, .review-progress-badge { display: inline-flex; align-items: center; padding: 2px 8px; border: 1px solid var(--app-border-light); border-radius: 999px; background: $color-bg; color: $color-primary; font-size: 11px; font-weight: 600; font-variant-numeric: tabular-nums; }
.review-stage-badge { display: inline-flex; align-items: center; padding: 1px 7px; border: 1px solid var(--app-border-light); border-radius: 999px; background: $color-muted; color: $color-text-secondary; font-size: 11px; font-variant-numeric: tabular-nums; }
.review-ask-chat { margin-left: $space-1; padding-inline: 6px; }
.review-rate-panel { margin: $space-2 0 $space-3; padding: $space-2 $space-3; border: 1px solid var(--app-border-light); border-radius: $radius-sm; background: $color-bg; display: flex; flex-direction: column; gap: $space-2; }
.review-rate-label { font-size: $font-size-xs; color: $color-text-secondary; }
.review-rate-actions { display: flex; flex-wrap: wrap; gap: $space-2; }
.review-rate-error { margin: 0; color: $color-danger; font-size: $font-size-xs; }
.review-rate-result { margin: 0; color: $color-success; font-size: $font-size-xs; }
.review-empty-card { display: flex; flex-direction: column; gap: $space-2; padding: $space-6; background: $color-bg-card; border: 1px solid var(--app-border-light); border-left: 3px solid $color-primary; border-radius: $radius-md; box-shadow: $shadow-card; }
.review-empty-title { margin: 0; font-family: $font-family-serif; font-size: $font-size-md; font-weight: 600; color: $color-text; }
.review-detail-title-row { display: flex; flex-wrap: wrap; align-items: center; gap: $space-2; }
.review-shortcut-hint { margin: $space-2 0 0; color: $color-text-muted; font-size: 11px; line-height: 1.5; }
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
.review-source-item { padding: $space-2 0; border-top: 1px dashed var(--app-border-light); }
.review-source-head { display: flex; align-items: center; justify-content: space-between; gap: $space-2; }
.review-open-source { margin-left: $space-2; padding: 1px 7px; border: 1px solid var(--app-border-light); border-radius: 3px; background: $color-bg-card; color: $color-primary; font-size: 11px; cursor: pointer; }
.review-open-source:hover { border-color: $color-primary; background: $color-primary-light; }
@media (max-width: 720px) { .review-layout { grid-template-columns: minmax(0, 1fr); } .review-detail { padding: $space-4; } }
</style>
