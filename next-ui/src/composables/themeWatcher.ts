import { createGlobalState } from '@vueuse/core'
import { useTheme } from 'vuetify'
import { useAppStore } from '@/stores/app'

export const useThemeWatcher = createGlobalState(() => {
  const appStore = useAppStore()
  const theme = useTheme()

  const media = typeof window !== 'undefined' ? window.matchMedia('(prefers-color-scheme: dark)') : null
  const systemDark = ref(media?.matches ?? false)
  media?.addEventListener('change', (event) => {
    systemDark.value = event.matches
  })

  const resolvedMode = computed(() => {
    if (appStore.theme === 'system') return systemDark.value ? 'dark' : 'light'
    return appStore.theme === 'dark' ? 'dark' : 'light'
  })

  function applyTheme() {
    const mode = resolvedMode.value
    const style = appStore.visualStyle
    const root = document.documentElement
    root.dataset.kStyle = style
    root.dataset.kMode = mode
    void theme.change(mode)
  }

  watch([resolvedMode, () => appStore.visualStyle], applyTheme, { immediate: true })
})
