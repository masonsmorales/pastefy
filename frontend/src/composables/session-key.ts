import { useConfig } from '@/composables/config.ts'

// Where the browser keeps the sign-in key:
// - "Remember me" on: in localStorage (config.apiKey), so it survives a browser restart. The server ends the
//   session after PASTEFY_REMEMBER_ME_DAYS.
// - "Remember me" off: in a cookie with no expiry date, which the browser drops when it closes and every tab
//   shares. The server never reads this cookie (the key is still sent as a Bearer header), so it can't be used for
//   cross-site requests, and the server also ends the session after a short idle time.
const COOKIE = 'pastefy_session'

function readCookie(): string | undefined {
  const match = document.cookie.split('; ').find((c) => c.startsWith(`${COOKIE}=`))
  const value = match?.substring(COOKIE.length + 1)
  return value ? decodeURIComponent(value) : undefined
}

function writeCookie(value: string, clear = false) {
  const secure = window.location.protocol === 'https:' ? '; Secure' : ''
  const expiry = clear ? '; Max-Age=0' : ''
  document.cookie = `${COOKIE}=${encodeURIComponent(value)}; Path=/; SameSite=Strict${secure}${expiry}`
}

export function readSessionKey(): string | undefined {
  return useConfig().value.apiKey || readCookie()
}

export function saveSessionKey(key: string, remember: boolean) {
  const config = useConfig()
  if (remember) {
    config.value.apiKey = key
    writeCookie('', true)
  } else {
    config.value.apiKey = undefined
    writeCookie(key)
  }
}

export function clearSessionKey() {
  useConfig().value.apiKey = undefined
  writeCookie('', true)
}
