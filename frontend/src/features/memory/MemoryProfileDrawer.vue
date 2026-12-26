<template>
  <el-drawer
    :model-value="visible"
    :size="size"
    :show-close="false"
    class="memory-profile-drawer"
    @update:model-value="onToggle"
  >
    <template #header="{ titleId, titleClass, close }">
      <div class="mp-drawer-header">
        <span :id="titleId" :class="titleClass" class="mp-drawer-title" role="heading" aria-level="2">
          {{ t('memory.title') }}
        </span>
        <div class="mp-drawer-actions">
          <el-button size="small" text @click="toggle">
            {{ fullscreen ? t('common.halfscreen') : t('common.fullscreen') }}
          </el-button>
          <el-button size="small" text :aria-label="t('common.cancel')" @click="close">
            ×
          </el-button>
        </div>
      </div>
    </template>

    <MemoryProfilePanel
      mode="drawer"
      :active="visible"
      @ask-in-chat="onAskInChat"
      @request-close="closeDrawer"
    />
  </el-drawer>
</template>

<script setup lang="ts">
import { onBeforeUnmount } from 'vue'
import { useI18n } from 'vue-i18n'
import { useDrawerSize } from '@/composables/useDrawerSize'
import { onAuthChange } from '@/utils/auth'
import MemoryProfilePanel from './MemoryProfilePanel.vue'

const props = defineProps<{
  visible: boolean
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'ask-in-chat', payload: { knowledgeId: number; q: string }): void
}>()

const { t } = useI18n()
const { fullscreen, size, toggle } = useDrawerSize('min(720px, 94vw)')

function onToggle(val: boolean) {
  emit('update:visible', val)
}

function closeDrawer() {
  emit('update:visible', false)
}

function onAskInChat(payload: { knowledgeId: number; q: string }) {
  emit('ask-in-chat', payload)
}

const unsubAuth = onAuthChange(() => {
  if (props.visible) emit('update:visible', false)
})

onBeforeUnmount(() => {
  unsubAuth()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.mp-drawer-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-3;
  width: 100%;
}

.mp-drawer-title {
  font-family: $font-family-serif;
  font-size: $font-size-md;
  font-weight: 600;
  color: $color-text;
}

.mp-drawer-actions {
  display: flex;
  align-items: center;
  gap: $space-1;
}
</style>
