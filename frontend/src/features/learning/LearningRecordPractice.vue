<template>
  <section class="learning-record-practice" :aria-label="t('learning.recordsTitle')" :aria-busy="busy || statusLoading">
    <div class="record-head">
      <h4>{{ t('learning.recordsTitle') }}</h4>
      <template v-if="available">
        <el-button v-if="hasSources" type="primary" size="small" :disabled="busy" @click="createRecord">
          {{ t('learning.recordsBegin') }}
        </el-button>
        <el-button size="small" :disabled="busy" :aria-expanded="historyOpen" @click="toggleHistory">
          {{ t('learning.recordsRecent') }}
        </el-button>
      </template>
    </div>

    <p v-if="statusLoading" class="record-hint" role="status">{{ t('learning.recordsChecking') }}</p>
    <div v-else-if="!available" class="record-unavailable">
      <p class="record-hint">{{ enabled ? t('learning.recordsUnavailable') : t('learning.recordsDisabled') }}</p>
      <el-button v-if="statusFailed || enabled" size="small" text @click="initialize">{{ t('common.retry') }}</el-button>
    </div>
    <template v-else>
      <p class="record-hint">{{ t('learning.recordsExplain') }}</p>
      <p v-if="!hasSources" class="record-hint">{{ t('learning.empty') }}</p>
      <p v-if="busy" class="record-hint" role="status">{{ t('learning.recordsWorking') }}</p>
      <p v-if="errorMessage" class="record-error" role="alert">{{ errorMessage }}</p>

      <div v-if="historyOpen" class="record-history">
        <p v-if="listLoading" class="record-hint" role="status">{{ t('learning.recordsLoading') }}</p>
        <p v-else-if="listError" class="record-error" role="alert">{{ listError }}</p>
        <p v-else-if="!recent.length" class="record-hint">{{ t('learning.recordsEmpty') }}</p>
        <template v-else>
          <p class="record-hint">{{ t('learning.recordsFilterHint') }}</p>
          <div class="record-history-filters" role="group" :aria-label="t('learning.recordsFilterLabel')">
            <el-button size="small" :type="historyFilter === 'all' ? 'primary' : 'default'" :aria-pressed="historyFilter === 'all'" @click="historyFilter = 'all'">{{ t('learning.recordsFilterAll') }}</el-button>
            <el-button size="small" :type="historyFilter === 'unanswered' ? 'primary' : 'default'" :aria-pressed="historyFilter === 'unanswered'" @click="historyFilter = 'unanswered'">{{ t('learning.recordsFilterUnanswered') }}</el-button>
            <el-button size="small" :type="historyFilter === 'answered' ? 'primary' : 'default'" :aria-pressed="historyFilter === 'answered'" @click="historyFilter = 'answered'">{{ t('learning.recordsFilterAnswered') }}</el-button>
          </div>
          <p v-if="!filteredRecent.length" class="record-hint">{{ t('learning.recordsFilterEmpty') }}</p>
        </template>
        <el-button v-for="item in filteredRecent" :key="item.id" class="record-history-item" text :disabled="busy" @click="loadRecord(item.id)">
          <span>{{ t('learning.recordsItem', { id: item.id, title: item.title }) }}</span>
          <span class="record-history-status">{{ item.answer === null ? t('learning.recordsNotSaved') : t('learning.recordsSaved') }}</span>
        </el-button>
        <el-button size="small" text :disabled="listLoading || busy" @click="reloadRecent">{{ t('learning.recordsRefresh') }}</el-button>
      </div>

      <template v-if="selected">
        <div class="record-title">
          <h5>{{ selected.title }}</h5>
          <span>{{ t('learning.recordsNumber', { id: selected.id }) }}</span>
        </div>
        <p class="record-question">{{ selected.question }}</p>
        <template v-if="selected.answer === null">
          <label :for="`learning-answer-${selected.id}`" class="record-answer-label">{{ t('learning.recordsMyAnswer') }}</label>
          <el-input
            :id="`learning-answer-${selected.id}`"
            v-model="draft"
            type="textarea"
            :rows="5"
            maxlength="4000"
            show-word-limit
            :disabled="busy"
            :aria-label="t('learning.recordsMyAnswer')"
          />
          <p class="record-hint">{{ t('learning.recordsDraftHint') }}</p>
          <p v-if="storageUnavailable" class="record-error" role="status">{{ t('learning.recordsDraftUnavailable') }}</p>
          <el-button size="small" type="primary" :disabled="busy || !draft.trim()" @click="saveAnswer">{{ t('learning.recordsSaveAnswer') }}</el-button>
        </template>
        <template v-else>
          <h5 class="record-answer-label">{{ t('learning.recordsSavedAnswer') }}</h5>
          <p class="record-saved-answer">{{ selected.answer }}</p>
          <p class="record-hint">{{ t('learning.recordsImmutable') }}</p>
          <p class="record-answer-fact">{{ selected.answeredAfterReveal ? t('learning.recordsAfterReveal') : t('learning.recordsBeforeReveal') }}</p>
          <LearningAnswerAttempts :key="`${selected.userId}:${selected.id}`" :record="selected" />
        </template>

        <div class="record-actions">
          <el-button size="small" :disabled="busy || copying" @click="copyQuestion">
            {{ copying ? t('learning.recordsCopying') : t('learning.recordsCopyQuestion') }}
          </el-button>
          <el-button v-if="!selected.referenceRevealed" size="small" :disabled="busy" @click="revealReference">{{ t('learning.recordsReveal') }}</el-button>
          <el-button size="small" text type="danger" :disabled="busy" @click="removeRecord">{{ t('learning.recordsDelete') }}</el-button>
        </div>
        <p v-if="copyMessage" class="record-hint" role="status">{{ copyMessage }}</p>
        <div v-if="selected.referenceRevealed && selected.referenceAnswer" class="record-reference">
          <h5>{{ t('learning.referenceAnswer') }}</h5>
          <p>{{ selected.referenceAnswer }}</p>
          <p class="record-hint">{{ t('learning.checkSource') }}</p>
          <LearningCriteria :key="selected.id" :state="selected.criteriaState" :criteria="selected.criteria" :sources="selected.sources" />
          <LearningFeedback :key="selected.id" :record="selected" />
        </div>

        <p v-if="selected.sourceState === 'changed'" class="record-source-warning" role="status">{{ t('learning.recordsSourceChanged') }}</p>
        <details class="record-sources">
          <summary>{{ t('learning.recordsSources') }}</summary>
          <article v-for="source in selected.sources" :key="source.chunkId">
            <p>{{ source.content }}</p>
            <el-button size="small" text @click="emit('openSource', source)">{{ t('learning.recordsCurrentSource') }}</el-button>
          </article>
        </details>
      </template>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useUserStore } from '@/stores/user'
import { getAuthContext, getToken, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import {
  createLearningRecord, deleteLearningRecord, getLearningRecord, getLearningRecordsStatus,
  listLearningRecords, revealLearningRecordReference, saveLearningRecordAnswer,
} from '@/api/learning'
import type { LearningRecord, LearningSource } from '@/api/learning'
import { attemptDraftKey } from '@/features/learning/attemptDraftKey'
import LearningAnswerAttempts from './LearningAnswerAttempts.vue'
import LearningCriteria from './LearningCriteria.vue'
import LearningFeedback from './LearningFeedback.vue'

const props = defineProps<{ nodeId: number; fileId: number; hasSources: boolean }>()
const emit = defineEmits<{ (event: 'openSource', source: LearningSource): void }>()
const { t } = useI18n()
const userStore = useUserStore()
const enabled = ref(false)
const available = ref(false)
const statusLoading = ref(false)
const statusFailed = ref(false)
const busy = ref(false)
const historyOpen = ref(false)
const listLoading = ref(false)
const listError = ref('')
const recent = ref<LearningRecord[]>([])
type HistoryFilter = 'all' | 'unanswered' | 'answered'
const historyFilter = ref<HistoryFilter>('all')
const filteredRecent = computed(() => recent.value.filter((item) => {
  if (historyFilter.value === 'unanswered') return item.answer === null
  if (historyFilter.value === 'answered') return item.answer !== null
  return true
}))
const selected = ref<LearningRecord | null>(null)
const draft = ref('')
const copying = ref(false)
const copyMessage = ref('')
const storageUnavailable = ref(false)
const errorMessage = ref('')
let requestSeq = 0
let listSeq = 0
let copySeq = 0
let disposed = false
let sessionToken: string | null = null
const openConfirms = new Set<symbol>()
function closeOwnedConfirm() {
  if (openConfirms.size > 0) {
    openConfirms.clear()
    if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
  }
}

type ReadChannel = 'status' | 'list' | 'detail'
const reads = new Map<ReadChannel, AbortController>()
function startRead(channel: ReadChannel) {
  reads.get(channel)?.abort()
  const controller = new AbortController()
  reads.set(channel, controller)
  return controller.signal
}
function finishRead(channel: ReadChannel, signal: AbortSignal) {
  if (reads.get(channel)?.signal === signal) reads.delete(channel)
}
function cancelReads() {
  for (const controller of reads.values()) controller.abort()
  reads.clear()
}
function discardListRead() {
  listSeq += 1
  reads.get('list')?.abort()
  reads.delete('list')
  listLoading.value = false
}

// Keys are created only after an owned GET/POST confirms both numeric IDs.
function draftKey(record: LearningRecord) {
  return `aikb.learning.draft.v1:${record.userId}:${record.id}`
}

function persistDraft() {
  const record = selected.value
  if (!record || record.answer !== null || getToken() !== sessionToken) return
  try {
    if (draft.value) sessionStorage.setItem(draftKey(record), draft.value)
    else sessionStorage.removeItem(draftKey(record))
  } catch { storageUnavailable.value = true }
}

function clearDraft(record: LearningRecord) {
  try { sessionStorage.removeItem(draftKey(record)) }
  catch { storageUnavailable.value = true }
}

function validRecord(record: LearningRecord | null | undefined, id?: number): record is LearningRecord {
  return !!record && Number.isSafeInteger(record.id) && record.id > 0
    && Number.isSafeInteger(record.userId) && record.userId > 0
    && record.fileId === props.fileId && (id === undefined || record.id === id)
    && typeof record.question === 'string' && !!record.question.trim()
    && Array.isArray(record.sources) && record.sources.length > 0
    && record.sources.every((source) => source.fileId === record.fileId)
    && (record.answer === null || typeof record.answer === 'string')
    && (record.answer === null ? record.answeredAfterReveal === null : typeof record.answeredAfterReveal === 'boolean')
    && (record.referenceRevealed || record.referenceAnswer === null)
}

function adopt(record: LearningRecord) {
  selected.value = record
  draft.value = ''
  if (record.answer !== null) {
    clearDraft(record)
    return
  }
  try { draft.value = (sessionStorage.getItem(draftKey(record)) || '').slice(0, 4000) }
  catch { storageUnavailable.value = true }
}

function current(seq: number, token: string | null) {
  if (disposed || seq !== requestSeq) return false
  if (token !== getToken()) {
    closeOwnedConfirm()
    requestSeq += 1
    listSeq += 1
    cancelReads()
    historyOpen.value = false
    listLoading.value = false
    selected.value = null
    draft.value = ''
    recent.value = []
    available.value = false
    busy.value = false
    statusLoading.value = false
    statusFailed.value = true
    return false
  }
  return true
}

function onAuthStorage(event: StorageEvent) {
  if (event.storageArea !== localStorage) return
  // A clear ends the previous session even if the same token was already restored.
  if ((event.key === null && sessionToken)
    || (event.key === 'akb_token' && event.newValue !== sessionToken)) void initialize()
}

function startAction() {
  if (busy.value || !available.value) return null
  if (getToken() !== sessionToken) { void initialize(); return null }
  persistDraft()
  const seq = ++requestSeq
  busy.value = true
  errorMessage.value = ''
  return { seq, token: sessionToken }
}

function report(error: unknown) {
  errorMessage.value = error instanceof Error ? error.message : t('learning.recordsFailed')
}

async function copyQuestion() {
  const record = selected.value
  if (!record || busy.value || copying.value) return
  if (getToken() !== sessionToken) {
    void initialize()
    return
  }
  const token = getToken()
  const seq = ++copySeq
  const recordId = record.id
  const question = record.question
  copying.value = true
  copyMessage.value = ''
  try {
    await navigator.clipboard.writeText(question)
    if (disposed || seq !== copySeq || selected.value?.id !== recordId || token !== getToken()) return
    copyMessage.value = t('learning.recordsCopied')
  } catch {
    if (disposed || seq !== copySeq || selected.value?.id !== recordId || token !== getToken()) return
    copyMessage.value = t('learning.recordsCopyFailed')
  } finally {
    if (!disposed && seq === copySeq && selected.value?.id === recordId) copying.value = false
  }
}

watch(() => [selected.value?.id, userStore.token], () => {
  copySeq += 1
  copying.value = false
  copyMessage.value = ''
}, { flush: 'sync' })

async function initialize() {
  closeOwnedConfirm()
  persistDraft()
  cancelReads()
  historyOpen.value = false
  historyFilter.value = 'all'
  const seq = ++requestSeq
  listSeq += 1
  sessionToken = getToken()
  const token = sessionToken
  selected.value = null
  draft.value = ''
  recent.value = []
  available.value = false
  enabled.value = false
  busy.value = false
  listLoading.value = false
  listError.value = ''
  statusLoading.value = !!token
  statusFailed.value = false
  errorMessage.value = ''
  if (!token) return
  const signal = startRead('status')
  try {
    const { data } = await getLearningRecordsStatus(signal)
    if (signal.aborted || !current(seq, token)) return
    enabled.value = data?.enabled === true
    available.value = enabled.value && data?.available === true
  } catch {
    if (signal.aborted || !current(seq, token)) return
    enabled.value = true
    statusFailed.value = true
  } finally {
    finishRead('status', signal)
    if (current(seq, token)) statusLoading.value = false
  }
}

async function reloadRecent() {
  if (!available.value || disposed) return
  const seq = ++listSeq
  const token = sessionToken
  const signal = startRead('list')
  listLoading.value = true
  listError.value = ''
  try {
    const { data } = await listLearningRecords(props.fileId, signal)
    if (signal.aborted || disposed || seq !== listSeq || token !== getToken()) return
    recent.value = (data || []).filter((record) => validRecord(record)).slice(0, 20)
  } catch (error) {
    if (!signal.aborted && !disposed && seq === listSeq && token === getToken()) listError.value = error instanceof Error ? error.message : t('learning.recordsFailed')
  } finally {
    finishRead('list', signal)
    if (!disposed && seq === listSeq && token === getToken()) listLoading.value = false
  }
}

function toggleHistory() {
  historyOpen.value = !historyOpen.value
  if (historyOpen.value) void reloadRecent()
  else discardListRead()
}

async function createRecord() {
  if (!props.hasSources) return
  const action = startAction()
  if (!action) return
  try {
    const { data } = await createLearningRecord(props.nodeId)
    if (!current(action.seq, action.token)) return
    if (!validRecord(data) || data.nodeId !== props.nodeId) throw new Error(t('learning.recordsInvalid'))
    adopt(data)
    if (historyOpen.value) void reloadRecent()
  } catch (error) { if (current(action.seq, action.token)) report(error) }
  finally { if (current(action.seq, action.token)) busy.value = false }
}

async function loadRecord(id: number) {
  const action = startAction()
  if (!action) return
  // Do not restore a local draft based merely on a history item.
  selected.value = null
  draft.value = ''
  const signal = startRead('detail')
  try {
    const { data } = await getLearningRecord(id, signal)
    if (signal.aborted || !current(action.seq, action.token)) return
    if (!validRecord(data, id)) throw new Error(t('learning.recordsInvalid'))
    adopt(data)
  } catch (error) { if (!signal.aborted && current(action.seq, action.token)) report(error) }
  finally {
    finishRead('detail', signal)
    if (current(action.seq, action.token)) busy.value = false
  }
}

async function saveAnswer() {
  const record = selected.value
  const answer = draft.value
  if (!record || record.answer !== null || !answer.trim() || answer.length > 4000) return
  const action = startAction()
  if (!action) return
  try {
    const { data } = await saveLearningRecordAnswer(record.id, answer)
    if (!current(action.seq, action.token)) return
    if (!validRecord(data, record.id) || data.userId !== record.userId || data.answer !== answer) throw new Error(t('learning.recordsSaveConflict'))
    adopt(data)
    if (historyOpen.value) void reloadRecent()
  } catch (error) { if (current(action.seq, action.token)) report(error) }
  finally { if (current(action.seq, action.token)) busy.value = false }
}

async function revealReference() {
  const record = selected.value
  if (!record || record.referenceRevealed) return
  const action = startAction()
  if (!action) return
  try {
    const { data } = await revealLearningRecordReference(record.id)
    if (!current(action.seq, action.token)) return
    if (!validRecord(data, record.id) || data.userId !== record.userId || !data.referenceRevealed || !data.referenceAnswer) throw new Error(t('learning.recordsInvalid'))
    // Revealing must not replace an unsaved answer with an empty draft.
    selected.value = data
  } catch (error) { if (current(action.seq, action.token)) report(error) }
  finally { if (current(action.seq, action.token)) busy.value = false }
}

async function removeRecord() {
  const record = selected.value
  if (!record || busy.value || openConfirms.size > 0) return
  const confirmSeq = requestSeq
  const confirmAuth = getAuthContext()
  const confirmToken = Symbol('learning-record-delete-confirm')
  openConfirms.add(confirmToken)
  try {
    await ElMessageBox.confirm(t('learning.recordsDeleteConfirm'), t('learning.recordsDelete'), { type: 'warning' })
  } catch {
    return
  } finally {
    openConfirms.delete(confirmToken)
  }
  if (disposed || confirmSeq !== requestSeq || !isAuthContextCurrent(confirmAuth) || selected.value?.id !== record.id) return
  const action = startAction()
  if (!action) return
  try {
    await deleteLearningRecord(record.id)
    if (current(action.seq, action.token)) {
      selected.value = null
      draft.value = ''
      recent.value = recent.value.filter((item) => item.id !== record.id)
      // A pending history read may still contain the deleted record.
      if (historyOpen.value && listLoading.value) {
        void reloadRecent()
      } else {
        discardListRead()
      }
    }
    // The attempts editor persists one last time when Vue unmounts it.
    await nextTick()
    for (const key of [draftKey(record), attemptDraftKey(record.userId, record.id)]) {
      try { sessionStorage.removeItem(key) }
      catch { if (current(action.seq, action.token)) storageUnavailable.value = true }
    }
  } catch (error) { if (current(action.seq, action.token)) report(error) }
  finally { if (current(action.seq, action.token)) busy.value = false }
}

watch(draft, persistDraft, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(() => { void initialize() })
watch(() => [props.nodeId, props.fileId], () => { void initialize() }, { immediate: true })
onMounted(() => window.addEventListener('storage', onAuthStorage))
onBeforeUnmount(() => {
  closeOwnedConfirm()
  copySeq += 1
  copying.value = false
  copyMessage.value = ''
  persistDraft()
  disposed = true
  requestSeq += 1
  listSeq += 1
  unsubscribeAuth()
  cancelReads()
  window.removeEventListener('storage', onAuthStorage)
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;
.learning-record-practice { margin-bottom: $space-6; padding: $space-4; border: 1px solid $color-border; border-radius: $radius-sm; }
.record-head { display: flex; flex-wrap: wrap; align-items: center; gap: $space-2; h4 { flex: 1; min-width: 100px; margin: 0; font-size: $font-size-sm; } }
.record-hint { color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; margin: $space-2 0; }
.record-error { color: $color-danger; font-size: $font-size-sm; overflow-wrap: anywhere; }
.record-history { margin: $space-3 0; padding: $space-2 0; border-block: 1px solid $color-border; }
.record-history-filters { display: flex; flex-wrap: wrap; gap: $space-2; margin: $space-2 0; }
.record-history-item { display: flex; width: 100%; height: auto; margin-left: 0; padding: $space-2; text-align: left; :deep(span) { display: flex; flex-wrap: wrap; min-width: 0; gap: $space-2; white-space: normal; overflow-wrap: anywhere; } }
.record-history-status { color: $color-text-secondary; font-size: $font-size-xs; }
.record-title { display: flex; flex-wrap: wrap; align-items: baseline; gap: $space-2; margin-top: $space-4; h5 { margin: 0; font-size: $font-size-sm; } span { color: $color-text-secondary; font-size: $font-size-xs; } }
.record-question { margin: $space-3 0; line-height: 1.75; font-weight: 600; white-space: pre-wrap; overflow-wrap: anywhere; }
.record-answer-label { display: block; margin: $space-3 0 $space-2; font-size: $font-size-sm; }
.record-saved-answer, .record-reference p, .record-sources p { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; font-size: $font-size-sm; }
.record-saved-answer { padding: $space-3; background: $color-bg; }
.record-answer-fact { color: $color-text-secondary; font-size: $font-size-xs; }
.record-actions { display: flex; flex-wrap: wrap; gap: $space-2; margin: $space-3 0; }
.record-reference { border-top: 1px solid $color-border; padding-top: $space-3; h5 { margin: 0; } }
.record-source-warning { padding: $space-2; background: $color-primary-light; color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; }
.record-sources { margin-top: $space-3; font-size: $font-size-xs; summary { cursor: pointer; padding: $space-1 0; } article { padding-top: $space-2; border-top: 1px solid $color-border; } }
</style>
