import i18next from 'i18next'
import { useCurrentUserStore } from '@/stores/current-user.ts'

/** Time zone of this browser, for example America/Los_Angeles. */
export function browserTimeZone(): string {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
  } catch {
    return 'UTC'
  }
}

/** The time zone picked in account settings, or the browser's when none is picked or nobody is signed in. */
export function currentTimeZone(): string {
  const zone = useCurrentUserStore().user?.time_zone
  return zone && isValidTimeZone(zone) ? zone : browserTimeZone()
}

export function isValidTimeZone(zone: string): boolean {
  try {
    new Intl.DateTimeFormat('en-US', { timeZone: zone })
    return true
  } catch {
    return false
  }
}

function locale(): string | undefined {
  const lang = i18next.language
  return lang && lang !== 'cimode' ? lang : undefined
}

/**
 * Reads a timestamp from the API. Current servers send ISO-8601 in UTC (2026-12-29T02:13:00Z). Older ones sent a
 * zoneless "2026-12-29 02:13:00.0", which is read as this browser's local time as before.
 */
export function parseTimestamp(value?: string | number | Date | null): Date | undefined {
  if (value === undefined || value === null || value === '') return undefined
  if (value instanceof Date) return isNaN(value.getTime()) ? undefined : value
  if (typeof value === 'number') return new Date(value)
  const date = new Date(value.includes('T') ? value : value.replace(' ', 'T'))
  return isNaN(date.getTime()) ? undefined : date
}

/** Short name of the zone at that moment, for example PST, PDT or GMT+1. */
export function timeZoneName(date: Date = new Date(), zone = currentTimeZone()): string {
  const part = new Intl.DateTimeFormat(locale(), { timeZone: zone, timeZoneName: 'short' })
    .formatToParts(date)
    .find((p) => p.type === 'timeZoneName')
  return part?.value || zone
}

/** Date and time with the time zone after it, for example "Dec 28, 2026, 6:13 PM PST". */
export function formatDateTime(
  value?: string | number | Date | null,
  zone = currentTimeZone(),
): string {
  const date = parseTimestamp(value)
  if (!date) return ''
  return new Intl.DateTimeFormat(locale(), {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
    timeZone: zone,
    timeZoneName: 'short',
  }).format(date)
}

/** Time of day with the time zone after it, for example "6:13 PM PST". */
export function formatTime(
  value?: string | number | Date | null,
  zone = currentTimeZone(),
): string {
  const date = parseTimestamp(value)
  if (!date) return ''
  return new Intl.DateTimeFormat(locale(), {
    hour: 'numeric',
    minute: '2-digit',
    timeZone: zone,
    timeZoneName: 'short',
  }).format(date)
}

/** Calendar date in the chosen zone with the zone after it, for example "Dec 28, 2026 PST". */
export function formatDate(
  value?: string | number | Date | null,
  options: Intl.DateTimeFormatOptions = { year: 'numeric', month: 'long', day: 'numeric' },
  zone = currentTimeZone(),
): string {
  const date = parseTimestamp(value)
  if (!date) return ''
  return `${new Intl.DateTimeFormat(locale(), { ...options, timeZone: zone }).format(date)} ${timeZoneName(date, zone)}`
}

/** Offset of a zone from UTC at a moment, in minutes (Los Angeles in winter: -480). */
export function zoneOffsetMinutes(zone: string, date: Date = new Date()): number {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: zone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).formatToParts(date)
  const get = (type: string) => Number(parts.find((p) => p.type === type)?.value)
  const asUTC = Date.UTC(
    get('year'),
    get('month') - 1,
    get('day'),
    get('hour'),
    get('minute'),
    get('second'),
  )
  return Math.round((asUTC - Math.floor(date.getTime() / 1000) * 1000) / 60000)
}

/** "UTC−08:00" style label for a zone's current offset. */
export function formatOffset(zone: string, date: Date = new Date()): string {
  const minutes = zoneOffsetMinutes(zone, date)
  const sign = minutes < 0 ? '−' : '+'
  const abs = Math.abs(minutes)
  return `UTC${sign}${String(Math.floor(abs / 60)).padStart(2, '0')}:${String(abs % 60).padStart(2, '0')}`
}

/**
 * Date pickers work in the browser's zone. These two convert between a moment and a Date whose browser-local
 * clock reading equals the wall-clock time in the chosen zone, so the picker shows times in that zone.
 */
export function toZonedWallClock(date: Date, zone = currentTimeZone()): Date {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: zone,
    hourCycle: 'h23',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).formatToParts(date)
  const get = (type: string) => Number(parts.find((p) => p.type === type)?.value)
  return new Date(
    get('year'),
    get('month') - 1,
    get('day'),
    get('hour'),
    get('minute'),
    get('second'),
    date.getMilliseconds(),
  )
}

export function fromZonedWallClock(wall: Date, zone = currentTimeZone()): Date {
  // The wall-clock reading as if it were UTC, then corrected by the zone's offset at that moment. A second pass
  // handles a daylight-saving change between the guess and the answer.
  const asUTC = Date.UTC(
    wall.getFullYear(),
    wall.getMonth(),
    wall.getDate(),
    wall.getHours(),
    wall.getMinutes(),
    wall.getSeconds(),
    wall.getMilliseconds(),
  )
  let guess = new Date(asUTC - zoneOffsetMinutes(zone, new Date(asUTC)) * 60000)
  guess = new Date(asUTC - zoneOffsetMinutes(zone, guess) * 60000)
  return guess
}

/** All time zones the browser knows, for the account settings picker. */
export function allTimeZones(): string[] {
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const supported = (Intl as any).supportedValuesOf?.('timeZone') as string[] | undefined
  const list = supported && supported.length ? [...supported] : [browserTimeZone(), 'UTC']
  if (!list.includes('UTC')) list.push('UTC')
  return list
}
