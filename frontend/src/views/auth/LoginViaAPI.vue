<script setup lang="ts">
import { onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useCurrentUserStore } from '@/stores/current-user.ts'

const currentUserStore = useCurrentUserStore()
const route = useRoute()
const router = useRouter()

onMounted(() => {
  // remember=1 is added by the server when "Remember me" was ticked before signing in with a provider
  currentUserStore.useApiKey(route.query.key as string, route.query.remember === '1')
  currentUserStore.fetchUser()
  router.replace({ name: 'home-page' })
})
</script>
<template>
  <div>
    <h1>{{ $t('views.loginViaApi.loggingIn') }}</h1>
  </div>
</template>
