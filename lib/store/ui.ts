import { Capacitor, registerPlugin, SystemBars, SystemBarsStyle } from '@capacitor/core'
import { create } from 'zustand'

export type Theme = 'light' | 'dark'

export const THEME_BACKGROUNDS: Record<Theme, string> = {
  light: '#f5f3f8',
  dark: '#101010',
}

interface NativeSystemThemePlugin {
  setTheme(options: { theme: Theme; backgroundColor: string }): Promise<{
    applied: boolean
    theme: Theme
  }>
}

const SystemTheme = registerPlugin<NativeSystemThemePlugin>('SystemTheme')

interface Toast {
  id: string
  message: string
  type: 'info' | 'success' | 'error'
}

interface UiState {
  theme: Theme
  toasts: Toast[]

  setTheme: (theme: Theme) => void
  toggleTheme: () => void
  addToast: (message: string, type?: Toast['type']) => void
  removeToast: (id: string) => void
}

function upsertMetaTag(name: string, content: string): void {
  if (typeof document === 'undefined' || !document.head) return
  let meta = document.querySelector<HTMLMetaElement>(`meta[name="${name}"]`)
  if (!meta) {
    meta = document.createElement('meta')
    meta.setAttribute('name', name)
    document.head.appendChild(meta)
  }
  meta.setAttribute('content', content)
}

export function syncSystemTheme(theme: Theme): void {
  const backgroundColor = THEME_BACKGROUNDS[theme]

  if (typeof document !== 'undefined') {
    document.documentElement.dataset.theme = theme
    document.documentElement.style.colorScheme = theme
    upsertMetaTag('theme-color', backgroundColor)
    upsertMetaTag('color-scheme', theme)
  }

  try {
    if (Capacitor.isNativePlatform()) {
      const style = theme === 'dark' ? SystemBarsStyle.Dark : SystemBarsStyle.Light
      const applyNativeTheme = () =>
        SystemTheme.setTheme({ theme, backgroundColor }).catch(() => {
          // Ignore if native plugin is unavailable on older shells
        })

      // Sync Capacitor's internal SystemBars state first (avoids reset on rotation),
      // then apply our exact decor/bar background so SystemBars.java cannot revert it to light.
      void SystemBars.setStyle({ style })
        .catch(() => {
          // Ignore if SystemBars is unavailable
        })
        .finally(() => {
          void applyNativeTheme()
        })
    }
  } catch {
    // Platform check unavailable in non-browser environments
  }
}

export const useUiStore = create<UiState>((set, get) => ({
  theme: 'light',
  toasts: [],

  setTheme: (theme) => {
    syncSystemTheme(theme)
    try {
      localStorage.setItem('memento-theme', theme)
    } catch {
      // localStorage may be unavailable
    }
    set({ theme })
  },

  toggleTheme: () => {
    const next: Theme = get().theme === 'light' ? 'dark' : 'light'
    get().setTheme(next)
  },

  addToast: (message, type = 'info') => {
    const id = crypto.randomUUID()
    set((s) => ({ toasts: [...s.toasts, { id, message, type }] }))
    // Auto-dismiss after 4 seconds
    setTimeout(() => get().removeToast(id), 4000)
  },

  removeToast: (id) => {
    set((s) => ({ toasts: s.toasts.filter((t) => t.id !== id) }))
  },
}))

/** Call once on app mount to restore persisted theme (defaults to light). */
export function initTheme(): void {
  let theme: Theme = 'light'
  try {
    const saved = localStorage.getItem('memento-theme')
    theme = saved === 'dark' ? 'dark' : 'light'
  } catch {
    theme = 'light'
  }
  syncSystemTheme(theme)
  useUiStore.setState({ theme })
}
