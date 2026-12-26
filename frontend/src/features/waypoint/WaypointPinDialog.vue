<template>
  <el-dialog
    :model-value="visible"
    :title="editTarget ? t('waypoint.editTitle') : t('waypoint.createTitle')"
    width="min(500px, 92vw)"
    append-to-body
    @update:model-value="emit('update:visible', $event)"
  >
    <div v-if="hasPresetExcerpt" class="wp-excerpt-box">
      <span class="wp-excerpt-label">{{ t('waypoint.excerptLabel') }}</span>
      <p class="wp-excerpt-text">{{ displayExcerpt }}</p>
    </div>

    <el-form label-position="top" class="wp-form">
      <el-form-item :label="t('waypoint.nameLabel')" required>
        <el-input
          v-model="title"
          maxlength="120"
          show-word-limit
          :placeholder="t('waypoint.namePlaceholder')"
        />
      </el-form-item>

      <el-form-item v-if="!hasPresetExcerpt" :label="t('waypoint.excerptLabel')" required>
        <el-input
          v-model="manualExcerpt"
          type="textarea"
          :rows="2"
          maxlength="600"
          :placeholder="t('waypoint.excerptPlaceholder')"
        />
      </el-form-item>

      <el-form-item :label="t('waypoint.tagLabel')">
        <div class="wp-tag-row">
          <button
            v-for="opt in tagOptions"
            :key="opt.value"
            type="button"
            class="wp-tag-chip"
            :class="[`tag-${opt.value}`, { active: tag === opt.value }]"
            @click="tag = opt.value"
          >
            {{ opt.label }}
          </button>
        </div>
      </el-form-item>

      <el-form-item :label="t('waypoint.linkLabel')">
        <el-select
          v-model="targetWaypointId"
          clearable
          filterable
          class="wp-link-select"
          :placeholder="t('waypoint.linkPlaceholder')"
        >
          <el-option
            v-for="item in linkCandidates"
            :key="item.id"
            :label="`${item.title} — ${item.fileName || `#${item.fileId}`}`"
            :value="item.id"
          />
        </el-select>
      </el-form-item>

      <el-form-item :label="t('waypoint.noteLabel')">
        <el-input
          v-model="note"
          type="textarea"
          :rows="2"
          maxlength="500"
          :placeholder="t('waypoint.notePlaceholder')"
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="emit('update:visible', false)">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="!title.trim()" @click="onSubmit">
        {{ editTarget ? t('knowledge.save') : t('waypoint.pinAction') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { createWaypoint, listWaypoints, updateWaypoint } from '@/api/modules/waypoint'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { WaypointTag, WaypointVO } from '@/types/api'

const props = defineProps<{
  visible: boolean
  fileId?: number | null
  excerpt?: string
  editTarget?: WaypointVO | null
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'saved', waypoint: WaypointVO): void
}>()

const { t } = useI18n()

const title = ref('')
const manualExcerpt = ref('')
const tag = ref<WaypointTag>('concept')
const note = ref('')
const targetWaypointId = ref<number | undefined>(undefined)
const allWaypoints = ref<WaypointVO[]>([])
const saving = ref(false)

interface SubmitOp {
  session: number
  context: ReturnType<typeof getAuthContext>
}

let alive = true
let dialogSession = 0
let candController: AbortController | null = null
let activeSubmit: SubmitOp | null = null

const tagOptions = computed(() => [
  { value: 'concept', label: t('waypoint.tags.concept') },
  { value: 'pitfall', label: t('waypoint.tags.pitfall') },
  { value: 'prerequisite', label: t('waypoint.tags.prerequisite') },
  { value: 'exam', label: t('waypoint.tags.exam') },
])

const hasPresetExcerpt = computed(() => Boolean((props.editTarget?.excerpt || props.excerpt || '').trim()))
const displayExcerpt = computed(() => (props.editTarget?.excerpt || props.excerpt || manualExcerpt.value || '').trim())

const linkCandidates = computed(() =>
  allWaypoints.value.filter(w => !props.editTarget || w.id !== props.editTarget.id),
)

function defaultTitleFromExcerpt(text: string): string {
  const clean = text.replace(/\s+/g, ' ').trim()
  return clean.length > 26 ? clean.slice(0, 26) : clean
}

function resetDialogSession() {
  dialogSession += 1
  candController?.abort()
  candController = null
  activeSubmit = null
  allWaypoints.value = []
  saving.value = false
}

async function loadCandidates() {
  candController?.abort()
  candController = null
  const session = dialogSession
  const ctx = getAuthContext()
  if (!alive || !props.visible || !ctx.token) {
    allWaypoints.value = []
    return
  }
  const ctrl = new AbortController()
  candController = ctrl
  try {
    const res = await listWaypoints(undefined, ctrl.signal)
    if (!alive || candController !== ctrl || ctrl.signal.aborted
      || dialogSession !== session || !props.visible || !isAuthContextCurrent(ctx)) {
      return
    }
    allWaypoints.value = res.data || []
  } catch {
    if (candController === ctrl && dialogSession === session) {
      allWaypoints.value = []
    }
  } finally {
    if (candController === ctrl) candController = null
  }
}

watch(
  () => props.visible,
  (open) => {
    if (!open) {
      resetDialogSession()
      return
    }
    resetDialogSession()
    if (props.editTarget) {
      title.value = props.editTarget.title || ''
      manualExcerpt.value = props.editTarget.excerpt || ''
      tag.value = props.editTarget.tag || 'concept'
      note.value = props.editTarget.note || ''
      targetWaypointId.value = props.editTarget.targetWaypointId ?? undefined
    } else {
      title.value = defaultTitleFromExcerpt(props.excerpt || '')
      manualExcerpt.value = ''
      tag.value = 'concept'
      note.value = ''
      targetWaypointId.value = undefined
    }
    void loadCandidates()
  },
  { flush: 'sync' },
)

const unsubAuth = onAuthChange(() => {
  if (!alive) return
  resetDialogSession()
  if (props.visible) emit('update:visible', false)
})

onBeforeUnmount(() => {
  alive = false
  unsubAuth()
  resetDialogSession()
})

async function onSubmit() {
  const cleanTitle = title.value.trim()
  if (!alive || !props.visible || !cleanTitle || saving.value) return
  const ctx = getAuthContext()
  if (!ctx.token) return
  const op: SubmitOp = { session: dialogSession, context: ctx }
  activeSubmit = op
  saving.value = true
  try {
    if (props.editTarget) {
      const clearTarget = !targetWaypointId.value && !!props.editTarget.targetWaypointId
      const res = await updateWaypoint(props.editTarget.id, {
        title: cleanTitle,
        tag: tag.value,
        note: note.value.trim(),
        targetWaypointId: targetWaypointId.value ?? null,
        clearTarget,
      })
      if (!alive || activeSubmit !== op || !isAuthContextCurrent(ctx)) return
      if (res.data) {
        ElMessage.success(t('waypoint.updated'))
        emit('saved', res.data)
        if (dialogSession === op.session && props.visible) {
          emit('update:visible', false)
        }
      }
    } else {
      if (!props.fileId) return
      const cleanExcerpt = (displayExcerpt.value || cleanTitle).slice(0, 600)
      const res = await createWaypoint({
        fileId: props.fileId,
        title: cleanTitle,
        excerpt: cleanExcerpt,
        tag: tag.value,
        note: note.value.trim() || undefined,
        targetWaypointId: targetWaypointId.value ?? null,
      })
      if (!alive || activeSubmit !== op || !isAuthContextCurrent(ctx)) return
      if (res.data) {
        ElMessage.success(t('waypoint.created'))
        emit('saved', res.data)
        if (dialogSession === op.session && props.visible) {
          emit('update:visible', false)
        }
      }
    }
  } catch {
    // 拦截器已提示
  } finally {
    if (activeSubmit === op) {
      activeSubmit = null
      saving.value = false
    }
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.wp-excerpt-box {
  margin-bottom: $space-4;
  padding: $space-2 $space-3;
  border-left: 3px solid $color-accent;
  background: $color-muted;
  border-radius: 0 $radius-sm $radius-sm 0;
}

.wp-excerpt-label {
  display: block;
  font-size: $font-size-xs;
  color: $color-text-muted;
  margin-bottom: 2px;
}

.wp-excerpt-text {
  margin: 0;
  font-family: $font-family-serif;
  font-size: 13px;
  line-height: 1.6;
  color: $color-text;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.wp-tag-row {
  display: flex;
  flex-wrap: wrap;
  gap: $space-2;
}

.wp-tag-chip {
  padding: 5px 12px;
  border: 1px solid $color-border;
  border-radius: 4px;
  background: $color-bg-card;
  color: $color-text-secondary;
  font-size: $font-size-xs;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s, color 0.15s;

  &.active {
    border-color: $color-primary;
    background: $color-primary-light;
    color: $color-primary;
    font-weight: 600;
  }

  &.tag-pitfall.active {
    border-color: $color-danger;
    background: rgba(161, 57, 48, 0.08);
    color: $color-danger;
  }

  &.tag-prerequisite.active {
    border-color: $color-accent;
    background: rgba(135, 91, 26, 0.1);
    color: $color-accent;
  }

  &.tag-exam.active {
    border-color: $color-success;
    background: rgba(52, 113, 75, 0.1);
    color: $color-success;
  }
}

.wp-link-select {
  width: 100%;
}
</style>
