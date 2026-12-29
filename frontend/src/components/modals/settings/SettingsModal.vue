<script lang="ts" setup>
import Dialog from 'primevue/dialog'
import Button from 'primevue/button'
import AppSettings from '@/components/modals/settings/AppSettings.vue'
import AccountSettings from '@/components/modals/settings/AccountSettings.vue'
import { computed } from 'vue'
import { storeToRefs } from 'pinia'
import { useAppStore } from '@/stores/app.ts'
import { useCurrentUserStore } from '@/stores/current-user.ts'

const visible = defineModel<boolean>('visible')
const { settingsTab: tab } = storeToRefs(useAppStore())
const currentUserStore = useCurrentUserStore()
// The Account tab is for local accounts (password lives here); OAuth accounts manage theirs at the provider
const showAccount = computed(() => currentUserStore.user?.auth_type === 'local')
</script>
<template>
  <Dialog
    v-model:visible="visible"
    modal
    :header="$t('settings.title')"
    class="h-[32rem] max-h-[90vh] w-[46rem] max-w-full overflow-hidden"
  >
    <template #container="{ closeCallback }">
      <div class="relative h-full md:grid md:grid-cols-[14rem_1fr]" @click.stop>
        <Button
          text
          rounded
          icon="ti ti-x text-xl"
          class="absolute top-3 right-3 z-10"
          severity="contrast"
          @click="closeCallback"
        />
        <div
          class="flex flex-col gap-1 border-r border-neutral-200 bg-neutral-100 md:h-full dark:border-neutral-700 dark:bg-neutral-800"
        >
          <span class="block p-3 pb-1 text-sm">{{ $t('settings.title') }}</span>
          <div class="flex flex-col p-1">
            <Button
              :text="tab !== 'app-settings'"
              icon="ti ti-settings text-lg"
              severity="contrast"
              fluid
              :label="$t('settings.app')"
              class="justify-start"
              size="small"
              @click="tab = 'app-settings'"
            />
            <Button
              v-if="showAccount"
              :text="tab !== 'account'"
              icon="ti ti-user text-lg"
              severity="contrast"
              fluid
              :label="$t('settings.account')"
              class="justify-start"
              size="small"
              @click="tab = 'account'"
            />
          </div>
        </div>
        <div class="h-full overflow-auto p-6 pt-16">
          <AccountSettings v-if="tab === 'account' && showAccount" />
          <AppSettings v-else />
        </div>
      </div>
    </template>
  </Dialog>
</template>
