import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { onAuthChange } from '@/utils/auth'

export interface JumpStop {
  id: string
  label: string
  fileId: number
  fileName?: string
  excerpt?: string
  query?: string
  waypointId?: number
  timestamp: number
}

export interface PortalPreviewTarget {
  seq: number
  fileId: number
  fileName?: string
  locate?: { content: string; query: string }
  label?: string
  waypointId?: number
}

export interface PinWaypointRequest {
  seq: number
  fileId: number
  excerpt: string
}

const MAX_TRAIL = 12

/**
 * 全局任务书跳转足迹 & 传送门状态:
 * - 记录跨文档/自定义跳转点的瞬移路径，支持一键原路回跳
 * - 托管全局 Ctrl+K 传送门弹层和全局文档预览瞬移信号
 * - 账号切换/退出自动清空，杜绝跨账号足迹残留
 */
export const useJumpTrailStore = defineStore('jumpTrail', () => {
  const trail = ref<JumpStop[]>([])
  const cursor = ref(-1)
  const portalOpen = ref(false)
  const previewTarget = ref<PortalPreviewTarget | null>(null)
  const pinRequest = ref<PinWaypointRequest | null>(null)
  const waypointVersion = ref(0)
  let seq = 0

  const canGoBack = computed(() => cursor.value > 0)
  const canGoForward = computed(() => cursor.value >= 0 && cursor.value < trail.value.length - 1)
  const currentStop = computed(() => (cursor.value >= 0 ? trail.value[cursor.value] ?? null : null))
  const previousStop = computed(() => (cursor.value > 0 ? trail.value[cursor.value - 1] ?? null : null))
  const nextStop = computed(() => (cursor.value >= 0 && cursor.value < trail.value.length - 1 ? trail.value[cursor.value + 1] ?? null : null))

  function notifyWaypointsChanged() {
    waypointVersion.value += 1
  }

  function clearTrail() {
    trail.value = []
    cursor.value = -1
    portalOpen.value = false
    previewTarget.value = null
    pinRequest.value = null
  }

  function requestPin(opts: { fileId: number; excerpt: string }) {
    pinRequest.value = {
      seq: ++seq,
      fileId: opts.fileId,
      excerpt: opts.excerpt,
    }
  }

  function recordStop(stop: Omit<JumpStop, 'id' | 'timestamp'>) {
    const active = currentStop.value
    if (
      active
      && active.fileId === stop.fileId
      && (active.excerpt || '') === (stop.excerpt || '')
      && active.label === stop.label
    ) {
      return
    }
    const nextList = cursor.value >= 0 ? trail.value.slice(0, cursor.value + 1) : []
    nextList.push({
      ...stop,
      id: `${Date.now()}-${++seq}`,
      timestamp: Date.now(),
    })
    if (nextList.length > MAX_TRAIL) {
      nextList.splice(0, nextList.length - MAX_TRAIL)
    }
    trail.value = nextList
    cursor.value = nextList.length - 1
  }

  function teleportToFile(opts: {
    fileId: number
    fileName?: string
    label?: string
    excerpt?: string
    query?: string
    waypointId?: number
    record?: boolean
  }) {
    const label = opts.label || opts.fileName || `#${opts.fileId}`
    if (opts.record !== false) {
      recordStop({
        label,
        fileId: opts.fileId,
        fileName: opts.fileName,
        excerpt: opts.excerpt,
        query: opts.query,
        waypointId: opts.waypointId,
      })
    }
    previewTarget.value = {
      seq: ++seq,
      fileId: opts.fileId,
      fileName: opts.fileName,
      locate: opts.excerpt ? { content: opts.excerpt, query: opts.query || opts.label || '' } : undefined,
      label,
      waypointId: opts.waypointId,
    }
  }

  function goBack() {
    if (cursor.value <= 0) return null
    cursor.value -= 1
    const prev = trail.value[cursor.value]
    if (!prev) return null
    previewTarget.value = {
      seq: ++seq,
      fileId: prev.fileId,
      fileName: prev.fileName,
      locate: prev.excerpt ? { content: prev.excerpt, query: prev.query || prev.label } : undefined,
      label: prev.label,
      waypointId: prev.waypointId,
    }
    return prev
  }

  function goForward() {
    if (cursor.value < 0 || cursor.value >= trail.value.length - 1) return null
    cursor.value += 1
    const next = trail.value[cursor.value]
    if (!next) return null
    previewTarget.value = {
      seq: ++seq,
      fileId: next.fileId,
      fileName: next.fileName,
      locate: next.excerpt ? { content: next.excerpt, query: next.query || next.label } : undefined,
      label: next.label,
      waypointId: next.waypointId,
    }
    return next
  }

  function jumpToIndex(index: number) {
    if (index < 0 || index >= trail.value.length) return null
    cursor.value = index
    const stop = trail.value[index]
    previewTarget.value = {
      seq: ++seq,
      fileId: stop.fileId,
      fileName: stop.fileName,
      locate: stop.excerpt ? { content: stop.excerpt, query: stop.query || stop.label } : undefined,
      label: stop.label,
      waypointId: stop.waypointId,
    }
    return stop
  }

  function openPortal() {
    portalOpen.value = true
  }

  function closePortal() {
    portalOpen.value = false
  }

  onAuthChange(() => {
    clearTrail()
  })

  return {
    trail,
    cursor,
    portalOpen,
    previewTarget,
    pinRequest,
    waypointVersion,
    canGoBack,
    canGoForward,
    currentStop,
    previousStop,
    nextStop,
    recordStop,
    teleportToFile,
    requestPin,
    goBack,
    goForward,
    jumpToIndex,
    notifyWaypointsChanged,
    clearTrail,
    openPortal,
    closePortal,
  }
})
