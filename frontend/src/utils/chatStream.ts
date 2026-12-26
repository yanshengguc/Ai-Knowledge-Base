import { clearToken, getAuthContext, isAuthContextCurrent, type AuthContext } from '@/utils/auth'
import router from '@/router'
import type { RetrievalMeta, SearchResult, ToolTraceEvent } from '@/types/api'

const CHAT_URL = `${import.meta.env.VITE_API_BASE ?? '/api'}/chat`
const SSE_URL = `${CHAT_URL}/stream`

export interface ChatStreamParams {
  message: string
  enableWebSearch?: boolean
  enableAgent?: boolean
  knowledgeIds?: number[]
  context?: AuthContext
  signal?: AbortSignal
  onRun?: (runId: string) => void
  onToken?: (chunk: string) => void
  onMeta?: (meta: RetrievalMeta) => void
  onTool?: (tool: ToolTraceEvent) => void
  onRefs?: (refs: SearchResult[]) => void
  onStopped?: () => void
  onError?: (message: string) => void
}

export interface ChatStreamOutcome {
  status: 'completed' | 'stopped' | 'error' | 'aborted' | 'unauthorized'
  runId: string | null
  errorMessage?: string
}

export interface ChatStreamController {
  abort: () => void
  cancel: () => Promise<boolean>
  promise: Promise<ChatStreamOutcome>
}

class UnauthorizedError extends Error {}

function normalizeKnowledgeIds(knowledgeIds?: number[]): number[] | undefined {
  if (!Array.isArray(knowledgeIds) || knowledgeIds.length === 0) return undefined
  const unique = Array.from(
    new Set(knowledgeIds.filter((id) => typeof id === 'number' && Number.isSafeInteger(id) && id > 0)),
  )
  return unique.length > 0 ? unique : undefined
}

function handleUnauthorized(context: AuthContext): void {
  if (!isAuthContextCurrent(context)) return
  clearToken()
  if (typeof ElMessage !== 'undefined') ElMessage.error('登录已过期,请重新登录')
  void router.push('/login')
}

async function reserveRun(token: string, signal: AbortSignal): Promise<string> {
  const response = await fetch(`${CHAT_URL}/runs`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    signal,
  })
  const result = (await response.json().catch(() => ({}))) ?? {}
  if (response.status === 401 || result?.code === 401) {
    throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
  }
  if (!response.ok || result?.code !== 200 || !result?.data?.runId) {
    throw new Error(result?.message || '无法创建本轮任务')
  }
  return String(result.data.runId)
}

export function startChatStream(params: ChatStreamParams): ChatStreamController {
  const context = params.context ?? getAuthContext()
  const token = context.token
  if (!token || !isAuthContextCurrent(context)) {
    return {
      abort: () => {},
      cancel: async () => false,
      promise: Promise.resolve({ status: 'aborted', runId: null }),
    }
  }

  const controller = new AbortController()
  const onExternalAbort = () => controller.abort()
  if (params.signal) {
    if (params.signal.aborted) controller.abort()
    else params.signal.addEventListener('abort', onExternalAbort, { once: true })
  }

  const normalizedScope = normalizeKnowledgeIds(params.knowledgeIds)
  let resolvedRunId: string | null = null
  let reservation: Promise<string> | null = null
  let cancellation: Promise<boolean> | null = null

  const cancel = (): Promise<boolean> => {
    controller.abort()
    if (!cancellation) {
      cancellation = (async () => {
        let id = resolvedRunId
        if (!id && reservation) {
          try {
            id = await reservation
          } catch {
            return false
          }
        }
        if (!id) return false
        try {
          const timeoutSignal = typeof AbortSignal !== 'undefined' && typeof AbortSignal.timeout === 'function'
            ? AbortSignal.timeout(15_000)
            : undefined
          const response = await fetch(`${CHAT_URL}/runs/${encodeURIComponent(id)}/cancel`, {
            method: 'POST',
            headers: { Authorization: `Bearer ${token}` },
            ...(timeoutSignal ? { signal: timeoutSignal } : {}),
          })
          const result = (await response.json().catch(() => ({}))) ?? {}
          if (response.status === 401 || result?.code === 401) {
            handleUnauthorized(context)
            return false
          }
          return response.ok && result?.code === 200
        } catch {
          return false
        }
      })()
    }
    return cancellation
  }

  const isActive = () => !controller.signal.aborted && isAuthContextCurrent(context)

  const promise = (async (): Promise<ChatStreamOutcome> => {
    try {
      reservation = reserveRun(token, controller.signal)
      const runId = await reservation
      resolvedRunId = runId
      if (!isActive()) {
        void cancel()
        return { status: 'aborted', runId }
      }
      params.onRun?.(runId)

      const bodyPayload: Record<string, unknown> = {
        message: params.message,
        enableWebSearch: !!params.enableWebSearch,
        enableAgent: !!params.enableAgent,
        runId,
      }
      if (normalizedScope) bodyPayload.knowledgeIds = normalizedScope

      const resp = await fetch(SSE_URL, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify(bodyPayload),
        signal: controller.signal,
      })

      if (resp.status === 401) {
        const result = (await resp.json().catch(() => ({}))) ?? {}
        throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
      }

      const contentType = resp.headers?.get?.('content-type') || ''
      if (contentType.includes('application/json')) {
        const result = (await resp.json().catch(() => ({}))) ?? {}
        if (result?.code === 401) {
          throw new UnauthorizedError(result?.message || result?.error || '登录已过期,请重新登录')
        }
        const msg = result?.message || '回答失败,请稍后再试。'
        if (isActive()) params.onError?.(msg)
        return { status: 'error', runId, errorMessage: msg }
      }

      if (!resp.ok || !resp.body) {
        throw new Error(`stream failed: ${resp.status}`)
      }

      const reader = resp.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      let completed = false
      let stopped = false
      let errored = false
      let errorMessage = ''

      const processEvent = (evt: string) => {
        if (!isActive()) return
        const dataLines = evt.split(/\r?\n/).filter((line) => line.startsWith('data:'))
        if (dataLines.length === 0) return
        const data = dataLines.map((line) => line.slice(5).replace(/^ /, '')).join('\n')
        if (data === '[DONE]') return

        if (/^event:\s*run$/m.test(evt)) {
          return
        } else if (/^event:\s*stopped$/m.test(evt)) {
          stopped = true
          params.onStopped?.()
        } else if (/^event:\s*error$/m.test(evt)) {
          errored = true
          errorMessage = data || '回答失败,请稍后再试。'
          params.onError?.(errorMessage)
        } else if (/^event:\s*refs$/m.test(evt)) {
          completed = true
          try {
            const refs = JSON.parse(data) as SearchResult[]
            params.onRefs?.(Array.isArray(refs) ? refs : [])
          } catch {
            /* ignore malformed refs JSON */
          }
        } else if (/^event:\s*meta$/m.test(evt)) {
          try {
            const meta = JSON.parse(data) as RetrievalMeta
            params.onMeta?.(meta)
          } catch {
            /* ignore malformed meta JSON */
          }
        } else if (/^event:\s*tool$/m.test(evt)) {
          try {
            const tool = JSON.parse(data) as ToolTraceEvent
            params.onTool?.(tool)
          } catch {
            /* ignore malformed tool JSON */
          }
        } else {
          params.onToken?.(data)
        }
      }

      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          if (isActive()) {
            buffer += decoder.decode()
            for (const evt of buffer.split(/\r?\n\r?\n/)) {
              if (evt && isActive()) processEvent(evt)
            }
          }
          break
        }
        if (!isActive()) break
        buffer += decoder.decode(value, { stream: true })
        const events = buffer.split(/\r?\n\r?\n/)
        buffer = events.pop() || ''
        for (const evt of events) {
          if (!isActive()) break
          if (evt) processEvent(evt)
        }
      }

      if (!isActive()) {
        void cancel()
        return { status: 'aborted', runId }
      }
      if (stopped) return { status: 'stopped', runId }
      if (errored) return { status: 'error', runId, errorMessage }
      if (!completed) {
        throw new Error('连接中断,可重新生成回答。')
      }
      return { status: 'completed', runId }
    } catch (error) {
      if (error instanceof UnauthorizedError) {
        handleUnauthorized(context)
        return { status: 'unauthorized', runId: resolvedRunId, errorMessage: error.message }
      }
      if (controller.signal.aborted || !isAuthContextCurrent(context)) {
        void cancel()
        return { status: 'aborted', runId: resolvedRunId }
      }
      void cancel()
      const msg = error instanceof Error ? error.message : '抱歉,回答失败,请稍后再试。'
      if (isActive()) params.onError?.(msg)
      return { status: 'error', runId: resolvedRunId, errorMessage: msg }
    } finally {
      if (params.signal) {
        params.signal.removeEventListener('abort', onExternalAbort)
      }
    }
  })()

  return {
    abort: () => controller.abort(),
    cancel,
    promise,
  }
}
