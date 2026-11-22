// Token 存取(会话持久化)
const TOKEN_KEY = 'akb_token'
let generation = 0
let notifiedToken: string | null = typeof localStorage === 'undefined' ? null : localStorage.getItem(TOKEN_KEY)
export interface AuthContext { token: string | null; generation: number }
const listeners = new Set<(context: AuthContext) => void>()

if (typeof window !== 'undefined') {
  window.addEventListener('storage', event => {
    if (event.storageArea !== localStorage || (event.key !== TOKEN_KEY && event.key !== null)) return
    if (event.key === TOKEN_KEY) {
      const currentToken = getToken()
      if (currentToken !== event.newValue || currentToken === notifiedToken) return
      notifiedToken = currentToken
    } else {
      // clear() is a session boundary even when the same token was restored first.
      notifiedToken = getToken()
    }
    generation += 1
    const context = getAuthContext()
    listeners.forEach(listener => listener(context))
  })
}

export function getAuthContext(): AuthContext {
  return { token: getToken(), generation }
}

export function isAuthContextCurrent(context: AuthContext): boolean {
  return context.generation === generation && context.token === getToken()
}

/** A new login attempt owns responses even while the persisted token is unchanged. */
export function beginAuthAttempt(): AuthContext {
  generation += 1
  return getAuthContext()
}

export function cancelAuthAttempt(context: AuthContext) {
  if (isAuthContextCurrent(context)) generation += 1
}

export function onAuthChange(listener: (context: AuthContext) => void): () => void {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

function changed() {
  generation += 1
  localStorage.removeItem('akb_username')
  notifiedToken = getToken()
  const context = getAuthContext()
  listeners.forEach(listener => listener(context))
}

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

export function setToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token)
  changed()
}

export function clearToken(): void {
  localStorage.removeItem(TOKEN_KEY)
  changed()
}
