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

function signIn() {
  if (currentUserStore.directLoginUrl) window.location.href = currentUserStore.directLoginUrl
  else open('login')
}

// A menu with a single entry is an extra click for nothing, so only show it when registration is offered
const hasMenu = computed(() => currentUserStore.registrationEnabled)

function onClick(e: Event) {
  if (hasMenu.value) menu.value?.toggle(e)
  else signIn()
}

const items = computed(() => [
  {
    label: t('auth.local.signIn'),
    icon: 'ti ti-login',
    command: signIn,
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
    :aria-haspopup="hasMenu ? 'menu' : undefined"
    :aria-controls="hasMenu ? 'sign-in-menu' : undefined"
    severity="contrast"
    :text="!props.outlined"
    :outlined="props.outlined"
    :size="props.size"
    :loading="currentUserStore.userLoading"
    @click="onClick"
  />
  <Menu v-if="hasMenu" id="sign-in-menu" ref="menu" :model="items" popup />
  <LoginModal v-model:visible="modalVisible" v-model:mode="modalMode" />
</template>
