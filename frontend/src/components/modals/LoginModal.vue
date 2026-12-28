<script lang="ts" setup>
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Password from 'primevue/password'
import Button from 'primevue/button'
import Divider from 'primevue/divider'
import { ref } from 'vue'
import { useTranslation } from 'i18next-vue'
import { useCurrentUserStore } from '@/stores/current-user.ts'
const currentUserStore = useCurrentUserStore()
const { t } = useTranslation()

const visible = defineModel<boolean>('visible')

const username = ref('')
const password = ref('')
const loading = ref(false)
const error = ref<string | undefined>(undefined)

async function submitLocal() {
  error.value = undefined
  loading.value = true
  try {
    await currentUserStore.loginLocal(username.value, password.value)
    password.value = ''
    visible.value = false
  } catch (e) {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const status = (e as any)?.response?.status
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    error.value = (e as any)?.response?.data?.message || t('auth.local.failed', { status })
  } finally {
    loading.value = false
  }
}
</script>
<template>
  <Dialog v-model:visible="visible" modal :header="$t('auth.login')" class="w-[30rem] max-w-full">
    <form
      v-if="currentUserStore.localAuthEnabled"
      class="flex flex-col gap-3"
      @submit.prevent="submitLocal"
    >
      <InputText
        v-model="username"
        :placeholder="$t('auth.local.username')"
        autocomplete="username"
        autocapitalize="none"
        size="small"
        fluid
        required
      />
      <Password
        v-model="password"
        :placeholder="$t('auth.password')"
        :feedback="false"
        input-class="w-full"
        :input-props="{ autocomplete: 'current-password', required: true }"
        toggle-mask
        size="small"
        fluid
      />
      <span v-if="error" class="text-sm text-red-500">{{ error }}</span>
      <Button
        type="submit"
        :label="$t('auth.local.signIn')"
        :loading="loading"
        severity="contrast"
        size="small"
      />
    </form>

    <Divider v-if="currentUserStore.localAuthEnabled && currentUserStore.authTypes.length" />

    <div class="flex flex-wrap justify-center gap-2">
      <a
        v-for="authType of currentUserStore.authTypes"
        :href="`/api/v2/auth/oauth2/${authType}`"
        :key="authType"
        class="flex aspect-square w-[6rem] flex-col items-center justify-center gap-2 rounded-xl border border-neutral-300 p-4 dark:border-neutral-700"
      >
        <svg
          v-if="authType === 'interaapps'"
          width="24"
          height="24"
          viewBox="0 0 24 24"
          fill="none"
          xmlns="http://www.w3.org/2000/svg"
        >
          <path
            d="M1.10297 24L9.38217 0H15.052L23.3312 24H18.5634L12.2171 4.8595L5.83854 24H1.10297Z"
            fill="#4542F4"
          />
          <path d="M0 24V0H4.38121V24H0Z" fill="#4542F4" />
        </svg>

        <svg
          v-else-if="authType === 'microsoft'"
          width="28"
          height="28"
          viewBox="0 0 23 23"
          xmlns="http://www.w3.org/2000/svg"
          aria-hidden="true"
        >
          <rect x="1" y="1" width="10" height="10" fill="#F25022" />
          <rect x="12" y="1" width="10" height="10" fill="#7FBA00" />
          <rect x="1" y="12" width="10" height="10" fill="#00A4EF" />
          <rect x="12" y="12" width="10" height="10" fill="#FFB900" />
        </svg>

        <i v-else :class="`ti ti-brand-${authType} text-3xl`" />

        <span class="text-sm">{{ authType }}</span>
      </a>
    </div>
  </Dialog>
</template>
