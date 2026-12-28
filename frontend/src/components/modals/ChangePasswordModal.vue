<script lang="ts" setup>
import Dialog from 'primevue/dialog'
import Password from 'primevue/password'
import Button from 'primevue/button'
import { computed, ref } from 'vue'
import { useTranslation } from 'i18next-vue'
import { useCurrentUserStore } from '@/stores/current-user.ts'

const currentUserStore = useCurrentUserStore()
const { t } = useTranslation()

const MIN_LENGTH = 12
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const loading = ref(false)
const error = ref<string | undefined>(undefined)

const visible = computed(() => !!currentUserStore.user?.password_change_required)

async function submit() {
  error.value = undefined
  if (newPassword.value.length < MIN_LENGTH) {
    error.value = t('auth.local.tooShort', { min: MIN_LENGTH })
    return
  }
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
  } catch (e) {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    error.value = (e as any)?.response?.data?.message || t('auth.local.changeFailed')
  } finally {
    loading.value = false
  }
}
</script>
<template>
  <Dialog
    v-if="visible"
    :visible="visible"
    :header="$t('auth.local.changeTitle')"
    modal
    :closable="false"
    class="w-[24rem] max-w-full"
  >
    <form class="flex flex-col gap-3" @submit.prevent="submit">
      <p class="text-sm">{{ $t('auth.local.changeRequired', { min: MIN_LENGTH }) }}</p>
      <Password
        v-model="currentPassword"
        :placeholder="$t('auth.local.currentPassword')"
        :feedback="false"
        :input-props="{ autocomplete: 'current-password', required: true }"
        toggle-mask
        size="small"
        fluid
      />
      <Password
        v-model="newPassword"
        :placeholder="$t('auth.local.newPassword')"
        :feedback="false"
        :input-props="{ autocomplete: 'new-password', required: true, minlength: MIN_LENGTH }"
        toggle-mask
        size="small"
        fluid
      />
      <Password
        v-model="confirmPassword"
        :placeholder="$t('auth.local.confirmPassword')"
        :feedback="false"
        :input-props="{ autocomplete: 'new-password', required: true }"
        toggle-mask
        size="small"
        fluid
      />
      <span v-if="error" class="text-sm text-red-500">{{ error }}</span>
      <Button
        type="submit"
        :label="$t('auth.local.changeSubmit')"
        :loading="loading"
        severity="contrast"
        size="small"
      />
      <Button
        :label="$t('auth.logout')"
        outlined
        severity="contrast"
        size="small"
        @click="currentUserStore.logout()"
      />
    </form>
  </Dialog>
</template>
