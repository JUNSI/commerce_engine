export function isNum(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

export function formatPercent(ratio: number | null | undefined, digits = 1): string {
  if (!isNum(ratio)) return '—'
  return `${(ratio * 100).toFixed(digits)}%`
}

export function formatInteger(value: number | null | undefined): string {
  if (!isNum(value)) return '—'
  return Math.round(value).toLocaleString()
}

export function formatMs(value: number | null | undefined): string {
  if (!isNum(value)) return '—'
  return `${value >= 100 ? Math.round(value) : Math.round(value * 10) / 10} ms`
}

export function formatBytes(value: number | null | undefined): string {
  if (!isNum(value)) return '—'
  if (value < 1024) return `${Math.round(value)} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let amount = value
  let index = -1
  do {
    amount /= 1024
    index += 1
  } while (amount >= 1024 && index < units.length - 1)
  return `${amount >= 100 ? amount.toFixed(0) : amount.toFixed(1)} ${units[index]}`
}

export function formatAgeSeconds(value: number | null | undefined): string {
  if (!isNum(value)) return '—'
  const seconds = Math.max(0, Math.round(value))
  if (seconds < 60) return `${seconds}s`
  if (seconds < 3600) return `${Math.floor(seconds / 60)}m ${seconds % 60}s`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)}h ${Math.floor((seconds % 3600) / 60)}m`
  return `${Math.floor(seconds / 86400)}d ${Math.floor((seconds % 86400) / 3600)}h`
}

export function formatUptime(value: number | null | undefined): string {
  return formatAgeSeconds(value)
}
