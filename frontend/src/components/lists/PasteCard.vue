<script setup lang="ts">
import { formatDateTime } from '@/utils/time.ts'
import type { Paste } from '@/types/paste.ts'
import Highlighted from '@/components/Highlighted.vue'
import { computed } from 'vue'
import CSVViewer from '@/components/previews/CSVViewer.vue'
import { getIconByFileName } from '@/utils/lang-information.ts'
import { useCurrentUserStore } from '@/stores/current-user.ts'
import { useConfirm } from 'primevue/useconfirm'
import { useToast } from 'primevue/usetoast'
import { useTranslation } from 'i18next-vue'
import { client } from '@/main.ts'
import { formatBytes } from '@/utils/files.ts'
import { readSessionKey } from '@/composables/session-key.ts'

const props = defineProps<{
  paste: Paste
  previewMaxHeight?: string
  selected?: boolean
  linkClass?: string
}>()

const pasteContents = computed(() => {
  if (props.paste.type === 'MULTI_PASTE') {
    try {
      let json = props.paste.content.trim()

      // Json is being stripped when over 100chars so complete the json
      if (json.endsWith('"}...')) json += ']'
      if (json.endsWith('\\"...')) json += '"}]'
      if (json.endsWith('"...')) json += '}]'
      if (json.endsWith('...')) json += '"}]'

      return JSON.parse(json)[0]?.contents
    } catch {
      return ''
    }
  }

  return props.paste.content
})

const getCopyContents = async () => {
  return await fetch(
    `${(import.meta.env.VITE_APP_BASE_Url as string) || ''}/${props.paste.id}/raw`,
    {
      headers: {
        Authorization: `Bearer ${readSessionKey()}`,
      },
    },
  ).then((t) => t.text())
}

const icon = computed(() => getIconByFileName(props.paste.title))

// Admins can delete any paste straight from a list (the server enforces the admin check)
const emit = defineEmits<{ deleted: [id: string] }>()
const currentUser = useCurrentUserStore()
const isAdmin = computed(() => currentUser.user?.type === 'ADMIN')
const confirm = useConfirm()
const toast = useToast()
const { t } = useTranslation()
const deletePaste = () => {
  const id = props.paste.id
  if (!id) return
  confirm.require({
    message: props.paste.title?.trim()
      ? t('paste.deleteConfirmNamed', { title: props.paste.encrypted ? id : props.paste.title })
      : t('paste.deleteConfirm'),
    header: t('paste.deleteTitle'),
    acceptLabel: t('common.delete'),
    acceptProps: { severity: 'danger' },
    accept: async () => {
      try {
        await client.delete(`/api/v2/paste/${id}`)
        emit('deleted', id)
        toast.add({ severity: 'success', summary: t('paste.deleted'), life: 3000 })
      } catch {
        toast.add({ severity: 'error', summary: t('paste.deleteFailed'), life: 4000 })
      }
    },
  })
}
</script>
<template>
  <router-link
    :to="{ name: 'paste', params: { paste: paste.id } }"
    class="relative block rounded-xl border transition-all"
    :class="
      (linkClass ? `${linkClass} ` : '') +
      (selected
        ? 'border-neutral-300 bg-neutral-200 hover:bg-neutral-300 dark:border-neutral-600 dark:bg-neutral-700 dark:hover:bg-neutral-600'
        : 'border-neutral-200 bg-neutral-100 hover:bg-neutral-200 dark:border-neutral-700 dark:bg-neutral-800 dark:hover:bg-neutral-700')
    "
  >
    <div class="flex justify-between gap-2 p-3 pb-0">
      <div v-if="paste.encrypted">
        <i class="ti ti-lock" />
        <span class="font-bold">{{ $t('paste.encryptedPaste') }}</span>
      </div>
      <span
        class="flex items-center gap-1 truncate font-bold"
        v-else-if="paste.title.trim()"
        v-view-transition-name="`paste-${paste.id}-title`"
      >
        <i
          :class="`ti ti-${paste.type === 'MULTI_PASTE' ? 'files' : paste.type === 'FILE' ? 'paperclip' : icon}`"
        />
        <span class="truncate">{{ paste.title }}</span>
      </span>
      <span class="italic opacity-40" v-else>{{ $t('paste.noTitle') }}</span>

      <div>
        <span class="truncate text-sm opacity-40" v-if="paste.created_at">
          {{ formatDateTime(paste.created_at) }}
        </span>
      </div>
    </div>
    <div
      :style="{
        'view-transition-name': `paste-${paste.id}-highlighted`,
      }"
    >
      <div class="p-3" v-if="paste.encrypted">
        <span class="font-italic text-sm opacity-60">{{ $t('paste.noPreview') }}</span>
      </div>
      <div class="flex items-center gap-2 p-3 text-sm" v-else-if="paste.type === 'FILE'">
        <i class="ti ti-file text-xl opacity-60" />
        <span class="truncate">{{ paste.file?.name }}</span>
        <span class="shrink-0 opacity-60">{{ formatBytes(paste.file?.size) }}</span>
      </div>
      <div
        v-else-if="paste.title?.endsWith('.csv')"
        class="mx-3 mt-1 overflow-hidden rounded-t-md border border-b-0 border-neutral-200 dark:border-neutral-700"
        :class="previewMaxHeight || 'max-h-[9.5rem]'"
      >
        <CSVViewer :csv="pasteContents" />
      </div>
      <Highlighted
        v-else
        class="overflow-hidden"
        :class="previewMaxHeight || 'max-h-[9.5rem]'"
        hide-divider
        :key="pasteContents"
        :file-name="paste.title"
        :contents="pasteContents"
        :show-copy-button="paste.type !== 'MULTI_PASTE'"
        :getCopyContents
      />
    </div>

    <div class="absolute right-0 bottom-0 m-1 flex items-center gap-2">
      <button
        v-if="isAdmin"
        type="button"
        class="flex h-[1.6rem] w-[1.6rem] cursor-pointer items-center justify-center rounded-md border border-black/10 bg-black/5 text-red-600 backdrop-blur-2xl hover:bg-red-500/20 focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-red-500 dark:text-red-400"
        v-tooltip.bottom="{ value: $t('common.delete'), showDelay: 500 }"
        :aria-label="$t('common.delete')"
        @click.prevent.stop="deletePaste"
      >
        <i class="ti ti-trash" />
      </button>
      <span
        v-if="paste.tags?.includes('codebox')"
        class="flex items-center gap-1 rounded-md border border-black/10 bg-black/5 px-1.5 backdrop-blur-2xl"
      >
        <i class="ti ti-box" />
        {{ $t('components.pasteCard.codebox') }}
      </span>
      <span
        v-else-if="paste.type === 'FILE'"
        class="flex rounded-md border border-black/10 bg-black/5 px-1.5 backdrop-blur-2xl"
      >
        {{ $t('upload.badge') }}
      </span>
      <span
        v-else-if="paste.type === 'MULTI_PASTE'"
        class="flex rounded-md border border-black/10 bg-black/5 px-1.5 backdrop-blur-2xl"
      >
        {{ $t('components.pasteCard.multiPaste') }}
      </span>

      <img
        v-if="paste.user"
        :src="paste.user.avatar"
        alt="profile picture"
        class="h-[1.4rem] w-[1.4rem] rounded-full border border-neutral-200 object-cover dark:border-neutral-700"
        v-tooltip.bottom="{
          value: `${paste.user.display_name} - @${paste.user.name}`,
          showDelay: 500,
        }"
      />
    </div>
  </router-link>
</template>
