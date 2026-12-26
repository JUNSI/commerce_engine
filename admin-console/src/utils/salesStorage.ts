import { getToken, getUserId, parseToken } from '@/services/auth'

const OWNER_FIELD = '_ceOwner'
const SCOPE_MARKER = '::owner::'

/**
 * Stable client-side owner key for browser drafts. Workspace tokens keep the original
 * login subject, so a draft created by user A can never be hydrated or replayed by user B
 * even when both users switch to the same workspace in one browser profile.
 */
export function currentPrincipal(): string {
  const payload = parseToken(getToken())
  const candidate = String(payload?.sub || getUserId() || '').trim()
  return candidate || 'anonymous'
}

function scopedKey(baseKey: string, principal: string): string {
  return `${baseKey}${SCOPE_MARKER}${encodeURIComponent(principal)}`
}

function parseStored(raw: string | null): any {
  if (!raw) return null
  try {
    return JSON.parse(raw)
  } catch {
    // Legacy string values (for example the previous last-order record) are wrapped.
    return { value: raw }
  }
}

function ownerOf(value: any): string {
  return value && typeof value === 'object' && typeof value[OWNER_FIELD] === 'string'
    ? value[OWNER_FIELD]
    : ''
}

function readRaw(key: string): any {
  try {
    return parseStored(localStorage.getItem(key))
  } catch {
    return null
  }
}

export function readSalesRecord<T = any>(baseKey: string, principal = currentPrincipal()): T | null {
  if (!baseKey) return null
  try {
    const scoped = readRaw(scopedKey(baseKey, principal))
    if (scoped !== null && scoped !== undefined) {
      const scopedOwner = ownerOf(scoped)
      if (!scopedOwner || scopedOwner === principal) return scoped as T
    }
    const legacy = readRaw(baseKey)
    if (legacy === null || legacy === undefined) return null
    const legacyOwner = ownerOf(legacy)
    if (legacyOwner && legacyOwner !== principal) return null
    // Ownerless records come from older builds and are accepted only for the active login.
    return legacy as T
  } catch {
    return null
  }
}

export function writeSalesRecord(baseKey: string, value: any, principal = currentPrincipal()): void {
  if (!baseKey) return
  try {
    const owned = {
      ...(value && typeof value === 'object' ? value : { value }),
      [OWNER_FIELD]: principal,
    }
    const serialized = JSON.stringify(owned)
    localStorage.setItem(scopedKey(baseKey, principal), serialized)
    const legacyRaw = localStorage.getItem(baseKey)
    if (legacyRaw) {
      const legacy = parseStored(legacyRaw)
      const legacyOwner = ownerOf(legacy)
      if (legacyOwner && legacyOwner !== principal) {
        // Preserve another account's legacy mirror under its own scoped key before
        // the current user's record replaces the unsuffixed compatibility key.
        const theirScoped = scopedKey(baseKey, legacyOwner)
        if (!localStorage.getItem(theirScoped)) {
          localStorage.setItem(theirScoped, legacyRaw)
        }
      }
    }
    localStorage.setItem(baseKey, serialized)
  } catch {
    // Storage failures leave the in-memory flow intact; the backend remains authoritative.
  }
}

export function removeSalesRecord(baseKey: string, principal = currentPrincipal()): void {
  if (!baseKey) return
  try {
    localStorage.removeItem(scopedKey(baseKey, principal))
    const legacyRaw = localStorage.getItem(baseKey)
    if (legacyRaw) {
      const legacy = parseStored(legacyRaw)
      const legacyOwner = ownerOf(legacy)
      if (!legacyOwner || legacyOwner === principal) {
        localStorage.removeItem(baseKey)
      }
    }
  } catch {
    // Ignore storage access failures.
  }
}
