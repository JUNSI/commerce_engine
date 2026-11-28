import { useMemo } from 'react'
import { hasPermission, getUserRoles } from '@/services/permissions'

export function usePermission(permission: string): boolean {
  const roles = useMemo(() => getUserRoles(), [])
  return hasPermission(roles, permission)
}

export function useAnyPermission(...permissions: string[]): boolean {
  const roles = useMemo(() => getUserRoles(), [])
  return permissions.some(p => hasPermission(roles, p))
}
