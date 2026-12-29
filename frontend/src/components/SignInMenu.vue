<script lang="ts" setup>
import Button from 'primevue/button'
import Menu from 'primevue/menu'
import { computed, ref, useTemplateRef } from 'vue'
import { useTranslation } from 'i18next-vue'
import { useCurrentUserStore } from '@/stores/current-user.ts'
import LoginModal from '@/components/modals/LoginModal.vue'
import type { LoginModalMode } from '@/types/user.ts'

// Sign-in dropdown for signed-out visitors: "Sign in" and, when local registration is on, "New user? Register"
const props = defineProps<{ iconOnly?: boolean; outlined?: boolean; size?: 'small' | 'large' }>()

const currentUserStore = useCurrentUserStore()
const { t } = useTranslation()

const modalVisible = ref(false)
const modalMode = ref<LoginModalMode>('login')
const menu = useTemplateRef<InstanceType<typeof Menu>>('menu')

function open(mode: LoginModalMode) {
  modalMode.value = mode
  modalVisible.value = true
}

const items = computed(() => [
  {
    label: t('auth.local.signIn'),
    icon: 'ti ti-login',
    command: () => {
      if (currentUserStore.directLoginUrl) window.location.href = currentUserStore.directLoginUrl
      else open('login')
    },
  },
  ...(currentUserStore.registrationEnabled
    ? [{ label: t('auth.local.newUser'), icon: 'ti ti-user-plus', command: () => open('register') }]
    : []),
])
</script>
<template>
  <Button
    v-if="!currentUserStore.user && currentUserStore.canLogin"
    :icon="props.iconOnly ? 'ti ti-login text-xl' : 'ti ti-user text-lg'"
    :label="props.iconOnly ? undefined : $t('auth.local.signIn')"
    :aria-label="$t('auth.local.signIn')"
    aria-haspopup="true"
    aria-controls="sign-in-menu"
    severity="contrast"
    :text="!props.outlined"
    :outlined="props.outlined"
    :size="props.size"
    :loading="currentUserStore.userLoading"
    @click="(e) => menu?.toggle(e)"
  />
  <Menu id="sign-in-menu" ref="menu" :model="items" popup />
  <LoginModal v-model:visible="modalVisible" v-model:mode="modalMode" />
</template>
