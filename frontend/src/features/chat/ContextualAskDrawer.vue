<template>
  <el-drawer
    :model-value="visible"
    :size="size"
    :show-close="false"
    class="contextual-ask-drawer"
    @update:model-value="onDrawerToggle"
  >
    <template #header="{ titleId, titleClass, close }">
      <div class="ask-header">
        <div class="ask-header-main">
          <span :id="titleId" :class="titleClass" class="ask-title" role="heading" aria-level="2">
            {{ t('chat.askDrawerTitle') }}
          </span>
          <div class="ask-scope-pills">
            <span class="ask-pill ask-pill--book">
              {{ scopeBookText }}
            </span>
            <span v-if="fileName" class="ask-pill">{{ fileName }}</span>
            <span v-if="chapterTitle" class="ask-pill ask-pill--chapter">
              {{ t('chat.askScopeChapter', { title: chapterTitle }) }}
            </span>
          </div>
          <p v-if="headingPath" class="ask-heading-path">{{ headingPath }}</p>
        </div>
        <div class="ask-header-actions">
          <el-button size="small" plain class="ask-open-full" @click="openFullChat">
            {{ t('chat.openFullChat') }}
          </el-button>
          <el-button size="small" text class="ask-size-btn" @click="toggle">
            {{ fullscreen ? t('common.halfscreen') : t('common.fullscreen') }}
          </el-button>
          <el-button size="small" text class="ask-close-btn" :aria-label="t('common.cancel')" @click="close">
            ×
          </el-button>
        </div>
      </div>
    </template>

    <div class="ask-body">
      <div class="ask-prompts">
        <button
          v-for="(chip, idx) in quickPrompts"
          :key="idx"
          type="button"
          class="ask-chip"
          @click="applyPrompt(chip)"
        >
          {{ chip }}
        </button>
      </div>

      <label v-if="clippedExcerpt" class="ask-excerpt-toggle">
        <input v-model="includeExcerpt" type="checkbox" />
        <span class="ask-excerpt-label">{{ t('chat.askIncludeExcerpt') }}</span>
        <span class="ask-excerpt-preview">{{ clippedExcerpt }}</span>
      </label>

      <div ref="messageListRef" class="ask-messages">
        <p v-if="!messages.length" class="ask-empty">{{ t('chat.askEmpty') }}</p>

        <div v-for="msg in messages" :key="msg.id" :class="['ask-msg', `ask-msg--${msg.role}`]">
          <div class="ask-bubble">
            <div v-if="msg.retrievalMeta" class="ask-meta-wrap">
              <button
                type="button"
                class="ask-meta-pill"
                :aria-expanded="expandedMetaIds.has(msg.id)"
                @click="toggleMetaExpand(msg.id)"
              >
                <span class="meta-summary">{{ t('chat.metaHits', { n: msg.retrievalMeta.finalCount }) }}</span>
                <span v-if="msg.retrievalMeta.rewrittenQuery" class="meta-badge">{{ t('chat.metaRewritten') }}</span>
                <span v-if="msg.retrievalMeta.scopedCount > 0" class="meta-badge">{{ t('chat.metaScoped', { n: msg.retrievalMeta.scopedCount }) }}</span>
                <span class="meta-elapsed">{{ t('chat.metaElapsed', { ms: msg.retrievalMeta.elapsedMs }) }}</span>
              </button>
              <div v-if="expandedMetaIds.has(msg.id)" class="ask-meta-detail">
                <div v-if="msg.retrievalMeta.rewrittenQuery" class="meta-query-line">
                  {{ t('chat.metaRewrittenQuery', { q: msg.retrievalMeta.rewrittenQuery }) }}
                </div>
                <div class="meta-metrics">
                  <span class="meta-metric">{{ t('chat.metaVectorHits', { n: msg.retrievalMeta.vectorHits }) }}</span>
                  <span class="meta-metric">{{ t('chat.metaBm25Hits', { n: msg.retrievalMeta.bm25Hits }) }}</span>
                  <span class="meta-metric">{{ msg.retrievalMeta.reranked ? t('chat.metaReranked') : t('chat.metaNotReranked') }}</span>
                  <span class="meta-metric">{{ msg.retrievalMeta.treeBoostHits > 0 ? t('chat.metaTreeBoostHits', { n: msg.retrievalMeta.treeBoostHits }) : t('chat.metaTreeBoostNone') }}</span>
                  <span class="meta-metric">{{ msg.retrievalMeta.cacheHit ? t('chat.metaCacheHit') : t('chat.metaCacheMiss') }}</span>
                </div>
              </div>
            </div>

            <div v-if="msg.toolCalls && msg.toolCalls.length" class="ask-tool-trace">
              <div v-for="tc in msg.toolCalls" :key="`${tc.step}-${tc.tool}`" class="ask-tool-step">
                <span class="ask-tool-num">{{ tc.step }}</span>
                <span class="ask-tool-name">{{ tc.tool }}</span>
                <span v-if="tc.summary" class="ask-tool-summary">{{ tc.summary }}</span>
              </div>
            </div>

            <div v-if="msg.loading && !msg.content" class="ask-loading">
              {{ t('chat.thinking') }}…
            </div>

            <div
              v-if="msg.displayContent || msg.content"
              class="ask-content markdown-body"
              @click="onMessageContentClick($event, msg)"
            >
              <span v-if="msg.role === 'user'">{{ msg.displayContent || msg.content }}</span>
              <span v-else v-html="renderMessageContent(msg)" />
              <span v-if="msg.streaming" class="ask-cursor" />
            </div>

            <p v-if="msg.stopped" class="ask-status ask-status--stopped">
              {{ t('chat.generationStopped') }}
            </p>
            <p v-if="msg.error" class="ask-status ask-status--error">
              {{ msg.errorMessage || t('chat.answerFailed') }}
            </p>

            <div v-if="msg.references && msg.references.length" class="ask-refs">
              <div class="ask-refs-head">
                <span>{{ t('chat.references') }} ({{ msg.references.length }})</span>
                <button
                  v-if="msg.references.length > 3"
                  type="button"
                  class="ask-refs-toggle"
                  @click="toggleRefsExpand(msg.id)"
                >
                  {{ expandedRefIds.has(msg.id)
                    ? t('chat.collapseRefs')
                    : t('chat.showAllRefs', { n: msg.references.length - 3 }) }}
                </button>
              </div>
              <ul class="ask-refs-list">
                <li
                  v-for="(refItem, ri) in visibleReferences(msg)"
                  :key="`${refItem.fileId ?? refItem.fileName ?? 'ref'}-${refItem.chunkIndex ?? ri}`"
                  class="ask-ref-item"
                >
                  <span class="ask-ref-label">
                    [{{ ri + 1 }}] {{ refItem.fileName || `${t('chat.material')} ${ri + 1}` }}
                    <template v-if="refItem.chunkIndex != null"> #{{ refItem.chunkIndex }}</template>
                  </span>
                  <button
                    v-if="refItem.fileId"
                    type="button"
                    class="ask-ref-jump"
                    @click="openRefSource(refItem)"
                  >
                    {{ t('chat.locateSource') }}
                  </button>
                </li>
              </ul>
            </div>
          </div>
        </div>
      </div>

      <div class="ask-composer">
        <div class="ask-options">
          <label class="ask-toggle">
            <input v-model="webSearchOn" type="checkbox" />
            <span>{{ t('chat.webSearch') }}</span>
          </label>
          <label class="ask-toggle">
            <input v-model="agentOn" type="checkbox" />
            <span>{{ t('chat.agentMode') }}</span>
          </label>
        </div>

        <p v-if="validationError" class="ask-validation-error" role="alert">{{ validationError }}</p>

        <div class="ask-input-row">
          <textarea
            v-model="input"
            class="ask-textarea"
            rows="2"
            :placeholder="t('chat.askPlaceholder')"
            @keydown.enter.exact.prevent="onSend"
          />
          <div class="ask-actions">
            <el-button
              v-if="sending"
              size="small"
              type="warning"
              plain
              @click="onStop"
            >
              {{ t('chat.stop') }}
            </el-button>
            <el-button
              v-else
              size="small"
              type="primary"
              :disabled="!input.trim()"
              @click="onSend"
            >
              {{ t('chat.askSend') }}
            </el-button>
          </div>
        </div>
      </div>
    </div>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { getAuthContext, isAuthContextCurrent, onAuthChange, type AuthContext } from '@/utils/auth'
import { startChatStream, type ChatStreamController } from '@/utils/chatStream'
import { renderMarkdown } from '@/utils/markdown'
import { useDrawerSize } from '@/composables/useDrawerSize'
import type { RetrievalMeta, SearchResult, ToolTraceEvent } from '@/types/api'

interface DrawerMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  displayContent?: string
  references?: SearchResult[]
  retrievalMeta?: RetrievalMeta
  toolCalls?: ToolTraceEvent[]
  loading?: boolean
  streaming?: boolean
  stopped?: boolean
  error?: boolean
  errorMessage?: string
}

const props = defineProps<{
  visible: boolean
  knowledgeId: number | null
  knowledgeTitle?: string
  fileId?: number | null
  fileName?: string
  chapterTitle?: string
  headingPath?: string
  excerpt?: string
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'openSource', refItem: SearchResult): void
}>()

const { t } = useI18n()
const router = useRouter()
const { fullscreen, size, toggle } = useDrawerSize('min(560px, 92vw)')

const previewPortal = inject<((opts: {
  id: number
  fileName?: string
  locate?: { content: string; query: string }
}) => void) | null>('aikb-preview-portal', null)

const EXCERPT_MAX = 300
const MESSAGE_MAX = 2000

const input = ref('')
const includeExcerpt = ref(true)
const webSearchOn = ref(false)
const agentOn = ref(false)
const sending = ref(false)
const validationError = ref('')
const messages = ref<DrawerMessage[]>([])
const expandedMetaIds = ref<Set<string>>(new Set())
const expandedRefIds = ref<Set<string>>(new Set())
const messageListRef = ref<HTMLElement | null>(null)

let alive = true
let drawerSession = 0
let msgSeq = 0

interface ActiveDrawerStream {
  session: number
  context: AuthContext
  controller: ChatStreamController
  assistantMsg: DrawerMessage
}

let activeStream: ActiveDrawerStream | null = null

const clippedExcerpt = computed(() => {
  const raw = (props.excerpt || '').trim()
  if (!raw) return ''
  return raw.length > EXCERPT_MAX ? `${raw.slice(0, EXCERPT_MAX - 1)}…` : raw
})

const scopeBookText = computed(() => {
  if (props.knowledgeTitle) return t('chat.askScopeBook', { title: props.knowledgeTitle })
  if (props.knowledgeId != null && Number.isSafeInteger(props.knowledgeId) && props.knowledgeId > 0) {
    return t('chat.askScopeBook', { title: `#${props.knowledgeId}` })
  }
  return t('chat.askScopeAll')
})

const quickPrompts = computed(() => {
  const chapter = (props.chapterTitle || '').trim()
  if (chapter) {
    return [
      t('chat.askChipChapter1', { title: chapter }),
      t('chat.askChipChapter2', { title: chapter }),
      t('chat.askChipChapter3', { title: chapter }),
    ]
  }
  const book = (props.knowledgeTitle || props.fileName || '').trim()
  if (book) {
    return [
      t('chat.askChipBook1', { title: book }),
      t('chat.askChipBook2', { title: book }),
      t('chat.askChipBook3', { title: book }),
    ]
  }
  return [
    t('chat.starter1'),
    t('chat.starter2'),
    t('chat.starter3'),
  ]
})

function nextMessageId(prefix: string): string {
  msgSeq += 1
  return `ask-${prefix}-${msgSeq}`
}

function onDrawerToggle(val: boolean) {
  emit('update:visible', val)
}

function applyPrompt(promptText: string) {
  validationError.value = ''
  input.value = promptText
}

function abortActiveStream(markStopped = true) {
  const current = activeStream
  activeStream = null
  sending.value = false
  if (!current) return
  void current.controller.cancel().catch(() => { /* best-effort cancel */ })
  if (markStopped && (current.assistantMsg.loading || current.assistantMsg.streaming)) {
    current.assistantMsg.loading = false
    current.assistantMsg.streaming = false
    current.assistantMsg.stopped = true
  }
}

watch(
  () => props.visible,
  (isOpen) => {
    if (!isOpen) {
      drawerSession += 1
      abortActiveStream(true)
    }
  },
  { flush: 'sync' },
)

watch(
  () => [props.knowledgeId, props.fileId, props.chapterTitle] as const,
  ([nextK], [prevK]) => {
    drawerSession += 1
    abortActiveStream(true)
    validationError.value = ''
    if (nextK !== prevK) {
      messages.value = []
      expandedMetaIds.value = new Set()
      expandedRefIds.value = new Set()
    }
  },
  { flush: 'sync' },
)

const unsubscribeAuth = onAuthChange(() => {
  drawerSession += 1
  abortActiveStream(false)
  messages.value = []
  input.value = ''
  validationError.value = ''
  expandedMetaIds.value = new Set()
  expandedRefIds.value = new Set()
  if (props.visible) emit('update:visible', false)
})

onBeforeUnmount(() => {
  alive = false
  drawerSession += 1
  unsubscribeAuth()
  abortActiveStream(false)
})

function buildOutgoingMessage(rawQuestion: string): string {
  const trimmed = rawQuestion.trim()
  if (!trimmed) return ''
  if (includeExcerpt.value && clippedExcerpt.value) {
    const prefix = props.chapterTitle
      ? `[${props.chapterTitle}] ${clippedExcerpt.value}`
      : clippedExcerpt.value
    return `${prefix}\n\n${trimmed}`
  }
  return trimmed
}

function scrollToBottom() {
  void nextTick(() => {
    const el = messageListRef.value
    if (el && typeof el.scrollTo === 'function') {
      el.scrollTo({ top: el.scrollHeight, behavior: 'auto' })
    }
  })
}

async function onSend() {
  if (!alive || !props.visible || sending.value) return
  const context = getAuthContext()
  if (!context.token || !isAuthContextCurrent(context)) return

  const rawQuestion = input.value.trim()
  if (!rawQuestion) return

  const outgoing = buildOutgoingMessage(rawQuestion)
  if (outgoing.length > MESSAGE_MAX) {
    validationError.value = t('chat.askTooLong')
    if (typeof ElMessage !== 'undefined') ElMessage.warning(t('chat.askTooLong'))
    return
  }

  validationError.value = ''
  input.value = ''
  const session = drawerSession

  messages.value.push({
    id: nextMessageId('u'),
    role: 'user',
    content: outgoing,
    displayContent: rawQuestion,
  })
  messages.value.push({
    id: nextMessageId('a'),
    role: 'assistant',
    content: '',
    loading: true,
    streaming: false,
    ...(agentOn.value ? { toolCalls: [] } : {}),
  })
  const assistantMsg = messages.value[messages.value.length - 1]
  scrollToBottom()

  const knowledgeIds = props.knowledgeId != null && Number.isSafeInteger(props.knowledgeId) && props.knowledgeId > 0
    ? [props.knowledgeId]
    : undefined

  sending.value = true
  let streamEntry: ActiveDrawerStream
  const isEntryCurrent = () =>
    alive && activeStream === streamEntry && streamEntry.session === drawerSession && isAuthContextCurrent(streamEntry.context)

  const controller = startChatStream({
    message: outgoing,
    enableWebSearch: webSearchOn.value,
    enableAgent: agentOn.value,
    knowledgeIds,
    context,
    onToken(chunk) {
      if (!isEntryCurrent()) return
      assistantMsg.content += chunk
      assistantMsg.loading = false
      assistantMsg.streaming = true
      scrollToBottom()
    },
    onMeta(meta) {
      if (!isEntryCurrent()) return
      assistantMsg.retrievalMeta = meta
    },
    onTool(tool) {
      if (!isEntryCurrent()) return
      if (!assistantMsg.toolCalls) assistantMsg.toolCalls = []
      assistantMsg.toolCalls.push(tool)
    },
    onRefs(refs) {
      if (!isEntryCurrent()) return
      assistantMsg.references = refs
      assistantMsg.streaming = false
      assistantMsg.loading = false
    },
    onStopped() {
      if (!isEntryCurrent()) return
      assistantMsg.stopped = true
      assistantMsg.loading = false
      assistantMsg.streaming = false
    },
    onError(message) {
      if (!isEntryCurrent()) return
      assistantMsg.error = true
      assistantMsg.errorMessage = message
      if (!assistantMsg.content) assistantMsg.content = ''
      assistantMsg.loading = false
      assistantMsg.streaming = false
    },
  })

  streamEntry = { session, context, controller, assistantMsg }
  activeStream = streamEntry

  try {
    await controller.promise
  } finally {
    if (activeStream === streamEntry) {
      activeStream = null
      if (alive && streamEntry.session === drawerSession && isAuthContextCurrent(streamEntry.context)) {
        assistantMsg.loading = false
        assistantMsg.streaming = false
        sending.value = false
      }
    }
  }
}

async function onStop() {
  const current = activeStream
  if (!current) return
  activeStream = null
  sending.value = false
  await current.controller.cancel().catch(() => false)
  if (alive && current.session === drawerSession && isAuthContextCurrent(current.context)) {
    current.assistantMsg.stopped = true
    current.assistantMsg.loading = false
    current.assistantMsg.streaming = false
  }
}

function openFullChat() {
  const q = input.value.trim().slice(0, MESSAGE_MAX)
  emit('update:visible', false)
  const query: Record<string, string> = {}
  if (props.knowledgeId != null && Number.isSafeInteger(props.knowledgeId) && props.knowledgeId > 0) {
    query.knowledgeId = String(props.knowledgeId)
  }
  if (q) query.q = q
  void router.push({ path: '/chat', query })
}

function toggleMetaExpand(msgId: string) {
  const next = new Set(expandedMetaIds.value)
  if (next.has(msgId)) next.delete(msgId)
  else next.add(msgId)
  expandedMetaIds.value = next
}

function visibleReferences(msg: DrawerMessage) {
  const list = msg.references || []
  return expandedRefIds.value.has(msg.id) ? list : list.slice(0, 3)
}

function toggleRefsExpand(msgId: string) {
  const next = new Set(expandedRefIds.value)
  if (next.has(msgId)) next.delete(msgId)
  else next.add(msgId)
  expandedRefIds.value = next
}

function openRefSource(refItem: SearchResult) {
  if (!refItem) return
  if (previewPortal && refItem.fileId) {
    previewPortal({
      id: refItem.fileId,
      fileName: refItem.fileName,
      locate: refItem.content ? { content: refItem.content, query: '' } : undefined,
    })
    return
  }
  emit('openSource', refItem)
}

const SKIP_CITE_TAGS = new Set(['pre', 'code', 'a', 'button'])

function escapeHtmlAttr(value: string): string {
  return value
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
}

function renderMessageContent(msg: DrawerMessage): string {
  const html = renderMarkdown(msg.content)
  const refs = msg.references
  if (msg.role !== 'assistant' || !refs?.length || !html) return html

  const skipCounts: Record<string, number> = { pre: 0, code: 0, a: 0, button: 0 }
  const isSkipped = () =>
    skipCounts.pre > 0 || skipCounts.code > 0 || skipCounts.a > 0 || skipCounts.button > 0

  const tokenRe = /(<\/?[a-zA-Z](?:[^>"']|"[^"]*"|'[^']*')*>|<!--[\s\S]*?-->)|([^<]+|<)/g
  let out = ''
  let match: RegExpExecArray | null

  while ((match = tokenRe.exec(html)) !== null) {
    const tag = match[1]
    const text = match[2]
    if (tag) {
      out += tag
      const tagMatch = /^<\s*(\/?)\s*([a-zA-Z0-9-]+)([\s\S]*)>$/.exec(tag)
      if (tagMatch) {
        const isClosing = tagMatch[1] === '/'
        const name = tagMatch[2].toLowerCase()
        const attrs = tagMatch[3]
        const isSelfClosing = attrs.trimEnd().endsWith('/')
        if (SKIP_CITE_TAGS.has(name)) {
          if (isClosing) {
            if (skipCounts[name] > 0) skipCounts[name] -= 1
          } else if (!isSelfClosing) {
            skipCounts[name] += 1
          }
        }
      }
    } else if (text) {
      if (isSkipped()) {
        out += text
      } else {
        out += text.replace(/\[(\d+)\]/g, (full, numStr) => {
          const n = Number(numStr)
          if (!Number.isInteger(n) || n < 1 || n > refs.length) return full
          const refItem = refs[n - 1]
          const sourceLabel = refItem?.fileName || `${t('chat.material')} ${n}`
          const chunkSuffix = refItem?.chunkIndex != null ? ` #${refItem.chunkIndex}` : ''
          const title = escapeHtmlAttr(t('chat.citeTooltip', { source: `${sourceLabel}${chunkSuffix}` }))
          return `<button type="button" class="inline-cite-btn" data-cite-idx="${n - 1}" title="${title}">[${n}]</button>`
        })
      }
    }
  }

  return out
}

function onMessageContentClick(event: MouseEvent, msg: DrawerMessage) {
  const target = event.target as HTMLElement | null
  const btn = typeof target?.closest === 'function'
    ? (target.closest('button[data-cite-idx]') as HTMLElement | null)
    : (target && (target.getAttribute?.('data-cite-idx') != null || target.dataset?.citeIdx != null) ? target : null)
  if (!btn) return
  const rawIdx = btn.getAttribute?.('data-cite-idx') ?? btn.dataset?.citeIdx
  if (rawIdx == null || rawIdx === '') return
  const idx = Number(rawIdx)
  if (!Number.isInteger(idx) || idx < 0) return
  const refItem = msg.references?.[idx]
  if (!refItem) return
  openRefSource(refItem)
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.ask-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: $space-3;
  width: 100%;
  min-width: 0;
}

.ask-header-main {
  flex: 1;
  min-width: 0;
}

.ask-title {
  display: block;
  font-family: $font-family-display;
  font-size: $font-size-md;
  font-weight: 600;
  color: $color-text;
}

.ask-scope-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}

.ask-pill {
  display: inline-flex;
  align-items: center;
  max-width: 100%;
  padding: 2px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: 999px;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;

  &--book {
    border-color: var(--app-primary-light-7);
    background: $color-primary-light;
    color: $color-primary;
    font-weight: 600;
  }

  &--chapter {
    color: $color-accent;
  }
}

.ask-heading-path {
  margin: 4px 0 0;
  color: $color-text-muted;
  font-size: 11px;
  overflow-wrap: anywhere;
}

.ask-header-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.ask-body {
  display: flex;
  flex-direction: column;
  gap: $space-3;
  height: 100%;
  min-height: 0;
}

.ask-prompts {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ask-chip {
  padding: 6px 10px;
  border: 1px solid var(--app-border-light);
  border-left: 3px solid $color-primary;
  border-radius: $radius-sm;
  background: $color-bg-card;
  color: $color-text;
  font-size: $font-size-xs;
  text-align: left;
  cursor: pointer;
  transition: border-color $transition-fast, background-color $transition-fast;

  &:hover {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.ask-excerpt-toggle {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 6px;
  padding: $space-2 $space-3;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  background: $color-bg;
  font-size: $font-size-xs;
  color: $color-text-secondary;
  cursor: pointer;
}

.ask-excerpt-label {
  font-weight: 600;
  color: $color-text;
}

.ask-excerpt-preview {
  flex: 1 0 100%;
  color: $color-text-muted;
  line-height: 1.5;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.ask-messages {
  flex: 1;
  min-height: 160px;
  overflow-y: auto;
  padding: $space-2;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-md;
  background: $color-bg;
}

.ask-empty {
  margin: $space-6 0;
  text-align: center;
  color: $color-text-muted;
  font-size: $font-size-xs;
}

.ask-msg {
  display: flex;
  margin-bottom: $space-3;

  &--user {
    justify-content: flex-end;

    .ask-bubble {
      background: $color-primary;
      color: $color-on-primary;
      border-radius: $radius-sm;
    }
  }

  &--assistant {
    justify-content: flex-start;

    .ask-bubble {
      background: $color-bg-card;
      border: 1px solid var(--app-border-light);
      border-left: 3px solid $color-primary;
      border-radius: $radius-sm;
    }
  }
}

.ask-bubble {
  max-width: 92%;
  min-width: 0;
  padding: $space-2 $space-3;
  font-size: $font-size-sm;
  line-height: 1.7;
  word-break: break-word;
}

.ask-meta-wrap {
  margin-bottom: $space-2;
}

.ask-meta-pill {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding: 2px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: 999px;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 11px;
  cursor: pointer;
}

.meta-badge {
  padding: 0 5px;
  border-radius: 3px;
  background: $color-primary-light;
  color: $color-primary;
}

.ask-meta-detail {
  margin-top: 6px;
  padding: 6px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  background: $color-bg;
  font-size: 11px;
  color: $color-text-secondary;
}

.meta-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 4px;
}

.ask-tool-trace {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: $space-2;
  padding: 6px 8px;
  border-radius: $radius-sm;
  background: $color-bg;
  font-size: 11px;
  color: $color-text-secondary;
}

.ask-tool-step {
  display: flex;
  gap: 6px;
  align-items: baseline;
}

.ask-tool-num {
  font-weight: 600;
  color: $color-primary;
}

.ask-content :deep(.inline-cite-btn) {
  display: inline;
  padding: 0 3px;
  margin: 0 1px;
  border: 0;
  border-radius: 3px;
  background: $color-primary-light;
  color: $color-primary;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
}

.ask-cursor {
  display: inline-block;
  width: 6px;
  height: 14px;
  margin-left: 2px;
  background: $color-primary;
  vertical-align: text-bottom;
  animation: ask-blink 1s infinite;
}

@keyframes ask-blink {
  0%, 50% { opacity: 1; }
  51%, 100% { opacity: 0; }
}

.ask-status {
  margin: $space-1 0 0;
  font-size: $font-size-xs;

  &--stopped { color: $color-warning; }
  &--error { color: $color-danger; }
}

.ask-refs {
  margin-top: $space-2;
  padding-top: $space-2;
  border-top: 1px dashed var(--app-border-light);
  font-size: $font-size-xs;
}

.ask-refs-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
  color: $color-text-secondary;
  font-weight: 600;
}

.ask-refs-toggle,
.ask-ref-jump {
  border: 0;
  background: transparent;
  color: $color-primary;
  font-size: 11px;
  cursor: pointer;

  &:hover { text-decoration: underline; }
}

.ask-refs-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.ask-ref-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ask-ref-label {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: $color-text-secondary;
}

.ask-composer {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ask-options {
  display: flex;
  gap: $space-3;
  font-size: $font-size-xs;
  color: $color-text-secondary;
}

.ask-toggle {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}

.ask-validation-error {
  margin: 0;
  color: $color-danger;
  font-size: $font-size-xs;
}

.ask-input-row {
  display: flex;
  gap: $space-2;
  align-items: flex-end;
}

.ask-textarea {
  flex: 1;
  min-width: 0;
  padding: $space-2;
  border: 1px solid $color-border;
  border-radius: $radius-sm;
  background: $color-bg-card;
  color: $color-text;
  font-family: inherit;
  font-size: $font-size-sm;
  line-height: 1.5;
  resize: vertical;
}

.ask-actions {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}
</style>
