import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const mockSetThemeNative = vi.fn().mockResolvedValue({ applied: true, theme: 'light' })
const mockSetSystemBarsStyle = vi.fn().mockResolvedValue(undefined)
const mockIsNativePlatform = vi.fn(() => false)

vi.mock('@capacitor/core', () => ({
  Capacitor: {
    isNativePlatform: () => mockIsNativePlatform(),
  },
  SystemBarsStyle: {
    Dark: 'DARK',
    Light: 'LIGHT',
    Default: 'DEFAULT',
  },
  SystemBars: {
    setStyle: mockSetSystemBarsStyle,
  },
  registerPlugin: () => ({
    setTheme: mockSetThemeNative,
  }),
}))

interface MockMeta {
  name: string
  content: string
  setAttribute: (key: string, value: string) => void
}

function createMockDom() {
  const metas = new Map<string, MockMeta>()
  const makeMeta = (): MockMeta => ({
    name: '',
    content: '',
    setAttribute(key: string, value: string) {
      if (key === 'name') this.name = value
      if (key === 'content') this.content = value
    },
  })

  const documentElement = {
    dataset: {} as Record<string, string>,
    style: { colorScheme: '' },
  }

  const head = {
    appendChild(el: MockMeta) {
      if (el.name) metas.set(el.name, el)
    },
  }

  const mockDocument = {
    documentElement,
    head,
    querySelector(selector: string): MockMeta | null {
      const match = selector.match(/^meta\[name="(.+)"\]$/)
      if (!match) return null
      return metas.get(match[1]) ?? null
    },
    createElement(): MockMeta {
      return makeMeta()
    },
  }

  return { mockDocument, documentElement, metas }
}

const flushPromises = () => new Promise((resolve) => setTimeout(resolve, 0))

describe('UI Theme & System Bar Sync', () => {
  const storage = new Map<string, string>()

  beforeEach(() => {
    storage.clear()
    mockSetThemeNative.mockClear()
    mockSetSystemBarsStyle.mockClear()
    mockIsNativePlatform.mockReturnValue(false)

    const { mockDocument } = createMockDom()
    vi.stubGlobal('document', mockDocument)
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, value: string) => {
        storage.set(key, value)
      },
      removeItem: (key: string) => {
        storage.delete(key)
      },
    })
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('defaults to light theme and updates DOM and meta tags', async () => {
    const { initTheme, THEME_BACKGROUNDS, useUiStore } = await import('@/lib/store/ui')
    initTheme()

    const themeColorMeta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
    const colorSchemeMeta = document.querySelector<HTMLMetaElement>('meta[name="color-scheme"]')

    expect(useUiStore.getState().theme).toBe('light')
    expect(document.documentElement.dataset.theme).toBe('light')
    expect(document.documentElement.style.colorScheme).toBe('light')
    expect(themeColorMeta?.content).toBe(THEME_BACKGROUNDS.light)
    expect(colorSchemeMeta?.content).toBe('light')
    expect(mockSetSystemBarsStyle).not.toHaveBeenCalled()
    expect(mockSetThemeNative).not.toHaveBeenCalled()
  })

  it('restores dark theme and syncs SystemBars before native SystemTheme', async () => {
    storage.set('memento-theme', 'dark')
    mockIsNativePlatform.mockReturnValue(true)

    const callOrder: string[] = []
    mockSetSystemBarsStyle.mockImplementationOnce(async () => {
      callOrder.push('SystemBars.setStyle')
    })
    mockSetThemeNative.mockImplementationOnce(async () => {
      callOrder.push('SystemTheme.setTheme')
      return { applied: true, theme: 'dark' }
    })

    const { initTheme, THEME_BACKGROUNDS, useUiStore } = await import('@/lib/store/ui')
    initTheme()
    await flushPromises()

    const themeColorMeta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
    const colorSchemeMeta = document.querySelector<HTMLMetaElement>('meta[name="color-scheme"]')

    expect(useUiStore.getState().theme).toBe('dark')
    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(document.documentElement.style.colorScheme).toBe('dark')
    expect(themeColorMeta?.content).toBe(THEME_BACKGROUNDS.dark)
    expect(colorSchemeMeta?.content).toBe('dark')
    expect(mockSetSystemBarsStyle).toHaveBeenCalledWith({ style: 'DARK' })
    expect(mockSetThemeNative).toHaveBeenCalledWith({
      theme: 'dark',
      backgroundColor: THEME_BACKGROUNDS.dark,
    })
    expect(callOrder).toEqual(['SystemBars.setStyle', 'SystemTheme.setTheme'])
  })

  it('toggleTheme persists and syncs both directions', async () => {
    mockIsNativePlatform.mockReturnValue(true)

    const { initTheme, THEME_BACKGROUNDS, useUiStore } = await import('@/lib/store/ui')
    initTheme()
    await flushPromises()
    mockSetSystemBarsStyle.mockClear()
    mockSetThemeNative.mockClear()

    useUiStore.getState().toggleTheme()
    await flushPromises()
    expect(useUiStore.getState().theme).toBe('dark')
    expect(storage.get('memento-theme')).toBe('dark')
    expect(mockSetSystemBarsStyle).toHaveBeenLastCalledWith({ style: 'DARK' })
    expect(mockSetThemeNative).toHaveBeenLastCalledWith({
      theme: 'dark',
      backgroundColor: THEME_BACKGROUNDS.dark,
    })

    useUiStore.getState().toggleTheme()
    await flushPromises()
    expect(useUiStore.getState().theme).toBe('light')
    expect(storage.get('memento-theme')).toBe('light')
    expect(mockSetSystemBarsStyle).toHaveBeenLastCalledWith({ style: 'LIGHT' })
    expect(mockSetThemeNative).toHaveBeenLastCalledWith({
      theme: 'light',
      backgroundColor: THEME_BACKGROUNDS.light,
    })
  })
})
