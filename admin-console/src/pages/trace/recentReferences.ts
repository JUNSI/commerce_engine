const LEGACY_KEY = 'ce:trace:recent'
const PREFIX = 'ce:trace:recent:'
const MAX_ITEMS = 5

/**
 * Recent trace references are isolated by tenant/workspace/user.
 * Every key starts with `ce:trace:recent:` so ConsoleContext clears all
 * buckets on logout and workspace-scoped cleanup can find them.
 */
export function recentBucketKey(parts: { tenantId?: string | null; workspaceId?: string | null; userId?: string | null }): string {
  const tenant = encodeURIComponent(parts.tenantId || 'unknown')
  const workspace = encodeURIComponent(parts.workspaceId || 'none')
  const user = encodeURIComponent(parts.userId || 'anonymous')
  return `${PREFIX}${tenant}:${workspace}:${user}`
}

function parseList(raw: string | null): string[] {
  if (!raw) return []
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed)
      ? parsed.filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
      : []
  } catch {
    return []
  }
}

export function loadRecent(key: string): string[] {
  if (!key.startsWith(PREFIX)) return []
  try {
    const current = parseList(localStorage.getItem(key))
    const legacy = parseList(localStorage.getItem(LEGACY_KEY))
    if (legacy.length > 0) {
      const merged = [...current]
      for (const item of legacy) {
        if (!merged.includes(item)) merged.push(item)
      }
      const next = merged.slice(0, MAX_ITEMS)
      localStorage.setItem(key, JSON.stringify(next))
      // Legacy global key leaked across workspaces/users; migrate once and drop it.
      localStorage.removeItem(LEGACY_KEY)
      return next
    }
    return current.slice(0, MAX_ITEMS)
  } catch {
    return []
  }
}

export function saveRecent(key: string, list: string[]): void {
  if (!key.startsWith(PREFIX)) return
  try {
    localStorage.setItem(key, JSON.stringify(list.slice(0, MAX_ITEMS)))
  } catch {
    // ignore storage quota / privacy mode errors
  }
}

export function clearRecentStorage(key: string): void {
  if (!key.startsWith(PREFIX)) return
  try {
    localStorage.removeItem(key)
    localStorage.removeItem(LEGACY_KEY)
  } catch {
    // ignore storage access errors
  }
}

export function pushRecent(list: string[], reference: string): string[] {
  const trimmed = reference.trim()
  if (!trimmed) return list
  return [trimmed, ...list.filter((item) => item !== trimmed)].slice(0, MAX_ITEMS)
}
