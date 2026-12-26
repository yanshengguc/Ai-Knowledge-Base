<template>
  <div class="memory-page">
    <header class="memory-page-head">
      <h1 class="memory-page-title">{{ t('memory.title') }}</h1>
      <p class="memory-page-sub">{{ t('memory.subtitle') }}</p>
    </header>

    <MemoryProfilePanel mode="page" :active="true" />
  </div>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import MemoryProfilePanel from '@/features/memory/MemoryProfilePanel.vue'

const { t } = useI18n()
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.memory-page {
  max-width: 1040px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: $space-4;
}

.memory-page-head {
  padding-bottom: $space-3;
  border-bottom: 1px solid $color-border;
}

.memory-page-title {
  margin: 0;
  font-family: $font-family-serif;
  font-size: 22px;
  font-weight: 700;
  color: $color-text;
}

.memory-page-sub {
  margin: 6px 0 0;
  font-size: $font-size-sm;
  color: $color-text-secondary;
}
</style>
