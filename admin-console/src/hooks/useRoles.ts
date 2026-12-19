import { useSyncExternalStore } from 'react'
import { getUserRoles } from '@/services/permissions'

function subscribe(callback: () => void) {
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

export function useRoles(): string[] {
  const snapshot = useSyncExternalStore(subscribe, () => JSON.stringify(getUserRoles()), () => '[]')
  try {
    return JSON.parse(snapshot) as string[]
  } catch {
    return []
  }
}
