import type { ReactNode } from 'react'
import { Navigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import EmptyState from './EmptyState'
import { useConsole } from '@/contexts/ConsoleContext'
import { usePermission, useAnyPermission } from '@/hooks/usePermission'
import type { WorkspaceType } from '@/config/routes'

interface WorkspaceGuardProps {
  allow: WorkspaceType | 'any'
  redirectTo?: string
  permission?: string
  permissions?: string[]
  children: ReactNode
}

export default function WorkspaceGuard({ allow, redirectTo, permission, permissions, children }: WorkspaceGuardProps) {
  const { t } = useTranslation()
  const { state, setWorkspace } = useConsole()
  const singleAllowed = usePermission(permission || '')
  const anyAllowed = useAnyPermission(...(permissions || []))
  const hasPerm = permissions?.length ? anyAllowed : !permission || singleAllowed

  if (state.loadingWorkspace && !state.currentWorkspace) {
    return <EmptyState variant="loading" />
  }
  if (state.workspaceError && !state.currentWorkspace) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-md p-4">
        <EmptyState variant="error" description={state.workspaceError} onRetry={() => window.location.reload()} />
      </div>
    )
  }
  if (!state.currentWorkspace) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-md p-4">
        <EmptyState variant="empty" description={t('workspace.noWorkspaces')} />
      </div>
    )
  }
  if (allow !== 'any' && state.currentWorkspace.type !== allow) {
    if (redirectTo) {
      return <Navigate to={redirectTo} replace />
    }
    const target = state.workspaces.find((w) => w.type === allow)
    return (
      <div className="bg-surface-card border border-surface-border rounded-md p-4">
        <EmptyState
          variant="unauthorized"
          title={allow === 'maison' ? t('common.unauthorizedTitle') : t('workspace.modeRestrictedTitle', { defaultValue: 'Workspace scope restricted' })}
          description={allow === 'maison' ? t('errors.groupRestricted') : t('errors.maisonRestricted', { defaultValue: 'This page is available only in the Group governance workspace.' })}
        />
        {target && (
          <div className="flex justify-center pb-4">
            <button
              type="button"
              onClick={() => void setWorkspace(target.id)}
              className="min-h-[40px] px-4 py-2 rounded-md bg-primary-700 text-white text-sm font-medium hover:bg-primary-800"
            >
              {t('workspace.switchTo', { defaultValue: 'Switch to' })} {target.name}
            </button>
          </div>
        )}
      </div>
    )
  }
  if (!hasPerm) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-md p-4">
        <EmptyState
          variant="unauthorized"
          title={t('common.unauthorizedTitle')}
          description={`${t('common.unauthorizedDesc')} (${permission || permissions?.join(' / ')})`}
        />
      </div>
    )
  }
  return <>{children}</>
}
