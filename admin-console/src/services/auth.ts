const TOKEN_KEY = 'access_token'
const ROLES_KEY = 'user_roles'
const USER_ID_KEY = 'user_id'
const LAST_ACTIVITY_KEY = 'last_activity'
const SESSION_KEYS = [TOKEN_KEY, ROLES_KEY, USER_ID_KEY]
const sessionListeners = new Set<() => void>()
interface StoredSession {
  token: string | null
  rawRoles: string | null
  userId: string | null
}
let observedSession: StoredSession | undefined
let sessionRevision = 0

function observeSession(): StoredSession & { revision: number } {
  const current = {
    token: localStorage.getItem(TOKEN_KEY),
    rawRoles: localStorage.getItem(ROLES_KEY),
    userId: localStorage.getItem(USER_ID_KEY),
  }
  if (observedSession && (current.token !== observedSession.token
      || current.rawRoles !== observedSession.rawRoles || current.userId !== observedSession.userId)) {
    sessionRevision++
  }
  observedSession = current
  return { ...current, revision: sessionRevision }
}

export function getSessionRevision(): number {
  return observeSession().revision
}

function notifySessionChanged(): void {
  getSessionRevision()
  sessionListeners.forEach(listener => listener())
}

export function subscribeToSession(listener: () => void): () => void {
  const storageChanged = (event: StorageEvent) => {
    if (event.storageArea === localStorage && (event.key === null || SESSION_KEYS.includes(event.key))) {
      notifySessionChanged()
    }
  }
  sessionListeners.add(listener)
  window.addEventListener('storage', storageChanged)
  return () => {
    sessionListeners.delete(listener)
    window.removeEventListener('storage', storageChanged)
  }
}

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

export function parseToken(token: string | null): MockToken | null {
  if (!token) return null
  try {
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

export function getRequestSession() {
  let session = observeSession()
  const payload = parseToken(session.token)
  if (payload && payload.exp - Date.now() <= RENEW_THRESHOLD_MS) {
    const latest = observeSession()
    if (latest.revision === session.revision) {
      const token = createToken(payload.sub, payload.roles)
      localStorage.setItem(TOKEN_KEY, token)
      // Demo renewal keeps the same principal and permissions in this tab.
      session = { ...latest, token }
      observedSession = session
    } else {
      session = latest
    }
  }
  return { token: session.token, userId: session.userId, roles: parseRoles(session.rawRoles), revision: session.revision }
}

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

export function getUserId(): string | null {
  return localStorage.getItem(USER_ID_KEY)
}

export function getUserRoles(): string[] {
  return parseRoles(localStorage.getItem(ROLES_KEY))
}

function parseRoles(value: string | null): string[] {
  try {
    const roles: unknown = value ? JSON.parse(value) : []
    return Array.isArray(roles) ? roles.filter((role): role is string => typeof role === 'string') : []
  } catch {
    return []
  }
}

export function clearAuth(): void {
  getSessionRevision()
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(ROLES_KEY)
  localStorage.removeItem(USER_ID_KEY)
  localStorage.removeItem(LAST_ACTIVITY_KEY)
  notifySessionChanged()
}

export function setAuth(token: string, roles: string[], userId: string): void {
  getSessionRevision()
  localStorage.setItem(TOKEN_KEY, token)
  localStorage.setItem(ROLES_KEY, JSON.stringify(roles))
  localStorage.setItem(USER_ID_KEY, userId)
  updateLastActivity()
  notifySessionChanged()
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

export function getTokenRemainingMs(): number {
  const payload = parseToken(getToken())
  if (!payload) return 0
  return Math.max(0, payload.exp - Date.now())
}
