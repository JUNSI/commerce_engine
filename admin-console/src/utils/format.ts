export function formatMoney(value: number | string | undefined | null, currency = 'CNY'): string {
  if (value === undefined || value === null || Number.isNaN(Number(value))) return '-'
  try {
    return new Intl.NumberFormat(undefined, {
      style: 'currency',
      currency: currency || 'CNY',
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    }).format(Number(value))
  } catch {
    return `${currency} ${Number(value).toFixed(2)}`
  }
}

export function formatDateTime(value?: string | null): string {
  if (!value) return '-'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString()
}

export function formatPercent(rate?: number | null): string {
  if (rate === undefined || rate === null) return '-'
  return `${(rate * 100).toFixed(0)}%`
}
