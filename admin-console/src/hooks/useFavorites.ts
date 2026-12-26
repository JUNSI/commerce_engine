import { useCallback, useEffect, useState } from 'react'

const PREFIX = 'ce:favorites:'

function readFavorites(key: string): string[] {
  if (!key.startsWith(PREFIX)) return []
  try {
    const raw = localStorage.getItem(key)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.filter((item): item is string => typeof item === 'string') : []
  } catch {
    return []
  }
}

function writeFavorites(key: string, ids: string[]) {
  if (!key.startsWith(PREFIX)) return
  try {
    localStorage.setItem(key, JSON.stringify(ids))
  } catch {
    // ignore storage quota / private mode failures
  }
}

/**
 * Favourites are isolated by tenant, workspace and user via the caller-provided scope key.
 */
export function useFavorites(scopeParts: { tenantId?: string | null; workspaceId?: string | null; userId?: string | null }) {
  const key = `${PREFIX}${encodeURIComponent(scopeParts.tenantId || 'unknown')}:${encodeURIComponent(scopeParts.workspaceId || 'none')}:${encodeURIComponent(scopeParts.userId || 'anonymous')}`
  const [ids, setIds] = useState<string[]>(() => readFavorites(key))

  useEffect(() => {
    setIds(readFavorites(key))
  }, [key])

  const toggle = useCallback((id: string) => {
    setIds((prev) => {
      const next = prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]
      writeFavorites(key, next)
      return next
    })
  }, [key])

  const remove = useCallback((id: string) => {
    setIds((prev) => {
      const next = prev.filter((item) => item !== id)
      writeFavorites(key, next)
      return next
    })
  }, [key])

  const isFavorite = useCallback((id: string) => ids.includes(id), [ids])

  return { ids, toggle, remove, isFavorite }
}
