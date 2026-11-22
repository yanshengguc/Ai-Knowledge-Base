import { readonly, ref } from 'vue'

export const themeIds = ['paper', 'white', 'mist'] as const
export type ThemeId = typeof themeIds[number]
const storageKey = 'aikb.ui.theme'
const currentTheme = ref<ThemeId>('paper')
const storageAvailable = ref(true)
let initialized = false

function valid(value: unknown): value is ThemeId {
  return themeIds.some((id) => id === value)
}

function apply(theme: ThemeId) {
  currentTheme.value = theme
  document.documentElement.dataset.theme = theme
}

export function initializeTheme() {
  if (initialized) return
  initialized = true
  let saved: unknown
  try { saved = localStorage.getItem(storageKey) }
  catch { storageAvailable.value = false }
  apply(valid(saved) ? saved : 'paper')
}

function selectTheme(value: unknown) {
  if (!valid(value)) return
  apply(value)
  try {
    localStorage.setItem(storageKey, value)
    storageAvailable.value = true
  } catch {
    storageAvailable.value = false
  }
}

export function useTheme() {
  return { theme: readonly(currentTheme), storageAvailable: readonly(storageAvailable), selectTheme }
}
