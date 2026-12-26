import { useSyncExternalStore } from 'react'
import { hasPermission, getUserRoles } from '@/services/permissions'

function subscribeAuth(callback: () => void) {
  const onStorage = (event: StorageEvent) => {
    if (event.key === 'user_roles' || event.key === 'access_token') callback()
  }
  window.addEventListener('ce-auth-changed', callback)
  window.addEventListener('storage', onStorage)
  return () => {
    window.removeEventListener('ce-auth-changed', callback)
    window.removeEventListener('storage', onStorage)
  }
}

function getRolesSnapshot(): string {
  return JSON.stringify(getUserRoles())
}

export function usePermission(permission: string): boolean {
  const snapshot = useSyncExternalStore(subscribeAuth, getRolesSnapshot, () => '[]')
  return hasPermission(JSON.parse(snapshot) as string[], permission)
}

export function useAnyPermission(...permissions: string[]): boolean {
  const snapshot = useSyncExternalStore(subscribeAuth, getRolesSnapshot, () => '[]')
  const roles = JSON.parse(snapshot) as string[]
  return permissions.some((p) => hasPermission(roles, p))
}
