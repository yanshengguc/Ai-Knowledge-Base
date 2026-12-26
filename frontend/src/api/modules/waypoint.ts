import request from '../request'
import type { Result, WaypointCreateDTO, WaypointUpdateDTO, WaypointVO } from '@/types/api'

export interface WaypointQueryParams {
  fileId?: number
  knowledgeId?: number
  tag?: string
  keyword?: string
}

export function listWaypoints(params?: WaypointQueryParams, signal?: AbortSignal) {
  return request.get<unknown, Result<WaypointVO[]>>('/waypoints', { params, signal })
}

export function createWaypoint(data: WaypointCreateDTO) {
  return request.post<unknown, Result<WaypointVO>>('/waypoints', data)
}

export function updateWaypoint(id: number, data: WaypointUpdateDTO) {
  return request.put<unknown, Result<WaypointVO>>(`/waypoints/${id}`, data)
}

export function deleteWaypoint(id: number) {
  return request.delete<unknown, Result<void>>(`/waypoints/${id}`)
}
