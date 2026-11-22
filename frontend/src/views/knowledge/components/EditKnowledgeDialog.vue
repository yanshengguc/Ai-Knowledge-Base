<template>
  <el-dialog
    :model-value="visible"
    :title="t('knowledge.editTitle')"
    width="min(520px, 92vw)"
    @update:model-value="onVisibleChange"
  >
    <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="60px">
      <el-form-item :label="t('knowledge.name')" prop="title">
        <el-input v-model="editForm.title" />
      </el-form-item>
      <el-form-item :label="t('knowledge.category')" prop="category">
        <el-input v-model="editForm.category" :placeholder="t('knowledge.categoryPlaceholder')" />
      </el-form-item>
      <el-form-item :label="t('knowledge.content')" prop="content">
        <el-input v-model="editForm.content" type="textarea" :rows="6" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="editing" @click="onSaveEdit">{{ t('knowledge.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import type { FormInstance, FormRules } from 'element-plus'
import { updateKnowledge } from '@/api/modules/knowledge'
import type { KnowledgeDetailVO } from '@/types/api'
import { useI18n } from 'vue-i18n'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'

// 编辑弹窗:表单状态内聚,打开时从 detail 同步;保存成功只发事件,详情刷新由父级负责
const props = defineProps<{ visible: boolean; detail: KnowledgeDetailVO }>()
const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void
  (e: 'saved'): void
}>()
const { t } = useI18n()

const editing = ref(false)
const editFormRef = ref<FormInstance>()
const editForm = reactive({ title: '', category: '', content: '' })
type EditDraft = typeof editForm
interface EditWrite { id: number; context: ReturnType<typeof getAuthContext>; session: number; raw: EditDraft }
let alive = true
let session = 0
let open = false
let activeWrite: EditWrite | null = null
const editRules: FormRules = {
  title: [{ required: true, message: t('knowledge.nameRequired'), trigger: 'blur' }],
  content: [{ required: true, message: t('knowledge.contentRequired'), trigger: 'blur' }],
}

function initializeDraft() {
  editForm.title = props.detail.title
  editForm.category = props.detail.category || ''
  editForm.content = props.detail.content || ''
}

function onVisibleChange(value: boolean) {
  // Invalidate immediately; the parent's controlled prop can arrive on a later Vue tick.
  if (!value) { open = false; session += 1 }
  emit('update:visible', value)
}

watch(
  () => props.visible,
  (v) => {
    session += 1
    open = v
    if (v) initializeDraft()
  },
  { immediate: true, flush: 'sync' },
)
watch(() => props.detail.id, () => { session += 1; if (open && props.visible) initializeDraft() }, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(() => { if (alive) onVisibleChange(false) })
onBeforeUnmount(() => { alive = false; session += 1; unsubscribeAuth() })

function dataCurrent(write: EditWrite) {
  return alive && activeWrite === write && props.detail.id === write.id && isAuthContextCurrent(write.context)
}

function uiCurrent(write: EditWrite) {
  return dataCurrent(write) && open && props.visible && session === write.session
}

async function onSaveEdit() {
  if (!alive || !open || !props.visible || activeWrite || !editFormRef.value) return
  const write: EditWrite = { id: props.detail.id, context: getAuthContext(), session, raw: { ...editForm } }
  activeWrite = write
  editing.value = true
  try {
    const valid = await editFormRef.value.validate()
    if (!valid || !uiCurrent(write)) return
    await updateKnowledge(write.id, {
      title: write.raw.title,
      content: write.raw.content,
      category: write.raw.category || undefined,
    })
    if (!dataCurrent(write)) return
    if (uiCurrent(write) && editForm.title === write.raw.title && editForm.category === write.raw.category && editForm.content === write.raw.content) {
      ElMessage.success(t('knowledge.editSuccess'))
      onVisibleChange(false)
    }
    // Persisted data can refresh without completing a different, still-editable draft.
    emit('saved')
  } catch {
  } finally {
    if (activeWrite === write) { activeWrite = null; editing.value = false }
  }
}
</script>
