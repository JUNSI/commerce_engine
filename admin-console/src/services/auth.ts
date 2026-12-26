const TOKEN_KEY = 'access_token'
const ROLES_KEY = 'user_roles'
const USER_ID_KEY = 'user_id'
const LAST_ACTIVITY_KEY = 'last_activity'

/** Token TTL in ms (30 minutes) */
const TOKEN_TTL_MS = 30 * 60 * 1000
/** Auto-renew threshold in ms (5 minutes before expiry) */
const RENEW_THRESHOLD_MS = 5 * 60 * 1000
/** Inactivity timeout in ms (30 minutes) */
const INACTIVITY_TIMEOUT_MS = 30 * 60 * 1000

export interface MockToken {
  sub: string
  roles: string[]
  iat: number
  exp: number
  tenant?: string
  maison?: string
  workspaceId?: string
  scope?: string
}

export function createToken(username: string, roles: string[]): string {
  const now = Date.now()
  const payload: MockToken = {
    sub: username,
    roles,
    iat: now,
    exp: now + TOKEN_TTL_MS,
  }
  return btoa(JSON.stringify(payload))
}

function decodeBase64Url(value: string): string {
  const padded = value.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (value.length % 4)) % 4)
  return atob(padded)
}

export function parseToken(token: string | null): MockToken | null {
  if (!token) return null
  try {
    if (token.split('.').length === 3) {
      const payload = JSON.parse(decodeBase64Url(token.split('.')[1]))
      const realmRoles = payload.realm_access?.roles
      const roles: string[] = Array.isArray(payload.roles)
        ? payload.roles
        : Array.isArray(realmRoles)
          ? realmRoles
          : []
      const exp = typeof payload.exp === 'number'
        ? (payload.exp < 1e12 ? payload.exp * 1000 : payload.exp)
        : Date.now()
      const iat = typeof payload.iat === 'number'
        ? (payload.iat < 1e12 ? payload.iat * 1000 : payload.iat)
        : Date.now()
      return {
        sub: payload.sub || payload.preferred_username || '',
        roles,
        iat,
        exp,
        tenant: payload.tenant,
        maison: payload.maison,
        workspaceId: payload.workspaceId,
        scope: payload.scope,
      } as MockToken
    }
    return JSON.parse(atob(token)) as MockToken
  } catch {
    return null
  }
}

export function isTokenExpired(token: string | null): boolean {
  const payload = parseToken(token)
  if (!payload) return true
  return Date.now() >= payload.exp
}

export function shouldRenewToken(token: string | null): boolean {
  const payload = parseToken(token)
  if (!payload) return true
  return payload.exp - Date.now() <= RENEW_THRESHOLD_MS
}

export function renewToken(): string | null {
  const current = localStorage.getItem(TOKEN_KEY)
  if (!current) return null
  // Signed JWTs must be renewed by the IdP/auth endpoint, never re-encoded client-side.
  if (current.split('.').length === 3) {
    return current
  }
  const payload = parseToken(current)
  if (!payload) return null
  const newToken = createToken(payload.sub, payload.roles)
  localStorage.setItem(TOKEN_KEY, newToken)
  return newToken
}

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

export function getUserId(): string | null {
  return localStorage.getItem(USER_ID_KEY)
}

export function getUserRoles(): string[] {
  try {
    const stored = localStorage.getItem(ROLES_KEY)
    return stored ? JSON.parse(stored) : []
  } catch {
    return []
  }
}

export function clearAuth(): void {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(ROLES_KEY)
  localStorage.removeItem(USER_ID_KEY)
  localStorage.removeItem(LAST_ACTIVITY_KEY)
  localStorage.removeItem('current_workspace_id')
  localStorage.removeItem('current_tenant_id')
  localStorage.removeItem('current_maison_id')
  localStorage.removeItem('current_market_id')
  localStorage.removeItem('current_seller_id')
  try {
    sessionStorage.removeItem('ce_oidc_refresh_token')
    sessionStorage.removeItem('ce_oidc_state')
  } catch {
    // ignore storage access failure
  }
  try { window.dispatchEvent(new Event('ce-auth-cleared')) } catch { /* ignore */ }
}

export function setAuth(token: string, roles: string[], userId: string): void {
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(ROLES_KEY, JSON.stringify(roles))
  localStorage.setItem(USER_ID_KEY, userId)
  updateLastActivity()
  try { window.dispatchEvent(new Event('ce-auth-changed')) } catch { /* ignore */ }
}

export function updateLastActivity(): void {
  localStorage.setItem(LAST_ACTIVITY_KEY, String(Date.now()))
}

export function getInactivityDuration(): number {
  const last = localStorage.getItem(LAST_ACTIVITY_KEY)
  if (!last) return 0
  return Date.now() - parseInt(last, 10)
}

export function isSessionTimedOut(): boolean {
  return getInactivityDuration() >= INACTIVITY_TIMEOUT_MS
}

export function getInactivityRemainingMs(): number {
  return Math.max(0, INACTIVITY_TIMEOUT_MS - getInactivityDuration())
}

export function getTokenRemainingMs(): number {
  const payload = parseToken(getToken())
  if (!payload) return 0
  return Math.max(0, payload.exp - Date.now())
}
