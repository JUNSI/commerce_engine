import type React from 'react'
import { useTranslation } from 'react-i18next'
import EmptyState from './EmptyState'
import { usePermission } from '@/hooks/usePermission'

interface PermissionGuardProps {
  permission: string
  children: React.ReactNode
  fallback?: React.ReactNode
}

export default function PermissionGuard({ permission, children, fallback }: PermissionGuardProps) {
  const { t } = useTranslation()
  const allowed = usePermission(permission)
  if (!allowed) {
    if (fallback) return <>{fallback}</>
    return (
      <div className="bg-surface-card border border-surface-border rounded-md p-4">
        <EmptyState
          variant="unauthorized"
          title={t('common.unauthorizedTitle')}
          description={`${t('common.unauthorizedDesc')} (${permission})`}
        />
      </div>
    )
  }
  return <>{children}</>
}
