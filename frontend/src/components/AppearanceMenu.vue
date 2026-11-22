<template>
  <el-dropdown trigger="click" popper-class="appearance-popover" @command="selectTheme">
    <el-button class="appearance-trigger" text :aria-label="t('appearance.title')">{{ t('appearance.title') }}</el-button>
    <template #dropdown>
      <el-dropdown-menu :aria-label="t('appearance.title')">
        <el-dropdown-item
          v-for="id in themeIds"
          :key="id"
          :command="id"
          :aria-label="t(`appearance.${id}`)"
          :aria-current="theme === id ? 'true' : undefined"
          :class="{ 'theme-selected': theme === id }"
        >
          <span class="theme-swatch" :class="`swatch-${id}`" aria-hidden="true" />
          <span>{{ t(`appearance.${id}`) }}</span>
          <span class="theme-check" aria-hidden="true">{{ theme === id ? '✓' : '' }}</span>
        </el-dropdown-item>
      </el-dropdown-menu>
      <p v-if="!storageAvailable" class="theme-storage-note" role="status">{{ t('appearance.sessionOnly') }}</p>
    </template>
  </el-dropdown>
</template>

<script setup lang="ts">
import { useI18n } from 'vue-i18n'
import { themeIds, useTheme } from '@/composables/useTheme'

const { t } = useI18n()
const { theme, storageAvailable, selectTheme } = useTheme()
</script>

<style lang="scss">
.appearance-trigger { min-height: 44px; min-width: 44px; padding-inline: 10px; font-size: 14px; }
.appearance-popover .el-dropdown-menu__item { min-width: 188px; min-height: 44px; gap: 12px; font-size: 14px; }
.appearance-popover .theme-selected { background: var(--app-color-primary-light); color: var(--app-color-primary); }
.theme-swatch { width: 22px; height: 22px; border: 1px solid var(--app-color-border); border-radius: 3px; }
.swatch-paper { background: #f5f3ee; }
.swatch-white { background: #ffffff; }
.swatch-mist { background: #e8efe6; }
.theme-check { margin-left: auto; width: 16px; font-weight: 600; }
.theme-storage-note { max-width: 230px; padding: 8px 14px; color: var(--app-color-text-secondary); font-size: 12px; line-height: 1.7; }
</style>
