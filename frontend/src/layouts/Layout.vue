<template>
  <el-container class="layout">
    <el-aside :width="isMobile ? '0px' : '212px'" class="aside">
      <div v-if="!isMobile" class="logo">
        <span class="brand-name">盐集</span>
        <small>Distilled</small>
      </div>

      <div v-if="!isMobile" class="portal-launcher-wrap">
        <button type="button" class="portal-launcher" @click="jumpTrail.openPortal()">
          <el-icon aria-hidden="true"><Search /></el-icon>
          <span class="portal-launcher-text">{{ t('portal.openButton') }}</span>
          <kbd class="portal-launcher-kbd">Ctrl K</kbd>
        </button>
      </div>

      <el-menu router :default-active="activeNavigation" class="menu">
        <div class="nav-group-label">{{ t('nav.groupLibrary') }}</div>
        <el-menu-item index="/knowledge">
          <el-icon><Collection /></el-icon>
          <span>{{ t('nav.knowledge') }}</span>
        </el-menu-item>
        <el-menu-item index="/graph">
          <el-icon><DataAnalysis /></el-icon>
          <span>{{ t('nav.graph') }}</span>
        </el-menu-item>
        <el-menu-item index="/waypoints">
          <el-icon><Flag /></el-icon>
          <span>{{ t('nav.waypoints') }}</span>
        </el-menu-item>
        <el-menu-item index="/tree">
          <el-icon><Share /></el-icon>
          <span>{{ t('nav.tree') }}</span>
        </el-menu-item>

        <div class="nav-group-label">{{ t('nav.groupStudy') }}</div>
        <el-menu-item index="/review">
          <el-icon><Clock /></el-icon>
          <span class="nav-item-label">{{ t('nav.review') }}</span>
          <span v-if="dueCount > 0" class="nav-due-badge">{{ dueCount }}</span>
        </el-menu-item>
        <el-menu-item index="/memory">
          <el-icon><DataAnalysis /></el-icon>
          <span>{{ t('nav.memory') }}</span>
        </el-menu-item>
        <el-menu-item index="/chat">
          <el-icon><ChatDotRound /></el-icon>
          <span>{{ t('nav.chat') }}</span>
        </el-menu-item>

        <template v-if="userStore.isAdmin">
          <div class="nav-group-label">{{ t('nav.groupSystem') }}</div>
          <!-- 管理端入口仅对白名单/管理员角色可见(真正的拦截在后端 requireAdmin) -->
          <el-menu-item index="/admin">
            <el-icon><Setting /></el-icon>
            <span>{{ t('nav.admin') }}</span>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header">
        <el-button
          v-if="isMobile"
          class="menu-toggle"
          text
          circle
          :aria-label="t('nav.openMenu')"
          :aria-expanded="mobileMenuVisible"
          @click="mobileMenuVisible = !mobileMenuVisible"
        >
          <el-icon><Expand /></el-icon>
        </el-button>
        <span v-if="isMobile" class="mobile-brand">盐集</span>

        <!-- 任务书跨文档跳转足迹条：仅在发生瞬移后出现，保持界面克制 -->
        <div v-if="!isMobile && jumpTrail.trail.length" class="header-trail">
          <button
            v-if="jumpTrail.canGoBack"
            type="button"
            class="trail-back-btn"
            @click="jumpTrail.goBack()"
          >
            {{ t('portal.trailReturn') }}
          </button>
          <div class="trail-crumbs">
            <template v-for="(stop, idx) in visibleTrail" :key="stop.id">
              <span v-if="idx > 0" class="trail-sep">/</span>
              <button
                type="button"
                class="trail-crumb"
                :class="{ current: stop.realIndex === jumpTrail.cursor }"
                @click="jumpTrail.jumpToIndex(stop.realIndex)"
              >
                {{ stop.label }}
              </button>
            </template>
          </div>
          <button
            type="button"
            class="trail-clear-btn"
            :title="t('portal.clearTrail')"
            @click="jumpTrail.clearTrail()"
          >
            ×
          </button>
        </div>

        <div class="header-right">
          <el-button
            v-if="isMobile"
            text
            circle
            :aria-label="t('portal.openButton')"
            @click="jumpTrail.openPortal()"
          >
            <el-icon><Search /></el-icon>
          </el-button>
          <AppearanceMenu />
          <el-dropdown @command="onLang">
            <el-button class="lang-trigger" text :aria-label="t('nav.switchLanguage')">
              <span class="lang-badge" aria-hidden="true">{{ locale === 'zh' ? '中' : 'EN' }}</span>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="zh" :class="{ active: locale === 'zh' }">{{ t('nav.zh') }}</el-dropdown-item>
                <el-dropdown-item command="en" :class="{ active: locale === 'en' }">{{ t('nav.en') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-dropdown @command="onCommand">
            <el-button class="account-trigger" text :aria-label="t('nav.accountMenu')">
              <span class="username">{{ userStore.username || t('nav.user') }}</span>
              <el-icon class="account-arrow" aria-hidden="true"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">{{ t('nav.logout') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <!-- 移动端抽屉菜单 -->
      <el-drawer
        v-model="mobileMenuVisible"
        direction="ltr"
        size="212px"
        :with-header="false"
        :aria-label="t('nav.mobileMenu')"
      >
        <div class="logo">
          <span class="brand-name">盐集</span><small>Distilled</small>
        </div>
        <el-menu router :default-active="activeNavigation" @select="mobileMenuVisible = false">
          <el-menu-item index="/knowledge">
            <el-icon><Collection /></el-icon>
            <span>{{ t('nav.knowledge') }}</span>
          </el-menu-item>
          <el-menu-item index="/graph">
            <el-icon><DataAnalysis /></el-icon>
            <span>{{ t('nav.graph') }}</span>
          </el-menu-item>
          <el-menu-item index="/waypoints">
            <el-icon><Flag /></el-icon>
            <span>{{ t('nav.waypoints') }}</span>
          </el-menu-item>
          <el-menu-item index="/tree">
            <el-icon><Share /></el-icon>
            <span>{{ t('nav.tree') }}</span>
          </el-menu-item>
          <el-menu-item index="/review">
            <el-icon><Clock /></el-icon>
            <span>{{ t('nav.review') }}</span>
          </el-menu-item>
          <el-menu-item index="/memory">
            <el-icon><DataAnalysis /></el-icon>
            <span>{{ t('nav.memory') }}</span>
          </el-menu-item>
          <el-menu-item index="/chat">
            <el-icon><ChatDotRound /></el-icon>
            <span>{{ t('nav.chat') }}</span>
          </el-menu-item>
          <el-menu-item v-if="userStore.isAdmin" index="/admin">
            <el-icon><Setting /></el-icon>
            <span>{{ t('nav.admin') }}</span>
          </el-menu-item>
        </el-menu>
      </el-drawer>

      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>

    <!-- 全局 Ctrl+K 传送门与带自定义跳转点书签轨的预览抽屉 -->
    <QuickPortalDialog />
    <WaypointPreviewDrawer />
  </el-container>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ChatDotRound, Clock, Collection, DataAnalysis, Expand, Flag, Search, Setting, Share } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useChatStore } from '@/stores/chat'
import { useJumpTrailStore } from '@/stores/jumpTrail'
import { getLearningAttemptsStatus, listDueLearningReviews } from '@/api/learning'
import { listWaypoints } from '@/api/modules/waypoint'
import type { WaypointVO } from '@/types/api'
import { getAuthContext, getToken, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { useI18n } from 'vue-i18n'
import { setLocale } from '@/i18n'
import AppearanceMenu from '@/components/AppearanceMenu.vue'
import QuickPortalDialog from '@/features/waypoint/QuickPortalDialog.vue'
import WaypointPreviewDrawer from '@/features/waypoint/WaypointPreviewDrawer.vue'

const router = useRouter()
const route = useRoute()
const activeNavigation = computed(() => route.path.startsWith('/knowledge/') ? '/knowledge' : route.path)
const userStore = useUserStore()
const jumpTrail = useJumpTrailStore()
const { t, locale } = useI18n()

// 全局预览委托:树/图谱/详情/问答引用打开任意文档时自动汇聚到带跳转点书签轨与面包屑的统一抽屉
provide('aikb-preview-portal', (opts: { id?: number; fileId?: number; fileName?: string; locate?: { content: string; query: string } }) => {
  const fileId = opts.id ?? opts.fileId
  if (!fileId) return
  jumpTrail.teleportToFile({
    fileId,
    fileName: opts.fileName,
    label: opts.locate?.query || opts.fileName || `#${fileId}`,
    excerpt: opts.locate?.content,
    query: opts.locate?.query,
  })
})
provide('aikb-waypoint-version', computed(() => jumpTrail.waypointVersion ?? 0))
provide('aikb-waypoints-provider', {
  async listByKnowledge(knowledgeId: number, signal?: AbortSignal): Promise<WaypointVO[]> {
    const res = await listWaypoints({ knowledgeId }, signal)
    return res.data || []
  },
  teleport(wp: WaypointVO) {
    jumpTrail.teleportToFile({
      fileId: wp.fileId,
      fileName: wp.fileName,
      label: wp.title,
      excerpt: wp.excerpt,
      query: wp.title,
      waypointId: wp.id,
    })
  },
  teleportTarget(wp: WaypointVO) {
    if (!wp.targetFileId) return
    jumpTrail.recordStop({
      label: wp.title,
      fileId: wp.fileId,
      fileName: wp.fileName,
      excerpt: wp.excerpt,
      query: wp.title,
      waypointId: wp.id,
    })
    jumpTrail.teleportToFile({
      fileId: wp.targetFileId,
      fileName: wp.targetFileName || undefined,
      label: wp.targetTitle || `#${wp.targetWaypointId}`,
      excerpt: wp.targetExcerpt || undefined,
      query: wp.targetTitle || '',
      waypointId: wp.targetWaypointId || undefined,
    })
  },
  pinForFile(opts: { fileId: number; excerpt: string }) {
    jumpTrail.requestPin(opts)
  },
})

const isMobile = ref(window.innerWidth <= 768)
const mobileMenuVisible = ref(false)
const dueCount = ref(0)
let alive = true
let dueController: AbortController | null = null

const visibleTrail = computed(() => {
  const total = jumpTrail.trail.length
  const start = Math.max(0, total - 3)
  return jumpTrail.trail.slice(start).map((stop, idx) => ({
    ...stop,
    realIndex: start + idx,
  }))
})

async function loadDueCount() {
  dueController?.abort()
  const ctx = getAuthContext()
  if (!alive || !ctx.token) { dueCount.value = 0; return }
  const ctrl = new AbortController()
  dueController = ctrl
  try {
    const statusRes = await getLearningAttemptsStatus(ctrl.signal)
    if (!alive || dueController !== ctrl || ctrl.signal.aborted || !isAuthContextCurrent(ctx)) return
    if (statusRes.data !== true) {
      dueCount.value = 0
      return
    }
    const res = await listDueLearningReviews(ctrl.signal)
    if (!alive || dueController !== ctrl || ctrl.signal.aborted || !isAuthContextCurrent(ctx)) return
    dueCount.value = Array.isArray(res.data) ? res.data.length : 0
  } catch {
    // 到期复习未开启或网络异常时静默降级，不干扰导航
    if (dueController === ctrl) dueCount.value = 0
  } finally {
    if (dueController === ctrl) dueController = null
  }
}

function onGlobalKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    if (!getToken()) return
    e.preventDefault()
    if (jumpTrail.portalOpen) jumpTrail.closePortal()
    else jumpTrail.openPortal()
  }
}

function onResize() {
  isMobile.value = window.innerWidth <= 768
  if (!isMobile.value) mobileMenuVisible.value = false
}

const unsubscribeAuth = onAuthChange(next => {
  mobileMenuVisible.value = false
  dueController?.abort()
  dueCount.value = 0
  if (!alive || !next.token || !isAuthContextCurrent(next)) return
  void userStore.ensureProfile()
  void loadDueCount()
})

onMounted(() => {
  window.addEventListener('resize', onResize)
  window.addEventListener('keydown', onGlobalKeydown)
  // 刷新页面后 pinia 状态会重置,需重新拉取以决定管理端入口是否显示
  userStore.ensureProfile()
  void loadDueCount()
})
onBeforeUnmount(() => {
  alive = false
  dueController?.abort()
  unsubscribeAuth()
  window.removeEventListener('resize', onResize)
  window.removeEventListener('keydown', onGlobalKeydown)
})

async function onCommand(cmd: string) {
  if (cmd === 'logout') {
    const context = getAuthContext()
    const current = () => alive && isAuthContextCurrent(context)
    const chatStore = useChatStore()
    try { await chatStore.stop() }
    catch { if (current()) ElMessage.error('后端停止未确认,请重试停止后退出'); return }
    if (!current()) return
    chatStore.messages = []
    userStore.logout()
    ElMessage.success(t('auth.logoutSuccess'))
    router.push('/login')
  }
}

function onLang(lang: 'zh' | 'en') {
  setLocale(lang)
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.layout {
  height: 100%;
}

.aside {
  background: $color-bg-card;
  border-right: 1px solid $color-border;

  .logo {
    display: flex;
    align-items: center;
    gap: $space-2;
    padding: $space-4 $space-3;
    font-size: $font-size-md;
    font-weight: 600;

    .logo-icon {
      color: $color-primary;
      font-size: 18px;
    }
  }

  .menu {
    border-right: none;
  }
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: $color-bg-card;
  border-bottom: 1px solid $color-border;

  .menu-toggle {
    font-size: 20px;
    cursor: pointer;
  }

  .header-right {
    display: flex;
    align-items: center;
    gap: $space-2;
  }

  .username {
    color: $color-text;
    font-size: $font-size-sm;
    font-weight: 500;
    max-width: 160px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    padding-inline: 0;
  }
}

.account-trigger {
  min-height: 44px;
  padding: 0 10px;
  border-radius: 6px;

  :deep(> span) {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    max-width: 100%;
  }
}

.account-arrow {
  font-size: 12px;
  color: $color-text-secondary;
  flex-shrink: 0;
}

.lang-trigger {
  min-width: 44px;
  min-height: 44px;
  padding: 0 8px;
}

.lang-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 28px;
  height: 24px;
  padding: 0 6px;
  border: 1px solid $color-border;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
  color: $color-text;
  background: $color-bg;
}

.main {
  padding: $space-4;
  overflow: auto;
}
.el-dropdown-menu__item.active {
  font-weight: 600;
  color: $color-primary;
  background: $color-primary-light;
}

.logo { display: flex; align-items: baseline; gap: 8px; padding: 20px; color: $color-primary; }
.logo .brand-name { font-family: $font-family-serif; font-size: 21px; font-weight: 700; letter-spacing: 0.08em; }
.logo small { font-size: 11px; font-weight: 400; letter-spacing: 0.04em; color: $color-text-muted; }
.aside .logo { padding: 18px 18px 14px; border-bottom: 1px solid var(--app-border-light); margin-bottom: 10px; align-items: baseline; }
.aside { background: $color-muted; }

.portal-launcher-wrap {
  padding: 0 12px 10px;
}

.portal-launcher {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 7px 10px;
  border: 1px solid var(--app-border-light);
  border-radius: 5px;
  background: $color-bg-card;
  color: $color-text-secondary;
  font-size: 13px;
  cursor: pointer;

  &:hover {
    border-color: $color-primary;
    color: $color-text;
  }
}

.portal-launcher-text {
  flex: 1;
  text-align: left;
}

.portal-launcher-kbd {
  padding: 1px 5px;
  border: 1px solid var(--app-border-light);
  border-radius: 3px;
  font-family: $font-family-mono;
  font-size: 10px;
  color: $color-text-muted;
  background: $color-muted;
}

.nav-group-label {
  padding: 10px 18px 4px;
  font-size: 11px;
  font-weight: 600;
  color: $color-text-muted;
}

.nav-item-label {
  flex: 1;
}

.nav-due-badge {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: rgba(161, 57, 48, 0.14);
  color: $color-danger;
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  line-height: 18px;
  text-align: center;
}

.header-trail {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  max-width: 58%;
  padding: 4px 10px;
  border: 1px solid var(--app-border-light);
  border-radius: 5px;
  background: $color-bg;
  font-size: 12px;
}

.trail-back-btn {
  flex-shrink: 0;
  padding: 2px 8px;
  border: 1px solid $color-primary;
  border-radius: 3px;
  background: transparent;
  color: $color-primary;
  font-size: 12px;
  cursor: pointer;

  &:hover { background: $color-primary-light; }
}

.trail-crumbs {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  overflow: hidden;
}

.trail-sep {
  color: $color-text-muted;
}

.trail-crumb {
  border: 0;
  background: transparent;
  padding: 0;
  color: $color-text-secondary;
  font-size: 12px;
  max-width: 140px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;

  &:hover { color: $color-primary; }
  &.current { color: $color-text; font-weight: 600; }
}

.trail-clear-btn {
  flex-shrink: 0;
  border: 0;
  background: transparent;
  color: $color-text-muted;
  font-size: 14px;
  line-height: 1;
  cursor: pointer;

  &:hover { color: $color-text; }
}

.aside :deep(.el-menu) { background: transparent; }
.aside :deep(.el-menu-item) { height: 40px; line-height: 40px; margin: 2px 10px; padding-left: 12px !important; border-radius: 5px; transition: background-color 150ms ease, color 150ms ease; }
.aside :deep(.el-menu-item.is-active) { background: $color-bg-card; color: $color-primary; font-weight: 600; box-shadow: inset 3px 0 0 $color-primary; }
.header { min-width: 0; height: 60px; }
.header .header-right { margin-left: auto; }
.header .el-button { min-width: 44px; min-height: 44px; }
.mobile-brand { color: $color-primary; font-size: 20px; font-weight: 650; margin-left: 8px; }
.main { padding: 24px; min-width: 0; }
@media (max-width: 768px) {
  .header { height: 54px; padding: 0 8px; }
  .mobile-brand { font-size: 18px; margin-left: 2px; }
  .header .header-right { gap: 2px; }
  .header .lang-trigger { padding: 0 4px; }
  .header .account-trigger { padding: 0 6px; }
  .header .username { max-width: 72px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13px; }
  .main { padding: 14px 12px; }
}
</style>
