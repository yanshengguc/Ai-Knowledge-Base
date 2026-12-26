<template>
  <div class="chat-page">
    <!-- 消息流 -->
    <div ref="messageListRef" class="message-list" @scroll="onMessageScroll">
      <div v-if="messages.length === 0" class="empty">
        <div class="chat-starter">
          <h3 class="starter-title">{{ t('chat.starterTitle') }}</h3>
          <p class="starter-desc">{{ t('chat.empty') }}</p>
          <div class="starter-list">
            <button
              v-for="k in ['chat.starter1', 'chat.starter2', 'chat.starter3']"
              :key="k"
              type="button"
              class="starter-chip"
              @click="input = t(k)"
            >
              {{ t(k) }}
            </button>
          </div>
        </div>
      </div>

      <div v-for="(msg, idx) in messages" :key="msg.id" :class="['msg-row', msg.role]">
        <div class="msg-bubble">
          <div v-if="msg.request?.enableAgent" class="agent-status" :class="{ active: msg.loading }">
            <span class="agent-status-dot" aria-hidden="true" />
            <span>
              {{ msg.loading
                ? (msg.toolCalls?.length ? t('chat.agentRunning') : t('chat.agentThinking'))
                : t('chat.agentDone') }}
            </span>
            <span v-if="msg.toolCalls?.length" class="agent-status-meta">
              {{ t('chat.toolCount', { n: msg.toolCalls.length }) }}
            </span>
          </div>

          <!-- 问答检索透明透视胶囊(Round 73B: 折叠一行摘要 + 展开检索明细) -->
          <div v-if="msg.retrievalMeta" class="retrieval-meta-wrap">
            <button
              type="button"
              class="retrieval-meta-pill"
              :aria-expanded="expandedMetaMsgs.has(msg.id)"
              @click="toggleMetaExpand(msg.id)"
            >
              <el-icon class="meta-icon" aria-hidden="true"><Search /></el-icon>
              <span class="meta-summary">{{ t('chat.metaHits', { n: msg.retrievalMeta.finalCount }) }}</span>
              <span v-if="msg.retrievalMeta.rewrittenQuery" class="meta-badge">{{ t('chat.metaRewritten') }}</span>
              <span v-if="msg.retrievalMeta.scopedCount > 0" class="meta-badge">{{ t('chat.metaScoped', { n: msg.retrievalMeta.scopedCount }) }}</span>
              <span class="meta-elapsed">{{ t('chat.metaElapsed', { ms: msg.retrievalMeta.elapsedMs }) }}</span>
              <el-icon class="meta-arrow" :class="{ rotated: expandedMetaMsgs.has(msg.id) }" aria-hidden="true"><ArrowDown /></el-icon>
            </button>
            <div v-if="expandedMetaMsgs.has(msg.id)" class="retrieval-meta-detail">
              <div v-if="msg.retrievalMeta.rewrittenQuery" class="meta-query-line">
                {{ t('chat.metaRewrittenQuery', { q: msg.retrievalMeta.rewrittenQuery }) }}
              </div>
              <div class="meta-metrics">
                <span class="meta-metric">{{ t('chat.metaVectorHits', { n: msg.retrievalMeta.vectorHits }) }}</span>
                <span class="meta-metric">{{ t('chat.metaBm25Hits', { n: msg.retrievalMeta.bm25Hits }) }}</span>
                <span class="meta-metric">{{ msg.retrievalMeta.reranked ? t('chat.metaReranked') : t('chat.metaNotReranked') }}</span>
                <span class="meta-metric">{{ msg.retrievalMeta.treeBoostHits > 0 ? t('chat.metaTreeBoostHits', { n: msg.retrievalMeta.treeBoostHits }) : t('chat.metaTreeBoostNone') }}</span>
                <span class="meta-metric">{{ msg.retrievalMeta.cacheHit ? t('chat.metaCacheHit') : t('chat.metaCacheMiss') }}</span>
                <span class="meta-metric">{{ t('chat.metaElapsed', { ms: msg.retrievalMeta.elapsedMs }) }}</span>
              </div>
            </div>
          </div>

          <!-- Agent 工具调用时间线(ReAct 循环可视:模型自主决策 → 工具执行 → 结果回传) -->
          <div v-if="msg.toolCalls && msg.toolCalls.length" class="msg-tool-trace">
            <div class="trace-header">
              <span class="trace-title">
                <el-icon aria-hidden="true"><SetUp /></el-icon>
                <span>{{ t('chat.agentTrace') }}</span>
              </span>
              <span class="trace-count">{{ t('chat.toolCount', { n: msg.toolCalls.length }) }}</span>
            </div>
            <div
              v-for="tc in msg.toolCalls"
              :key="`${tc.step}-${tc.tool}`"
              class="tool-step"
            >
              <span class="tool-step-number" aria-hidden="true">{{ tc.step }}</span>
              <span class="tool-step-body">
                <span class="tool-step-label">
                  <el-icon class="tool-step-icon" aria-hidden="true">
                    <component :is="toolIcon(tc.tool)" />
                  </el-icon>
                  <span>{{ toolLabel(tc.tool) }}</span>
                </span>
                <span v-if="tc.summary" class="tool-step-summary" :title="tc.summary">
                  {{ tc.summary }}
                </span>
              </span>
              <span class="tool-step-state">{{ t('chat.toolDone') }}</span>
            </div>
          </div>

          <div v-if="msg.loading && !msg.content" class="msg-loading">
            <span class="dot" />{{ msg.toolCalls?.length ? t('chat.agentRunning') : t('chat.thinking') }}...
          </div>
          <div v-if="msg.content" class="msg-content markdown-body" @click="onMessageContentClick($event, msg)">
            <span v-html="renderMessageContent(msg)" />
            <span v-if="msg.streaming" class="stream-cursor" />
          </div>
          <div v-if="msg.stopped" class="msg-status stopped">
            <span>{{ t('chat.generationStopped') }}</span>
            <el-button
              v-if="msg.retryable"
              size="small"
              text
              type="primary"
              :icon="RefreshRight"
              @click="onRetry(idx)"
            >
              {{ t('chat.retry') }}
            </el-button>
          </div>
          <div v-if="msg.error" class="msg-status error">
            <span>{{ t('chat.answerFailed') }}</span>
            <el-button
              v-if="msg.retryable"
              size="small"
              text
              type="primary"
              :icon="RefreshRight"
              @click="onRetry(idx)"
            >
              {{ t('chat.retry') }}
            </el-button>
          </div>

          <!-- 引用来源(文件 + 切片级溯源 + 一键定位原文高亮，修复原版无法直跳原文及静默截断 >3 条的问题) -->
          <div v-if="msg.references && msg.references.length" class="msg-refs">
            <div class="refs-title">
              <el-icon aria-hidden="true"><DocumentCopy /></el-icon>
              <span>{{ t('chat.references') }} ({{ msg.references.length }})</span>
              <button
                v-if="msg.references.length > 3"
                type="button"
                class="refs-expand-btn"
                @click="toggleRefsExpand(msg.id)"
              >
                {{ expandedRefMsgs.has(msg.id)
                  ? t('chat.collapseRefs')
                  : t('chat.showAllRefs', { n: msg.references.length - 3 }) }}
              </button>
            </div>
            <el-collapse>
              <el-collapse-item
                v-for="(ref, ri) in visibleReferences(msg)"
                :key="`${ref.fileId ?? ref.fileName ?? 'ref'}-${ref.chunkIndex ?? ri}`"
              >
                <template #title>
                  <span class="ref-title">
                    <span class="ref-index-badge">[{{ ri + 1 }}]</span>
                    <span class="ref-file">{{ ref.fileName || `${t('chat.material')} ${ri + 1}` }}</span>
                    <el-tag v-if="ref.chunkIndex != null" size="small" type="info" effect="plain" class="ref-chunk-tag">
                      #{{ ref.chunkIndex }}
                    </el-tag>
                    <button
                      v-if="ref.fileId"
                      type="button"
                      class="ref-jump-btn"
                      @click.stop="onJumpReference(ref)"
                    >
                      {{ t('chat.locateSource') }}
                    </button>
                  </span>
                </template>
                <div class="ref-content markdown-body" v-html="renderMarkdown(ref.content)" />
              </el-collapse-item>
            </el-collapse>
          </div>

          <!-- 操作区:复制回答 + 存为笔记(AI 回答沉淀,人机确认闭环) -->
          <div
            v-if="msg.role === 'assistant' && msg.content && !msg.loading"
            class="msg-actions"
          >
            <el-button size="small" text :icon="DocumentCopy" @click="onCopy(msg.content)">
              {{ t('chat.copy') }}
            </el-button>
            <el-button size="small" text :icon="CollectionTag" @click="openSaveNote(idx)">
              {{ t('chat.saveNote') }}
            </el-button>
          </div>
        </div>
      </div>
      <button
        v-if="showScrollButton"
        type="button"
        class="scroll-bottom"
        :aria-label="t('chat.jumpToLatest')"
        @click="scrollToBottom(true)"
      >
        ↓ {{ t('chat.jumpToLatest') }}
      </button>
    </div>

    <!-- 输入区 -->
    <div class="input-area">
      <div class="input-toolbar">
        <div class="toolbar-heading">
          <span class="toolbar-title">{{ t('chat.answerOptions') }}</span>
          <button
            type="button"
            class="mobile-tools-toggle"
            :aria-expanded="toolsExpanded"
            @click="toolsExpanded = !toolsExpanded"
          >
            {{ activeModeCount ? t('chat.activeModes', { n: activeModeCount }) : t('chat.noModes') }}
            <el-icon :class="{ rotated: toolsExpanded }"><ArrowDown /></el-icon>
          </button>
        </div>
        <div class="toolbar-options" :class="{ expanded: toolsExpanded }">
          <ChatScopePicker v-model="selectedKnowledgeIds" />
          <el-switch
            v-model="webSearchOn"
            :active-text="t('chat.webSearch')"
            size="small"
            class="web-search-switch"
          />
          <span class="web-search-hint" v-if="webSearchOn">{{ t('chat.webSearchHint') }}</span>
          <el-switch
            v-model="agentOn"
            :active-text="t('chat.agentMode')"
            size="small"
            class="agent-switch"
          />
          <span class="web-search-hint" v-if="agentOn">{{ t('chat.agentHint') }}</span>
          <span class="toolbar-right">
            <el-button
              size="small"
              text
              :icon="DataAnalysis"
              class="memory-drawer-btn"
              @click="memoryDrawerVisible = true"
            >
              {{ t('memory.drawerTrigger') }}
            </el-button>
            <TokenUsageStrip />
          </span>
        </div>
      </div>
      <div class="input-row">
        <el-input
          v-model="input"
          type="textarea"
          :rows="2"
          :placeholder="t('chat.placeholder')"
          @keydown.enter.exact.prevent="onSend"
        />
        <div class="actions">
          <el-button text :icon="Delete" :disabled="chatStore.sending || messages.length === 0" @click="onClear">
            {{ t('common.clear') }}
          </el-button>
          <el-button v-if="chatStore.sending" type="warning" plain :icon="VideoPause" @click="onStop">
            {{ t('chat.stop') }}
          </el-button>
          <el-button
            v-else
            type="primary"
            :disabled="!input.trim()"
            @click="onSend"
          >
            {{ t('common.send') }}
          </el-button>
        </div>
      </div>
    </div>
  </div>

  <!-- AI 回答存为笔记(可编辑 + 选目标知识条目) -->
  <SaveAsNoteDialog
    v-model:visible="saveNoteVisible"
    :answer="saveNoteAnswer"
    :question="saveNoteQuestion"
  />

  <!-- B-110 选中文本 → 在知识库定位 -->
  <SelectionLocateButton
    :visible="selVisible"
    :x="selX"
    :top="selTop"
    :bottom="selBottom"
    :text="selText"
    @locate="onLocate"
  />
  <KnowledgeLocatePanel ref="locatePanelRef" />
  <MemoryProfileDrawer v-model:visible="memoryDrawerVisible" @ask-in-chat="onAskFromMemory" />
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowDown,
  Clock,
  CollectionTag,
  DataAnalysis,
  Delete,
  Document,
  DocumentCopy,
  RefreshRight,
  Search,
  SetUp,
  VideoPause,
} from '@element-plus/icons-vue'
import { storeToRefs } from 'pinia'
import { useChatStore, toolLabel, type MessageItem } from '@/stores/chat'
import { getChatHistory } from '@/api/modules/chat'
import { getAuthContext, isAuthContextCurrent, onAuthChange, type AuthContext } from '@/utils/auth'
import { renderMarkdown } from '@/utils/markdown'
import { useI18n } from 'vue-i18n'
import ChatScopePicker from './components/ChatScopePicker.vue'
import SaveAsNoteDialog from './components/SaveAsNoteDialog.vue'
import TokenUsageStrip from './components/TokenUsageStrip.vue'
import SelectionLocateButton from '@/features/locate/SelectionLocateButton.vue'
import KnowledgeLocatePanel from '@/features/locate/KnowledgeLocatePanel.vue'
import MemoryProfileDrawer from '@/features/memory/MemoryProfileDrawer.vue'
import { useTextSelection } from '@/composables/useTextSelection'

const chatStore = useChatStore()
chatStore.syncAuthContext()
const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const { messages } = storeToRefs(chatStore)
const input = ref('')
const webSearchOn = ref(false)
const agentOn = ref(false)
const selectedKnowledgeIds = ref<number[]>([])
const toolsExpanded = ref(false)
const memoryDrawerVisible = ref(false)
const showScrollButton = ref(false)
const messageListRef = ref<HTMLElement>()
const activeModeCount = computed(
  () => Number(webSearchOn.value) + Number(agentOn.value) + (selectedKnowledgeIds.value.length > 0 ? 1 : 0),
)

const locatePanelRef = ref<InstanceType<typeof KnowledgeLocatePanel> | null>(null)
const expandedRefMsgs = ref<Set<string>>(new Set())
const expandedMetaMsgs = ref<Set<string>>(new Set())

function toggleMetaExpand(msgId: string) {
  const next = new Set(expandedMetaMsgs.value)
  if (next.has(msgId)) next.delete(msgId)
  else next.add(msgId)
  expandedMetaMsgs.value = next
}

function visibleReferences(msg: { id: string; references?: Array<{ fileId?: number; fileName?: string; chunkIndex?: number; content: string }> }) {
  const list = msg.references || []
  return expandedRefMsgs.value.has(msg.id) ? list : list.slice(0, 3)
}

function toggleRefsExpand(msgId: string) {
  const next = new Set(expandedRefMsgs.value)
  if (next.has(msgId)) next.delete(msgId)
  else next.add(msgId)
  expandedRefMsgs.value = next
}

function onJumpReference(refItem: { fileId?: number; fileName?: string; content: string }) {
  if (!refItem.fileId) return
  locatePanelRef.value?.openFile({
    id: refItem.fileId,
    fileName: refItem.fileName,
    locate: refItem.content ? { content: refItem.content, query: '' } : undefined,
  })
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

function renderMessageContent(msg: MessageItem): string {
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

function onMessageContentClick(event: MouseEvent, msg: MessageItem) {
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
  onJumpReference(refItem)
}

// B-110 仅在 .msg-content(AI 回答正文)内选中文本时浮现定位按钮
const {
  visible: selVisible,
  x: selX,
  top: selTop,
  bottom: selBottom,
  text: selText,
  clearSelection,
} = useTextSelection({
  isWithin: (node) => {
    const el = node.nodeType === Node.ELEMENT_NODE ? (node as Element) : node.parentElement
    return !!el?.closest('.msg-content') && (messageListRef.value?.contains(node) ?? false)
  },
})

function onLocate(text: string) {
  clearSelection()
  void locatePanelRef.value?.locate(text)
}

const TOOL_ICONS = {
  file_search: Search,
  file_trace: Document,
  time_now: Clock,
  knowledge_stats: DataAnalysis,
  web_search: Search,
  remember: CollectionTag,
}

function toolIcon(name: string) {
  return TOOL_ICONS[name as keyof typeof TOOL_ICONS] ?? SetUp
}

// 复制回答(剪贴板 API 不可用时降级 execCommand,兼容非 https 环境)
async function onCopy(content: string) {
  try {
    await navigator.clipboard.writeText(content)
    ElMessage.success(t('chat.copied'))
  } catch {
    const ta = document.createElement('textarea')
    ta.value = content
    document.body.appendChild(ta)
    ta.select()
    document.execCommand('copy')
    document.body.removeChild(ta)
    ElMessage.success(t('chat.copied'))
  }
}

// 存为笔记:记录触发的那条回答与对应问题
const saveNoteVisible = ref(false)
const saveNoteAnswer = ref('')
const saveNoteQuestion = ref('')

function openSaveNote(idx: number) {
  saveNoteAnswer.value = messages.value[idx]?.content || ''
  // 同一轮的 user 消息(向上找最近一条 user)
  const q = messages.value[idx - 1]
  saveNoteQuestion.value = q && q.role === 'user' ? q.content : ''
  saveNoteVisible.value = true
}

// 刷新后从后端恢复会话历史(Redis 存 chat:{userId})
let mounted = true
let activeSend: symbol | null = null
const openConfirms = new Set<symbol>()
let historyController = new AbortController()
let historyContext: AuthContext = getAuthContext()
let pageAuthContext: AuthContext = historyContext
let stopAuthSubscription: (() => void) | null = null

const MAX_SCOPED_IDS = 50
const MAX_QUERY_QUESTION = 2000

function parseKnowledgeIdsQuery(raw: unknown): number[] {
  const parts = (Array.isArray(raw) ? raw : [raw])
    .filter((v): v is string => typeof v === 'string')
    .flatMap((v) => v.split(','))
  const seen = new Set<number>()
  for (const part of parts) {
    const trimmed = part.trim()
    if (!/^\d+$/.test(trimmed)) continue
    const id = Number(trimmed)
    if (!Number.isSafeInteger(id) || id <= 0) continue
    seen.add(id)
    if (seen.size >= MAX_SCOPED_IDS) break
  }
  return Array.from(seen)
}

function parseQuestionQuery(raw: unknown): string {
  const first = Array.isArray(raw) ? raw[0] : raw
  if (typeof first !== 'string') return ''
  return first.trim().slice(0, MAX_QUERY_QUESTION)
}

function consumeDeepLink() {
  const context = getAuthContext()
  if (!mounted || !context.token || !isAuthContextCurrent(context)) return
  const query = route?.query
  if (!query) return
  const rawKid = query.knowledgeId
  const rawQ = query.q
  if (rawKid === undefined && rawQ === undefined) return

  const parsedIds = parseKnowledgeIdsQuery(rawKid)
  if (parsedIds.length > 0) {
    selectedKnowledgeIds.value = parsedIds
  }
  const parsedQ = parseQuestionQuery(rawQ)
  if (parsedQ) {
    input.value = parsedQ
  }

  const nextQuery = { ...query }
  delete nextQuery.knowledgeId
  delete nextQuery.q
  void router.replace({ query: nextQuery })
}
function closeOwnedConfirm() {
  if (openConfirms.size > 0) {
    openConfirms.clear()
    if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
  }
}
async function loadHistory(context: AuthContext, controller: AbortController) {
  if (!context.token) return
  const messagesAtRequest = chatStore.messages
  try {
    const res = await getChatHistory(controller.signal)
    const history = res.data || []
    if (mounted && !controller.signal.aborted && historyContext === context && isAuthContextCurrent(context) && chatStore.messages === messagesAtRequest && !chatStore.sending && history.length) {
      chatStore.messages = history.map((h) => ({ id: `history-${crypto.randomUUID?.() ?? `${Date.now()}-${Math.random()}`}`, role: h.role, content: h.content }))
      scrollToBottom()
    }
  } catch { /* request interceptor reports current failures */ }
}
onBeforeUnmount(() => {
  mounted = false
  activeSend = null
  closeOwnedConfirm()
  stopAuthSubscription?.()
  historyController.abort()
  void chatStore.stop().catch(() => { /* disconnect/expiry remains the fallback */ })
})
onMounted(() => {
  stopAuthSubscription = onAuthChange(context => {
    pageAuthContext = context
    activeSend = null
    openConfirms.clear()
    if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
    historyController.abort()
    historyContext = context
    historyController = new AbortController()
    chatStore.syncAuthContext()
    input.value = ''
    selectedKnowledgeIds.value = []
    expandedRefMsgs.value = new Set()
    expandedMetaMsgs.value = new Set()
    saveNoteVisible.value = false
    saveNoteAnswer.value = ''
    saveNoteQuestion.value = ''
    memoryDrawerVisible.value = false
    clearSelection()
    if (context.token) void loadHistory(context, historyController)
  })
  historyContext = getAuthContext()
  consumeDeepLink()
  void loadHistory(historyContext, historyController)
})

watch(
  () => [route.query?.knowledgeId, route.query?.q],
  () => {
    consumeDeepLink()
  },
)

function onAskFromMemory(payload: { knowledgeId: number; q: string }) {
  if (Number.isSafeInteger(payload.knowledgeId) && payload.knowledgeId > 0) {
    selectedKnowledgeIds.value = [payload.knowledgeId]
  }
  input.value = payload.q
  memoryDrawerVisible.value = false
}

async function onSend() {
  if (activeSend) return
  const context = getAuthContext()
  chatStore.syncAuthContext()
  const msg = input.value.trim()
  if (!msg) return
  const token = Symbol('chat-send')
  activeSend = token
  try {
    if (chatStore.sending) {
      try { await chatStore.stop() }
      catch { ElMessage.error('后端停止未确认,请重试停止'); return }
      if (!mounted || activeSend !== token || !isAuthContextCurrent(context)) { chatStore.syncAuthContext(); return }
    }
    historyController.abort()
    input.value = ''
    toolsExpanded.value = false
    scrollToBottom()
    const scopeIds = selectedKnowledgeIds.value.length ? [...selectedKnowledgeIds.value] : undefined
    const sendingPromise = scopeIds
      ? chatStore.sendStream(msg, webSearchOn.value, agentOn.value, scopeIds)
      : chatStore.sendStream(msg, webSearchOn.value, agentOn.value)
    if (activeSend === token) activeSend = null
    await sendingPromise
    scrollToBottom()
  } finally {
    if (activeSend === token) activeSend = null
  }
}

async function onStop() {
  try { if (await chatStore.stop()) ElMessage.info(t('chat.stopped')) }
  catch { ElMessage.error('后端停止未确认,请重试停止') }
}

async function onRetry(idx: number) {
  if (chatStore.sending) return
  scrollToBottom()
  historyController.abort()
  await chatStore.retry(idx)
  scrollToBottom()
}

async function onClear() {
  const context = getAuthContext()
  if (chatStore.messages.length === 0 || openConfirms.size > 0) return
  const confirmToken = Symbol('chat-clear-confirm')
  openConfirms.add(confirmToken)
  try {
    try {
      await ElMessageBox.confirm(t('chat.clearConfirm'), t('chat.clearTitle'), { type: 'warning' })
    } finally {
      openConfirms.delete(confirmToken)
    }
    if (!mounted || pageAuthContext.generation !== context.generation || pageAuthContext.token !== context.token || !isAuthContextCurrent(context)) return
    await chatStore.clear()
    if (mounted && pageAuthContext.generation === context.generation && pageAuthContext.token === context.token && isAuthContextCurrent(context)) ElMessageBox.close?.()
  } catch {
    // 取消
  }
}

function onMessageScroll() {
  const el = messageListRef.value
  if (!el) return
  showScrollButton.value = el.scrollHeight - el.scrollTop - el.clientHeight > 120
}

function scrollToBottom(smooth = false) {
  nextTick(() => {
    const el = messageListRef.value
    if (!el) return
    el.scrollTo({ top: el.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
    showScrollButton.value = false
  })
}

// 流式内容变化时仅在用户仍停留在底部才跟随,避免打断用户阅读历史消息
watch(
  () => messages.value[messages.value.length - 1]?.content,
  () => {
    if (!showScrollButton.value) scrollToBottom()
  },
)
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.chat-page {
  position: relative;
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  min-height: 0;
  max-width: 860px;
  margin: 0 auto;
}

.message-list {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: $space-4 $space-2 $space-6;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}

.scroll-bottom {
  position: sticky;
  z-index: 2;
  bottom: $space-3;
  display: block;
  margin: -44px auto $space-2;
  padding: 6px 14px;
  border: 1px solid $color-primary;
  border-radius: 999px;
  background: $color-bg-card;
  color: $color-primary;
  box-shadow: $shadow-pop;
  cursor: pointer;
  font: inherit;
  font-size: $font-size-xs;
  font-weight: 500;
  transition: background-color $transition-fast, transform $transition-fast;

  &:hover {
    background: $color-primary-light;
  }
}

.empty {
  padding-top: $space-12;
  display: flex;
  justify-content: center;
}

.chat-starter {
  width: 100%;
  max-width: 540px;
  padding: $space-6;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-md;
  background: $color-bg-card;
}

.starter-title {
  margin: 0 0 $space-1;
  font-family: $font-family-serif;
  font-size: 18px;
  font-weight: 600;
  color: $color-text;
}

.starter-desc {
  margin: 0 0 $space-4;
  font-size: $font-size-xs;
  color: $color-text-secondary;
}

.starter-list {
  display: flex;
  flex-direction: column;
  gap: $space-2;
}

.starter-chip {
  padding: 9px 12px;
  border: 1px solid var(--app-border-light);
  border-left: 3px solid $color-primary;
  border-radius: 4px;
  background: $color-bg;
  color: $color-text;
  font-size: $font-size-sm;
  text-align: left;
  cursor: pointer;

  &:hover {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.msg-row {
  display: flex;
  margin-bottom: $space-4;

  &.user {
    justify-content: flex-end;

    .msg-bubble {
      background: $color-primary;
      color: #fff;
      border-radius: 6px;
      padding: 10px 14px;
      box-shadow: none;
    }
  }

  &.assistant {
    justify-content: flex-start;

    .msg-bubble {
      background: $color-bg-card;
      border: 1px solid var(--app-border-light);
      border-left: 3px solid $color-primary;
      border-radius: 5px;
      box-shadow: none;
    }
  }
}

.msg-bubble {
  min-width: 0;
  max-width: 84%;
  padding: $space-3 $space-4;
  word-break: break-word;
}

.refs-expand-btn {
  margin-left: auto;
  border: 0;
  background: transparent;
  color: $color-primary;
  font-size: 12px;
  cursor: pointer;

  &:hover { text-decoration: underline; }
}

.ref-jump-btn {
  margin-left: auto;
  margin-right: 8px;
  padding: 2px 8px;
  border: 1px solid var(--app-border-light);
  border-radius: 3px;
  background: $color-bg;
  color: $color-primary;
  font-size: 11px;
  cursor: pointer;
  flex-shrink: 0;

  &:hover {
    border-color: $color-primary;
    background: $color-primary-light;
  }
}

.agent-status {
  display: flex;
  align-items: center;
  gap: $space-2;
  margin-bottom: $space-2;
  color: $color-text-secondary;
  font-size: $font-size-xs;
  font-weight: 600;

  &.active {
    color: $color-primary;
  }

  .agent-status-dot {
    width: 7px;
    height: 7px;
    flex: 0 0 7px;
    border-radius: 50%;
    background: $color-success;
  }

  &.active .agent-status-dot {
    background: $color-primary;
    animation: pulse 1s infinite;
  }

  .agent-status-meta {
    margin-left: auto;
    color: $color-text-muted;
    font-weight: 400;
  }
}

.retrieval-meta-wrap {
  margin-bottom: $space-2;
}

.retrieval-meta-pill {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  max-width: 100%;
  padding: 3px 10px;
  border: 1px solid var(--app-border-light);
  border-radius: 999px;
  background: $color-bg;
  color: $color-text-secondary;
  font: inherit;
  font-size: 11px;
  line-height: 1.4;
  cursor: pointer;
  transition: border-color $transition-fast, color $transition-fast;

  &:hover,
  &:focus-visible {
    border-color: $color-primary;
    color: $color-text;
    outline: none;
  }

  .meta-icon {
    font-size: 12px;
    color: $color-primary;
  }

  .meta-summary {
    font-weight: 500;
    font-variant-numeric: tabular-nums;
  }

  .meta-badge {
    padding: 0 5px;
    border: 1px solid var(--app-border-light);
    border-radius: 4px;
    background: $color-bg-card;
    color: $color-primary;
    font-size: 10px;
    font-weight: 500;
  }

  .meta-elapsed {
    color: $color-text-muted;
    font-family: $font-family-mono;
    font-variant-numeric: tabular-nums;
  }

  .meta-arrow {
    font-size: 11px;
    color: $color-text-muted;
    transition: transform $transition-fast;

    &.rotated {
      transform: rotate(180deg);
    }
  }
}

.retrieval-meta-detail {
  margin-top: 6px;
  padding: 8px 10px;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-sm;
  background: $color-bg;
  color: $color-text-secondary;
  font-size: 11px;
  line-height: 1.5;

  .meta-query-line {
    margin-bottom: 4px;
    color: $color-text;
    word-break: break-word;
  }

  .meta-metrics {
    display: flex;
    flex-wrap: wrap;
    gap: 6px 12px;
    font-variant-numeric: tabular-nums;
  }

  .meta-metric {
    color: $color-text-secondary;
  }
}

.msg-content {
  line-height: 1.7;
  // 不用 pre-wrap:markdown 已渲染成 HTML,pre-wrap 会把标签间换行也显示,
  // 与 <p> 的 margin 叠加成双倍空行

  :deep(.inline-cite-btn) {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    vertical-align: super;
    margin: 0 2px;
    padding: 0 5px;
    min-width: 18px;
    height: 17px;
    border: 1px solid var(--app-border-light);
    border-radius: 4px;
    background: $color-primary-light;
    color: $color-primary;
    font-family: $font-family-mono;
    font-size: 11px;
    font-weight: 600;
    line-height: 1;
    cursor: pointer;
    transition: background-color $transition-fast, border-color $transition-fast, color $transition-fast;

    &:hover {
      background: $color-primary;
      border-color: $color-primary;
      color: $color-on-primary;
    }

    &:focus-visible {
      outline: 2px solid $color-primary;
      outline-offset: 1px;
    }
  }
}

// 流式生成中的打字机光标
.stream-cursor {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  vertical-align: text-bottom;
  background: $color-primary;
  animation: blink 0.9s step-end infinite;

  @keyframes blink {
    0%, 100% { opacity: 1; }
    50% { opacity: 0; }
  }
}

// Agent 工具调用时间线(ReAct 循环可视)
.msg-tool-trace {
  margin-bottom: $space-3;
  padding: $space-2 $space-3;
  border-left: 3px solid $color-primary;
  background: $color-bg;
  border-radius: 0 $radius-sm $radius-sm 0;

  .trace-header {
    display: flex;
    justify-content: space-between;
    gap: $space-2;
    margin-bottom: $space-1;
    color: $color-text-secondary;
    font-size: $font-size-xs;
    font-weight: 600;

    .trace-title {
      display: inline-flex;
      align-items: center;
      gap: $space-1;
    }

    .trace-count {
      color: $color-text-muted;
      font-weight: 400;
    }
  }

  .tool-step {
    display: flex;
    align-items: flex-start;
    gap: $space-2;
    padding: 5px 0;
    font-size: $font-size-xs;
    line-height: 1.5;

    .tool-step-number {
      display: inline-flex;
      width: 18px;
      height: 18px;
      flex: 0 0 18px;
      align-items: center;
      justify-content: center;
      border-radius: 50%;
      background: $color-primary-light;
      color: $color-primary;
      font-size: 11px;
      font-variant-numeric: tabular-nums;
    }

    .tool-step-body {
      display: flex;
      min-width: 0;
      flex: 1;
      flex-direction: column;
      gap: 1px;
    }

    .tool-step-label {
      display: inline-flex;
      align-items: center;
      gap: $space-1;
      color: $color-text;
      font-weight: 600;

      .tool-step-icon {
        flex: 0 0 auto;
        color: $color-primary;
        font-size: 14px;
      }
    }

    .tool-step-summary {
      overflow: hidden;
      color: $color-text-secondary;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .tool-step-state {
      flex-shrink: 0;
      color: $color-success;
      font-size: 11px;
    }
  }
}

.msg-loading {
  color: $color-text-muted;

  .dot {
    display: inline-block;
    width: 8px;
    height: 8px;
    margin-right: 8px;
    border-radius: 50%;
    background: $color-primary;
    animation: pulse 1s infinite;
  }

  @keyframes pulse {
    0%,
    100% {
      opacity: 0.3;
    }
    50% {
      opacity: 1;
    }
  }
}

.msg-refs {
  margin-top: $space-3;
  border-top: 1px solid $color-border;
  padding-top: $space-2;

  .refs-title {
    display: flex;
    width: 100%;
    align-items: center;
    gap: $space-1;
    color: $color-text-muted;
    font-size: $font-size-xs;
    margin-bottom: $space-2;
  }

  .refs-expand-btn {
    margin-left: auto;
    border: 0;
    background: transparent;
    color: $color-primary;
    font-size: $font-size-xs;
    cursor: pointer;
    padding: 2px 4px;

    &:hover {
      text-decoration: underline;
    }
  }

  .ref-title {
    display: inline-flex;
    align-items: center;
    gap: $space-1;
    min-width: 0;

    .ref-file {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .ref-index-badge {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      flex-shrink: 0;
      padding: 0 5px;
      height: 18px;
      border: 1px solid var(--app-border-light);
      border-radius: 4px;
      background: $color-primary-light;
      color: $color-primary;
      font-family: $font-family-mono;
      font-size: 11px;
      font-weight: 600;
      line-height: 1;
      font-variant-numeric: tabular-nums;
    }

    .ref-chunk-tag {
      flex-shrink: 0;
      font-variant-numeric: tabular-nums;
    }
  }

  .ref-content {
    font-size: $font-size-xs;
    color: $color-text-secondary;
    max-height: 100px;
    overflow-y: auto;
  }
}

.msg-status {
  display: inline-flex;
  align-items: center;
  gap: $space-2;
  margin-top: $space-2;
  padding-top: $space-2;
  border-top: 1px solid $color-border;
  font-size: $font-size-xs;

  &.stopped {
    color: $color-text-secondary;
  }

  &.error {
    color: $color-danger;
  }
}

.msg-actions {
  margin-top: $space-2;
  padding-top: $space-2;
  border-top: 1px solid $color-border;
}

.input-area {
  margin: $space-2 0 $space-1;
  padding: $space-3 $space-4;
  background: $color-bg-card;
  border: 1px solid $color-border;
  border-radius: $radius-lg;
  box-shadow: $shadow-card;
  transition: border-color $transition-fast, box-shadow $transition-fast;

  &:focus-within {
    border-color: var(--app-primary-light-5, #8191a7);
    box-shadow: $shadow-pop;
  }

  .input-toolbar {
    margin-bottom: $space-2;

    .toolbar-heading {
      display: flex;
      align-items: center;
      justify-content: space-between;
      min-height: 24px;
    }

    .toolbar-title {
      color: $color-text-secondary;
      font-size: $font-size-xs;
      font-weight: 600;
    }

    .mobile-tools-toggle {
      display: none;
      align-items: center;
      gap: $space-1;
      border: 0;
      padding: 2px 0;
      background: transparent;
      color: $color-primary;
      cursor: pointer;
      font: inherit;
      font-size: $font-size-xs;

      .el-icon {
        transition: transform $transition-fast;

        &.rotated {
          transform: rotate(180deg);
        }
      }
    }

    .toolbar-options {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: $space-3;
      min-height: 24px;

      .web-search-hint {
        color: $color-text-secondary;
        font-size: $font-size-xs;
      }

      .toolbar-right {
        display: inline-flex;
        align-items: center;
        gap: $space-2;
        margin-left: auto;
      }
    }
  }

  .input-row {
    min-width: 0;

    :deep(.el-textarea__inner) {
      border: 1px solid var(--app-border-light);
      border-radius: $radius-sm;
      background: $color-bg;
      padding: 10px 12px;
      line-height: 1.6;
      box-shadow: none;
      resize: none;
      transition: border-color $transition-fast, background-color $transition-fast;

      &:focus {
        border-color: $color-primary;
        background: $color-bg-card;
        box-shadow: none;
      }
    }
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: $space-2;
    padding-top: $space-2;
    margin-top: $space-2;
    border-top: 1px solid var(--app-border-light);
  }
}
.markdown-body {
  word-break: break-word;
  line-height: 1.7;

  :deep(p) { margin: 0 0 8px; &:last-child { margin-bottom: 0; } }
  :deep(ul), :deep(ol) { padding-left: 1.4em; margin: 0 0 8px; }
  :deep(li) { margin: 2px 0; }
  :deep(pre) {
    background: $color-bg;
    border: 1px solid $color-border;
    border-radius: $radius-sm;
    padding: $space-3;
    overflow-x: auto;
    font-size: $font-size-xs;
    margin: 0 0 8px;
  }
  :deep(code) {
    font-family: $font-family-mono;
    color: $color-text;
    background: $color-bg;
    border: 1px solid $color-border;
    border-radius: 3px;
    padding: 1px 4px;
    font-size: 0.92em;
  }
  :deep(pre code) { background: transparent; border: none; padding: 0; }
  :deep(h1), :deep(h2), :deep(h3), :deep(h4) { font-weight: 600; margin: 12px 0 8px; line-height: 1.4; }
  :deep(h1) { font-size: 1.3em; }
  :deep(h2) { font-size: 1.15em; padding-bottom: 4px; border-bottom: 1px solid $color-border; }
  :deep(h3) { font-size: 1.02em; }
  :deep(h4) { font-size: 0.96em; color: $color-text-secondary; }
  :deep(blockquote) {
    border-left: 3px solid $color-primary;
    background: $color-primary-light;
    padding: $space-2 $space-3;
    color: $color-text;
    overflow-wrap: anywhere;
    margin: 0 0 8px;
    border-radius: 0 $radius-sm $radius-sm 0;
  }
  :deep(a) { color: $color-primary; text-decoration: none; &:hover { text-decoration: underline; } }
  :deep(table) {
    display: block;
    max-width: 100%;
    overflow-x: auto;
    white-space: nowrap;
    border-collapse: collapse;
    margin: 0 0 8px;
    color: $color-text;
    background: $color-bg-card;
    font-size: $font-size-xs;
  }
  :deep(th), :deep(td) { border: 1px solid $color-border; padding: 6px 10px; text-align: left; }
  :deep(th) { background: $color-bg; color: $color-text; font-weight: 600; }
  :deep(tbody tr:nth-child(even)) { background: $color-bg; color: $color-text; }
  :deep(hr) { border: none; border-top: 1px solid $color-border; margin: $space-4 0; }
  :deep(.hljs-comment), :deep(.hljs-quote) { color: $color-text-muted; font-style: italic; }
  :deep(.hljs-keyword), :deep(.hljs-selector-tag), :deep(.hljs-literal), :deep(.hljs-section), :deep(.hljs-doctag), :deep(.hljs-type), :deep(.hljs-name) { color: $color-primary; }
  :deep(.hljs-string), :deep(.hljs-attr), :deep(.hljs-template-tag), :deep(.hljs-template-variable), :deep(.hljs-addition) { color: $color-success; }
  :deep(.hljs-number), :deep(.hljs-symbol), :deep(.hljs-bullet), :deep(.hljs-meta), :deep(.hljs-link) { color: $color-accent; }
  :deep(.hljs-title), :deep(.hljs-built_in), :deep(.hljs-variable), :deep(.hljs-selector-id), :deep(.hljs-selector-class) { color: $color-secondary; }
  :deep(.hljs-deletion) { color: $color-danger; }
}

@media (max-width: $bp-md) {
  .message-list {
    padding: $space-2 0 $space-3;
  }

  .msg-row {
    margin-bottom: $space-3;

    &.user .msg-bubble {
      max-width: 90%;
    }

    &.assistant .msg-bubble {
      max-width: 96%;
    }
  }

  .msg-bubble {
    padding: 10px 12px;
    border-radius: $radius-md;
  }

  .scroll-bottom {
    bottom: $space-2;
    margin: -38px auto $space-2;
  }

  .msg-tool-trace {
    padding: $space-2;

    .tool-step {
      gap: $space-1;

      .tool-step-summary {
        white-space: normal;
        display: -webkit-box;
        -webkit-box-orient: vertical;
        -webkit-line-clamp: 2;
      }

      .tool-step-state {
        display: none;
      }
    }
  }

  .input-area {
    position: sticky;
    bottom: 0;
    z-index: 3;
    margin: $space-1 0 0;
    border-radius: $radius-md;
    padding: 10px 12px max(10px, env(safe-area-inset-bottom));
    border: 1px solid $color-border;
    box-shadow: $shadow-card;

    .input-toolbar {
      margin-bottom: $space-2;

      .toolbar-heading {
        min-height: 28px;
      }

      .toolbar-title {
        font-size: 12px;
      }

      .mobile-tools-toggle {
        display: inline-flex;
        min-height: 28px;
        padding: 4px 2px;
        font-weight: 500;
      }

      .toolbar-options {
        display: none;
        flex-wrap: wrap;
        align-items: center;
        gap: $space-2;
        padding-top: $space-2;

        &.expanded {
          display: flex;
        }

        .web-search-hint {
          width: 100%;
          padding-left: 24px;
          line-height: 1.4;
        }

        .toolbar-right {
          width: 100%;
          margin-left: 0;
          padding-top: $space-1;
        }
      }
    }

    .input-row :deep(.el-textarea__inner) {
      min-height: 44px !important;
      padding: 8px 10px;
      font-size: $font-size-md;
    }

    .actions {
      justify-content: space-between;
      margin-top: $space-2;
      padding-top: $space-2;

      .el-button {
        min-height: 36px;
      }
    }
  }

  .markdown-body {
    :deep(pre) {
      max-width: 100%;
    }

    :deep(table) {
      display: block;
      max-width: 100%;
      overflow-x: auto;
      white-space: nowrap;
    }
  }
}
</style>
