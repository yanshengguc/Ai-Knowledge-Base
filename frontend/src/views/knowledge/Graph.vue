<template>
  <GraphPanel :focus-node-id="focusNodeId" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
// B-107 L3: /graph 独立路由保留为薄壳(直输 URL/旧入口可达),实际图体抽至 GraphPanel
import GraphPanel from './GraphPanel.vue'

const route = useRoute()
const focusNodeId = computed(() => {
  const raw = route.query.focus
  return typeof raw === 'string' && raw.trim() ? raw.trim() : ''
})
</script>
