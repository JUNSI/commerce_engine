import i18n from '@/i18n'

function currentLocale(): string {
  const lang = (i18n.resolvedLanguage || i18n.language || 'zh').toLowerCase()
  return lang.startsWith('en') ? 'en-US' : 'zh-CN'
}

function isMissing(value: unknown): boolean {
  return value === undefined || value === null || value === '' || (typeof value === 'number' && Number.isNaN(value))
}

export function formatMoney(value: number | string | undefined | null, currency = 'CNY'): string {
  if (isMissing(value) || Number.isNaN(Number(value))) return '—'
  const code = currency || 'CNY'
  try {
    return new Intl.NumberFormat(currentLocale(), {
      style: 'currency',
      currency: code,
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(Number(value))
  } catch {
    return `${code} ${Number(value).toFixed(2)}`
  }
}

export function formatCompact(value: number | string | undefined | null, currency?: string): string {
  if (isMissing(value) || Number.isNaN(Number(value))) return '—'
  const numeric = Number(value)
  try {
    return new Intl.NumberFormat(currentLocale(), {
      notation: 'compact',
      maximumFractionDigits: 1,
      ...(currency ? { style: 'currency', currency } : {}),
    }).format(numeric)
  } catch {
    return String(numeric)
  }
}

export function formatDateTime(value?: string | null, options?: { timeZone?: string; dateOnly?: boolean }): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    // Handle local ISO-like timestamps without timezone suffix gracefully.
    const fallback = new Date(String(value).replace(' ', 'T'))
    if (Number.isNaN(fallback.getTime())) return String(value)
    return formatDateTime(fallback.toISOString(), options)
  }
  try {
    return new Intl.DateTimeFormat(currentLocale(), {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      ...(options?.dateOnly ? {} : { hour: '2-digit', minute: '2-digit', hour12: false }),
      timeZone: options?.timeZone,
    }).format(date)
  } catch {
    return date.toLocaleString()
  }
}

export function formatPercent(rate?: number | null, digits = 1): string {
  if (rate === undefined || rate === null || Number.isNaN(Number(rate))) return '—'
  const value = Number(rate) * 100
  const formatted = value.toFixed(digits)
  const trimmed = formatted.replace(/\.0+$/, '').replace(/(\.\d*?)0+$/, '$1')
  return `${trimmed}%`
}

export function formatRelativeTime(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  const diffMs = date.getTime() - Date.now()
  const absMinutes = Math.round(Math.abs(diffMs) / 60000)
  const formatter = new Intl.RelativeTimeFormat(currentLocale(), { numeric: 'auto' })
  if (absMinutes < 60) return formatter.format(Math.round(diffMs / 60000), 'minute')
  const absHours = Math.round(absMinutes / 60)
  if (absHours < 48) return formatter.format(Math.round(diffMs / 3600000), 'hour')
  return formatter.format(Math.round(diffMs / 86400000), 'day')
}

export function formatSla(due?: string | null): string {
  if (!due) return '—'
  const date = new Date(due)
  if (Number.isNaN(date.getTime())) return String(due)
  const diff = date.getTime() - Date.now()
  const absMinutes = Math.round(Math.abs(diff) / 60000)
  const hours = Math.floor(absMinutes / 60)
  const minutes = absMinutes % 60
  const amount = hours > 0 ? `${hours}h ${minutes}m` : `${minutes}m`
  return diff >= 0
    ? i18n.t('common.slaRemaining', { amount, defaultValue: `剩余 ${amount}` })
    : i18n.t('common.slaOverdue', { amount, defaultValue: `超时 ${amount}` })
}
