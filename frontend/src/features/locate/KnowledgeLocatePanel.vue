<template>
  <el-dialog
    v-model="visible"
    :title="t('locate.resultTitle')"
    width="min(600px, 92vw)"
    append-to-body
  >
    <div v-if="loading" class="locate-loading">
      <el-icon class="is-loading"><Loading /></el-icon>
      <span>{{ t('locate.loading') }}</span>
    </div>
    <ul v-else class="locate-list">
      <li
        v-for="(hit, i) in hits"
        :key="`${hit.fileId}-${hit.chunkIndex}-${i}`"
        class="locate-item"
      >
        <div class="locate-item-head">
          <span class="locate-file" :title="hit.fileName">{{ hit.fileName || `#${hit.fileId}` }}</span>
          <el-tag
            v-if="hit.chunkIndex != null"
            size="small"
            type="info"
            class="locate-chunk"
          >
            {{ t('locate.chunkLabel', { n: hit.chunkIndex }) }}
          </el-tag>
        </div>
        <p class="locate-snippet">
          <template v-for="(seg, si) in segments(hit.content)" :key="si">
            <mark v-if="seg.hit" class="locate-hit">{{ seg.text }}</mark>
            <span v-else>{{ seg.text }}</span>
          </template>
        </p>
        <div class="locate-item-actions">
          <el-button size="small" type="primary" text :icon="View" @click="viewOriginal(hit)">
            {{ t('locate.viewOriginal') }}
          </el-button>
          <el-button v-if="waypointsProvider" size="small" text @click="pinWaypoint(hit)">
            {{ t('waypoint.pinSelected') }}
          </el-button>
          <el-button size="small" text @click="locateOnMap(hit)">
            {{ t('locate.locateOnMap') }}
          </el-button>
        </div>
      </li>
    </ul>
  </el-dialog>
  <FilePreview ref="previewRef" />
</template>

<script setup lang="ts">
import { inject, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Loading, View } from '@element-plus/icons-vue'
import router from '@/router'
import { locateChunks } from '@/api/modules/knowledge'
import type { ChunkHitVO } from '@/types/api'
import { splitByQuery, truncate } from '@/utils/highlight'
import FilePreview from '@/views/knowledge/components/FilePreview.vue'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'

/**
 * B-110 知识定位结果面板:
 * 选中文本 → locate 检索 → 命中列表(文件名 + chunkIndex + 片段预览,选中词高亮)
 * → 每条「查看原文」复用 FilePreview.open 定位高亮。
 * 空结果只提示、不跳转、不打开预览。
 */
const { t } = useI18n()
const waypointsProvider = inject<{
  pinForFile?: (opts: { fileId: number; excerpt: string }) => void
} | null>('aikb-waypoints-provider', null)

const visible = ref(false)
const loading = ref(false)
const query = ref('')
const hits = ref<ChunkHitVO[]>([])
const previewRef = ref<InstanceType<typeof FilePreview> | null>(null)
interface Lookup {
  sequence: number
  query: string
  context: ReturnType<typeof getAuthContext>
  controller: AbortController
  completed: boolean
}
let alive = true
let sequence = 0
let activeLookup: Lookup | null = null

function current(operation: Lookup) {
  return alive && visible.value && activeLookup === operation && sequence === operation.sequence
    && query.value === operation.query && !operation.controller.signal.aborted
    && isAuthContextCurrent(operation.context)
}

function invalidate() {
  sequence += 1
  const old = activeLookup
  activeLookup = null
  old?.controller.abort()
  loading.value = false
  query.value = ''
  hits.value = []
}

function close() {
  if (visible.value) visible.value = false
  else invalidate()
}

// Dialog closure must release this operation before another selection can query.
watch(visible, value => { if (!value) invalidate() }, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(() => { if (alive) close() })
onBeforeUnmount(() => { alive = false; unsubscribeAuth(); close() })

async function locate(raw: string) {
  const q = raw.trim()
  if (!alive || !q || loading.value) return
  invalidate()
  const operation: Lookup = { sequence: ++sequence, query: q, context: getAuthContext(), controller: new AbortController(), completed: false }
  activeLookup = operation
  loading.value = true
  query.value = q
  hits.value = []
  visible.value = true
  try {
    const res = await locateChunks(q, undefined, operation.controller.signal)
    if (!current(operation)) return
    const list = res.data || []
    if (!list.length) {
      close()
      ElMessage.warning(t('locate.notFound'))
      return
    }
    hits.value = list
    operation.completed = true
  } catch {
    // 拦截器已提示
    if (current(operation)) close()
  } finally {
    // Login attempts can change the auth generation without a set/clear notification.
    if (activeLookup === operation && !isAuthContextCurrent(operation.context)) close()
    else if (current(operation)) loading.value = false
  }
}

function segments(content: string) {
  return splitByQuery(truncate(content, 220), query.value)
}

function resolveCurrentHit(hit: ChunkHitVO): Lookup | null {
  const operation = activeLookup
  if (!operation || !current(operation) || loading.value || !operation.completed || !hits.value.includes(hit)) return null
  return operation
}

function viewOriginal(hit: ChunkHitVO) {
  const operation = resolveCurrentHit(hit)
  if (!operation) return
  previewRef.value?.open({
    id: hit.fileId,
    fileName: hit.fileName,
    locate: { content: hit.content, query: operation.query },
  })
}

function pinWaypoint(hit: ChunkHitVO) {
  if (!waypointsProvider?.pinForFile || !resolveCurrentHit(hit)) return
  waypointsProvider.pinForFile({ fileId: hit.fileId, excerpt: hit.content })
}

function locateOnMap(hit: ChunkHitVO) {
  if (!resolveCurrentHit(hit)) return
  const targetId = hit.fileId
  close()
  void router.push({ path: '/graph', query: { focus: `f-${targetId}` } })
}

function openFile(options: { id: number; fileName?: string; locate?: { content: string; query: string } }) {
  if (!alive || !options.id) return
  previewRef.value?.open(options)
}

defineExpose({ locate, openFile })
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.locate-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: $space-2;
  padding: $space-8 0;
  color: $color-text-secondary;
}

.locate-list {
  display: flex;
  flex-direction: column;
  gap: $space-3;
  margin: 0;
  padding: 0;
  list-style: none;
  max-height: min(60vh, 520px);
  overflow-y: auto;
}

.locate-item {
  padding: $space-3;
  border: 1px solid $color-border;
  border-radius: $radius-md;
  background: $color-bg-card;
}

.locate-item-head {
  display: flex;
  align-items: center;
  gap: $space-2;
  min-width: 0;
  margin-bottom: $space-2;
}

.locate-file {
  overflow: hidden;
  color: $color-text;
  font-size: $font-size-sm;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.locate-chunk {
  flex-shrink: 0;
}

.locate-snippet {
  margin: 0 0 $space-2;
  color: $color-text-secondary;
  font-size: $font-size-xs;
  line-height: 1.7;
  word-break: break-word;
}

.locate-hit {
  background: rgba(245, 166, 35, 0.35);
  color: inherit;
  border-radius: 2px;
}

.locate-item-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: $space-1;
}
</style>
