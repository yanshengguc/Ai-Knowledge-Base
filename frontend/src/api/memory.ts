import request from '@/api/request'
import type { Result } from '@/types/api'

export interface MemoryStatusVO {
  enabled: boolean
  available: boolean
  reason?: 'disabled' | 'table_missing' | 'config_invalid' | string | null
  maxLength?: number
  maxPerUser?: number
  governanceEnabled?: boolean
}

export type MemorySyncState = 'READY' | 'PENDING' | 'FAILED' | 'DELETED' | string

export interface MemoryRecordVO {
  id: string
  content: string | null
  state: MemorySyncState
  deletedReason?: string | null
  createdAt?: string | null
  expiresAt?: string | null
  deletedAt?: string | null
  error?: string | null
}

export interface MemoryPageVO {
  available: boolean
  page: number
  size: number
  total: number
  list: MemoryRecordVO[]
}

export interface MemoryRetryVO {
  processed: number
  ready?: number
  deleted?: number
  pending?: number
  busy?: number
}

export function getMemoryStatus(signal?: AbortSignal) {
  return request.get<unknown, Result<MemoryStatusVO>>('/memory/status', { signal })
}

export function getMemoryList(
  params: { page?: number; size?: number; includeDeleted?: boolean; q?: string } = {},
  signal?: AbortSignal,
) {
  const query: Record<string, unknown> = {
    page: params.page ?? 1,
    size: params.size ?? 10,
    includeDeleted: params.includeDeleted ?? false,
  }
  const q = params.q?.trim()
  if (q) query.q = q
  return request.get<unknown, Result<MemoryPageVO>>('/memory', { params: query, signal })
}

export function createMemory(content: string) {
  return request.post<unknown, Result<MemoryRecordVO>>('/memory', { content })
}

export function updateMemory(id: string, content: string) {
  return request.put<unknown, Result<MemoryRecordVO>>(`/memory/${encodeURIComponent(id)}`, { content })
}

export function deleteMemory(id: string) {
  return request.delete<unknown, Result<MemoryRecordVO>>(`/memory/${encodeURIComponent(id)}`)
}

export function retryMemories(limit = 10) {
  return request.post<unknown, Result<MemoryRetryVO>>('/memory/retry', null, { params: { limit } })
}
