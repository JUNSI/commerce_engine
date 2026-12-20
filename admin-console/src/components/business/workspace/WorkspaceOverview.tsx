import { Building2, Check, Store } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import Badge from '@/components/ui/Badge'
import { workspaceDescription } from '@/utils/workspace'
export interface Workspace {
  id: string
  name: string
  type?: string
  tenantId?: string
  maisonId?: string
  description?: string
  synthetic?: boolean
  brands?: Array<{ id: string; name: string }>
}

interface WorkspaceOverviewProps {
  workspaces: Workspace[]
  currentWorkspaceId?: string | null
  onSelectWorkspace: (id: string) => void
}

export default function WorkspaceOverview({ workspaces, currentWorkspaceId, onSelectWorkspace }: WorkspaceOverviewProps) {
  const { t } = useTranslation()

  return (
    <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
      {workspaces.map((workspace) => {
        const isCurrent = workspace.id === currentWorkspaceId
        return (
          <button
            key={workspace.id}
            type="button"
            disabled={isCurrent}
            aria-current={isCurrent ? 'true' : undefined}
            onClick={() => !isCurrent && onSelectWorkspace(workspace.id)}
            className={`text-left bg-surface-card border rounded-lg p-5 transition-all min-h-[44px] ${
              isCurrent
                ? 'border-gold-400 ring-1 ring-gold-300/60 shadow-sm cursor-default'
                : 'border-surface-border hover:border-gold-300 hover:shadow-sm'
            }`}
          >
            <div className="flex items-center gap-3 mb-3">
              <div className="w-10 h-10 rounded-lg bg-gold-50 border border-gold-200 flex items-center justify-center shrink-0">
                {workspace.type === 'group' ? (
                  <Building2 className="w-5 h-5 text-primary-700" aria-hidden="true" />
                ) : (
                  <Store className="w-5 h-5 text-primary-700" aria-hidden="true" />
                )}
              </div>
              <div className="min-w-0 flex-1">
                <h3 className="text-sm font-semibold text-surface-ink break-words">{workspace.name}</h3>
                <span className="text-xs text-surface-muted">
                  {workspace.type === 'group' ? t('workspace.group') : t('workspace.maison')}
                </span>
              </div>
              {isCurrent && (
                <Badge tone="info" size="sm"><Check className="w-3 h-3" aria-hidden="true" /> {t('workspace.current', { defaultValue: 'Current' })}</Badge>
              )}
            </div>
            {workspace.description && (
              <p className="text-xs text-surface-secondary mb-2 line-clamp-2">{workspaceDescription(workspace, t)}</p>
            )}
            <div className="text-xs text-surface-muted flex flex-wrap items-center gap-2">
              {workspace.type === 'maison' && workspace.brands && (
                <span>{workspace.brands.length} {t('workspace.brand')}</span>
              )}
              {workspace.synthetic && (
                <Badge tone="warning" size="sm">{t('workspace.synthetic')}</Badge>
              )}
            </div>
          </button>
        )
      })}
    </div>
  )
}
