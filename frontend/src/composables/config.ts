import { useStorage } from '@vueuse/core'
import type { SelectedTheme } from '@/utils/theme-logic.ts'
import type { PasteVisibility } from '@/types/paste.ts'
import type { LanguagePreference } from '@/i18n.ts'
const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)')

// Bump when a saved setting needs a one-time change in browsers that already have a saved config
const CONFIG_VERSION = 1
let migrated = false

export function useConfig() {
  const config = useStorage<{
    apiKey?: string
    sideBarShown?: boolean
    theme?: SelectedTheme
    animations?: boolean
    defaultVisibility?: PasteVisibility
    language?: LanguagePreference
    configVersion?: number
  }>(
    'config',
    // Default values:
    {
      apiKey: localStorage['session'] || undefined,
      sideBarShown: window.innerWidth > 1024,
      theme: 'system',
      animations: !prefersReducedMotion.matches,
      defaultVisibility: 'PUBLIC',
      language: 'browser',
    },
    localStorage,
    {
      mergeDefaults: true,
    },
  )

  if (!migrated) {
    migrated = true
    // configVersion has no default on purpose: a config saved by an older build lacks it, so the
    // migration below runs once for that browser.
    if ((config.value.configVersion ?? 0) < 1) {
      // Pastefy before 7.0.0 defaulted to Unlisted and saved that default in this browser on first
      // load, so a saved 'UNLISTED' usually isn't a choice. Move it to the new Public default once.
      if (config.value.defaultVisibility === 'UNLISTED') config.value.defaultVisibility = 'PUBLIC'
      config.value.configVersion = CONFIG_VERSION
      // useStorage ignores changes made while it reads the saved value, so save the result here
      localStorage.setItem('config', JSON.stringify(config.value))
    }
  }

  return config
}

if (localStorage['session']) localStorage['session'] = undefined

window.onresize = () => {
  const config = useConfig()
  config.value.sideBarShown = window.innerWidth > 1024
}
