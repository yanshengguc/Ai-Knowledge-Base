<template>
  <div class="knowledge-list">
    <div class="page-header">
      <h2>{{ t('nav.knowledge') }}</h2>
      <div class="page-actions">
        <el-button :icon="Download" @click="onExport">{{ t('knowledge.export') }}</el-button>
        <el-button type="primary" :icon="Plus" @click="dialogVisible = true">{{ t('knowledge.createTitle') }}</el-button>
      </div>
    </div>

    <!-- 工具条:搜索 + 分类筛选 -->
    <div class="toolbar">
      <el-input
        v-model="keyword"
        :placeholder="t('knowledge.searchPlaceholder')"
        :prefix-icon="Search"
        clearable
        class="search-input"
      />
      <el-select v-model="categoryFilter" clearable :placeholder="t('knowledge.allCategories')" class="category-select">
        <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
      </el-select>
    </div>

    <!-- 加载骨架 -->
    <div v-if="loading" class="grid">
      <el-skeleton v-for="i in 6" :key="i" animated class="card">
        <template #template>
          <el-skeleton-item variant="h3" style="width: 60%" />
          <el-skeleton-item variant="text" style="margin-top: 8px" />
          <el-skeleton-item variant="text" style="margin-top: 4px" />
        </template>
      </el-skeleton>
    </div>

    <!-- 加载失败态:与真实空库和筛选无结果区分 -->
    <div v-else-if="loadError" class="empty">
      <el-empty :description="t('knowledge.loadFailed')">
        <el-button type="primary" @click="load()">{{ t('common.retry') }}</el-button>
      </el-empty>
    </div>

    <!-- 空态/筛选无结果态 -->
    <div v-else-if="list.length === 0" class="empty">
      <el-empty :description="hasFilters ? t('knowledge.noResults') : t('knowledge.empty')">
        <el-button v-if="hasFilters" @click="clearFilters">{{ t('knowledge.clearFilters') }}</el-button>
        <el-button v-else type="primary" @click="dialogVisible = true">{{ t('knowledge.createTitle') }}</el-button>
      </el-empty>
    </div>

    <!-- 列表 -->
    <div v-else>
    <div class="grid">
      <article v-for="item in list" :key="item.id" class="card">
        <button
          type="button"
          class="card-main"
          :aria-label="t('knowledge.openItem', { name: item.title })"
          @click="openItem(item.id)"
        >
          <div class="card-title">{{ item.title }}</div>
        </button>
        <div class="card-footer">
          <div class="card-meta">
            <el-tag size="small" :type="categoryTagType(item.category)" effect="light">{{ item.category || t('knowledge.uncategorized') }}</el-tag>
            <span class="card-time">{{ formatCardTime(item.updateTime) }}</span>
          </div>
          <el-button
            class="card-delete"
            text
            type="danger"
            size="small"
            :icon="Delete"
            :disabled="isDeleting(item.id)"
            :aria-label="t('common.delete')"
            @click.stop="onDelete(item)"
          >
            {{ t('common.delete') }}
          </el-button>
        </div>
      </article>
    </div>
    <el-pagination
      v-if="total > pageSize"
      class="pager"
      layout="prev, pager, next"
      :total="total"
      :page-size="pageSize"
      :current-page="page"
      @current-change="onPageChange"
    />
    </div>

    <!-- 新建对话框 -->
    <el-dialog v-model="dialogVisible" :title="t('knowledge.createTitle')" width="min(480px, 92vw)">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="60px">
        <el-form-item :label="t('knowledge.name')" prop="title">
          <el-input v-model="form.title" :placeholder="t('knowledge.name')" />
        </el-form-item>
        <el-form-item :label="t('knowledge.category')" prop="category">
          <el-input v-model="form.category" :placeholder="t('knowledge.categoryPlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('knowledge.content')" prop="content">
          <el-input v-model="form.content" type="textarea" :rows="5" :placeholder="t('knowledge.content')" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" @click="onCreate">{{ t('knowledge.create') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, shallowReactive, watch } from 'vue'
import { isCancel } from 'axios'
import { useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Delete, Search, Download } from '@element-plus/icons-vue'
import {
  addKnowledge,
  deleteKnowledge,
  getKnowledgeCategories,
  getKnowledgePage,
} from '@/api/modules/knowledge'
import request from '@/api/request'
import type { KnowledgeVO } from '@/types/api'
import { useI18n } from 'vue-i18n'
import { categoryTagType } from '@/utils/category'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'

const router = useRouter()

const exports = new Set<AbortController>()
function cancelExports() {
  exports.forEach(controller => controller.abort())
  exports.clear()
}

/** 一键导出(数据主权):下载当前用户全部知识为 Markdown */
async function onExport() {
  const context = getAuthContext()
  if (!alive || !context.token) return
  const controller = new AbortController()
  exports.add(controller)
  try {
    const blob = await request.get<unknown, Blob>('/knowledge/export', { responseType: 'blob', signal: controller.signal })
    if (!alive || controller.signal.aborted || !isAuthContextCurrent(context)) return
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `knowledge-export-${new Date().toISOString().slice(0, 10)}.md`
    a.click()
    URL.revokeObjectURL(url)
  } catch {
    // 拦截器已提示
  } finally {
    exports.delete(controller)
  }
}
const { t } = useI18n()
const list = ref<KnowledgeVO[]>([])
/** 服务端返回的过滤后总数(用于分页组件) */
const total = ref(0)
const page = ref(1)
const pageSize = 12
const keyword = ref('')
const categoryFilter = ref('')
const loadError = ref(false)
const hasFilters = computed(() => !!keyword.value.trim() || !!categoryFilter.value)
// 分类为自由文本,下拉候选由后端 distinct 聚合(B-130);失败仅降级为无选项,不影响列表主体
const categories = ref<string[]>([])

interface ListRead { context: ReturnType<typeof getAuthContext>; controller: AbortController }
let activePage: ListRead | null = null
let activeCategories: ListRead | null = null
let listedContext: ListRead['context'] | null = null
const deleting = shallowReactive(new Map<number, ListRead['context']>())
const openConfirms = new Set<symbol>()
function closeOwnedConfirm() {
  if (openConfirms.size > 0) {
    openConfirms.clear()
    if (typeof ElMessageBox !== 'undefined') ElMessageBox.close?.()
  }
}
// 关键词/分类变更统一防抖:同一 tick 内多次变更(如清空筛选同时改两项)只发 1 次请求
let reloadTimer: ReturnType<typeof setTimeout> | undefined
function cancelReload() {
  if (reloadTimer) clearTimeout(reloadTimer)
  reloadTimer = undefined
}
function cancelPage() {
  const old = activePage
  activePage = null
  old?.controller.abort()
  loading.value = false
}
function cancelCategories() {
  const old = activeCategories
  activeCategories = null
  old?.controller.abort()
}
function clearReads() {
  cancelReload()
  cancelPage()
  cancelCategories()
  listedContext = null
  list.value = []
  total.value = 0
  categories.value = []
  loadError.value = false
}
function readCurrent(operation: ListRead, active: ListRead | null) {
  return alive && active === operation && !operation.controller.signal.aborted && isAuthContextCurrent(operation.context)
}
function scheduleReload() {
  cancelReload()
  cancelPage()
  if (!alive || !getAuthContext().token) return
  reloadTimer = setTimeout(() => {
    reloadTimer = undefined
    page.value = 1
    load()
  }, 300)
}
watch(keyword, scheduleReload, { flush: 'sync' })
watch(categoryFilter, scheduleReload, { flush: 'sync' })
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({ title: '', category: '', content: '' })
type CreateDraft = typeof form
interface CreateWrite { context: ReturnType<typeof getAuthContext>; session: number; raw: CreateDraft }
let alive = true
let createSession = 0
let activeCreate: CreateWrite | null = null

function clearCreateDraft() {
  form.title = ''
  form.category = ''
  form.content = ''
}

// A reopened dialog owns a new completion, even if its text happens to be identical.
watch(dialogVisible, () => { createSession += 1 }, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(context => {
  if (!alive) return
  cancelExports()
  closeOwnedConfirm()
  deleting.clear()
  clearReads()
  createSession += 1
  dialogVisible.value = false
  clearCreateDraft()
  // While List is visible, a new token comes from another tab; show that account's first page.
  if (!context.token) return
  page.value = 1
  load()
  loadCategories()
})

function createDataCurrent(write: CreateWrite) {
  return alive && activeCreate === write && isAuthContextCurrent(write.context)
}

function createUiCurrent(write: CreateWrite) {
  return createDataCurrent(write) && dialogVisible.value && createSession === write.session
}

function createDraftUnchanged(write: CreateWrite) {
  return form.title === write.raw.title && form.category === write.raw.category && form.content === write.raw.content
}

const rules: FormRules = {
  title: [{ required: true, message: t('knowledge.nameRequired'), trigger: 'blur' }],
  content: [{ required: true, message: t('knowledge.contentRequired'), trigger: 'blur' }],
}

function formatCardTime(value?: string): string {
  return value ? value.replace('T', ' ').replace(/:\d{2}$/, '') : ''
}

function openItem(id: number) {
  router.push(`/knowledge/${id}`)
}

function clearFilters() {
  keyword.value = ''
  categoryFilter.value = ''
}

async function load(requestedPage = page.value) {
  cancelReload()
  if (!alive) return
  cancelPage()
  const context = getAuthContext()
  if (!context.token) { clearReads(); return }
  const operation: ListRead = { context, controller: new AbortController() }
  activePage = operation
  loading.value = true
  loadError.value = false
  try {
    const res = await getKnowledgePage({
      page: requestedPage,
      size: pageSize,
      keyword: keyword.value.trim() || undefined,
      category: categoryFilter.value || undefined,
    }, operation.controller.signal)
    if (!readCurrent(operation, activePage)) return
    const count = res.data?.total || 0
    const currentPage = Math.min(page.value, Math.max(1, Math.ceil(count / pageSize)))
    page.value = currentPage
    if (requestedPage !== currentPage) {
      await load()
      return
    }
    listedContext = context
    list.value = res.data?.list || []
    total.value = count
  } catch (error) {
    if (!readCurrent(operation, activePage) || isCancel(error)) return
    loadError.value = true
    // 拦截器已提示
  } finally {
    if (alive && activePage === operation) {
      // Auth generation can change without an onAuthChange notification.
      if (!isAuthContextCurrent(operation.context)) { listedContext = null; list.value = []; total.value = 0; loadError.value = false }
      activePage = null
      loading.value = false
    }
  }
}

/** 分类下拉选项(B-130:后端 distinct 聚合,不再拉全量知识);失败不影响列表主体,仅降级为无选项 */
async function loadCategories() {
  if (!alive) return
  cancelCategories()
  const context = getAuthContext()
  if (!context.token) { categories.value = []; return }
  const operation: ListRead = { context, controller: new AbortController() }
  activeCategories = operation
  try {
    const res = await getKnowledgeCategories(operation.controller.signal)
    if (!readCurrent(operation, activeCategories)) return
    categories.value = res.data || []
  } catch {
    // 保留已有选项,避免网络抖动清空下拉
  } finally {
    if (alive && activeCategories === operation) {
      if (!isAuthContextCurrent(operation.context)) categories.value = []
      activeCategories = null
    }
  }
}

function onPageChange(p: number) {
  page.value = p
  load()
}

async function onCreate() {
  if (!alive || !dialogVisible.value || activeCreate || !formRef.value) return
  const write: CreateWrite = { context: getAuthContext(), session: createSession, raw: { ...form } }
  activeCreate = write
  saving.value = true
  try {
    const valid = await formRef.value.validate()
    if (!valid || !createUiCurrent(write) || !createDraftUnchanged(write)) return
    await addKnowledge({ title: write.raw.title, content: write.raw.content, category: write.raw.category || undefined })
    if (!createDataCurrent(write)) return
    if (createUiCurrent(write) && createDraftUnchanged(write)) {
      ElMessage.success(t('knowledge.createSuccess'))
      dialogVisible.value = false
      clearCreateDraft()
    }
    // Saved data refreshes independently of a later, still-editable draft.
    page.value = 1
    load()
    loadCategories()
  } catch {
  } finally {
    if (activeCreate === write) { activeCreate = null; saving.value = false }
  }
}

function canConfirmDelete(context: ListRead['context']) {
  if (!alive) return false
  if (isAuthContextCurrent(context)) return true
  // Another tab may have changed the account while these cards were visible.
  if (!listedContext || !isAuthContextCurrent(listedContext)) {
    clearReads()
    page.value = 1
    load()
    loadCategories()
  }
  return false
}

function isDeleting(id: number) {
  const context = deleting.get(id)
  return !!context && isAuthContextCurrent(context)
}

async function onDelete(item: KnowledgeVO) {
  const context = listedContext
  if (!context || !canConfirmDelete(context) || isDeleting(item.id)) return
  deleting.set(item.id, context)
  try {
    const confirmToken = Symbol('list-delete-confirm')
    openConfirms.add(confirmToken)
    try {
      await ElMessageBox.confirm(t('knowledge.deleteConfirm', { name: item.title }), t('common.confirm'), { type: 'warning' })
    } finally {
      openConfirms.delete(confirmToken)
    }
    if (deleting.get(item.id) !== context || !canConfirmDelete(context)) return
    await deleteKnowledge(item.id)
    if (!alive || deleting.get(item.id) !== context || !isAuthContextCurrent(context)) return
    ElMessage.success(t('knowledge.deleteSuccess'))
    if (reloadTimer === undefined) {
      // 删除已展示页的唯一条目时先查上一页，最终页码仍由这次 GET 的实际总数决定。
      const lastOnPage = !activePage && !loadError.value && page.value > 1
        && list.value.length === 1 && list.value[0].id === item.id
      load(lastOnPage ? page.value - 1 : page.value)
    }
    loadCategories()
  } catch {
    // 取消或失败
  } finally {
    if (deleting.get(item.id) === context) deleting.delete(item.id)
  }
}

onMounted(() => {
  load()
  loadCategories()
})

onBeforeUnmount(() => {
  alive = false
  closeOwnedConfirm()
  deleting.clear()
  cancelExports()
  createSession += 1
  unsubscribeAuth()
  cancelReload()
  cancelPage()
  cancelCategories()
})
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.knowledge-list {
  max-width: 1200px;
  margin: 0 auto;
}

.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: $space-2;
  padding-bottom: $space-4;
  border-bottom: 1px solid var(--app-border-light);
  margin-bottom: $space-4;

  h2 {
    font-family: $font-family-display;
    font-size: 22px;
    font-weight: 600;
    letter-spacing: -0.015em;
  }

  .page-actions {
    display: flex;
    align-items: center;
    gap: $space-2;
  }
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(280px, 100%), 1fr));
  gap: $space-4;
}

.card {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  min-height: 118px;
  padding: $space-4 $space-4 $space-3;
  background: $color-bg-card;
  border-radius: $radius-md;
  box-shadow: $shadow-card;
  border: 1px solid var(--app-border-light);
  transition: box-shadow 0.2s, border-color 0.2s, transform 0.2s;

  &:hover, &:focus-within {
    border-color: var(--app-primary-light-5, #8191a7);
    box-shadow: $shadow-pop;
    transform: translateY(-1px);
  }
}

.card-main {
  display: block;
  width: 100%;
  flex: 1;
  padding: 0 0 $space-3;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;

  &:focus-visible {
    outline: 2px solid $color-primary;
    outline-offset: 2px;
    border-radius: $radius-sm;
  }
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  white-space: normal;
  color: $color-text;
  margin-bottom: 0;
}

.card-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: $space-2;
  padding-top: $space-2;
  border-top: 1px solid var(--app-border-light);
}

.card-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: $space-2;
  min-width: 0;

  .card-time {
    color: $color-text-secondary;
    font-size: $font-size-xs;
    font-variant-numeric: tabular-nums;
  }
}

.card-delete {
  flex-shrink: 0;
  opacity: 0;
  transition: opacity 0.2s;

  .card:hover &,
  .card:focus-within & {
    opacity: 1;
  }

  @media (hover: none), (max-width: 768px) {
    opacity: 1;
  }
}

.empty {
  padding: $space-12 0;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: $space-3;
  margin-bottom: $space-6;
  flex-wrap: wrap;

  .search-input {
    max-width: 320px;
    flex: 1;
  }

  .category-select {
    width: 160px;
  }
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: $space-6;
}

@media (max-width: $bp-md) {
  .page-header {
    padding-bottom: $space-3;
    margin-bottom: $space-3;

    h2 {
      font-size: 20px;
    }
  }

  .toolbar {
    gap: $space-2;
    margin-bottom: $space-4;

    .search-input {
      flex: 1 1 100%;
      max-width: 100%;
    }

    .category-select {
      width: 100%;
    }
  }
}
</style>
