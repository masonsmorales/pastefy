<script lang="ts" setup>
import Password from 'primevue/password'
import Button from 'primevue/button'
import Divider from 'primevue/divider'
import { ref } from 'vue'
import { useTranslation } from 'i18next-vue'
import { useToast } from 'primevue/usetoast'
import { useCurrentUserStore } from '@/stores/current-user.ts'
import TimeZoneSetting from '@/components/modals/settings/TimeZoneSetting.vue'
import { computed } from 'vue'

const currentUserStore = useCurrentUserStore()
const isLocal = computed(() => currentUserStore.user?.auth_type === 'local')
const { t } = useTranslation()
const toast = useToast()

const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const loading = ref(false)
const error = ref<string | undefined>(undefined)

async function submit() {
  error.value = undefined
  if (newPassword.value !== confirmPassword.value) {
    error.value = t('auth.local.mismatch')
    return
  }
  loading.value = true
  try {
    await currentUserStore.changePassword(currentPassword.value, newPassword.value)
    currentPassword.value = ''
    newPassword.value = ''
    confirmPassword.value = ''
    toast.add({
      severity: 'success',
      summary: t('auth.local.passwordChanged'),
      detail: t('auth.local.otherSessionsSignedOut'),
      life: 5000,
    })
  } catch (e) {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    error.value = (e as any)?.response?.data?.message || t('auth.local.changeFailed')
  } finally {
    loading.value = false
  }
}
</script>
<template>
  <div class="flex flex-col gap-1 text-sm" @click.stop>
    <div class="flex justify-between gap-2">
      <span class="opacity-70">{{ $t('auth.local.username') }}</span>
      <span class="font-medium">{{ currentUserStore.user?.name }}</span>
    </div>
    <div v-if="currentUserStore.user?.email" class="flex justify-between gap-2">
      <span class="opacity-70">{{ $t('auth.local.email') }}</span>
      <span class="font-medium">{{ currentUserStore.user?.email }}</span>
    </div>
    <Divider />
    <TimeZoneSetting />
    <template v-if="isLocal">
      <Divider />
      <form class="flex flex-col gap-3" @submit.prevent="submit">
        <h3 class="font-bold">{{ $t('auth.local.changeTitle') }}</h3>
        <label class="flex flex-col gap-1">
          <span>{{ $t('auth.local.currentPassword') }}</span>
          <Password
            v-model="currentPassword"
            :feedback="false"
            :input-props="{ autocomplete: 'current-password', required: true }"
            toggle-mask
            size="small"
            fluid
          />
        </label>
        <label class="flex flex-col gap-1">
          <span>{{ $t('auth.local.newPassword') }}</span>
          <Password
            v-model="newPassword"
            :feedback="false"
            :input-props="{ autocomplete: 'new-password', required: true }"
            toggle-mask
            size="small"
            fluid
          />
        </label>
        <label class="flex flex-col gap-1">
          <span>{{ $t('auth.local.confirmPassword') }}</span>
          <Password
            v-model="confirmPassword"
            :feedback="false"
            :input-props="{ autocomplete: 'new-password', required: true }"
            toggle-mask
            size="small"
            fluid
          />
        </label>
        <span v-if="error" role="alert" class="text-red-600 dark:text-red-400">{{ error }}</span>
        <Button
          type="submit"
          :label="$t('auth.local.changeSubmit')"
          :loading="loading"
          severity="contrast"
          size="small"
          class="self-start"
        />
      </form>
    </template>
  </div>
</template>
