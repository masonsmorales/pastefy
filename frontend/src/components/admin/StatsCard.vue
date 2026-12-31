<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'

defineProps<{
  top: string | number | undefined
  description: string
  // When set, the card links to the list behind the number
  to?: RouteLocationRaw
}>()
</script>
<template>
  <component
    :is="to ? 'router-link' : 'div'"
    :to="to"
    class="flex flex-col gap-2 rounded-xl border border-neutral-300 bg-neutral-50 p-3 dark:border-neutral-700 dark:bg-neutral-800"
    :class="
      to
        ? 'group transition-all hover:-translate-y-0.5 hover:bg-white focus-visible:outline-2 dark:hover:bg-neutral-900'
        : ''
    "
  >
    <span class="flex items-center justify-between text-xl font-bold">
      {{
        (typeof top === 'number' ? top?.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',') : top) ||
        '-'
      }}
      <i
        v-if="to"
        class="ti ti-arrow-right text-base opacity-40 transition-opacity group-hover:opacity-80"
        aria-hidden="true"
      />
    </span>
    <span class="opacity-60">{{ description }}</span>
  </component>
</template>
