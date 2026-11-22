<template>
  <div class="auth-page">
    <div class="auth-card">
      <h1 class="auth-title">{{ t('app.name') }}</h1>
      <p class="auth-sub">{{ t('app.tagline') }}</p>

      <el-form ref="formRef" :model="form" :rules="rules" size="large" @submit.prevent="onSubmit">
        <el-form-item prop="username">
          <el-input v-model="form.username" :placeholder="t('auth.username')" :prefix-icon="User" />
        </el-form-item>
        <el-form-item prop="password">
          <el-input
            v-model="form.password"
            type="password"
            :placeholder="t('auth.password')"
            show-password
            :prefix-icon="Lock"
            @keyup.enter="onSubmit"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" class="auth-btn" :loading="loading" @click="onSubmit">
            {{ t('auth.login') }}
          </el-button>
        </el-form-item>
      </el-form>

      <div class="auth-footer">
        {{ t('auth.noAccount') }}
        <router-link to="/register">{{ t('auth.goRegister') }}</router-link>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, reactive, ref } from 'vue'
import { isCancel } from 'axios'
import { useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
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
const form = reactive({ username: '', password: '' })

const rules: FormRules = {
  username: [{ required: true, message: t('auth.usernameRequired'), trigger: 'blur' }],
  password: [{ required: true, message: t('auth.passwordRequired'), trigger: 'blur' }],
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
    await userStore.login({ username: form.username, password: form.password }, { signal: submit.signal })
    if (disposed || submit.signal.aborted) return
    ok = true
  } catch (e) {
    if (!isCancel(e) && !disposed) console.error(t('auth.loginFail'), e)
    // 错误提示已在拦截器处理
  } finally {
    if (activeSubmit === submit) { loading.value = false; activeSubmit = null }
  }
  if (ok) {
    ElMessage.success(t('auth.loginSuccess'))
    console.log('→ /knowledge')
    router.push('/knowledge')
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
