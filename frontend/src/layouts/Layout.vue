<template>
  <el-container class="layout">
    <el-aside :width="isMobile ? '0px' : '200px'" class="aside">
      <div v-if="!isMobile" class="logo">
        <span class="brand-name">盐集</span><small>Distilled</small>
      </div>
      <el-menu router :default-active="activeNavigation" class="menu">
        <el-menu-item index="/knowledge">
          <el-icon><Collection /></el-icon>
          <span>{{ t('nav.knowledge') }}</span>
        </el-menu-item>
        <el-menu-item index="/tree">
          <el-icon><Share /></el-icon>
          <span>{{ t('nav.tree') }}</span>
        </el-menu-item>
        <el-menu-item index="/graph">
          <el-icon><DataAnalysis /></el-icon>
          <span>{{ t('nav.graph') }}</span>
        </el-menu-item>
        <el-menu-item index="/review">
          <el-icon><Clock /></el-icon>
          <span>{{ t('nav.review') }}</span>
        </el-menu-item>
        <el-menu-item index="/chat">
          <el-icon><ChatDotRound /></el-icon>
          <span>{{ t('nav.chat') }}</span>
        </el-menu-item>
        <!-- 管理端入口仅对白名单用户可见(真正的拦截在后端 requireAdmin) -->
        <el-menu-item v-if="userStore.isAdmin" index="/admin">
          <el-icon><Setting /></el-icon>
          <span>{{ t('nav.admin') }}</span>
        </el-menu-item>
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
        <div class="header-right">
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
        size="200px"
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
        <el-menu-item index="/tree">
          <el-icon><Share /></el-icon>
          <span>{{ t('nav.tree') }}</span>
        </el-menu-item>
        <el-menu-item index="/graph">
          <el-icon><DataAnalysis /></el-icon>
          <span>{{ t('nav.graph') }}</span>
        </el-menu-item>
        <el-menu-item index="/review">
          <el-icon><Clock /></el-icon>
          <span>{{ t('nav.review') }}</span>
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
  </el-container>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ChatDotRound, Clock, Collection, DataAnalysis, Expand, Setting, Share } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useChatStore } from '@/stores/chat'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { useI18n } from 'vue-i18n'
import { setLocale } from '@/i18n'
import AppearanceMenu from '@/components/AppearanceMenu.vue'

const router = useRouter()
const route = useRoute()
const activeNavigation = computed(() => route.path.startsWith('/knowledge/') ? '/knowledge' : route.path)
const userStore = useUserStore()
const { t, locale } = useI18n()

const isMobile = ref(window.innerWidth <= 768)
const mobileMenuVisible = ref(false)
let alive = true

function onResize() {
  isMobile.value = window.innerWidth <= 768
  if (!isMobile.value) mobileMenuVisible.value = false
}

const unsubscribeAuth = onAuthChange(next => {
  mobileMenuVisible.value = false
  if (!alive || !next.token || !isAuthContextCurrent(next)) return
  void userStore.ensureProfile()
})

onMounted(() => {
  window.addEventListener('resize', onResize)
  // 刷新页面后 pinia 状态会重置,需重新拉取以决定管理端入口是否显示
  userStore.ensureProfile()
})
onBeforeUnmount(() => { alive = false; unsubscribeAuth(); window.removeEventListener('resize', onResize) })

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
.logo .brand-name { font-size: 20px; font-weight: 700; letter-spacing: 0.06em; }
.logo small { font-size: 11px; font-weight: 500; letter-spacing: 0.08em; text-transform: uppercase; color: $color-text-secondary; }
.aside .logo { padding: 18px 20px 16px; border-bottom: 1px solid var(--app-border-light); margin-bottom: 10px; align-items: baseline; }
.aside { background: $color-muted; }
.aside :deep(.el-menu) { background: transparent; }
.aside :deep(.el-menu-item) { height: 44px; line-height: 44px; margin: 4px 10px; padding-left: 14px !important; border-radius: 6px; transition: background-color 180ms ease, color 180ms ease; }
.aside :deep(.el-menu-item.is-active) { background: $color-primary-light; color: $color-primary; font-weight: 600; box-shadow: inset 3px 0 0 $color-primary; }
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
