import { Navigate } from 'react-router-dom'
import { usePermission } from '@/hooks/usePermission'

interface PermissionGuardProps {
  permission: string
  children: React.ReactNode
  fallback?: React.ReactNode
}

export default function PermissionGuard({ permission, children, fallback }: PermissionGuardProps) {
  const allowed = usePermission(permission)
  if (!allowed) {
    if (fallback) return <>{fallback}</>
    return <Navigate to="/dashboard" replace />
  }
  return <>{children}</>
}
