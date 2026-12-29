<script setup lang="ts">
import Button from 'primevue/button'
import { onBeforeUnmount, ref, watch } from 'vue'
import { useToast } from 'primevue/usetoast'
import { useTranslation } from 'i18next-vue'
import type { Paste } from '@/types/paste.ts'
import { downloadPasteFile, formatBytes, loadImagePreview } from '@/utils/files.ts'
import { getIconByFileName } from '@/utils/lang-information.ts'

const props = defineProps<{ paste: Paste }>()
const toast = useToast()
const { t } = useTranslation()

const previewUrl = ref<string | undefined>(undefined)
const previewFailed = ref(false)
const downloading = ref(false)

const loadPreview = async () => {
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
  previewUrl.value = undefined
  previewFailed.value = false
  try {
    previewUrl.value = await loadImagePreview(props.paste)
  } catch {
    previewFailed.value = true
  }
}
watch(() => props.paste.id, loadPreview, { immediate: true })
onBeforeUnmount(() => {
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
})

const download = async () => {
  downloading.value = true
  try {
    await downloadPasteFile(props.paste)
  } catch {
    toast.add({ severity: 'error', summary: t('upload.downloadFailed'), life: 4000 })
  } finally {
    downloading.value = false
  }
}

defineExpose({ download })
</script>
<template>
  <div class="flex flex-col gap-3 p-4">
    <div class="flex flex-wrap items-center gap-3">
      <i
        :class="`ti ti-${getIconByFileName(paste.file?.name || '') || 'file'} text-4xl opacity-70`"
      />
      <div class="flex min-w-0 grow flex-col">
        <span class="truncate font-bold" :title="paste.file?.name">{{ paste.file?.name }}</span>
        <span class="text-sm opacity-60">
          {{ formatBytes(paste.file?.size) }}
          <template v-if="paste.file?.content_type"> · {{ paste.file.content_type }}</template>
        </span>
        <span
          v-if="paste.file?.sha256"
          class="truncate font-mono text-xs opacity-50"
          :title="`SHA-256 ${paste.file.sha256}`"
        >
          SHA-256 {{ paste.file.sha256 }}
        </span>
      </div>
      <Button
        :label="$t('upload.download')"
        icon="ti ti-download"
        size="small"
        :loading="downloading"
        @click="download"
      />
    </div>
    <img
      v-if="previewUrl"
      :src="previewUrl"
      :alt="$t('upload.previewAlt', { name: paste.file?.name })"
      class="max-h-[70vh] max-w-full self-start rounded-md border border-neutral-200 object-contain dark:border-neutral-700"
    />
    <span v-else-if="previewFailed" class="text-sm opacity-60">{{
      $t('upload.previewFailed')
    }}</span>
    <span v-else-if="!paste.file?.previewable" class="text-sm opacity-60">
      {{ $t('upload.noPreview') }}
    </span>
  </div>
</template>
