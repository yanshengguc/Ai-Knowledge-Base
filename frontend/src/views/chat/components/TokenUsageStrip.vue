<template>
  <div class="token-strip" v-if="summary">
    <Tip :show-after="300">
      <template #content>
        <div class="tip">
          <div>{{ t('tokenUsage.tipChat') }}：{{ fmtTokens(chat.monthTokens) }} · ¥{{ fmtCost(chat.monthCost) }}</div>
          <div>{{ t('tokenUsage.tipEmbedding') }}：{{ fmtTokens(embedding.monthTokens) }} · ¥{{ fmtCost(embedding.monthCost) }}</div>
          <div>{{ t('tokenUsage.tipEstimate') }}</div>
        </div>
      </template>
      <span class="strip-inner">
        <el-icon :size="13"><DataLine /></el-icon>
        <span class="seg">{{ t('tokenUsage.today') }} <b>{{ fmtTokens(chat.todayTokens) }}</b></span>
        <span class="sep" />
        <span class="seg">{{ t('tokenUsage.monthCost') }} <b>¥{{ fmtCost(monthCostAll) }}</b></span>
      </span>
    </Tip>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { DataLine } from '@element-plus/icons-vue'
import { getTokenUsageSummary, type TokenUsageSummary } from '@/api/modules/tokenUsage'
import { useChatStore } from '@/stores/chat'
import { getAuthContext, isAuthContextCurrent, onAuthChange, type AuthContext } from '@/utils/auth'
import Tip from '@/components/Tip.vue'

const { t } = useI18n()
const chatStore = useChatStore()
const summary = ref<TokenUsageSummary | null>(null)
const chat = computed(() => summary.value?.chat ?? {})
const embedding = computed(() => summary.value?.embedding ?? {})
const monthCostAll = computed(() =>
  (Number(chat.value.monthCost) || 0) + (Number(embedding.value.monthCost) || 0)
)

let alive = true
let activeLoad: { context: AuthContext; controller: AbortController } | null = null
let sendingContext: AuthContext | null = chatStore.sending ? getAuthContext() : null

function cancelLoad() {
  if (!activeLoad) return
  activeLoad.controller.abort()
  activeLoad = null
}

async function refresh() {
  cancelLoad()
  const context = getAuthContext()
  if (!alive || !context.token) {
    summary.value = null
    return
  }
  const controller = new AbortController()
  const op = { context, controller }
  activeLoad = op
  try {
    const res = await getTokenUsageSummary(controller.signal)
    if (
      alive &&
      activeLoad === op &&
      !controller.signal.aborted &&
      isAuthContextCurrent(context) &&
      res.code === 200
    ) {
      summary.value = res.data
    }
  } catch {
    // 用量条是非关键信息,拉取失败静默隐藏
  } finally {
    if (activeLoad === op) activeLoad = null
  }
}

function fmtTokens(n?: number) {
  const v = Number(n) || 0
  if (v >= 10000) return (v / 10000).toFixed(1) + 'w'
  if (v >= 1000) return (v / 1000).toFixed(1) + 'k'
  return String(v)
}

function fmtCost(n?: number) {
  const v = Number(n) || 0
  return v >= 0.01 ? v.toFixed(2) : v.toFixed(4)
}

const unsubscribeAuth = onAuthChange(context => {
  if (!alive) return
  cancelLoad()
  sendingContext = null
  summary.value = null
  if (context.token) void refresh()
})

onMounted(() => { void refresh() })
onBeforeUnmount(() => {
  alive = false
  unsubscribeAuth()
  cancelLoad()
  sendingContext = null
})

// 一轮回答结束后自动刷新(sending: true -> false)
watch(() => chatStore.sending, (nv, ov) => {
  if (nv) {
    sendingContext = getAuthContext()
    return
  }
  const started = sendingContext
  sendingContext = null
  if (ov && !nv && started && isAuthContextCurrent(started) && started.token) {
    void refresh()
  }
}, { flush: 'sync' })
</script>

<style scoped>
.token-strip {
  display: inline-flex;
  align-items: center;
}
.strip-inner {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  border: 1px solid var(--app-border-light);
  border-radius: 999px;
  padding: 3px 11px;
  cursor: default;
}
.strip-inner b {
  font-weight: 600;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}
.sep {
  width: 1px;
  height: 10px;
  background: var(--el-border-color);
}
.tip {
  line-height: 1.7;
  font-size: 12px;
}
</style>
