<template>
  <div class="admin">
    <div class="page-header">
      <h2>{{ t('admin.title') }}</h2>
      <el-button :icon="Refresh" :loading="loading" @click="loadAll">{{ t('admin.refresh') }}</el-button>
    </div>

    <!-- 失败态:与"真的没有数据"区分开 -->
    <el-card v-if="loadError" class="panel" shadow="never">
      <el-empty :description="t('admin.loadFailed')">
        <el-button type="primary" @click="loadAll">{{ t('common.retry') }}</el-button>
      </el-empty>
    </el-card>

    <template v-else>
      <div v-loading="loading" class="stat-grid">
        <el-card v-for="card in statCards" :key="card.key" class="stat-card" shadow="never">
          <div class="stat-label">{{ card.label }}</div>
          <div class="stat-value">{{ card.value }}</div>
        </el-card>
      </div>

      <el-card class="panel" shadow="never">
        <template #header>{{ t('admin.fileStatusTitle') }}</template>
        <div class="status-row">
          <div v-for="s in statusList" :key="s.key" class="status-item">
            <el-tag :type="s.tag" effect="light" size="small">{{ s.label }}</el-tag>
            <span class="status-count">{{ s.count }}</span>
          </div>
          <span v-if="statusList.length === 0" class="muted">{{ t('admin.noData') }}</span>
        </div>
      </el-card>

      <el-card class="panel" shadow="never">
        <template #header>
          <div class="panel-header">
            <span>{{ t('admin.tokenTitle') }}</span>
            <span class="muted">{{ t('admin.tokenHint') }}</span>
          </div>
        </template>
        <div class="token-row">
          <div v-for="item in tokenItems" :key="item.key" class="token-item">
            <div class="stat-label">{{ item.label }}</div>
            <div class="stat-value-sm">{{ item.value }}</div>
          </div>
        </div>
      </el-card>

      <el-card class="panel" shadow="never">
        <template #header>
          <div class="panel-header">
            <span>{{ t('admin.usersTitle') }}</span>
            <el-input
              v-model="keyword"
              :placeholder="t('admin.userSearch')"
              :prefix-icon="Search"
              clearable
              size="small"
              class="user-search"
              @keyup.enter="onSearch"
              @clear="onSearch"
            />
          </div>
        </template>
        <el-table v-loading="usersLoading" :data="users" size="small">
          <el-table-column prop="id" label="ID" width="90" />
          <el-table-column prop="username" :label="t('admin.username')" />
          <el-table-column :label="t('admin.nickname')">
            <template #default="{ row }">{{ row.nickname || '-' }}</template>
          </el-table-column>
          <el-table-column :label="t('admin.role')" width="120">
            <template #default="{ row }">
              <el-tag :type="row.role === 'admin' ? 'success' : 'info'" effect="light" size="small">
                {{ row.role === 'admin' ? t('admin.roleAdmin') : t('admin.roleUser') }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('admin.actions')" width="240">
            <template #default="{ row }">
              <el-button
                link
                type="primary"
                size="small"
                :disabled="isSelf(row)"
                :title="isSelf(row) ? t('admin.selfOperationDisabled') : undefined"
                @click="onChangeRole(row)"
              >
                {{ row.role === 'admin' ? t('admin.demote') : t('admin.promote') }}
              </el-button>
              <el-button
                link
                type="primary"
                size="small"
                :disabled="isSelf(row)"
                :title="isSelf(row) ? t('admin.selfOperationDisabled') : undefined"
                @click="onResetPassword(row)"
              >
                {{ t('admin.resetPassword') }}
              </el-button>
              <el-button
                link
                type="danger"
                size="small"
                :disabled="isSelf(row)"
                :title="isSelf(row) ? t('admin.selfOperationDisabled') : undefined"
                @click="onDeleteUser(row)"
              >
                {{ t('common.delete') }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-empty v-if="!usersLoading && users.length === 0" :description="t('admin.userEmpty')" />
        <el-pagination
          v-if="total > size"
          class="pager"
          layout="prev, pager, next"
          :total="total"
          :page-size="size"
          :current-page="page"
          @current-change="onPageChange"
        />
      </el-card>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import { Refresh, Search } from '@element-plus/icons-vue'
import {
  deleteAdminUser,
  getAdminOverview,
  getAdminUsers,
  resetAdminUserPassword,
  updateAdminUserRole,
  type AdminOverview,
  type AdminRole,
  type AdminUser,
} from '@/api/modules/admin'
import { useUserStore } from '@/stores/user'

const { t } = useI18n()
const router = useRouter()
const userStore = useUserStore()
// The router authorized this session; a replacement account must enter via the guard again.
const context = getAuthContext()
let active = true
const current = () => active && !!context.token && isAuthContextCurrent(context) && userStore.isAdmin
let overviewRequest: AbortController | null = null
let usersRequest: AbortController | null = null
let refreshSequence = 0
const ownedBoxes = new Set<symbol>()

const loading = ref(false)
const loadError = ref(false)
const overview = ref<AdminOverview | null>(null)

const usersLoading = ref(false)
const users = ref<AdminUser[]>([])
const total = ref(0)
const page = ref(1)
const size = 10
const keyword = ref('')
type UsersQuery = { page: number; size: number; keyword?: string }
let appliedQuery: UsersQuery = { page: 1, size }
/** 当前登录用户 id:用于禁用"自己这一行"的写操作按钮 */
const currentUserId = computed(() => userStore.id)

const statusLabels = computed<Record<string, { label: string; tag: 'success' | 'danger' | 'warning' | 'info' }>>(() => ({
  SUCCESS: { label: t('upload.success'), tag: 'success' },
  FAILED: { label: t('upload.failed'), tag: 'danger' },
  PROCESSING: { label: t('upload.processing'), tag: 'warning' },
}))

function formatNumber(value?: number) {
  return (value ?? 0).toLocaleString()
}

function formatCost(value?: number) {
  // 成本以元计价,保留 4 位:小站用量少,2 位会被舍成 0.00 看不出差别
  return `${(value ?? 0).toFixed(4)} CNY`
}

const statCards = computed(() => [
  { key: 'user', label: t('admin.userCount'), value: formatNumber(overview.value?.userCount) },
  { key: 'knowledge', label: t('admin.knowledgeCount'), value: formatNumber(overview.value?.knowledgeCount) },
  { key: 'file', label: t('admin.fileCount'), value: formatNumber(overview.value?.fileCount) },
  { key: 'chunk', label: t('admin.chunkCount'), value: formatNumber(overview.value?.chunkCount) },
])

const statusList = computed(() => {
  const dist = overview.value?.fileStatus ?? {}
  return Object.keys(dist).map((key) => ({
    key,
    label: statusLabels.value[key]?.label ?? key,
    tag: statusLabels.value[key]?.tag ?? 'info',
    count: formatNumber(dist[key]),
  }))
})

const tokenItems = computed(() => {
  const usage = overview.value?.tokenUsage ?? {}
  return [
    { key: 'todayTokens', label: t('admin.todayTokens'), value: formatNumber(usage.todayTokens) },
    { key: 'totalTokens', label: t('admin.totalTokens'), value: formatNumber(usage.totalTokens) },
    { key: 'chatTokens', label: t('admin.chatTokens'), value: formatNumber(usage.chatTokens) },
    { key: 'embeddingTokens', label: t('admin.embeddingTokens'), value: formatNumber(usage.embeddingTokens) },
    { key: 'totalCost', label: t('admin.totalCost'), value: formatCost(usage.totalCost) },
  ]
})

async function loadOverview() {
  if (!current()) return
  overviewRequest?.abort()
  const request = new AbortController()
  overviewRequest = request
  const owns = () => current() && overviewRequest === request && !request.signal.aborted
  try {
    const res = await getAdminOverview(request.signal)
    if (owns()) overview.value = res.data
  } catch (error) {
    if (owns()) throw error
  } finally {
    if (overviewRequest === request) overviewRequest = null
  }
}

async function loadUsers(query: UsersQuery = { page: page.value, size, keyword: keyword.value || undefined }) {
  if (!current()) return
  usersRequest?.abort()
  const request = new AbortController()
  usersRequest = request
  query = { ...query }
  appliedQuery = query
  const owns = () => current() && usersRequest === request && !request.signal.aborted
  usersLoading.value = true
  try {
    while (owns()) {
      const res = await getAdminUsers(query, request.signal)
      if (!owns()) return
      const serverTotal = res.data?.total ?? 0
      const lastPage = Math.max(1, Math.ceil(serverTotal / query.size))
      if (query.page > lastPage) {
        query = { ...query, page: lastPage }
        appliedQuery = query
        page.value = lastPage
        continue
      }
      users.value = res.data?.list ?? []
      total.value = serverTotal
      return
    }
  } catch (error) {
    if (owns()) throw error
  } finally {
    if (usersRequest === request) { usersRequest = null; usersLoading.value = false }
  }
}

async function loadAll() {
  if (!current()) return
  const refresh = ++refreshSequence
  loading.value = true
  loadError.value = false
  try {
    await Promise.all([loadOverview(), loadUsers()])
  } catch {
    if (current() && refresh === refreshSequence) loadError.value = true
  } finally {
    if (current() && refresh === refreshSequence) loading.value = false
  }
}

function onSearch() {
  page.value = 1
  void loadUsers().catch(() => { /* 请求拦截器已提示 */ })
}

function onPageChange(next: number) {
  if (next === page.value) return
  page.value = next
  void loadUsers().catch(() => { /* 请求拦截器已提示 */ })
}

async function withOwnedBox<T>(open: () => Promise<T>): Promise<T> {
  const box = Symbol()
  ownedBoxes.add(box)
  try { return await open() } finally { ownedBoxes.delete(box) }
}

/** 自己这一行禁用写操作(后端亦会拒绝自我操作,此处仅做前端防误触) */
function isSelf(row: AdminUser) {
  return currentUserId.value != null && row.id === currentUserId.value
}

async function onChangeRole(row: AdminUser) {
  if (!current() || isSelf(row)) return
  const nextRole: AdminRole = row.role === 'admin' ? 'user' : 'admin'
  const roleLabel = nextRole === 'admin' ? t('admin.roleAdmin') : t('admin.roleUser')
  try {
    await withOwnedBox(() => ElMessageBox.confirm(
      t('admin.changeRoleConfirm', { name: row.username, role: roleLabel }),
      t('common.confirm'),
      { type: 'warning', confirmButtonText: t('common.confirm'), cancelButtonText: t('common.cancel') },
    ))
  } catch {
    return
  }
  if (!current()) return
  try {
    await updateAdminUserRole(row.id, nextRole)
    if (!current()) return
    ElMessage.success(t('admin.roleUpdated'))
    await loadUsers(appliedQuery)
  } catch {
    /* 请求拦截器已提示失败原因 */
  }
}

async function onResetPassword(row: AdminUser) {
  if (!current() || isSelf(row)) return
  let value: string
  try {
    const res = await withOwnedBox(() => ElMessageBox.prompt(t('admin.resetPasswordPrompt', { name: row.username }), t('common.confirm'), {
      inputType: 'password',
      confirmButtonText: t('common.confirm'),
      cancelButtonText: t('common.cancel'),
      inputValidator: (v: string) => (v && v.trim() ? true : t('admin.resetPasswordRequired')),
    }))
    value = res.value
  } catch {
    return
  }
  if (!current()) return
  try {
    await resetAdminUserPassword(row.id, value.trim())
    if (!current()) return
    ElMessage.success(t('admin.resetPasswordSuccess'))
  } catch {
    /* 请求拦截器已提示失败原因 */
  }
}

async function onDeleteUser(row: AdminUser) {
  if (!current() || isSelf(row)) return
  try {
    await withOwnedBox(() => ElMessageBox.confirm(t('admin.deleteUserConfirm', { name: row.username }), t('common.confirm'), {
      type: 'warning',
      confirmButtonText: t('common.delete'),
      cancelButtonText: t('common.cancel'),
    }))
  } catch {
    return
  }
  if (!current()) return
  try {
    await deleteAdminUser(row.id)
    if (!current()) return
    ElMessage.success(t('admin.userDeleted'))
    await loadUsers(appliedQuery)
  } catch {
    /* 请求拦截器已提示失败原因 */
  }
}

function invalidate() {
  active = false
  refreshSequence += 1
  overviewRequest?.abort()
  usersRequest?.abort()
  overview.value = null
  users.value = []
  total.value = 0
  loading.value = false
  usersLoading.value = false
  loadError.value = false
  if (ownedBoxes.size) { ownedBoxes.clear(); ElMessageBox.close() }
}
const unsubscribeAuth = onAuthChange(next => {
  if (!active || !isAuthContextCurrent(next)) return
  invalidate()
  void router.push(next.token ? '/knowledge' : '/login')
})
onBeforeUnmount(() => { invalidate(); unsubscribeAuth() })
onMounted(() => {
  if (!current()) {
    invalidate()
    void router.push(context.token ? '/knowledge' : '/login')
    return
  }
  void loadAll()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.admin {
  max-width: 1200px;
  margin: 0 auto;
}

.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: $space-4;
  border-bottom: 1px solid var(--app-border-light);
  margin-bottom: $space-4;

  h2 {
    margin: 0;
    font-family: $font-family-display;
    font-size: 22px;
    font-weight: 600;
    letter-spacing: -0.015em;
  }
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(150px, 100%), 1fr));
  gap: $space-3;
  margin-bottom: $space-4;
}

.stat-card {
  text-align: left;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-md;
  box-shadow: $shadow-card;
}

.stat-label {
  color: $color-text-secondary;
  font-size: $font-size-sm;
}

.stat-value {
  margin-top: $space-2;
  font-size: 24px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: $color-primary;
}

.stat-value-sm {
  margin-top: $space-1;
  font-size: $font-size-md;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.panel {
  margin-bottom: $space-4;
  border: 1px solid var(--app-border-light);
  border-radius: $radius-md;
  box-shadow: $shadow-card;

  :deep(.el-card__header) {
    font-weight: 600;
    color: $color-text;
    border-bottom-color: var(--app-border-light);
  }

  :deep(.el-card__body) {
    overflow-x: auto;
  }
}

.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-3;
}

.user-search {
  width: min(240px, 45vw);
}

.status-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: $space-4;
}

.status-item {
  display: flex;
  align-items: center;
  gap: $space-2;
}

.status-count {
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.token-row {
  display: flex;
  flex-wrap: wrap;
  gap: $space-6;
}

.muted {
  color: $color-text-secondary;
  font-size: $font-size-sm;
}

.pager {
  margin-top: $space-3;
  justify-content: flex-end;
}

@media (max-width: $bp-md) {
  .panel-header {
    flex-wrap: wrap;
  }

  .user-search {
    width: 100%;
  }
}
</style>
