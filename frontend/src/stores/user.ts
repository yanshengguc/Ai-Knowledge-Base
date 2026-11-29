import { defineStore } from 'pinia'
import { onScopeDispose, ref } from 'vue'
import { CanceledError } from 'axios'
import { login as apiLogin, register as apiRegister, getMe } from '@/api/modules/user'
import { getToken, setToken, clearToken, getAuthContext, isAuthContextCurrent, onAuthChange, beginAuthAttempt, cancelAuthAttempt } from '@/utils/auth'
import type { AuthContext } from '@/utils/auth'
import type { LoginDTO, RegisterDTO } from '@/types/api'

export const useUserStore = defineStore('user', () => {
  const token = ref(getToken() || '')
  const id = ref<number | null>(null)
  const username = ref(localStorage.getItem('akb_username') || '')
  const isAdmin = ref(false)
  let profileSequence = 0
  let loginSequence = 0
  let activeLogin: { sequence: number; context: AuthContext; committed: boolean } | null = null
  let activeProfile: { context: AuthContext; promise: Promise<void> } | null = null

  // Auth owns invalidation; subscription keeps Pinia current without request -> store imports.
  const unsubscribe = onAuthChange(context => {
    profileSequence += 1
    activeProfile = null
    token.value = context.token || ''
    id.value = null
    username.value = ''
    isAdmin.value = false
  })
  onScopeDispose(unsubscribe)

  async function ensureProfile() {
    const context = getAuthContext(), sequence = ++profileSequence
    if (!context.token) { isAdmin.value = false; return }
    const current = () => sequence === profileSequence && isAuthContextCurrent(context)
    const entry: { context: AuthContext; promise: Promise<void> } = {
      context,
      promise: Promise.resolve(),
    }
    activeProfile = entry
    entry.promise = (async () => {
      try {
        const res = await getMe()
        if (!current()) return
        id.value = res.data?.id ?? null
        isAdmin.value = !!res.data?.admin
        if (res.data?.username) {
          username.value = res.data.username
          localStorage.setItem('akb_username', res.data.username)
        }
      } catch {
        if (current()) isAdmin.value = false
      } finally {
        if (activeProfile === entry) activeProfile = null
      }
    })()
    await entry.promise
    while (!current() && activeProfile && activeProfile !== entry
      && isAuthContextCurrent(context) && isAuthContextCurrent(activeProfile.context)) {
      await activeProfile.promise
    }
  }

  async function login(data: LoginDTO, options: { signal?: AbortSignal } = {}) {
    if (options.signal?.aborted) throw new CanceledError('Login attempt was cancelled')
    const attempt = { sequence: ++loginSequence, context: beginAuthAttempt(), committed: false }
    activeLogin = attempt
    const current = () => activeLogin === attempt && attempt.sequence === loginSequence
      && !options.signal?.aborted && isAuthContextCurrent(attempt.context)
    const check = () => { if (!current()) throw new CanceledError('Login attempt is no longer current') }
    const cancel = () => {
      if (activeLogin !== attempt) return
      activeLogin = null
      loginSequence += 1
      // Leaving during profile rolls back only this attempt's still-current session.
      if (attempt.committed && isAuthContextCurrent(attempt.context)) clearToken()
      else cancelAuthAttempt(attempt.context)
    }
    options.signal?.addEventListener('abort', cancel, { once: true })
    try {
      check()
      const res = await apiLogin(data)
      check()
      setToken(res.data)
      attempt.context = getAuthContext()
      attempt.committed = true
      username.value = data.username
      localStorage.setItem('akb_username', data.username)
      await ensureProfile()
      // A current /me 401 clears auth; ordinary profile failure only degrades admin.
      check()
    } finally {
      options.signal?.removeEventListener('abort', cancel)
      if (activeLogin === attempt) activeLogin = null
    }
  }

  async function register(data: RegisterDTO, options: { signal?: AbortSignal } = {}) {
    if (options.signal?.aborted) throw new CanceledError('Register attempt was cancelled')
    await apiRegister(data, options.signal)
    if (options.signal?.aborted) throw new CanceledError('Register attempt was cancelled')
  }

  function logout() {
    loginSequence += 1
    activeLogin = null
    clearToken()
  }

  return { token, id, username, isAdmin, login, register, ensureProfile, logout }
})
