<template>
  <section class="mp-panel" :class="`mp-panel--${mode}`" :aria-busy="profileLoading || memoryStatusLoading || memoryLoading">
    <!-- 顶部单行分段胶囊与刷新 -->
    <header class="mp-topbar">
      <div class="mp-tabs" role="tablist" :aria-label="t('memory.title')">
        <button
          type="button"
          role="tab"
          class="mp-tab"
          :class="{ active: activeTab === 'profile' }"
          :aria-selected="activeTab === 'profile'"
          @click="switchTab('profile')"
        >
          {{ t('memory.tabProfile') }}
        </button>
        <button
          type="button"
          role="tab"
          class="mp-tab"
          :class="{ active: activeTab === 'memory' }"
          :aria-selected="activeTab === 'memory'"
          @click="switchTab('memory')"
        >
          {{ t('memory.tabMemory') }}
        </button>
      </div>
      <el-button
        size="small"
        plain
        class="mp-refresh-btn"
        :disabled="profileLoading || memoryStatusLoading || memoryLoading"
        @click="refreshCurrentTab"
      >
        {{ t('memory.refresh') }}
      </el-button>
    </header>

    <!-- L3: 研习薄弱点与掌握度画像 -->
    <div v-if="activeTab === 'profile'" class="mp-section" role="tabpanel">
      <p v-if="profileLoading && !profile" class="mp-status-note" role="status">
        {{ t('memory.profileLoading') }}
      </p>

      <div v-else-if="profileError && !profile" class="mp-notice-card" role="alert">
        <p class="mp-notice-text">{{ profileError }}</p>
        <el-button size="small" @click="loadProfile">{{ t('common.retry') }}</el-button>
      </div>

      <div
        v-else-if="profile && (!profile.recordsAvailable || profile.totalRecords === 0)"
        class="mp-empty-card"
      >
        <h3 class="mp-empty-title">{{ t('memory.profileEmptyTitle') }}</h3>
        <p class="mp-empty-desc">{{ t('memory.profileEmptyDesc') }}</p>
        <el-button size="small" type="primary" @click="navigateTo('/knowledge')">
          {{ t('memory.goKnowledge') }}
        </el-button>
      </div>

      <template v-else-if="profile">
        <!-- 4 张紧凑指标卡 -->
        <div class="mp-metrics">
          <div class="mp-metric-card">
            <span class="mp-metric-label">{{ t('memory.metricAnswered') }}</span>
            <strong class="mp-metric-value">{{ profile.answeredCount }}</strong>
            <span class="mp-metric-sub">{{ t('memory.metricAnsweredSub', { total: profile.totalRecords }) }}</span>
          </div>

          <div class="mp-metric-card">
            <span class="mp-metric-label">{{ t('memory.metricMastery') }}</span>
            <strong class="mp-metric-value">{{ formatRate(profile.overallMasteryRate) }}%</strong>
            <div class="mp-track" aria-hidden="true">
              <div class="mp-track-fill" :style="{ width: `${clampPercent(profile.overallMasteryRate)}%` }" />
            </div>
          </div>

          <button
            type="button"
            class="mp-metric-card mp-metric-card--action"
            @click="navigateTo('/review')"
          >
            <span class="mp-metric-label">{{ t('memory.metricDue') }}</span>
            <strong class="mp-metric-value" :class="{ 'is-danger': profile.dueCount > 0 }">
              {{ profile.dueCount }}
            </strong>
            <span class="mp-metric-link">{{ t('memory.goReview') }}</span>
          </button>

          <div class="mp-metric-card">
            <span class="mp-metric-label">{{ t('memory.metricWeak') }}</span>
            <strong class="mp-metric-value" :class="{ 'is-accent': profile.weakCount > 0 }">
              {{ profile.weakCount }}
            </strong>
          </div>
        </div>

        <!-- 分书目掌握进度条列表 -->
        <section v-if="sortedBooks.length" class="mp-block">
          <div class="mp-block-head">
            <div>
              <h3 class="mp-block-title">{{ t('memory.booksTitle') }}</h3>
              <p class="mp-block-hint">{{ t('memory.booksHint') }}</p>
            </div>
            <button
              v-if="selectedBookId !== null"
              type="button"
              class="mp-clear-filter"
              @click="selectedBookId = null"
            >
              {{ t('memory.clearBookFilter') }}
            </button>
          </div>

          <ul class="mp-book-list">
            <li
              v-for="book in sortedBooks"
              :key="book.knowledgeId"
              class="mp-book-item"
              :class="{ selected: selectedBookId === book.knowledgeId }"
            >
              <button
                type="button"
                class="mp-book-select"
                :aria-pressed="selectedBookId === book.knowledgeId"
                @click="toggleBookFilter(book.knowledgeId)"
              >
                <div class="mp-book-row-top">
                  <span class="mp-book-name">{{ book.title }}</span>
                  <span class="mp-book-cat">{{ book.category || t('knowledge.uncategorized') }}</span>
                  <span class="mp-book-stat">
                    {{ t('memory.bookStats', { mastered: book.masteredCount, total: book.recordCount, rate: formatRate(book.masteryRate) }) }}
                  </span>
                </div>
                <div class="mp-track" aria-hidden="true">
                  <div class="mp-track-fill" :style="{ width: `${clampPercent(book.masteryRate)}%` }" />
                </div>
              </button>
              <button
                type="button"
                class="mp-book-open"
                @click="navigateTo(`/knowledge/${book.knowledgeId}`)"
              >
                {{ t('memory.openBook') }}
              </button>
            </li>
          </ul>
        </section>

        <!-- Top 8 薄弱章节行动卡片 -->
        <section class="mp-block">
          <div class="mp-block-head">
            <h3 class="mp-block-title">{{ t('memory.weakTitle') }}</h3>
          </div>

          <div v-if="!filteredWeakChapters.length" class="mp-weak-empty">
            <p class="mp-status-note">
              {{ selectedBookId !== null ? t('memory.weakBookEmpty') : t('memory.weakAllClear') }}
            </p>
            <button
              v-if="selectedBookId !== null"
              type="button"
              class="mp-clear-filter"
              @click="selectedBookId = null"
            >
              {{ t('memory.clearBookFilter') }}
            </button>
          </div>

          <ul v-else class="mp-weak-list">
            <li
              v-for="item in filteredWeakChapters"
              :key="item.recordId"
              class="mp-weak-card"
              :class="isDangerReason(item.reason) ? 'spine-danger' : 'spine-accent'"
            >
              <div class="mp-weak-head">
                <div class="mp-weak-titles">
                  <span class="mp-weak-chapter">{{ item.chapterTitle }}</span>
                  <span class="mp-weak-source">
                    {{ item.knowledgeTitle }}
                    <template v-if="item.fileName"> · {{ item.fileName }}</template>
                  </span>
                </div>
                <span
                  class="mp-reason-badge"
                  :class="isDangerReason(item.reason) ? 'is-danger' : 'is-accent'"
                >
                  {{ reasonLabel(item.reason) }}
                </span>
              </div>

              <p class="mp-weak-question">{{ item.question }}</p>

              <div class="mp-weak-footer">
                <span v-if="item.intervalDays != null || item.easeFactor != null" class="mp-sm2-meta">
                  {{ t('memory.sm2Meta', {
                    days: item.intervalDays ?? 1,
                    ease: item.easeFactor != null ? Number(item.easeFactor).toFixed(2) : '2.50',
                  }) }}
                </span>
                <div class="mp-weak-actions">
                  <button
                    type="button"
                    class="mp-action-btn mp-action-btn--primary"
                    @click="onAskWeakChapter(item)"
                  >
                    {{ t('memory.askTargeted') }}
                  </button>
                  <button
                    v-if="item.reason === 'due'"
                    type="button"
                    class="mp-action-btn"
                    @click="navigateTo('/review')"
                  >
                    {{ t('memory.goReviewAction') }}
                  </button>
                  <button
                    v-if="item.fileId != null && previewPortal"
                    type="button"
                    class="mp-action-btn"
                    @click="onOpenWeakSource(item)"
                  >
                    {{ t('memory.viewSource') }}
                  </button>
                </div>
              </div>
            </li>
          </ul>
        </section>
      </template>
    </div>

    <!-- L2: 可见可编辑 AI 长期记忆 -->
    <div v-else class="mp-section" role="tabpanel">
      <p v-if="memoryStatusLoading && !memoryStatus" class="mp-status-note" role="status">
        {{ t('memory.memoryLoading') }}
      </p>

      <div v-else-if="memoryError && !memoryStatus" class="mp-notice-card" role="alert">
        <p class="mp-notice-text">{{ memoryError }}</p>
        <el-button size="small" @click="loadMemorySection">{{ t('common.retry') }}</el-button>
      </div>

      <!-- 不可用态：暖纸说明卡片，绝不弹红错 -->
      <div v-else-if="memoryStatus && !memoryStatus.available" class="mp-unavailable-card">
        <h3 class="mp-empty-title">{{ t('memory.unavailableTitle') }}</h3>
        <p class="mp-empty-desc">{{ unavailableReasonText }}</p>
        <p class="mp-empty-guide">{{ t('memory.unavailableGuide') }}</p>
        <el-button size="small" type="primary" @click="switchTab('profile')">
          {{ t('memory.backToProfile') }}
        </el-button>
      </div>

      <!-- 可用态：搜索 / 新建 / 补同步 / 列表 / 分页 -->
      <template v-else-if="memoryStatus && memoryStatus.available">
        <div class="mp-memory-toolbar">
          <div class="mp-search-wrap">
            <input
              v-model="searchQuery"
              type="text"
              class="mp-search-input"
              :placeholder="t('memory.searchPlaceholder')"
              @input="onSearchInput"
              @keydown.enter.prevent="onSearchImmediate"
            />
            <button
              v-if="searchQuery"
              type="button"
              class="mp-search-clear"
              @click="clearSearch"
            >
              {{ t('memory.clearSearch') }}
            </button>
          </div>

          <div class="mp-toolbar-actions">
            <el-button
              v-if="hasUnsyncedMemories"
              size="small"
              plain
              :disabled="retrying"
              @click="onRetrySync"
            >
              {{ t('memory.retrySync') }}
            </el-button>
            <el-button
              size="small"
              type="primary"
              @click="toggleCreateComposer"
            >
              + {{ t('memory.newButton') }}
            </el-button>
          </div>
        </div>

        <!-- 内联折叠新增输入框 -->
        <div v-if="createOpen" class="mp-composer">
          <textarea
            v-model="createDraft"
            class="mp-textarea"
            rows="3"
            :placeholder="t('memory.newPlaceholder')"
          />
          <div class="mp-composer-foot">
            <span
              class="mp-char-count"
              :class="{ 'is-over': createDraft.trim().length > maxMemoryLength }"
            >
              {{ createDraft.trim().length }} / {{ maxMemoryLength }}
            </span>
            <div class="mp-composer-btns">
              <el-button size="small" text :disabled="creating" @click="cancelCreate">
                {{ t('common.cancel') }}
              </el-button>
              <el-button
                size="small"
                type="primary"
                :disabled="creating"
                @click="submitCreate"
              >
                {{ t('memory.newSubmit') }}
              </el-button>
            </div>
          </div>
        </div>

        <p v-if="memoryLoading" class="mp-status-note" role="status">
          {{ t('memory.memoryLoading') }}
        </p>

        <div v-else-if="memoryError" class="mp-notice-card" role="alert">
          <p class="mp-notice-text">{{ memoryError }}</p>
          <el-button size="small" @click="loadMemoryListOnly">{{ t('common.retry') }}</el-button>
        </div>

        <div v-else-if="!memories.length" class="mp-empty-card">
          <p class="mp-empty-desc">
            {{ searchQuery.trim() ? t('memory.memorySearchEmpty') : t('memory.memoryEmpty') }}
          </p>
        </div>

        <ul v-else class="mp-memory-list">
          <li v-for="item in memories" :key="item.id" class="mp-memory-row">
            <template v-if="editingId === item.id">
              <textarea
                v-model="editDraft"
                class="mp-textarea"
                rows="3"
                :placeholder="t('memory.editPlaceholder')"
                @keydown.esc.prevent="cancelEdit"
              />
              <div class="mp-composer-foot">
                <span
                  class="mp-char-count"
                  :class="{ 'is-over': editDraft.trim().length > maxMemoryLength }"
                >
                  {{ editDraft.trim().length }} / {{ maxMemoryLength }}
                </span>
                <div class="mp-composer-btns">
                  <el-button
                    size="small"
                    text
                    :disabled="savingIds.has(item.id)"
                    @click="cancelEdit"
                  >
                    {{ t('common.cancel') }}
                  </el-button>
                  <el-button
                    size="small"
                    type="primary"
                    :disabled="savingIds.has(item.id)"
                    @click="onEditSave(item)"
                  >
                    {{ t('memory.save') }}
                  </el-button>
                </div>
              </div>
            </template>

            <template v-else>
              <div class="mp-memory-main">
                <p class="mp-memory-content">{{ item.content }}</p>
                <div class="mp-memory-meta">
                  <span
                    v-if="item.state === 'PENDING' || item.state === 'FAILED'"
                    class="mp-sync-badge"
                    :class="`is-${item.state.toLowerCase()}`"
                  >
                    {{ item.state === 'FAILED' ? t('memory.stateFailed') : t('memory.statePending') }}
                  </span>
                  <span v-if="item.createdAt" class="mp-time-item">
                    {{ t('memory.createdAt', { time: formatTime(item.createdAt) }) }}
                  </span>
                  <span v-if="item.expiresAt" class="mp-time-item">
                    {{ t('memory.expiresAt', { time: formatTime(item.expiresAt) }) }}
                  </span>
                </div>
              </div>
              <div class="mp-memory-actions">
                <button
                  type="button"
                  class="mp-action-btn"
                  :disabled="savingIds.has(item.id) || deletingIds.has(item.id)"
                  @click="startEdit(item)"
                >
                  {{ t('memory.edit') }}
                </button>
                <button
                  type="button"
                  class="mp-action-btn mp-action-btn--danger"
                  :disabled="savingIds.has(item.id) || deletingIds.has(item.id)"
                  @click="onDelete(item)"
                >
                  {{ t('common.delete') }}
                </button>
              </div>
            </template>
          </li>
        </ul>

        <!-- 简洁分页条 -->
        <div v-if="memoryTotal > MEMORY_PAGE_SIZE" class="mp-pagination">
          <span class="mp-page-info">
            {{ t('memory.pageInfo', { page: memoryPage, totalPages, total: memoryTotal }) }}
          </span>
          <div class="mp-page-btns">
            <button
              type="button"
              class="mp-action-btn"
              :disabled="memoryPage <= 1 || memoryLoading"
              @click="changePage(memoryPage - 1)"
            >
              {{ t('memory.prevPage') }}
            </button>
            <button
              type="button"
              class="mp-action-btn"
              :disabled="memoryPage >= totalPages || memoryLoading"
              @click="changePage(memoryPage + 1)"
            >
              {{ t('memory.nextPage') }}
            </button>
          </div>
        </div>
      </template>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import {
  getLearningProfile,
  type LearningProfileVO,
  type LearningProfileWeakChapterVO,
  type WeakChapterReason,
} from '@/api/learning'
import {
  createMemory,
  deleteMemory,
  getMemoryList,
  getMemoryStatus,
  retryMemories,
  updateMemory,
  type MemoryRecordVO,
  type MemoryStatusVO,
} from '@/api/memory'
import { getAuthContext, isAuthContextCurrent, onAuthChange, type AuthContext } from '@/utils/auth'

const MEMORY_PAGE_SIZE = 10

const props = withDefaults(defineProps<{
  mode?: 'page' | 'drawer'
  active?: boolean
}>(), {
  mode: 'page',
  active: true,
})

const emit = defineEmits<{
  (e: 'ask-in-chat', payload: { knowledgeId: number; q: string }): void
  (e: 'request-close'): void
}>()

const router = useRouter()
const { t } = useI18n()

const previewPortal = inject<((opts: {
  id?: number
  fileId?: number
  fileName?: string
  knowledgeId?: number
  nodeId?: number
  locate?: { content: string; query: string }
}) => void) | null>('aikb-preview-portal', null)

const activeTab = ref<'profile' | 'memory'>('profile')

// L3 state
const profile = ref<LearningProfileVO | null>(null)
const profileLoading = ref(false)
const profileError = ref('')
const selectedBookId = ref<number | null>(null)

// L2 state
const memoryStatus = ref<MemoryStatusVO | null>(null)
const memoryStatusLoading = ref(false)
const memories = ref<MemoryRecordVO[]>([])
const memoryTotal = ref(0)
const memoryPage = ref(1)
const memoryLoading = ref(false)
const memoryError = ref('')
const searchQuery = ref('')
const createOpen = ref(false)
const createDraft = ref('')
const creating = ref(false)
const editingId = ref<string | null>(null)
const editDraft = ref('')
const savingIds = shallowRef<Map<string, AuthContext>>(new Map())
const deletingIds = shallowRef<Map<string, AuthContext>>(new Map())
const retrying = ref(false)

let alive = true
let authGeneration = 0
let profileCtrl: AbortController | null = null
let memoryCtrl: AbortController | null = null
let searchDebounceTimer: ReturnType<typeof setTimeout> | null = null
const openConfirms = new Set<symbol>()

const maxMemoryLength = computed(() => {
  const n = memoryStatus.value?.maxLength
  return typeof n === 'number' && n > 0 ? n : 200
})

const totalPages = computed(() => Math.max(1, Math.ceil(memoryTotal.value / MEMORY_PAGE_SIZE)))

const hasUnsyncedMemories = computed(() =>
  memories.value.some(m => m.state === 'PENDING' || m.state === 'FAILED'),
)

const sortedBooks = computed(() => {
  const list = profile.value?.books || []
  return [...list].sort((a, b) => {
    if (b.weakCount !== a.weakCount) return b.weakCount - a.weakCount
    if (b.recordCount !== a.recordCount) return b.recordCount - a.recordCount
    return a.knowledgeId - b.knowledgeId
  })
})

const filteredWeakChapters = computed(() => {
  const list = profile.value?.weakChapters || []
  if (selectedBookId.value == null) return list
  return list.filter(item => item.knowledgeId === selectedBookId.value)
})

const unavailableReasonText = computed(() => {
  const reason = memoryStatus.value?.reason
  if (reason === 'disabled') return t('memory.unavailableDisabled')
  if (reason === 'table_missing') return t('memory.unavailableTableMissing')
  if (reason === 'config_invalid') return t('memory.unavailableConfigInvalid')
  return t('memory.unavailableGeneric')
})

function clampPercent(val: number) {
  if (!Number.isFinite(val)) return 0
  return Math.min(100, Math.max(0, val))
}

function formatRate(val: number) {
  if (!Number.isFinite(val)) return '0'
  return Number.isInteger(val) ? String(val) : val.toFixed(1)
}

function formatTime(val: string) {
  return val.replace('T', ' ').slice(0, 16)
}

function isDangerReason(reason: WeakChapterReason) {
  return reason === 'due' || reason === 'rating_again'
}

function reasonLabel(reason: WeakChapterReason) {
  const key = `memory.reasons.${reason}`
  const val = t(key)
  return val === key ? reason : val
}

function clearSearchTimer() {
  if (searchDebounceTimer !== null) {
    clearTimeout(searchDebounceTimer)
    searchDebounceTimer = null
  }
}

function closeOwnedConfirms() {
  if (openConfirms.size > 0) {
    openConfirms.clear()
    if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
  }
}

function setMapEntry(target: typeof savingIds, id: string, ctx: AuthContext) {
  const next = new Map(target.value)
  next.set(id, ctx)
  target.value = next
}

function deleteMapEntry(target: typeof savingIds, id: string) {
  if (!target.value.has(id)) return
  const next = new Map(target.value)
  next.delete(id)
  target.value = next
}

async function loadProfile() {
  if (!alive || !props.active) return
  profileCtrl?.abort()
  const ctx = getAuthContext()
  if (!ctx.token) {
    profile.value = null
    profileLoading.value = false
    profileError.value = ''
    return
  }
  const gen = authGeneration
  const ctrl = new AbortController()
  profileCtrl = ctrl
  profileLoading.value = true
  profileError.value = ''
  try {
    const res = await getLearningProfile(ctrl.signal)
    if (!alive || profileCtrl !== ctrl || ctrl.signal.aborted || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    profile.value = res.data || null
  } catch {
    if (!alive || profileCtrl !== ctrl || ctrl.signal.aborted || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    profileError.value = t('memory.profileLoadFailed')
  } finally {
    if (profileCtrl === ctrl) {
      profileCtrl = null
      profileLoading.value = false
    }
  }
}

async function fetchMemoryListWithController(ctx: AuthContext, gen: number, ctrl: AbortController) {
  memoryLoading.value = true
  memoryError.value = ''
  const res = await getMemoryList(
    {
      page: memoryPage.value,
      size: MEMORY_PAGE_SIZE,
      includeDeleted: false,
      q: searchQuery.value.trim() || undefined,
    },
    ctrl.signal,
  )
  if (!alive || memoryCtrl !== ctrl || ctrl.signal.aborted || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
  const pageData = res.data
  if (!pageData || pageData.available === false) {
    memoryStatus.value = {
      ...(memoryStatus.value || { enabled: false, available: false }),
      available: false,
    }
    memories.value = []
    memoryTotal.value = 0
    return
  }
  memories.value = Array.isArray(pageData.list) ? pageData.list : []
  memoryTotal.value = Number.isFinite(pageData.total) ? pageData.total : memories.value.length
}

async function loadMemorySection() {
  if (!alive || !props.active) return
  memoryCtrl?.abort()
  const ctx = getAuthContext()
  if (!ctx.token) {
    memoryStatus.value = null
    memories.value = []
    memoryTotal.value = 0
    memoryStatusLoading.value = false
    memoryLoading.value = false
    memoryError.value = ''
    return
  }
  const gen = authGeneration
  const ctrl = new AbortController()
  memoryCtrl = ctrl
  memoryStatusLoading.value = true
  memoryLoading.value = false
  memoryError.value = ''
  try {
    const statusRes = await getMemoryStatus(ctrl.signal)
    if (!alive || memoryCtrl !== ctrl || ctrl.signal.aborted || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    const status = statusRes.data || { enabled: false, available: false, reason: 'disabled' }
    memoryStatus.value = status
    memoryStatusLoading.value = false
    if (status.available !== true) {
      memories.value = []
      memoryTotal.value = 0
      memoryLoading.value = false
      return
    }
    await fetchMemoryListWithController(ctx, gen, ctrl)
  } catch {
    if (!alive || memoryCtrl !== ctrl || ctrl.signal.aborted || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    memoryStatusLoading.value = false
    memoryLoading.value = false
    memoryError.value = t('memory.memoryLoadFailed')
  } finally {
    if (memoryCtrl === ctrl) {
      memoryCtrl = null
      memoryStatusLoading.value = false
      memoryLoading.value = false
    }
  }
}

async function loadMemoryListOnly() {
  if (!alive || !props.active) return
  if (!memoryStatus.value || memoryStatus.value.available !== true) {
    await loadMemorySection()
    return
  }
  memoryCtrl?.abort()
  const ctx = getAuthContext()
  if (!ctx.token) {
    memories.value = []
    memoryTotal.value = 0
    memoryStatusLoading.value = false
    memoryLoading.value = false
    return
  }
  const gen = authGeneration
  const ctrl = new AbortController()
  memoryCtrl = ctrl
  memoryStatusLoading.value = false
  try {
    await fetchMemoryListWithController(ctx, gen, ctrl)
  } catch {
    if (!alive || memoryCtrl !== ctrl || ctrl.signal.aborted || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    memoryError.value = t('memory.memoryLoadFailed')
  } finally {
    if (memoryCtrl === ctrl) {
      memoryCtrl = null
      memoryStatusLoading.value = false
      memoryLoading.value = false
    }
  }
}

function switchTab(tab: 'profile' | 'memory') {
  if (activeTab.value === tab) return
  activeTab.value = tab
  if (!alive || !props.active) return
  const ctx = getAuthContext()
  if (!ctx.token || !isAuthContextCurrent(ctx)) return
  if (tab === 'profile') {
    if (!profile.value && !profileLoading.value) void loadProfile()
  } else {
    if (!memoryStatus.value && !memoryStatusLoading.value) void loadMemorySection()
  }
}

function refreshCurrentTab() {
  if (!alive || !props.active) return
  if (activeTab.value === 'profile') void loadProfile()
  else void loadMemorySection()
}

function toggleBookFilter(knowledgeId: number) {
  selectedBookId.value = selectedBookId.value === knowledgeId ? null : knowledgeId
}

function navigateTo(path: string) {
  if (!alive) return
  if (props.mode === 'drawer') emit('request-close')
  void router.push(path)
}

function buildWeakPrompt(item: LearningProfileWeakChapterVO) {
  return t('memory.askTemplate', {
    book: item.knowledgeTitle,
    chapter: item.chapterTitle,
    question: item.question,
  })
}

function onAskWeakChapter(item: LearningProfileWeakChapterVO) {
  if (!alive) return
  const q = buildWeakPrompt(item)
  if (props.mode === 'drawer') {
    emit('ask-in-chat', { knowledgeId: item.knowledgeId, q })
    emit('request-close')
    return
  }
  void router.push({
    path: '/chat',
    query: { knowledgeId: String(item.knowledgeId), q },
  })
}

function onOpenWeakSource(item: LearningProfileWeakChapterVO) {
  if (!alive || item.fileId == null || !previewPortal) return
  previewPortal({
    id: item.fileId,
    fileId: item.fileId,
    fileName: item.fileName || item.chapterTitle,
    knowledgeId: item.knowledgeId,
    nodeId: item.nodeId ?? undefined,
    locate: item.chapterTitle ? { content: '', query: item.chapterTitle } : undefined,
  })
}

function onSearchInput() {
  clearSearchTimer()
  memoryPage.value = 1
  searchDebounceTimer = setTimeout(() => {
    searchDebounceTimer = null
    if (!alive || !props.active) return
    void loadMemoryListOnly()
  }, 300)
}

function onSearchImmediate() {
  clearSearchTimer()
  memoryPage.value = 1
  if (!alive || !props.active) return
  void loadMemoryListOnly()
}

function clearSearch() {
  searchQuery.value = ''
  onSearchImmediate()
}

function changePage(nextPage: number) {
  if (nextPage < 1 || nextPage > totalPages.value || nextPage === memoryPage.value) return
  memoryPage.value = nextPage
  void loadMemoryListOnly()
}

function toggleCreateComposer() {
  createOpen.value = !createOpen.value
}

function cancelCreate() {
  createOpen.value = false
  createDraft.value = ''
}

async function submitCreate() {
  if (!alive || creating.value) return
  const ctx = getAuthContext()
  if (!ctx.token || !isAuthContextCurrent(ctx)) return
  const trimmed = createDraft.value.trim()
  if (!trimmed) {
    if (typeof ElMessage !== 'undefined') ElMessage.warning(t('memory.emptyError'))
    return
  }
  if (trimmed.length > maxMemoryLength.value) {
    if (typeof ElMessage !== 'undefined') ElMessage.warning(t('memory.tooLongError', { max: maxMemoryLength.value }))
    return
  }

  const gen = authGeneration
  creating.value = true
  try {
    const res = await createMemory(trimmed)
    if (!alive || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    createDraft.value = ''
    createOpen.value = false
    if (typeof ElMessage !== 'undefined') ElMessage.success(t('memory.createSuccess'))
    const created = res.data
    if (created && memoryPage.value === 1) {
      const q = searchQuery.value.trim().toLowerCase()
      const matches = !q || (created.content || '').toLowerCase().includes(q)
      if (matches) {
        const deduped = memories.value.filter(m => m.id !== created.id)
        memories.value = [created, ...deduped].slice(0, MEMORY_PAGE_SIZE)
      }
      memoryTotal.value += 1
    } else {
      memoryPage.value = 1
      await loadMemoryListOnly()
    }
  } catch {
    // request interceptor handles visible error for current session
  } finally {
    if (alive && gen === authGeneration && isAuthContextCurrent(ctx)) {
      creating.value = false
    }
  }
}

function startEdit(item: MemoryRecordVO) {
  if (savingIds.value.has(item.id) || deletingIds.value.has(item.id)) return
  editingId.value = item.id
  editDraft.value = item.content || ''
}

function cancelEdit() {
  editingId.value = null
  editDraft.value = ''
}

async function onEditSave(item: MemoryRecordVO) {
  if (!alive || !item?.id) return
  if (savingIds.value.has(item.id) || deletingIds.value.has(item.id)) return
  const trimmed = editDraft.value.trim()
  if (!trimmed) {
    if (typeof ElMessage !== 'undefined') ElMessage.warning(t('memory.emptyError'))
    return
  }
  if (trimmed.length > maxMemoryLength.value) {
    if (typeof ElMessage !== 'undefined') ElMessage.warning(t('memory.tooLongError', { max: maxMemoryLength.value }))
    return
  }
  if (trimmed === (item.content ?? '').trim()) {
    cancelEdit()
    return
  }

  const ctx = getAuthContext()
  if (!ctx.token || !isAuthContextCurrent(ctx)) return
  const gen = authGeneration
  setMapEntry(savingIds, item.id, ctx)
  try {
    const res = await updateMemory(item.id, trimmed)
    if (!alive || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    const updated = res.data
    if (updated) {
      memories.value = memories.value.map(m => (m.id === item.id ? updated : m))
    }
    if (editingId.value === item.id) {
      editingId.value = null
      editDraft.value = ''
    }
    if (typeof ElMessage !== 'undefined') ElMessage.success(t('memory.updateSuccess'))
  } catch {
    // request interceptor handles visible error for current session
  } finally {
    const locked = savingIds.value.get(item.id)
    if (gen === authGeneration && locked && locked.generation === ctx.generation && locked.token === ctx.token) {
      deleteMapEntry(savingIds, item.id)
    }
  }
}

async function onDelete(item: MemoryRecordVO) {
  if (!alive || !item?.id) return
  if (deletingIds.value.has(item.id) || savingIds.value.has(item.id)) return
  const ctx = getAuthContext()
  if (!ctx.token || !isAuthContextCurrent(ctx)) return
  const gen = authGeneration
  setMapEntry(deletingIds, item.id, ctx)
  const confirmToken = Symbol('memory-delete-confirm')
  openConfirms.add(confirmToken)
  try {
    try {
      await ElMessageBox.confirm(t('memory.deleteConfirm'), t('common.confirm'), { type: 'warning' })
    } finally {
      openConfirms.delete(confirmToken)
    }
    if (!alive || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    await deleteMemory(item.id)
    if (!alive || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    memories.value = memories.value.filter(m => m.id !== item.id)
    memoryTotal.value = Math.max(0, memoryTotal.value - 1)
    if (editingId.value === item.id) {
      editingId.value = null
      editDraft.value = ''
    }
    if (typeof ElMessage !== 'undefined') ElMessage.success(t('memory.deleteSuccess'))
    if (memories.value.length === 0 && memoryPage.value > 1) {
      memoryPage.value -= 1
      await loadMemoryListOnly()
    }
  } catch {
    // canceled or error reported by interceptor
  } finally {
    const locked = deletingIds.value.get(item.id)
    if (gen === authGeneration && locked && locked.generation === ctx.generation && locked.token === ctx.token) {
      deleteMapEntry(deletingIds, item.id)
    }
  }
}

async function onRetrySync() {
  if (!alive || retrying.value) return
  const ctx = getAuthContext()
  if (!ctx.token || !isAuthContextCurrent(ctx)) return
  const gen = authGeneration
  retrying.value = true
  try {
    const res = await retryMemories(10)
    if (!alive || gen !== authGeneration || !isAuthContextCurrent(ctx)) return
    const processed = res.data?.processed ?? 0
    if (typeof ElMessage !== 'undefined') ElMessage.success(t('memory.retrySuccess', { n: processed }))
    await loadMemoryListOnly()
  } catch {
    // interceptor handles error
  } finally {
    if (alive && gen === authGeneration && isAuthContextCurrent(ctx)) {
      retrying.value = false
    }
  }
}

function resetAllState() {
  profileCtrl?.abort()
  profileCtrl = null
  memoryCtrl?.abort()
  memoryCtrl = null
  clearSearchTimer()
  closeOwnedConfirms()

  profile.value = null
  profileLoading.value = false
  profileError.value = ''
  selectedBookId.value = null

  memoryStatus.value = null
  memoryStatusLoading.value = false
  memories.value = []
  memoryTotal.value = 0
  memoryPage.value = 1
  memoryLoading.value = false
  memoryError.value = ''
  searchQuery.value = ''
  createOpen.value = false
  createDraft.value = ''
  creating.value = false
  editingId.value = null
  editDraft.value = ''
  savingIds.value = new Map()
  deletingIds.value = new Map()
  retrying.value = false
}

const unsubAuth = onAuthChange((next) => {
  if (!alive) return
  authGeneration += 1
  resetAllState()

  if (props.mode === 'drawer') {
    if (props.active) emit('request-close')
    return
  }

  if (props.active && next.token && isAuthContextCurrent(next)) {
    if (activeTab.value === 'profile') void loadProfile()
    else void loadMemorySection()
  }
})

watch(
  () => props.active,
  (isActive) => {
    if (!alive) return
    if (isActive) {
      if (activeTab.value === 'profile') void loadProfile()
      else void loadMemorySection()
    } else {
      profileCtrl?.abort()
      profileCtrl = null
      profileLoading.value = false
      memoryCtrl?.abort()
      memoryCtrl = null
      memoryStatusLoading.value = false
      memoryLoading.value = false
      clearSearchTimer()
      closeOwnedConfirms()
    }
  },
)

onMounted(() => {
  if (!alive || !props.active) return
  if (activeTab.value === 'profile') void loadProfile()
  else void loadMemorySection()
})

onBeforeUnmount(() => {
  alive = false
  authGeneration += 1
  unsubAuth()
  profileCtrl?.abort()
  profileCtrl = null
  profileLoading.value = false
  memoryCtrl?.abort()
  memoryCtrl = null
  memoryStatusLoading.value = false
  memoryLoading.value = false
  clearSearchTimer()
  closeOwnedConfirms()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.mp-panel {
  display: flex;
  flex-direction: column;
  gap: $space-4;
  color: $color-text;
}

.mp-topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-3;
  flex-wrap: wrap;
}

.mp-tabs {
  display: inline-flex;
  padding: 3px;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-muted;
}

.mp-tab {
  padding: 6px 14px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: $color-text-secondary;
  font-size: $font-size-sm;
  font-weight: 500;
  cursor: pointer;
  transition: background-color $transition-fast, color $transition-fast;

  &.active {
    background: $color-bg-card;
    color: $color-text;
    font-weight: 600;
    box-shadow: $shadow-card;
  }
}

.mp-section {
  display: flex;
  flex-direction: column;
  gap: $space-4;
}

.mp-status-note {
  margin: 0;
  color: $color-text-secondary;
  font-size: $font-size-sm;
}

.mp-notice-card,
.mp-empty-card,
.mp-unavailable-card {
  padding: $space-6;
  border: 1px solid $color-border;
  border-radius: $radius-md;
  background: $color-bg-card;
}

.mp-empty-title {
  margin: 0 0 $space-2;
  font-family: $font-family-serif;
  font-size: $font-size-md;
  font-weight: 600;
  color: $color-text;
}

.mp-empty-desc,
.mp-notice-text {
  margin: 0 0 $space-3;
  color: $color-text-secondary;
  font-size: $font-size-sm;
  line-height: 1.6;
}

.mp-empty-guide {
  margin: 0 0 $space-4;
  color: $color-text-muted;
  font-size: $font-size-xs;
}

.mp-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: $space-3;
}

.mp-metric-card {
  display: flex;
  flex-direction: column;
  gap: $space-1;
  padding: $space-3 $space-4;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
  text-align: left;

  &--action {
    cursor: pointer;
    transition: border-color $transition-fast;

    &:hover {
      border-color: $color-primary;
    }
  }
}

.mp-metric-label {
  font-size: $font-size-xs;
  color: $color-text-secondary;
}

.mp-metric-value {
  font-size: 22px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  line-height: 1.25;
  color: $color-text;

  &.is-danger {
    color: $color-danger;
  }

  &.is-accent {
    color: $color-accent;
  }
}

.mp-metric-sub,
.mp-metric-link {
  font-size: $font-size-xs;
  color: $color-text-muted;
  font-variant-numeric: tabular-nums;
}

.mp-metric-link {
  color: $color-primary;
}

.mp-track {
  width: 100%;
  height: 3px;
  margin-top: $space-1;
  border-radius: 2px;
  background: $color-muted;
  overflow: hidden;
}

.mp-track-fill {
  height: 100%;
  background: $color-success;
  transition: width $transition-fast;
}

.mp-block {
  display: flex;
  flex-direction: column;
  gap: $space-3;
}

.mp-block-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: $space-2;
}

.mp-block-title {
  margin: 0;
  font-family: $font-family-serif;
  font-size: $font-size-md;
  font-weight: 600;
  color: $color-text;
}

.mp-block-hint {
  margin: 2px 0 0;
  font-size: $font-size-xs;
  color: $color-text-muted;
}

.mp-clear-filter {
  border: 0;
  background: transparent;
  padding: 0;
  color: $color-primary;
  font-size: $font-size-xs;
  cursor: pointer;

  &:hover {
    text-decoration: underline;
  }
}

.mp-book-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: $space-2;
}

.mp-book-item {
  display: flex;
  align-items: center;
  gap: $space-2;
  padding: $space-2 $space-3;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;

  &.selected {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.mp-book-select {
  flex: 1;
  min-width: 0;
  border: 0;
  padding: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.mp-book-row-top {
  display: flex;
  align-items: center;
  gap: $space-2;
  flex-wrap: wrap;
}

.mp-book-name {
  font-size: $font-size-sm;
  font-weight: 600;
  color: $color-text;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.mp-book-cat {
  padding: 1px 6px;
  border: 1px solid $color-border;
  border-radius: 3px;
  font-size: 11px;
  color: $color-text-secondary;
  background: $color-bg;
}

.mp-book-stat {
  margin-left: auto;
  font-size: $font-size-xs;
  color: $color-text-secondary;
  font-variant-numeric: tabular-nums;
}

.mp-book-open {
  flex-shrink: 0;
  padding: 4px 10px;
  border: 1px solid $color-border;
  border-radius: 4px;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: $font-size-xs;
  cursor: pointer;

  &:hover {
    border-color: $color-primary;
    color: $color-primary;
  }
}

.mp-weak-empty {
  display: flex;
  align-items: center;
  gap: $space-3;
  padding: $space-4;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
}

.mp-weak-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: $space-2;
}

.mp-weak-card {
  display: flex;
  flex-direction: column;
  gap: $space-2;
  padding: $space-3 $space-4;
  border: 1px solid $color-border;
  border-left-width: 3px;
  border-radius: $radius-sm;
  background: $color-bg-card;

  &.spine-danger {
    border-left-color: $color-danger;
  }

  &.spine-accent {
    border-left-color: $color-accent;
  }
}

.mp-weak-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: $space-2;
}

.mp-weak-titles {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.mp-weak-chapter {
  font-size: $font-size-sm;
  font-weight: 600;
  color: $color-text;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.mp-weak-source {
  font-size: $font-size-xs;
  color: $color-text-muted;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.mp-reason-badge {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 3px;
  font-size: 11px;
  font-weight: 500;

  &.is-danger {
    background: rgba(161, 57, 48, 0.1);
    color: $color-danger;
  }

  &.is-accent {
    background: rgba(135, 91, 26, 0.1);
    color: $color-accent;
  }
}

.mp-weak-question {
  margin: 0;
  font-size: $font-size-sm;
  color: $color-text-secondary;
  line-height: 1.55;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.mp-weak-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-2;
  flex-wrap: wrap;
}

.mp-sm2-meta {
  font-size: $font-size-xs;
  color: $color-text-muted;
  font-variant-numeric: tabular-nums;
}

.mp-weak-actions {
  display: flex;
  align-items: center;
  gap: $space-2;
  margin-left: auto;
}

.mp-action-btn {
  padding: 4px 10px;
  border: 1px solid $color-border;
  border-radius: 4px;
  background: $color-bg;
  color: $color-text;
  font-size: $font-size-xs;
  cursor: pointer;

  &:hover:not(:disabled) {
    border-color: $color-primary;
    color: $color-primary;
  }

  &:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  &--primary {
    border-color: $color-primary;
    background: $color-primary-light;
    color: $color-primary;
    font-weight: 500;
  }

  &--danger:hover:not(:disabled) {
    border-color: $color-danger;
    color: $color-danger;
  }
}

.mp-memory-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-3;
  flex-wrap: wrap;
}

.mp-search-wrap {
  flex: 1;
  min-width: 220px;
  display: flex;
  align-items: center;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
  padding: 0 $space-2;
}

.mp-search-input {
  flex: 1;
  border: 0;
  outline: none;
  background: transparent;
  padding: 7px 4px;
  color: $color-text;
  font-size: $font-size-sm;
  font-family: inherit;
}

.mp-search-clear {
  border: 0;
  background: transparent;
  color: $color-text-muted;
  font-size: $font-size-xs;
  cursor: pointer;

  &:hover {
    color: $color-text;
  }
}

.mp-toolbar-actions {
  display: flex;
  align-items: center;
  gap: $space-2;
}

.mp-composer {
  display: flex;
  flex-direction: column;
  gap: $space-2;
  padding: $space-3;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
}

.mp-textarea {
  width: 100%;
  box-sizing: border-box;
  padding: $space-2 $space-3;
  border: 1px solid $color-border;
  border-radius: 4px;
  background: $color-bg;
  color: $color-text;
  font-family: inherit;
  font-size: $font-size-sm;
  line-height: 1.55;
  resize: vertical;
}

.mp-composer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-2;
}

.mp-char-count {
  font-size: $font-size-xs;
  color: $color-text-muted;
  font-variant-numeric: tabular-nums;

  &.is-over {
    color: $color-danger;
    font-weight: 600;
  }
}

.mp-composer-btns {
  display: flex;
  align-items: center;
  gap: $space-2;
}

.mp-memory-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: $space-2;
}

.mp-memory-row {
  display: flex;
  flex-direction: column;
  gap: $space-2;
  padding: $space-3 $space-4;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
}

.mp-memory-main {
  display: flex;
  flex-direction: column;
  gap: $space-1;
}

.mp-memory-content {
  margin: 0;
  font-size: $font-size-sm;
  color: $color-text;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.mp-memory-meta {
  display: flex;
  align-items: center;
  gap: $space-3;
  flex-wrap: wrap;
  font-size: $font-size-xs;
  color: $color-text-muted;
  font-variant-numeric: tabular-nums;
}

.mp-sync-badge {
  padding: 1px 6px;
  border-radius: 3px;
  font-size: 11px;
  font-weight: 500;

  &.is-pending {
    background: rgba(135, 98, 31, 0.12);
    color: $color-warning;
  }

  &.is-failed {
    background: rgba(161, 57, 48, 0.12);
    color: $color-danger;
  }
}

.mp-memory-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: $space-2;
}

.mp-pagination {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-3;
  padding-top: $space-2;
}

.mp-page-info {
  font-size: $font-size-xs;
  color: $color-text-secondary;
  font-variant-numeric: tabular-nums;
}

.mp-page-btns {
  display: flex;
  align-items: center;
  gap: $space-2;
}

@media (max-width: 768px) {
  .mp-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
