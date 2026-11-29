<template>
  <section v-if="eligible && (enabled || statusLoading || statusError)" class="learning-feedback" :aria-busy="statusLoading || busy || questionBusy">
    <h5>{{ t('learning.feedbackTitle') }}</h5>
    <p class="feedback-hint">{{ t('learning.feedbackCaution') }}</p>
    <p v-if="(feedback?.sourceState || props.record.sourceState) === 'changed'" class="feedback-hint" role="status">
      {{ t('learning.feedbackSourceChanged') }}
    </p>
    <p v-if="statusLoading" class="feedback-hint" role="status">{{ t('learning.feedbackChecking') }}</p>
    <div v-else-if="statusError" class="feedback-error" role="alert">
      <span>{{ statusError }}</span>
      <el-button size="small" text @click="loadStatus">{{ t('common.retry') }}</el-button>
    </div>
    <template v-else-if="enabled">
      <p v-if="historyMode && !historyAvailable" class="feedback-hint" role="status">{{ t('learning.feedbackHistoryUnavailable') }}</p>
      <p v-if="historyMode && jobState && jobState !== 'SUCCEEDED'" class="feedback-hint" role="status">{{ t(jobState === 'PENDING' ? 'learning.feedbackHistoryPending' : 'learning.feedbackHistoryUnknown') }}</p>
      <p v-if="!feedback && !errorMessage && !jobState && !busy" class="feedback-hint">{{ t(historyMode ? 'learning.feedbackHistoryIntro' : 'learning.feedbackNotSaved') }}</p>
      <el-button v-if="canGenerate" size="small" type="primary" :disabled="busy" @click="generate">
        {{ busy ? t('learning.feedbackGenerating') : historyMode ? t('learning.feedbackHistoryGenerate') : errorMessage ? t('learning.feedbackRetry') : t('learning.feedbackGenerate') }}
      </el-button>
      <el-button v-if="historyMode && historyAvailable" size="small" :disabled="busy || questionBusy" @click="refreshSaved">{{ t('learning.feedbackHistoryRefresh') }}</el-button>
      <p v-if="errorMessage" class="feedback-error" role="alert">{{ errorMessage }}</p>

      <div v-if="feedback" class="feedback-result" aria-live="polite">
        <p class="feedback-overall"><strong>{{ t(`learning.feedbackOverall.${feedback.overall}`) }}</strong></p>
        <p>{{ feedback.summary }}</p>
        <ol class="feedback-items">
          <li v-for="item in feedback.items" :key="item.criterionIndex">
            <p class="feedback-point">{{ item.point }}</p>
            <p class="feedback-status">{{ t(`learning.feedbackStatus.${item.status}`) }}</p>
            <p class="feedback-label">{{ t('learning.feedbackAnswerQuote') }}</p>
            <blockquote>{{ item.answerQuote || t('learning.feedbackNoAnswerQuote') }}</blockquote>
            <p class="feedback-label">{{ t('learning.feedbackSourceQuote') }}</p>
            <blockquote>{{ item.sourceQuote }}</blockquote>
            <p>{{ item.reason }}</p>
          </li>
        </ol>
        <p v-if="feedback.followUp" class="feedback-follow-up"><strong>{{ t('learning.feedbackFollowUp') }}</strong> {{ feedback.followUp }}</p>
        <p class="feedback-hint">{{ t(historyMode ? 'learning.feedbackHistorySaved' : 'learning.feedbackCurrentPage') }}</p>
        <el-button size="small" :disabled="busy || questionBusy" :type="questioned ? 'primary' : 'default'" :aria-pressed="questioned" @click="toggleQuestioned">
          {{ questioned ? t('learning.feedbackQuestioned') : t('learning.feedbackQuestion') }}
        </el-button>
        <p v-if="questioned" class="feedback-hint" role="status">{{ t(historyMode ? 'learning.feedbackHistoryQuestionSaved' : 'learning.feedbackQuestionCurrentPage') }}</p>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { createLearningFeedback, getLearningFeedbackStatus, getFeedbackHistoryStatus, getSavedFeedback, generateSavedFeedback, saveFeedbackQuestioned } from '@/api/learning'
import type { LearningFeedback, LearningFeedbackOverall, LearningFeedbackItemStatus, LearningRecord, SavedLearningFeedback } from '@/api/learning'
import { useUserStore } from '@/stores/user'
import { getToken, getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import { createRequestId } from '@/utils/requestId'

const props = defineProps<{ record: LearningRecord }>()
const { t } = useI18n()
const userStore = useUserStore()
const enabled = ref(false)
const statusLoading = ref(false)
const statusError = ref('')
const busy = ref(false)
const errorMessage = ref('')
const feedback = ref<LearningFeedback | null>(null)
const questioned = ref(false)
const questionBusy = ref(false)
const historyMode = ref(false)
const historyAvailable = ref(false)
const historyReadConfirmed = ref(false)
const jobState = ref<SavedLearningFeedback['state'] | null>(null)
const pendingRequest = ref<string | null>(null)
const canGenerate = computed(() => !feedback.value && (historyMode.value
  ? historyAvailable.value && historyReadConfirmed.value && !jobState.value && !pendingRequest.value
  : true))
const eligible = computed(() => {
  const record = props.record
  return Number.isSafeInteger(record.id) && record.id > 0
    && Number.isSafeInteger(record.userId) && record.userId > 0
    && typeof record.answer === 'string' && !!record.answer.trim()
    && record.referenceRevealed === true
    && record.criteriaState === 'available'
    && validCriteria(record)
    && (!userStore.id || userStore.id === record.userId)
})

let requestSeq = 0
let statusSeq = 0
let disposed = false
let sessionToken: string | null = null
let sessionContext = getAuthContext()
let unsubscribeAuth: (() => void) | undefined

type ReadChannel = 'status' | 'saved'
const reads = new Map<ReadChannel, AbortController>()
function startRead(channel: ReadChannel) {
  reads.get(channel)?.abort()
  const controller = new AbortController()
  reads.set(channel, controller)
  return controller.signal
}
function ownsRead(channel: ReadChannel, signal: AbortSignal, context: AuthContext, recordId: number, userId: number) {
  return !disposed && !signal.aborted && reads.get(channel)?.signal === signal
    && isAuthContextCurrent(context) && eligible.value
    && recordId === props.record.id && userId === props.record.userId
}
function finishRead(channel: ReadChannel, signal: AbortSignal) {
  if (reads.get(channel)?.signal === signal) reads.delete(channel)
}
function cancelReads() {
  for (const controller of reads.values()) controller.abort()
  reads.clear()
}

const overallValues: LearningFeedbackOverall[] = [
  'acceptable', 'partial', 'conflict', 'insufficient_material', 'criterion_unsupported', 'criterion_out_of_scope', 'needs_review',
]
const itemStatuses: LearningFeedbackItemStatus[] = [
  'supported', 'partial', 'conflict', 'not_addressed', 'criterion_unsupported', 'criterion_out_of_scope', 'needs_review',
]

function validCriteria(record: LearningRecord) {
  const criteria = record.criteria
  if (!Array.isArray(criteria) || criteria.length < 1 || criteria.length > 3 || !Array.isArray(record.sources)) return false
  return criteria.every((criterion) => {
    if (!criterion) return false
    const source = record.sources.find(item => item.chunkId === criterion.chunkId)
    return typeof criterion.point === 'string' && !!criterion.point.trim()
      && Number.isSafeInteger(criterion.chunkId) && criterion.chunkId > 0
      && typeof criterion.quote === 'string' && !!criterion.quote.trim()
      && !!source && typeof source.content === 'string' && source.content.includes(criterion.quote)
  })
}

function active(seq: number, token: string | null, recordId: number, userId: number) {
  return !disposed && seq === requestSeq && token === getToken()
    && recordId === props.record.id && userId === props.record.userId
}

function clearForIdentityChange() {
  cancelReads()
  requestSeq += 1
  statusSeq += 1
  sessionContext = getAuthContext()
  sessionToken = sessionContext.token
  enabled.value = false
  statusLoading.value = false
  statusError.value = ''
  busy.value = false
  errorMessage.value = ''
  feedback.value = null
  questioned.value = false
  questionBusy.value = false
  historyMode.value = false
  historyAvailable.value = false
  historyReadConfirmed.value = false
  jobState.value = null
  pendingRequest.value = null
}

async function loadStatus() {
  if (disposed || !eligible.value || !getToken()) return
  const seq = ++statusSeq
  const context = getAuthContext(), recordId = props.record.id, userId = props.record.userId
  sessionContext = context
  sessionToken = context.token
  const signal = startRead('status')
  const current = () => seq === statusSeq && ownsRead('status', signal, context, recordId, userId)
  statusLoading.value = true
  statusError.value = ''
  enabled.value = false
  try {
    const { data } = await getLearningFeedbackStatus(signal)
    if (!current()) return
    enabled.value = data === true
    if (!enabled.value) return
    const history = await getFeedbackHistoryStatus(signal)
    if (!current()) return
    historyMode.value = history.data.enabled === true
    historyAvailable.value = history.data.available === true
    if (historyMode.value && historyAvailable.value) await refreshSaved()
  } catch (error) {
    if (current()) {
      statusError.value = error instanceof Error ? error.message : t('learning.feedbackStatusFailed')
    }
  } finally {
    if (current()) statusLoading.value = false
    finishRead('status', signal)
  }
}

function pendingKey() { return `aikb.learning.feedback.pending.v1:${props.record.userId}:${props.record.id}` }
function rememberRequest(id: string) {
  pendingRequest.value = id
  try { sessionStorage.setItem(pendingKey(), id) } catch { /* Durable server claim remains the duplicate guard. */ }
}
function adoptSaved(data: SavedLearningFeedback | null) {
  if (data === null) {
    feedback.value = null
    questioned.value = false
    // A failed storage write must not erase the request already sent by this panel.
    try { pendingRequest.value = pendingRequest.value || sessionStorage.getItem(pendingKey()) } catch { /* Retain current in-memory key. */ }
    jobState.value = pendingRequest.value ? 'UNKNOWN' : null
    historyReadConfirmed.value = true
    return
  }
  if (!data || data.recordId !== props.record.id || data.userId !== props.record.userId
    || (userStore.id && data.userId !== userStore.id) || typeof data.requestId !== 'string'
    || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(data.requestId)
    || !['PENDING', 'SUCCEEDED', 'FAILED', 'UNKNOWN'].includes(data.state) || typeof data.questioned !== 'boolean'
    || typeof data.createdAt !== 'string' || !data.createdAt
    || (data.state === 'SUCCEEDED' ? typeof data.completedAt !== 'string' || !validateFeedback(data.feedback)
      : data.feedback !== null || data.questioned)) throw new Error(t('learning.feedbackInvalid'))
  jobState.value = data.state
  feedback.value = data.feedback
  questioned.value = data.questioned
  historyReadConfirmed.value = true
  pendingRequest.value = null
  try { sessionStorage.removeItem(pendingKey()) } catch { /* GET remains authoritative. */ }
}
async function refreshSaved() {
  if (disposed || !eligible.value || !getToken() || !historyMode.value || !historyAvailable.value
    || (busy.value && !reads.has('saved')) || questionBusy.value) return
  const context = getAuthContext(), recordId = props.record.id, userId = props.record.userId
  const signal = startRead('saved')
  const seq = requestSeq
  const current = () => seq === requestSeq && ownsRead('saved', signal, context, recordId, userId)
  busy.value = true
  errorMessage.value = ''
  historyReadConfirmed.value = false
  try {
    const { data } = await getSavedFeedback(recordId, signal)
    if (current()) adoptSaved(data)
  } catch (error) {
    if (current()) errorMessage.value = error instanceof Error ? error.message : t('learning.feedbackFailed')
  } finally {
    if (current()) busy.value = false
    finishRead('saved', signal)
  }
}
async function toggleQuestioned() {
  if (!historyMode.value) { questioned.value = !questioned.value; return }
  if (!feedback.value || jobState.value !== 'SUCCEEDED' || busy.value || questionBusy.value) return
  const token = getToken(), recordId = props.record.id, userId = props.record.userId, desired = !questioned.value
  const seq = ++requestSeq
  questionBusy.value = true
  errorMessage.value = ''
  try {
    const { data } = await saveFeedbackQuestioned(recordId, desired)
    if (active(seq, token, recordId, userId)) {
      if (!data || data.state !== 'SUCCEEDED' || data.questioned !== desired) throw new Error(t('learning.feedbackHistoryQuestionFailed'))
      adoptSaved(data)
    }
  } catch (error) {
    if (active(seq, token, recordId, userId)) errorMessage.value = error instanceof Error ? error.message : t('learning.feedbackHistoryQuestionFailed')
  } finally { if (active(seq, token, recordId, userId)) questionBusy.value = false }
}

function validateFeedback(value: unknown): value is LearningFeedback {
  const record = props.record
  if (!value || typeof value !== 'object') return false
  const result = value as Partial<LearningFeedback>
  if (result.recordId !== record.id || result.userId !== record.userId
    || (userStore.id && result.userId !== userStore.id)
    || typeof result.promptVersion !== 'string' || !result.promptVersion.trim()
    || typeof result.model !== 'string' || !result.model.trim()
    || (result.sourceState !== 'current' && result.sourceState !== 'changed')
    || !overallValues.includes(result.overall as LearningFeedbackOverall)
    || typeof result.summary !== 'string' || !result.summary.trim() || result.summary.length > 1000
    || typeof result.followUp !== 'string' || result.followUp.length > 300
    || !Array.isArray(result.items) || result.items.length !== record.criteria!.length) return false

  const seen = new Set<number>()
  return result.items.every((item, index) => {
    const criterion = record.criteria![index]
    const source = record.sources.find(candidate => candidate.chunkId === criterion.chunkId)
    if (!item || typeof item !== 'object' || !source || seen.has(item.criterionIndex)) return false
    seen.add(item.criterionIndex)
    if (item.criterionIndex !== index + 1 || item.point !== criterion.point || item.chunkId !== criterion.chunkId
      || !itemStatuses.includes(item.status)) return false
    const quoteOptional = item.status === 'not_addressed' || item.status === 'criterion_unsupported'
      || item.status === 'criterion_out_of_scope' || item.status === 'needs_review'
    if (typeof item.answerQuote !== 'string' || item.answerQuote.length > 800
      || typeof item.sourceQuote !== 'string' || item.sourceQuote.length > 800
      || typeof item.reason !== 'string' || !item.reason.trim() || item.reason.length > 1000) return false
    if (!quoteOptional && (!item.answerQuote.trim() || !item.sourceQuote.trim())) return false
    return (!item.answerQuote || record.answer!.includes(item.answerQuote))
      && (!item.sourceQuote || source.content.includes(item.sourceQuote))
  })
}

async function generate() {
  if (!eligible.value || !enabled.value || busy.value || !canGenerate.value) return
  const token = getToken()
  if (!token || token !== sessionToken) {
    clearForIdentityChange()
    void loadStatus()
    return
  }
  const recordId = props.record.id
  const userId = props.record.userId
  const seq = ++requestSeq
  busy.value = true
  errorMessage.value = ''
  try {
    if (historyMode.value) {
      const key = createRequestId()
      rememberRequest(key)
      const { data } = await generateSavedFeedback(recordId, key)
      if (active(seq, token, recordId, userId)) adoptSaved(data)
      return
    }
    const { data } = await createLearningFeedback(recordId)
    if (!active(seq, token, recordId, userId)) return
    if (!validateFeedback(data)) throw new Error(t('learning.feedbackInvalid'))
    feedback.value = data
  } catch (error) {
    if (active(seq, token, recordId, userId)) {
      errorMessage.value = error instanceof Error ? error.message : t('learning.feedbackFailed')
      if (historyMode.value && pendingRequest.value) jobState.value = 'UNKNOWN'
    }
  } finally {
    if (active(seq, token, recordId, userId)) busy.value = false
  }
}

function onAuthStorage(event: StorageEvent) {
  // Preserve legacy synthetic token events; native clear is specific to localStorage.
  if (event.storageArea && event.storageArea !== localStorage) return
  if ((event.key === null && event.storageArea === localStorage && sessionToken)
    || (event.key === 'akb_token' && getToken() !== sessionToken)) {
    clearForIdentityChange()
    if (eligible.value && sessionToken) void loadStatus()
  }
}

watch(
  () => [props.record.id, props.record.userId, userStore.id, userStore.token, eligible.value] as const,
  ([nextRecordId, nextRecordUserId, nextUserId, nextToken, nextEligible], [prevRecordId, prevRecordUserId, prevUserId, prevToken, prevEligible]) => {
    // Same-session profile hydration (null -> record.userId) confirms existing ownership without changing identity.
    if (
      nextRecordId === prevRecordId
      && nextRecordUserId === prevRecordUserId
      && nextToken === prevToken
      && nextEligible === prevEligible
      && prevUserId == null
      && nextUserId === nextRecordUserId
      && isAuthContextCurrent(sessionContext)
    ) {
      return
    }
    clearForIdentityChange()
    if (eligible.value && sessionToken) void loadStatus()
  },
  { flush: 'sync' },
)

onMounted(() => {
  window.addEventListener('storage', onAuthStorage)
  unsubscribeAuth = onAuthChange(() => {
    if (isAuthContextCurrent(sessionContext)) return
    clearForIdentityChange()
    if (eligible.value && sessionToken) void loadStatus()
  })
  sessionContext = getAuthContext()
  sessionToken = sessionContext.token
  if (eligible.value && sessionToken) void loadStatus()
})

onBeforeUnmount(() => {
  disposed = true
  cancelReads()
  requestSeq += 1
  statusSeq += 1
  window.removeEventListener('storage', onAuthStorage)
  unsubscribeAuth?.()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;
.learning-feedback { margin-top: $space-3; padding: $space-3; border: 1px solid $color-border; border-radius: $radius-sm; }
.learning-feedback h5 { margin: 0; font-size: $font-size-sm; }
.feedback-hint, .feedback-label, .feedback-status { color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; }
.feedback-error { color: $color-danger; font-size: $font-size-sm; overflow-wrap: anywhere; }
.feedback-result { margin-top: $space-3; padding-top: $space-2; border-top: 1px solid $color-border; }
.feedback-result p, .feedback-items p { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; }
.feedback-overall { font-size: $font-size-sm; }
.feedback-items { margin: $space-2 0; padding-left: $space-6; }
.feedback-items li { padding: $space-2 0; border-top: 1px solid $color-border; }
.feedback-point { margin-bottom: 0; font-weight: 600; }
.feedback-label { margin-bottom: 0; }
.feedback-status { margin-top: 0; }
blockquote { margin: $space-1 0 $space-2; padding: $space-2; border-left: 2px solid $color-primary; background: $color-bg; white-space: pre-wrap; overflow-wrap: anywhere; font-size: $font-size-xs; }
.feedback-follow-up { padding: $space-2; background: $color-bg; }
</style>
