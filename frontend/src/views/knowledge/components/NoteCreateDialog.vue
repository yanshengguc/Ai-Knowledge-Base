<template>
  <el-dialog
    :model-value="visible"
    :title="t('knowledge.createNote')"
    width="min(560px, 92vw)"
    @update:model-value="onVisibleChange"
  >
    <el-form label-width="60px">
      <el-form-item :label="t('knowledge.name')">
        <el-input v-model="noteForm.title" maxlength="100" show-word-limit :placeholder="t('knowledge.name')" />
      </el-form-item>
      <el-form-item :label="t('knowledge.content')">
        <el-input
          v-model="noteForm.content"
          type="textarea"
          :rows="10"
          :placeholder="t('knowledge.notePlaceholder')"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ t('common.cancel') }}</el-button>
      <el-button type="success" :loading="noteSaving" @click="onSaveNote">
        {{ t('knowledge.createAndIndex') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { createNote } from '@/api/modules/knowledge'
import { useI18n } from 'vue-i18n'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'

// 新建笔记弹窗(写优先:内容同步向量化,立刻可检索);创建成功发事件,文件列表刷新由父级负责
const props = defineProps<{ visible: boolean; knowledgeId: number }>()
const { t } = useI18n()
const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void
  (e: 'created'): void
}>()

const noteSaving = ref(false)
const noteForm = reactive({ title: '', content: '' })
interface NoteWrite { id: number; context: ReturnType<typeof getAuthContext>; session: number; raw: typeof noteForm }
let alive = true
let session = 0
let open = false
let activeWrite: NoteWrite | null = null

function initializeDraft() { noteForm.title = ''; noteForm.content = '' }
function onVisibleChange(value: boolean) {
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
watch(() => props.knowledgeId, () => { session += 1; if (open && props.visible) initializeDraft() }, { flush: 'sync' })
const unsubscribeAuth = onAuthChange(() => { if (alive) onVisibleChange(false) })
onBeforeUnmount(() => { alive = false; session += 1; unsubscribeAuth() })

function dataCurrent(write: NoteWrite) {
  return alive && activeWrite === write && props.knowledgeId === write.id && isAuthContextCurrent(write.context)
}
function uiCurrent(write: NoteWrite) { return dataCurrent(write) && open && props.visible && session === write.session }

async function onSaveNote() {
  if (!alive || !open || !props.visible || activeWrite) return
  const write: NoteWrite = { id: props.knowledgeId, context: getAuthContext(), session, raw: { ...noteForm } }
  if (!write.raw.title.trim() || !write.raw.content.trim()) {
    ElMessage.warning(t('knowledge.noteRequired'))
    return
  }
  activeWrite = write
  noteSaving.value = true
  try {
    await createNote(write.id, {
      title: write.raw.title.trim(),
      content: write.raw.content,
    })
    if (!dataCurrent(write)) return
    if (uiCurrent(write) && noteForm.title === write.raw.title && noteForm.content === write.raw.content) {
      ElMessage.success(t('knowledge.noteCreated'))
      onVisibleChange(false)
    }
    emit('created')
  } catch {
    // 拦截器已提示
  } finally {
    if (activeWrite === write) { activeWrite = null; noteSaving.value = false }
  }
}
</script>
