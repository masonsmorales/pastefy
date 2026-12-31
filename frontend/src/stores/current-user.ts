import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { User } from '@/types/user.ts'
import { client } from '@/main.ts'
import { useUserFoldersStore } from '@/stores/user-folders.ts'
import { clearSessionKey, readSessionKey, saveSessionKey } from '@/composables/session-key.ts'

export const useCurrentUserStore = defineStore('current-user', () => {
  const user = ref<undefined | User>(undefined)
  const authTypes = ref<string[]>([])
  const localAuthEnabled = ref(false)
  const registrationEnabled = ref(false)
  const passwordResetEnabled = ref(false)
  const canLogin = computed(() => localAuthEnabled.value || authTypes.value.length > 0)
  const userLoading = ref(false)

  const userFoldersStore = useUserFoldersStore()

  /** Signs out here and ends the session on the server, so the key stops working everywhere. */
  async function logout() {
    try {
      if (readSessionKey()) await client.post('/api/v2/auth/logout')
    } catch {
      // Already ended on the server (for example after it expired); clearing it here is enough
    }
    user.value = undefined
    clearSessionKey()
    client.defaults.headers.common.Authorization = undefined
  }

  function setUser(newUser: User) {
    user.value = newUser
  }

  function useApiKey(key: string, remember = false) {
    saveSessionKey(key, remember)
    client.defaults.headers.common.Authorization = `Bearer ${key}`
  }

  async function loginLocal(username: string, password: string, remember = false) {
    const res = (await client.post('/api/v2/auth/local/login', { username, password, remember }))
      .data
    useApiKey(res.key, remember)
    await fetchUser()
    return res
  }

  async function register(username: string, email: string, password: string) {
    const res = (await client.post('/api/v2/auth/local/register', { username, email, password }))
      .data
    useApiKey(res.key)
    await fetchUser()
    return res
  }

  async function requestPasswordReset(email: string) {
    return (await client.post('/api/v2/auth/local/password-reset/request', { email })).data
  }

  async function verifyPasswordReset(email: string, code: string) {
    return (await client.post('/api/v2/auth/local/password-reset/verify', { email, code })).data
  }

  async function confirmPasswordReset(email: string, code: string, newPassword: string) {
    return (
      await client.post('/api/v2/auth/local/password-reset/confirm', {
        email,
        code,
        new_password: newPassword,
      })
    ).data
  }

  async function changePassword(currentPassword: string, newPassword: string) {
    await client.post('/api/v2/auth/local/password', {
      current_password: currentPassword,
      new_password: newPassword,
    })
    await fetchUser()
  }

  /** Saves the time zone used to show times; null follows the browser. */
  async function saveTimeZone(zone: string | null) {
    const updated = (await client.put('/api/v2/user/settings', { time_zone: zone })).data
    if (user.value) user.value = { ...user.value, time_zone: updated.time_zone ?? null }
  }

  async function fetchUser() {
    userLoading.value = true
    try {
      const user = (await client.get('/api/v2/user')).data
      authTypes.value = user.auth_types
      localAuthEnabled.value = !!user.local_auth_enabled
      registrationEnabled.value = !!user.registration_enabled
      passwordResetEnabled.value = !!user.password_reset_enabled
      if (user.logged_in) {
        setUser(user)
      } else if (readSessionKey()) {
        // The session ended on the server (signed out elsewhere, idle too long or past its limit)
        user.value = undefined
        clearSessionKey()
        client.defaults.headers.common.Authorization = undefined
      }
    } catch {}
    userLoading.value = false

    userFoldersStore.fetchFolders()
  }

  return {
    user,
    logout,
    setUser,
    userLoading,
    fetchUser,
    authTypes,
    localAuthEnabled,
    registrationEnabled,
    passwordResetEnabled,
    register,
    requestPasswordReset,
    verifyPasswordReset,
    confirmPasswordReset,
    canLogin,
    useApiKey,
    loginLocal,
    changePassword,
    saveTimeZone,
  }
})
