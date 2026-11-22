<template>
  <section class="answer-attempts" :aria-label="t('learning.attemptsTitle')" :aria-busy="busy || loading">
    <p v-if="loading" class="attempt-hint" role="status">{{ t('learning.attemptsLoading') }}</p>
    <template v-else-if="available">
      <div class="attempt-head">
        <h5>{{ t('learning.attemptsTitle') }}</h5>
        <el-button v-if="!editing" size="small" :disabled="busy" @click="begin">{{ t('learning.attemptsBegin') }}</el-button>
        <el-button size="small" text :disabled="busy" @click="reload">{{ t('learning.attemptsRefresh') }}</el-button>
      </div>
      <p class="attempt-hint">{{ t('learning.attemptsExplain') }}</p>
      <template v-if="editing">
        <label :for="`attempt-answer-${record.id}`">{{ t('learning.attemptsAnswer') }}</label>
        <el-input :id="`attempt-answer-${record.id}`" v-model="draft" type="textarea" :rows="4" maxlength="4000"
          show-word-limit :disabled="busy || !!pending" :aria-label="t('learning.attemptsAnswer')" />
        <p class="attempt-hint">{{ pending ? t('learning.attemptsPending') : t('learning.recordsDraftHint') }}</p>
        <el-button size="small" type="primary" :disabled="busy || !draft.trim()" @click="save">
          {{ pending ? t('learning.attemptsRetry') : t('learning.attemptsSave') }}
        </el-button>
        <el-button v-if="!pending" size="small" text :disabled="busy" @click="cancel">{{ t('common.cancel') }}</el-button>
      </template>
      <template v-if="!props.hideHistory">
        <p v-if="!attempts.length" class="attempt-hint">{{ t('learning.attemptsEmpty') }}</p>
        <ol v-else class="attempt-list" :aria-label="t('learning.attemptsRecent')">
          <li v-for="item in attempts" :key="item.id">
            <details>
              <summary>{{ t('learning.attemptsItem', { id: item.id }) }} · {{ item.answeredAt.replace('T', ' ') }}</summary>
              <p class="attempt-answer">{{ item.answer }}</p>
              <p class="attempt-hint">{{ item.answeredAfterReveal ? t('learning.recordsAfterReveal') : t('learning.recordsBeforeReveal') }}</p>
            </details>
          </li>
        </ol>
      </template>
    </template>
    <div v-else-if="!loading">
      <p class="attempt-hint">{{ t('learning.attemptsUnavailable') }}</p>
      <el-button size="small" text @click="initialize">{{ t('common.retry') }}</el-button>
    </div>
    <p v-if="storageUnavailable" class="attempt-error" role="status">{{ t('learning.attemptsStorageUnavailable') }}</p>
    <p v-if="error" class="attempt-error" role="alert">{{ error }}</p>
  </section>
</template>

<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useUserStore } from '@/stores/user'
import { getAuthContext, getToken, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { createRequestId } from '@/utils/requestId'
import { attemptDraftKey } from '@/features/learning/attemptDraftKey'
import { getLearningAttemptsStatus, listLearningAttempts, saveLearningAttempt } from '@/api/learning'
import type { LearningAnswerAttempt, LearningRecord } from '@/api/learning'

const props = withDefaults(defineProps<{ record: LearningRecord; hideHistory?: boolean }>(), { hideHistory: false })
const emit = defineEmits<{ (event: 'saved', attempt: LearningAnswerAttempt): void }>()
const { t } = useI18n()
const userStore = useUserStore()
const available = ref(false)
const loading = ref(false)
const busy = ref(false)
const editing = ref(false)
const draft = ref('')
const pending = ref<{ requestId: string; answer: string } | null>(null)
const attempts = ref<LearningAnswerAttempt[]>([])
const error = ref('')
const storageUnavailable = ref(false)
let seq = 0
let disposed = false
let token: string | null = null
let activeRead: { controller: AbortController; auth: ReturnType<typeof getAuthContext> } | null = null

function cancelRead() {
  activeRead?.controller.abort()
  activeRead = null
}
function startRead() {
  cancelRead()
  activeRead = { controller: new AbortController(), auth: getAuthContext() }
  return activeRead.controller.signal
}
function finishRead(signal: AbortSignal) {
  if (activeRead?.controller.signal === signal) activeRead = null
}
const unsubscribeAuth = onAuthChange(() => {
  // The synchronous token watcher may already have started the replacement session's read.
  if (activeRead && !isAuthContextCurrent(activeRead.auth)) cancelRead()
})

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
// The parent obtains this record from an owned server response before mounting this component.
function key() { return attemptDraftKey(props.record.userId, props.record.id) }
function current(version: number, auth: string | null) { return !disposed && version === seq && auth === getToken() }
function valid(item: LearningAnswerAttempt): boolean {
  return !!item && Number.isSafeInteger(item.id) && item.id > 0 && item.recordId === props.record.id
    && typeof item.requestId === 'string' && uuid.test(item.requestId) && typeof item.answer === 'string'
    && !!item.answer.trim() && item.answer.length <= 4000 && typeof item.answeredAfterReveal === 'boolean'
    && typeof item.answeredAt === 'string' && !!item.answeredAt
}
function persist() {
  if (disposed || token !== getToken() || !editing.value) return
  try { sessionStorage.setItem(key(), JSON.stringify({ draft: draft.value, pending: pending.value })) }
  catch { storageUnavailable.value = true }
}
function clear() {
  editing.value = false
  draft.value = ''
  pending.value = null
  try { sessionStorage.removeItem(key()) } catch { storageUnavailable.value = true }
}
function restore() {
  try {
    const raw = sessionStorage.getItem(key())
    if (!raw) return
    const saved = JSON.parse(raw)
    if (typeof saved.draft !== 'string' || saved.draft.length > 4000) return
    if (saved.pending != null && (typeof saved.pending.requestId !== 'string' || !uuid.test(saved.pending.requestId)
      || typeof saved.pending.answer !== 'string' || saved.pending.answer !== saved.draft)) return
    editing.value = true
    pending.value = saved.pending || null
    draft.value = saved.draft
  } catch { storageUnavailable.value = true }
}
async function fetchAttempts(version: number, auth: string | null, signal: AbortSignal) {
  const { data } = await listLearningAttempts(props.record.id, signal)
  if (signal.aborted || !current(version, auth)) return
  if (!Array.isArray(data) || data.some((item) => !valid(item))) throw new Error(t('learning.recordsInvalid'))
  attempts.value = data.slice(0, 20)
  // A lost save response may have left an immutable submission in local storage.
  const saved = pending.value && attempts.value.find((item) => item.requestId.toLowerCase() === pending.value!.requestId.toLowerCase())
  if (saved && saved.answer === pending.value?.answer) {
    clear()
    emit('saved', saved)
  }
}
async function initialize() {
  seq += 1
  const version = seq
  token = getToken()
  const auth = token
  available.value = false
  attempts.value = []
  editing.value = false
  draft.value = ''
  pending.value = null
  loading.value = true
  busy.value = false
  error.value = ''
  if (!auth) {
    cancelRead()
    loading.value = false
    return
  }
  const signal = startRead()
  try {
    const { data } = await getLearningAttemptsStatus(signal)
    if (signal.aborted || !current(version, auth)) return
    available.value = data === true
    if (available.value) {
      restore()
      await fetchAttempts(version, auth, signal)
    }
  } catch (failure) {
    if (!signal.aborted && current(version, auth)) error.value = failure instanceof Error ? failure.message : t('learning.recordsFailed')
  } finally {
    finishRead(signal)
    if (current(version, auth)) loading.value = false
  }
}
function begin() {
  if (busy.value || !available.value || token !== getToken()) return
  editing.value = true
  draft.value = ''
  pending.value = null
  error.value = ''
  persist()
}
function cancel() { if (!busy.value && !pending.value) clear() }
async function reload() {
  if (busy.value || !available.value || token !== getToken()) return
  busy.value = true
  const version = ++seq
  const auth = token
  error.value = ''
  const signal = startRead()
  try { await fetchAttempts(version, auth, signal) }
  catch (failure) { if (!signal.aborted && current(version, auth)) error.value = failure instanceof Error ? failure.message : t('learning.recordsFailed') }
  finally {
    finishRead(signal)
    if (current(version, auth)) busy.value = false
  }
}
async function save() {
  if (busy.value || !available.value || token !== getToken() || !draft.value.trim() || draft.value.length > 4000) return
  if (!pending.value) {
    try { pending.value = { requestId: createRequestId(), answer: draft.value } }
    catch { error.value = t('learning.attemptsKeyUnavailable'); return }
  }
  // Freeze requestId AND exact answer before dispatch; failures can retry only this payload.
  const submission = { ...pending.value }
  persist()
  busy.value = true
  const version = ++seq
  const auth = token
  error.value = ''
  try {
    const { data } = await saveLearningAttempt(props.record.id, submission)
    if (!current(version, auth)) return
    if (!valid(data) || data.requestId !== submission.requestId || data.answer !== submission.answer)
      throw new Error(t('learning.attemptsSaveUnconfirmed'))
    attempts.value = [data, ...attempts.value.filter((item) => item.id !== data.id)].slice(0, 20)
    clear()
    emit('saved', data)
  } catch (failure) { if (current(version, auth)) error.value = failure instanceof Error ? failure.message : t('learning.attemptsSaveUnconfirmed') }
  finally { if (current(version, auth)) busy.value = false }
}
watch(draft, persist, { flush: 'sync' })
// Metadata updates retain in-memory drafts; every real identity transition invalidates immediately.
watch([() => props.record.id, () => props.record.userId, () => userStore.token], initialize, { immediate: true, flush: 'sync' })
onBeforeUnmount(() => { persist(); disposed = true; seq += 1; unsubscribeAuth(); cancelRead() })
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;
.answer-attempts { margin-top: $space-4; padding-block: $space-3; border-block: 1px solid $color-border; }
.attempt-head { display: flex; align-items: center; flex-wrap: wrap; gap: $space-2; h5 { flex: 1; margin: 0; } }
.attempt-hint { color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; }
.attempt-error { color: $color-danger; font-size: $font-size-xs; overflow-wrap: anywhere; }
label { display: block; margin-bottom: $space-2; font-size: $font-size-sm; }
.attempt-list { list-style: none; padding: 0; li { border-top: 1px solid $color-border; } summary { padding: $space-2 0; cursor: pointer; font-size: $font-size-xs; overflow-wrap: anywhere; } }
.attempt-answer { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; font-size: $font-size-sm; }
</style>
