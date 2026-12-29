/** Human-readable size with binary units, matching the server: 1 MB = 1,048,576 bytes. */
export function formatBytes(bytes?: number): string {
  if (bytes === undefined || bytes === null || isNaN(bytes)) return ''
  if (bytes < 1024) return `${bytes} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let value = bytes
  let i = -1
  do {
    value /= 1024
    i++
  } while (value >= 1024 && i < units.length - 1)
  return `${Number.isInteger(value) ? value : value.toFixed(1)} ${units[i]}`
}

import { client } from '@/main.ts'
import type { Paste } from '@/types/paste.ts'

const INLINE_IMAGE_TYPES = ['image/png', 'image/jpeg', 'image/gif', 'image/webp']

/** Downloads a FILE paste's file with the current session (private files need it) and saves it under its name. */
export async function downloadPasteFile(paste: Paste) {
  const res = await client.get(`/api/v2/paste/${paste.id}/file`, { responseType: 'blob' })
  const url = URL.createObjectURL(new Blob([res.data], { type: 'application/octet-stream' }))
  const a = document.createElement('a')
  a.href = url
  a.download = paste.file?.name || paste.title || 'file'
  a.style.display = 'none'
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

/**
 * Loads a preview of an image file as a blob URL. Only raster image types the server checked by content are
 * previewed, and the blob gets that fixed type, so nothing the uploader sent is rendered as a page.
 */
export async function loadImagePreview(paste: Paste): Promise<string | undefined> {
  const type = paste.file?.content_type
  if (!paste.file?.previewable || !type || !INLINE_IMAGE_TYPES.includes(type)) return undefined
  const res = await client.get(`/api/v2/paste/${paste.id}/file`, {
    params: { inline: 'true' },
    responseType: 'blob',
  })
  return URL.createObjectURL(new Blob([res.data], { type }))
}
