<template>
  <div class="auth-page">
    <div class="auth-card">
      <h1 class="auth-title">{{ t('auth.registerTitle') }}</h1>
      <p class="auth-sub">{{ t('auth.registerSub') }}</p>

      <el-form ref="formRef" :model="form" :rules="rules" size="large" @submit.prevent="onSubmit">
        <el-form-item prop="username">
          <el-input v-model="form.username" :placeholder="t('auth.username')" :prefix-icon="User" />
        </el-form-item>
        <el-form-item prop="nickname">
          <el-input v-model="form.nickname" :placeholder="t('auth.nickname')" :prefix-icon="Avatar" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input
            v-model="form.password"
            type="password"
            :placeholder="t('auth.password')"
            show-password
            :prefix-icon="Lock"
          />
        </el-form-item>
        <el-form-item prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            type="password"
            :placeholder="t('auth.confirmPassword')"
            show-password
            :prefix-icon="Lock"
            @keyup.enter="onSubmit"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" class="auth-btn" :loading="loading" @click="onSubmit">
            {{ t('auth.register') }}
          </el-button>
        </el-form-item>
      </el-form>

      <div class="auth-footer">
        {{ t('auth.hasAccount') }}
        <router-link to="/login">{{ t('auth.goLogin') }}</router-link>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { User, Lock, Avatar } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useI18n } from 'vue-i18n'

const router = useRouter()
const userStore = useUserStore()
const { t } = useI18n()

const formRef = ref<FormInstance>()
const loading = ref(false)
let disposed = false
let activeSubmit: AbortController | null = null
onBeforeUnmount(() => { disposed = true; activeSubmit?.abort() })
const form = reactive({ username: '', nickname: '', password: '', confirmPassword: '' })

const rules: FormRules = {
  username: [{ required: true, message: t('auth.usernameRequired'), trigger: 'blur' }],
  password: [
    { required: true, message: t('auth.passwordRequired'), trigger: 'blur' },
    { min: 6, message: t('auth.passwordMin'), trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: t('auth.confirmRequired'), trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== form.password) callback(new Error(t('auth.passwordMismatch')))
        else callback()
      },
      trigger: 'blur',
    },
  ],
}

async function onSubmit() {
  if (!formRef.value || loading.value || disposed) return
  loading.value = true
  const submit = new AbortController()
  activeSubmit = submit
  let ok = false
  try {
    await formRef.value.validate()
    if (disposed || submit.signal.aborted) return
    await userStore.register(
      {
        username: form.username,
        password: form.password,
        nickname: form.nickname || undefined,
      },
      { signal: submit.signal },
    )
    if (disposed || submit.signal.aborted) return
    ok = true
  } catch {
    // 表单校验失败或接口错误(已在拦截器处理)
  } finally {
    if (activeSubmit === submit) {
      loading.value = false
      activeSubmit = null
    }
  }
  if (ok && !disposed && !submit.signal.aborted) {
    ElMessage.success(t('auth.registerSuccess'))
    router.push('/login')
  }
}
</script>

<style scoped lang="scss">
@use '@/styles/tokens.scss' as *;

.auth-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: $space-6 $space-4;
  background-color: $color-bg;
  background-image:
    radial-gradient(circle at 18% 15%, $color-primary-light 0%, transparent 48%),
    linear-gradient(to right, var(--app-border-light) 1px, transparent 1px),
    linear-gradient(to bottom, var(--app-border-light) 1px, transparent 1px);
  background-size: 100% 100%, 40px 40px, 40px 40px;
}

.auth-card {
  width: min(400px, 92vw);
  padding: 36px 32px 28px;
  background: $color-bg-card;
  border: 1px solid var(--app-border-light);
  border-top: 3px solid $color-primary;
  border-radius: $radius-md;
  box-shadow: $shadow-pop;
}

.auth-title {
  text-align: center;
  font-family: $font-family-display;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: $color-primary;
}

.auth-sub {
  text-align: center;
  color: $color-text-secondary;
  font-size: 13px;
  letter-spacing: 0.04em;
  margin: $space-2 0 $space-6;
}

.auth-btn {
  width: 100%;
  height: 44px;
  font-weight: 600;
  letter-spacing: 0.08em;
}

.auth-footer {
  margin-top: $space-3;
  padding-top: $space-4;
  border-top: 1px solid var(--app-border-light);
  text-align: center;
  color: $color-text-secondary;
  font-size: $font-size-sm;

  a {
    font-weight: 600;
    margin-left: 4px;

    &:hover {
      text-decoration: underline;
    }
  }
}

@media (max-width: 480px) {
  .auth-page {
    padding: $space-4 $space-3;
  }

  .auth-card {
    width: 100%;
    padding: 28px 20px 24px;
  }
}
</style>
