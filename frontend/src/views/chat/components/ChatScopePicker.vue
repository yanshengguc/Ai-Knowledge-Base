<template>
  <div ref="rootRef" class="scope-picker" :class="{ scoped: modelValue.length > 0, open }">
    <div class="scope-trigger-wrap">
      <button
        type="button"
        class="scope-trigger"
        :aria-expanded="open"
        aria-haspopup="listbox"
        @click="togglePanel"
      >
        <span class="scope-dot" aria-hidden="true" />
        <span class="scope-label">
          {{ modelValue.length > 0 ? t('chat.scopeSelected', { n: modelValue.length }) : t('chat.scopeAll') }}
        </span>
        <span class="scope-caret" :class="{ rotated: open }" aria-hidden="true">▾</span>
      </button>
      <button
        v-if="modelValue.length > 0"
        type="button"
        class="scope-clear-btn"
        :aria-label="t('chat.scopeClear')"
        :title="t('chat.scopeClear')"
        @click.stop="clearScope"
      >
        ×
      </button>
    </div>

    <div v-if="open" class="scope-panel" role="dialog" :aria-label="t('chat.scopeLabel')">
      <div class="scope-panel-head">
        <input
          type="text"
          class="scope-search-input"
          :value="searchQuery"
          :placeholder="t('chat.scopeSearchPlaceholder')"
          :aria-label="t('chat.scopeSearchPlaceholder')"
          @input="onSearchInput"
        />
        <button
          v-if="modelValue.length > 0"
          type="button"
          class="scope-reset-btn"
          @click="clearScope"
        >
          {{ t('chat.scopeReset') }}
        </button>
      </div>

      <div v-if="loading" class="scope-state">{{ t('chat.scopeLoading') }}</div>
      <div v-else-if="loadError" class="scope-state scope-state-error">
        <span>{{ t('chat.scopeLoadFailed') }}</span>
        <button type="button" class="scope-retry-btn" @click="reloadBooks">
          {{ t('chat.scopeRetry') }}
        </button>
      </div>
      <div v-else-if="knowledgeList.length === 0" class="scope-state">{{ t('chat.scopeEmpty') }}</div>
      <div v-else-if="filteredBooks.length === 0" class="scope-state">{{ t('chat.scopeNoMatch') }}</div>
      <div v-else class="scope-list" role="listbox" aria-multiselectable="true">
        <button
          v-for="item in filteredBooks"
          :key="item.id"
          type="button"
          role="option"
          class="scope-item"
          :class="{ selected: selectedSet.has(item.id) }"
          :aria-selected="selectedSet.has(item.id)"
          @click="toggleBook(item.id)"
        >
          <span class="scope-check" aria-hidden="true">{{ selectedSet.has(item.id) ? '✓' : '' }}</span>
          <span class="scope-item-title">{{ item.title }}</span>
          <span v-if="item.category" class="scope-item-cat">{{ item.category }}</span>
        </button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { getKnowledgeList2 } from '@/api/modules/knowledge'
import type { KnowledgeVO } from '@/types/api'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'

const props = defineProps<{ modelValue: number[] }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: number[]): void }>()

const { t } = useI18n()

const rootRef = ref<HTMLElement | null>(null)
const open = ref(false)
const loading = ref(false)
const loadError = ref(false)
const searchQuery = ref('')
const knowledgeList = ref<KnowledgeVO[]>([])

let alive = true
let loaded = false
let listController: AbortController | null = null

const selectedSet = computed(() => new Set(props.modelValue))

const filteredBooks = computed(() => {
  const kw = searchQuery.value.trim().toLowerCase()
  if (!kw) return knowledgeList.value
  return knowledgeList.value.filter((item) => {
    const title = (item.title || '').toLowerCase()
    const category = (item.category || '').toLowerCase()
    return title.includes(kw) || category.includes(kw)
  })
})

function cancelLoad() {
  listController?.abort()
  listController = null
  loading.value = false
}

function attachDocumentListeners() {
  if (typeof document === 'undefined') return
  document.addEventListener('mousedown', onDocumentMouseDown)
  document.addEventListener('keydown', onDocumentKeyDown)
}

function detachDocumentListeners() {
  if (typeof document === 'undefined') return
  document.removeEventListener('mousedown', onDocumentMouseDown)
  document.removeEventListener('keydown', onDocumentKeyDown)
}

function onDocumentMouseDown(event: MouseEvent) {
  if (!open.value) return
  const target = event.target as Node | null
  if (target && rootRef.value && typeof rootRef.value.contains === 'function' && rootRef.value.contains(target)) {
    return
  }
  closePanel()
}

function onDocumentKeyDown(event: KeyboardEvent) {
  if (open.value && event.key === 'Escape') {
    closePanel()
  }
}

async function loadBooks(force = false) {
  if (!alive || !open.value) return
  if (loaded && !force) return
  const context = getAuthContext()
  if (!context.token) return

  cancelLoad()
  const controller = new AbortController()
  listController = controller
  loading.value = true
  loadError.value = false

  try {
    const res = await getKnowledgeList2(controller.signal)
    if (!alive || listController !== controller || controller.signal.aborted || !open.value || !isAuthContextCurrent(context)) {
      return
    }
    knowledgeList.value = Array.isArray(res.data) ? res.data : []
    loaded = true
  } catch {
    if (alive && listController === controller && !controller.signal.aborted && open.value && isAuthContextCurrent(context)) {
      loadError.value = true
    }
  } finally {
    if (listController === controller) {
      listController = null
      loading.value = false
    }
  }
}

function openPanel() {
  if (!alive || open.value) return
  open.value = true
  attachDocumentListeners()
  void loadBooks()
}

function closePanel() {
  if (!open.value) {
    cancelLoad()
    return
  }
  open.value = false
  cancelLoad()
  detachDocumentListeners()
}

function togglePanel() {
  if (open.value) closePanel()
  else openPanel()
}

function reloadBooks() {
  void loadBooks(true)
}

function onSearchInput(event: Event | string) {
  if (typeof event === 'string') {
    searchQuery.value = event
    return
  }
  const target = event.target as HTMLInputElement | null
  searchQuery.value = target?.value ?? ''
}

function toggleBook(id: number) {
  const next = new Set(props.modelValue)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  emit('update:modelValue', Array.from(next))
}

function clearScope() {
  if (props.modelValue.length > 0) {
    emit('update:modelValue', [])
  }
}

const unsubscribeAuth = onAuthChange(() => {
  if (!alive) return
  closePanel()
  knowledgeList.value = []
  loaded = false
  loadError.value = false
  searchQuery.value = ''
  if (props.modelValue.length > 0) {
    emit('update:modelValue', [])
  }
})

onBeforeUnmount(() => {
  alive = false
  closePanel()
  unsubscribeAuth()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.scope-picker {
  position: relative;
  display: inline-flex;
  align-items: center;
}

.scope-trigger-wrap {
  display: inline-flex;
  align-items: center;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg;
  transition: border-color $transition-fast, background-color $transition-fast;

  .scope-picker.open &,
  &:hover {
    border-color: $color-primary;
  }

  .scope-picker.scoped & {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.scope-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 9px;
  border: 0;
  background: transparent;
  color: $color-text-secondary;
  font: inherit;
  font-size: $font-size-xs;
  font-weight: 500;
  line-height: 1.5;
  cursor: pointer;

  .scope-picker.scoped & {
    color: $color-primary;
    font-weight: 600;
  }
}

.scope-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: $color-text-muted;
  flex-shrink: 0;

  .scope-picker.scoped & {
    background: $color-primary;
  }
}

.scope-label {
  white-space: nowrap;
}

.scope-caret {
  font-size: 10px;
  line-height: 1;
  color: $color-text-muted;
  transition: transform $transition-fast;

  &.rotated {
    transform: rotate(180deg);
  }
}

.scope-clear-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 2px 7px 2px 2px;
  border: 0;
  background: transparent;
  color: $color-primary;
  font-size: 13px;
  line-height: 1;
  cursor: pointer;

  &:hover {
    color: $color-danger;
  }
}

.scope-panel {
  position: absolute;
  left: 0;
  bottom: calc(100% + 6px);
  z-index: 30;
  width: min(320px, 84vw);
  padding: $space-2;
  background: $color-bg-card;
  border: 1px solid $color-border;
  border-radius: $radius-md;
  box-shadow: $shadow-pop;
}

.scope-panel-head {
  display: flex;
  align-items: center;
  gap: $space-2;
  margin-bottom: $space-2;
}

.scope-search-input {
  flex: 1;
  min-width: 0;
  padding: 5px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  background: $color-bg;
  color: $color-text;
  font: inherit;
  font-size: $font-size-xs;
  outline: none;

  &:focus {
    border-color: $color-primary;
    background: $color-bg-card;
  }
}

.scope-reset-btn,
.scope-retry-btn {
  flex-shrink: 0;
  padding: 4px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  background: $color-bg;
  color: $color-primary;
  font: inherit;
  font-size: 11px;
  cursor: pointer;

  &:hover {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.scope-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: $space-2;
  padding: $space-4 $space-2;
  color: $color-text-muted;
  font-size: $font-size-xs;
}

.scope-state-error {
  color: $color-danger;
}

.scope-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  max-height: 220px;
  overflow-y: auto;
}

.scope-item {
  display: flex;
  align-items: center;
  gap: $space-2;
  width: 100%;
  padding: 6px 8px;
  border: 1px solid transparent;
  border-radius: $radius-sm;
  background: transparent;
  color: $color-text;
  font: inherit;
  font-size: $font-size-xs;
  text-align: left;
  cursor: pointer;
  transition: background-color $transition-fast, border-color $transition-fast;

  &:hover {
    background: $color-hover;
  }

  &.selected {
    background: $color-primary-light;
    border-color: var(--app-border-light);
    color: $color-primary;
    font-weight: 500;
  }
}

.scope-check {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 14px;
  height: 14px;
  flex-shrink: 0;
  border: 1px solid $color-border;
  border-radius: 3px;
  background: $color-bg-card;
  font-size: 10px;
  line-height: 1;

  .scope-item.selected & {
    border-color: $color-primary;
    background: $color-primary;
    color: $color-on-primary;
  }
}

.scope-item-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.scope-item-cat {
  flex-shrink: 0;
  padding: 1px 6px;
  border: 1px solid var(--app-border-light);
  border-radius: 3px;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 11px;
}
</style>
