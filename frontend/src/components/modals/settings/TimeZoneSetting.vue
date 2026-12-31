<script lang="ts" setup>
import Select from 'primevue/select'
import { computed, ref } from 'vue'
import { useTranslation } from 'i18next-vue'
import { useToast } from 'primevue/usetoast'
import { useCurrentUserStore } from '@/stores/current-user.ts'
import {
  allTimeZones,
  browserTimeZone,
  formatDateTime,
  formatOffset,
  timeZoneName,
  zoneOffsetMinutes,
} from '@/utils/time.ts'

const currentUserStore = useCurrentUserStore()
const { t } = useTranslation()
const toast = useToast()
const saving = ref(false)

const AUTOMATIC = ''
const now = new Date()
const browserZone = browserTimeZone()

// Sorted by UTC offset, then name, so nearby zones sit together; the filter matches names and offsets
const options = computed(() => {
  const zones = allTimeZones()
    .map((zone) => ({ zone, offset: zoneOffsetMinutes(zone, now) }))
    .sort((a, b) => a.offset - b.offset || a.zone.localeCompare(b.zone))
    .map(({ zone }) => ({
      value: zone,
      label: `(${formatOffset(zone, now)}) ${zone.replace(/_/g, ' ')}`,
    }))
  return [
    {
      value: AUTOMATIC,
      label: t('settings.timeZone.automatic', {
        zone: `${browserZone.replace(/_/g, ' ')}, ${timeZoneName(now, browserZone)}`,
      }),
    },
    ...zones,
  ]
})

const selected = computed(() => currentUserStore.user?.time_zone || AUTOMATIC)
const preview = computed(() => formatDateTime(now, selected.value || browserZone))

async function save(value: string) {
  if (value === selected.value) return
  saving.value = true
  try {
    await currentUserStore.saveTimeZone(value || null)
    toast.add({ severity: 'success', summary: t('settings.timeZone.saved'), life: 2500 })
  } catch {
    toast.add({ severity: 'error', summary: t('settings.timeZone.saveFailed'), life: 4000 })
  } finally {
    saving.value = false
  }
}
</script>
<template>
  <div class="flex flex-col gap-2">
    <h3 id="time-zone-heading" class="font-bold">{{ $t('settings.timeZone.title') }}</h3>
    <Select
      :model-value="selected"
      :options="options"
      option-label="label"
      option-value="value"
      filter
      :filter-placeholder="$t('settings.timeZone.search')"
      :loading="saving"
      :disabled="saving"
      size="small"
      fluid
      aria-labelledby="time-zone-heading"
      aria-describedby="time-zone-hint"
      @update:model-value="save"
    />
    <span id="time-zone-hint" class="text-xs opacity-60">
      {{ $t('settings.timeZone.preview', { example: preview }) }}
    </span>
  </div>
</template>
