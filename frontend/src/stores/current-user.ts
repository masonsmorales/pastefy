import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { User } from '@/types/user.ts'
import { client } from '@/main.ts'
import { useConfig } from '@/composables/config.ts'
import { useUserFoldersStore } from '@/stores/user-folders.ts'

export const useCurrentUserStore = defineStore('current-user', () => {
  const user = ref<undefined | User>(undefined)
  const authTypes = ref<string[]>([])
  const localAuthEnabled = ref(false)
  const registrationEnabled = ref(false)
  const passwordResetEnabled = ref(false)
  const canLogin = computed(() => localAuthEnabled.value || authTypes.value.length > 0)
  // With a single OAuth provider and no local login, the login button links straight to it
  const directLoginUrl = computed(() =>
    !localAuthEnabled.value && authTypes.value.length === 1
      ? `/api/v2/auth/oauth2/${authTypes.value[0]}`
      : undefined,
  )
  const userLoading = ref(false)

  const config = useConfig()

  const userFoldersStore = useUserFoldersStore()

  function logout() {
    user.value = undefined
    config.value.apiKey = undefined
    client.defaults.headers.common.Authorization = undefined
  }

  function setUser(newUser: User) {
    user.value = newUser
  }

  function useApiKey(key: string) {
    config.value.apiKey = key
    client.defaults.headers.common.Authorization = `Bearer ${key}`
  }

  async function loginLocal(username: string, password: string) {
    const res = (await client.post('/api/v2/auth/local/login', { username, password })).data
    useApiKey(res.key)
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
    directLoginUrl,
    loginLocal,
    changePassword,
  }
})
