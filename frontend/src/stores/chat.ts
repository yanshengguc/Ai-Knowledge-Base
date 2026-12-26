import { defineStore } from 'pinia'
import { chat as apiChat, clearChat as apiClearChat } from '@/api/modules/knowledge'
import { clearToken, getAuthContext, getToken, isAuthContextCurrent, type AuthContext } from '@/utils/auth'
import router from '@/router'
import type { ChatResponse, RetrievalMeta, ToolTraceEvent } from '@/types/api'

export interface StreamRequest {
  message: string
  enableWebSearch: boolean
  enableAgent: boolean
  knowledgeIds?: number[]
}

export interface MessageItem {
  id: string
  role: 'user' | 'assistant'
  content: string
  references?: ChatResponse['references']
  loading?: boolean
  /** 流式生成中(首 token 到 refs 之间),用于打字机光标 */
  streaming?: boolean
  /** Agent 模式工具调用时间线(SSE tool 事件顺序追加) */
  toolCalls?: ToolTraceEvent[]
  /** 本轮回答被用户主动停止 */
  stopped?: boolean
  /** 本轮回答发生了可重试的错误 */
  error?: boolean
  retryable?: boolean
  /** 本轮回答的检索透明元数据 */
  retrievalMeta?: RetrievalMeta
  /** 用于重新生成,不展示给用户 */
  request?: StreamRequest
}

// SSE 流式接口地址:与 axios baseURL 同源(来自 .env.*),开发走 vite 代理,生产走 nginx 反代
const CHAT_URL = `${import.meta.env.VITE_API_BASE ?? '/api'}/chat`
const SSE_URL = `${CHAT_URL}/stream`

// 工具名 → 时间线友好标签(未识别的工具原样展示)
const TOOL_LABELS: Record<string, string> = {
  file_search: '知识库检索',
  file_trace: '文件追溯',
  time_now: '查询时间',
  knowledge_stats: '知识库统计',
  web_search: '联网搜索',
  remember: '写入记忆',
}

let messageSeq = 0
interface ActiveRun {
  controller: AbortController
  token: string | null
  reservation: Promise<string>
  cancellation?: Promise<void>
  cancelFailed?: boolean
  assistant: MessageItem
  context: AuthContext
}
let activeRun: ActiveRun | null = null
let messagesOwner: AuthContext | null = null

class UnauthorizedError extends Error {}

function handleUnauthorized(context: AuthContext, clearActive?: () => void): void {
  if (!isAuthContextCurrent(context)) return
  clearActive?.()
  clearToken()
  if (typeof ElMessage !== 'undefined') ElMessage.error('登录已过期,请重新登录')
  void router.push('/login')
}

async function reserveRun(token: string | null): Promise<string> {
  const response = await fetch(`${CHAT_URL}/runs`, {
    method: 'POST', headers: { Authorization: `Bearer ${token}` },
    signal: AbortSignal.timeout(15_000),
  })
  const result = (await response.json().catch(() => ({}))) ?? {}
  if (response.status === 401 || result?.code === 401) {
    throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
  }
  if (!response.ok || result.code !== 200 || !result.data?.runId) throw new Error(result.message || '无法创建本轮任务')
  return result.data.runId
}

function cancelRun(run: ActiveRun): Promise<void> {
  run.controller.abort()
  if (!run.cancellation) {
    run.cancellation = (async () => {
      let id: string
      try { id = await run.reservation }
      catch { return } // Reservation failed: no stream/model request was started.
      const response = await fetch(`${CHAT_URL}/runs/${encodeURIComponent(id)}/cancel`, {
        method: 'POST', headers: { Authorization: `Bearer ${run.token}` },
        signal: AbortSignal.timeout(15_000),
      })
      const result = (await response.json().catch(() => ({}))) ?? {}
      if (response.status === 401 || result?.code === 401) {
        throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
      }
      if (!response.ok || result.code !== 200) throw new Error(result.message || '后端停止未确认,请重试停止')
    })().then(() => { run.cancelFailed = false }).catch(error => {
      run.cancelFailed = !(error instanceof UnauthorizedError)
      run.cancellation = undefined
      throw error
    })
  }
  return run.cancellation
}

function createMessageId(): string {
  messageSeq += 1
  return `chat-${Date.now()}-${messageSeq}`
}

function createAssistantMessage(request: StreamRequest): MessageItem {
  return {
    id: createMessageId(),
    role: 'assistant',
    content: '',
    loading: true,
    request,
  }
}

function normalizeKnowledgeIds(knowledgeIds?: number[]): number[] | undefined {
  if (!Array.isArray(knowledgeIds) || knowledgeIds.length === 0) return undefined
  const unique = Array.from(new Set(knowledgeIds.filter((id) => typeof id === 'number' && Number.isFinite(id))))
  return unique.length > 0 ? unique : undefined
}

export function toolLabel(name: string): string {
  return TOOL_LABELS[name] ?? name
}

export const useChatStore = defineStore('chat', {
  state: () => ({
    messages: [] as MessageItem[],
    sending: false,
  }),
  actions: {
    syncAuthContext() {
      const context = getAuthContext()
      if (messagesOwner && messagesOwner.generation === context.generation && messagesOwner.token === context.token) return context
      const oldRun = activeRun
      if (oldRun && !isAuthContextCurrent(oldRun.context)) {
        activeRun = null
        oldRun.controller.abort()
        void cancelRun(oldRun).catch(() => { /* old account cleanup is best effort */ })
      }
      this.messages = []
      this.sending = false
      messagesOwner = context
      return context
    },
    async send(message: string, knowledgeIds?: number[]) {
      const normalizedScope = normalizeKnowledgeIds(knowledgeIds)
      const context = this.syncAuthContext()
      this.messages.push({ id: createMessageId(), role: 'user', content: message })
      this.sending = true
      const loadingMsg: MessageItem = {
        id: createMessageId(),
        role: 'assistant',
        content: '',
        loading: true,
      }
      this.messages.push(loadingMsg)
      try {
        const res = await apiChat(message, normalizedScope)
        if (!isAuthContextCurrent(context)) { this.syncAuthContext(); return }
        loadingMsg.content = res.data.answer
        loadingMsg.references = res.data.references
        loadingMsg.retrievalMeta = res.data.retrievalMeta
        loadingMsg.loading = false
      } catch {
        if (!isAuthContextCurrent(context)) { this.syncAuthContext(); return }
        loadingMsg.content = '抱歉,回答失败,请稍后再试。'
        loadingMsg.loading = false
        loadingMsg.error = true
        loadingMsg.retryable = true
      } finally {
        if (isAuthContextCurrent(context)) this.sending = false
      }
    },

    /** 流式发送(SSE 打字机效果):token 增量拼接 + 结束带引用来源;Agent 模式追加 tool 事件时间线 */
    async sendStream(message: string, enableWebSearch = false, enableAgent = false, knowledgeIds?: number[]) {
      const context = this.syncAuthContext()
      if (activeRun) await this.stop()
      if (!isAuthContextCurrent(context)) { this.syncAuthContext(); return }
      if (this.sending) return
      const normalizedScope = normalizeKnowledgeIds(knowledgeIds)
      const request: StreamRequest = normalizedScope
        ? { message, enableWebSearch, enableAgent, knowledgeIds: normalizedScope }
        : { message, enableWebSearch, enableAgent }
      this.messages.push({ id: createMessageId(), role: 'user', content: message })
      const assistantMsg = createAssistantMessage(request)
      if (enableAgent) assistantMsg.toolCalls = []
      this.messages.push(assistantMsg)
      return this.streamMessage(assistantMsg, request)
    },

    /** Wait for backend acknowledgement before another turn can start. */
    async stop() {
      this.syncAuthContext()
      const run = activeRun
      if (!run) return false
        try { await cancelRun(run) }
        catch (error) {
          if (error instanceof UnauthorizedError) {
            handleUnauthorized(run.context, () => { if (activeRun === run) activeRun = null; this.sending = false })
            return false
          }
          if (activeRun !== run || !isAuthContextCurrent(run.context)) return false
          throw error
        }
      if (activeRun !== run || !isAuthContextCurrent(run.context)) return false
      run.assistant.stopped = true
      run.assistant.retryable = true
      run.assistant.loading = false
      run.assistant.streaming = false
      if (activeRun === run) { activeRun = null; this.sending = false }
      return true
    },

    /** 重新生成指定的助手回答,不重复追加用户问题 */
    async retry(messageIndex: number) {
      this.syncAuthContext()
      if (this.sending) return
      const assistantMsg = this.messages[messageIndex]
      const userMsg = this.messages[messageIndex - 1]
      if (!assistantMsg || assistantMsg.role !== 'assistant' || !userMsg || userMsg.role !== 'user') return

      const request = assistantMsg.request ?? {
        message: userMsg.content,
        enableWebSearch: false,
        enableAgent: false,
      }
      const replacement = createAssistantMessage(request)
      if (request.enableAgent) replacement.toolCalls = []
      this.messages.splice(messageIndex, 1, replacement)
      return this.streamMessage(replacement, request)
    },

    async streamMessage(assistantMsg: MessageItem, request: StreamRequest) {
      const context = this.syncAuthContext()
      const controller = new AbortController()
      const token = getToken()
      const run: ActiveRun = { controller, token, reservation: reserveRun(token), assistant: assistantMsg, context }
      activeRun = run
      this.sending = true
      assistantMsg.loading = true
      assistantMsg.streaming = false
      assistantMsg.stopped = false
      assistantMsg.error = false
      assistantMsg.retryable = false

      try {
        const runId = await run.reservation
        if (controller.signal.aborted || !isAuthContextCurrent(context)) { await cancelRun(run); throw new DOMException('Stopped', 'AbortError') }
        const resp = await fetch(SSE_URL, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
          },
          body: JSON.stringify({ ...request, runId }),
          signal: controller.signal,
        })
        if (resp.status === 401) {
          const result = (await resp.json().catch(() => ({}))) ?? {}
          throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
        }
        if (!resp.ok || !resp.body) {
          throw new Error(`stream failed: ${resp.status}`)
        }

        // 业务错误(BusinessException 走 HTTP 200 + body code 500,如每日配额用尽):
        // 响应不是事件流,读 JSON 把原因显示在对话气泡里,避免静默卡住
        const contentType = resp.headers.get('content-type') || ''
        if (contentType.includes('application/json')) {
          const result = (await resp.json().catch(() => ({}))) ?? {}
          if (result?.code === 401) {
            throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
          }
          assistantMsg.content = result.message || '回答失败,请稍后再试。'
          assistantMsg.error = true
          assistantMsg.retryable = true
          return
        }

        const reader = resp.body.getReader()
        const decoder = new TextDecoder()
        let buffer = ''
        let completed = false

        const processEvent = (evt: string) => {
          const dataLines = evt.split(/\r?\n/).filter((line) => line.startsWith('data:'))
          if (dataLines.length === 0) return
          const data = dataLines.map((line) => line.slice(5).replace(/^ /, '')).join('\n')
          if (data === '[DONE]') return
          // 按事件名区分:refs 是 JSON 数组,tool 是工具轨迹 JSON,其余为 token 文本。
          // 注意 Spring SseEmitter 输出的是 "event:refs"(无空格),不能用 includes('event: refs')
          if (/^event:\s*run$/m.test(evt)) {
            return
          } else if (/^event:\s*stopped$/m.test(evt)) {
            assistantMsg.stopped = true
            assistantMsg.retryable = true
          } else if (/^event:\s*error$/m.test(evt)) {
            assistantMsg.error = true
            assistantMsg.retryable = true
            if (!assistantMsg.content) assistantMsg.content = data
          } else if (/^event:\s*refs$/m.test(evt)) {
            completed = true
            try {
              assistantMsg.references = JSON.parse(data)
            } catch {
              /* 忽略解析失败 */
            }
            assistantMsg.streaming = false
          } else if (/^event:\s*meta$/m.test(evt)) {
            try {
              assistantMsg.retrievalMeta = JSON.parse(data) as RetrievalMeta
            } catch {
              /* 忽略解析失败 */
            }
          } else if (/^event:\s*tool$/m.test(evt)) {
            try {
              if (!assistantMsg.toolCalls) assistantMsg.toolCalls = []
              assistantMsg.toolCalls.push(JSON.parse(data) as ToolTraceEvent)
            } catch {
              /* 忽略解析失败 */
            }
          } else {
            assistantMsg.content += data
            assistantMsg.loading = false
            assistantMsg.streaming = true
          }
        }

        while (true) {
          const { done, value } = await reader.read()
          if (done) {
            if (activeRun === run && !controller.signal.aborted) {
              buffer += decoder.decode()
              for (const evt of buffer.split(/\r?\n\r?\n/)) {
                if (evt) processEvent(evt)
              }
            }
            break
          }
          if (activeRun !== run || controller.signal.aborted) break
          buffer += decoder.decode(value, { stream: true })

          // 解析 SSE 事件(以空行分隔),兼容 LF 和 CRLF
          const events = buffer.split(/\r?\n\r?\n/)
          buffer = events.pop() || ''
          for (const evt of events) {
            processEvent(evt)
          }
        }
        if (!completed && !assistantMsg.stopped && !assistantMsg.error && !controller.signal.aborted) {
          throw new Error('连接中断,可重新生成回答。')
        }
      } catch (e) {
        if (e instanceof UnauthorizedError) {
          if (!assistantMsg.content) assistantMsg.content = e.message
          assistantMsg.error = true
          assistantMsg.retryable = true
          handleUnauthorized(context, () => { if (activeRun === run) activeRun = null; this.sending = false })
        } else if (controller.signal.aborted) {
          try { await cancelRun(run); assistantMsg.stopped = true }
          catch (cancelError) {
            if (cancelError instanceof UnauthorizedError) {
              handleUnauthorized(context, () => { if (activeRun === run) activeRun = null; this.sending = false })
            } else {
              assistantMsg.error = true
              assistantMsg.content += '\n\n后端停止未确认,请再次点击停止生成。'
            }
          }
          assistantMsg.retryable = true
        } else {
          if (!assistantMsg.content) assistantMsg.content = e instanceof Error ? e.message : '抱歉,回答失败,请稍后再试。'
          assistantMsg.error = true
          assistantMsg.retryable = true
          try { await cancelRun(run) }
          catch (cancelError) {
            if (cancelError instanceof UnauthorizedError) {
              handleUnauthorized(context, () => { if (activeRun === run) activeRun = null; this.sending = false })
            }
            /* retain the stop button for retry */
          }
        }
      } finally {
        assistantMsg.loading = false
        assistantMsg.streaming = false
        if (activeRun === run && isAuthContextCurrent(context)) {
          this.sending = !!run.cancelFailed
          if (!run.cancelFailed) activeRun = null
        }
      }
    },

    async clear() {
      const context = this.syncAuthContext()
      if (activeRun) await this.stop()
      if (!isAuthContextCurrent(context)) { this.syncAuthContext(); return }
      await apiClearChat()
      if (!isAuthContextCurrent(context)) { this.syncAuthContext(); return }
      this.messages = []
      this.sending = false
      activeRun = null
    },
  },
})
