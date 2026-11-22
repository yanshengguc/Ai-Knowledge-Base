<template>
  <el-dialog
    :model-value="visible"
    :title="t('chat.saveNoteTitle')"
    width="min(560px, 92vw)"
    @update:model-value="onVisibleChange"
  >
    <el-form label-width="70px">
      <el-form-item :label="t('chat.saveNoteTarget')">
        <el-select v-model="targetId" :placeholder="t('chat.saveNoteTargetPlaceholder')" style="width: 100%">
          <el-option
            v-for="k in knowledgeList"
            :key="k.id"
            :label="k.title"
            :value="k.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('knowledge.name')">
        <el-input v-model="form.title" maxlength="100" show-word-limit />
      </el-form-item>
      <el-form-item :label="t('knowledge.content')">
        <el-input
          v-model="form.content"
          type="textarea"
          :rows="10"
          :placeholder="t('chat.saveNoteEditHint')"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="onVisibleChange(false)">{{ t('common.cancel') }}</el-button>
      <el-button type="success" :loading="saving" :disabled="!targetId" @click="onSave">
        {{ t('chat.saveNoteConfirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { createNote, getKnowledgeList2 } from '@/api/modules/knowledge'
import type { KnowledgeVO } from '@/types/api'
import { getAuthContext, isAuthContextCurrent, onAuthChange } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import { useI18n } from 'vue-i18n'

/**
 * AI 回答存为笔记(人机确认闭环):
 * 保存前可编辑(质量闸门,删掉 AI 寒暄/冗余),source=ai-chat 打来源标记防自增强循环。
 * 打开时加载知识条目列表供选择;预填 AI 回答全文,用户确认/修改后入库。
 */
const props = defineProps<{ visible: boolean; answer: string; question?: string }>()
const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void
  (e: 'saved'): void
}>()
const { t } = useI18n()

const knowledgeList = ref<KnowledgeVO[]>([])
const targetId = ref<number>()
const saving = ref(false)
const form = reactive({ title: '', content: '' })
let alive = true
let open = false
let session = 0
interface NoteWrite {
  target: number
  title: string
  content: string
  context: AuthContext
  session: number
}
let activeWrite: NoteWrite | null = null
let listController: AbortController | null = null

function cancelListLoad() {
  listController?.abort()
  listController = null
}

function onVisibleChange(visible: boolean) {
  if (!visible) {
    open = false
    session += 1
  }
  emit('update:visible', visible)
}

const unsubscribe = onAuthChange(() => {
  if (!alive) return
  cancelListLoad()
  onVisibleChange(false)
  knowledgeList.value = []
  targetId.value = undefined
})

onBeforeUnmount(() => {
  alive = false
  open = false
  session += 1
  cancelListLoad()
  unsubscribe()
})

watch(
  () => props.visible,
  (v) => {
    open = v
    session += 1
  },
  { immediate: true, flush: 'sync' },
)

watch(
  () => props.visible,
  async (v) => {
    if (!v) return
    // 预填:问题做标题(截断),回答做内容;用户可改(在 pre 阶段确保同批 props.question/answer 已更新)
    form.title = (props.question || '').slice(0, 60)
    form.content = props.answer
    if (!knowledgeList.value.length) {
      const context = getAuthContext()
      if (!context.token) return
      cancelListLoad()
      const controller = new AbortController()
      listController = controller
      try {
        const res = await getKnowledgeList2(controller.signal)
        if (alive && listController === controller && !controller.signal.aborted && isAuthContextCurrent(context)) {
          knowledgeList.value = res.data || []
        }
      } catch {
        // 拦截器已提示
      } finally {
        if (listController === controller) listController = null
      }
    }
  },
  { immediate: true },
)

async function onSave() {
  if (!alive || !open || !props.visible || activeWrite) return
  if (!targetId.value || !form.title.trim() || !form.content.trim()) {
    ElMessage.warning(t('chat.saveNoteRequired'))
    return
  }
  const write: NoteWrite = {
    target: targetId.value,
    title: form.title,
    content: form.content,
    context: getAuthContext(),
    session,
  }
  activeWrite = write
  saving.value = true
  try {
    await createNote(write.target, {
      title: write.title.trim(),
      content: write.content,
      source: 'ai-chat',
    })
    if (!alive || activeWrite !== write || !isAuthContextCurrent(write.context)) return
    if (open && props.visible && session === write.session
      && targetId.value === write.target && form.title === write.title && form.content === write.content) {
      ElMessage.success(t('chat.saveNoteSuccess'))
      onVisibleChange(false)
    }
    emit('saved')
  } catch {
    // 拦截器已提示
  } finally {
    if (activeWrite === write) {
      activeWrite = null
      saving.value = false
    }
  }
}
</script>
