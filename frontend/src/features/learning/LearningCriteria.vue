<template>
  <section v-if="displayState !== 'hidden'" class="learning-criteria" :aria-label="t('learning.criteriaTitle')">
    <p v-if="displayState === 'available' && criteriaReady" class="criteria-hint">{{ t('learning.criteriaGuide') }}</p>
    <ol v-if="displayState === 'available' && criteriaReady" class="criteria-list">
      <li v-for="criterion in props.criteria" :key="`${criterion.chunkId}:${criterion.point}`">
        <p class="criteria-point">{{ criterion.point }}</p>
        <p class="criteria-source-label">{{ t('learning.criteriaSource', { chunkId: criterion.chunkId }) }}</p>
        <blockquote>{{ criterion.quote }}</blockquote>
        <details class="criteria-context">
          <summary>{{ t('learning.criteriaContext') }}</summary>
          <p class="criteria-context-file">{{ sourceFor(criterion.chunkId)?.fileName }}</p>
          <p class="criteria-context-content">{{ sourceFor(criterion.chunkId)?.content }}</p>
        </details>
      </li>
    </ol>
    <p v-else-if="displayState === 'legacy'" class="criteria-hint">{{ t('learning.criteriaLegacy') }}</p>
    <p v-else class="criteria-hint">{{ t('learning.criteriaUnavailable') }}</p>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { LearningCriterion, LearningCriteriaState, LearningRecordSource } from '@/api/learning'

const props = withDefaults(defineProps<{
  state?: LearningCriteriaState
  criteria?: LearningCriterion[]
  sources?: LearningRecordSource[]
}>(), {
  state: 'legacy',
  criteria: () => [],
  sources: () => [],
})
const { t } = useI18n()

function sourceFor(chunkId: number) {
  return props.sources.find(source => source.chunkId === chunkId)
}

const displayState = computed<LearningCriteriaState>(() => {
  const state: unknown = props.state
  if (state === undefined) return 'legacy'
  return state === 'hidden' || state === 'available' || state === 'legacy' || state === 'unavailable'
    ? state
    : 'unavailable'
})

const criteriaReady = computed(() => {
  if (displayState.value !== 'available' || props.criteria.length < 1 || props.criteria.length > 3) return false
  return props.criteria.every((criterion) => {
    if (!criterion || typeof criterion.point !== 'string' || !criterion.point.trim()
      || !Number.isSafeInteger(criterion.chunkId) || criterion.chunkId <= 0
      || typeof criterion.quote !== 'string' || !criterion.quote.trim()) return false
    const source = sourceFor(criterion.chunkId)
    return !!source && typeof source.content === 'string' && source.content.includes(criterion.quote)
  })
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;
.learning-criteria { margin-top: $space-3; padding: $space-3; border: 1px solid $color-border; border-radius: $radius-sm; }
.criteria-hint, .criteria-source-label { color: $color-text-secondary; font-size: $font-size-xs; line-height: 1.7; }
.criteria-list { margin: $space-2 0 0; padding-left: $space-6; li { padding-block: $space-2; border-top: 1px solid $color-border; } }
.criteria-point { margin: 0 0 $space-1; font-size: $font-size-sm; }
.criteria-source-label { margin: 0; }
blockquote { margin: $space-2 0 0; padding: $space-2 $space-3; border-left: 2px solid $color-primary; background: $color-bg; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; font-size: $font-size-xs; }
.criteria-context { margin-top: $space-2; font-size: $font-size-xs; summary { cursor: pointer; padding: $space-1 0; } }
.criteria-context-file { color: $color-text-secondary; overflow-wrap: anywhere; }
.criteria-context-content { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; padding: $space-2; background: $color-bg; }
</style>
