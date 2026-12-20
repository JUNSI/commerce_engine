import { Building2, Check, Store } from 'lucide-react'
import { useTranslation } from 'react-i18next'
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
    <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
      {workspaces.map((workspace) => {
        const isCurrent = workspace.id === currentWorkspaceId
        return (
          <button
            key={workspace.id}
            type="button"
            disabled={isCurrent}
            aria-current={isCurrent ? 'true' : undefined}
            onClick={() => !isCurrent && onSelectWorkspace(workspace.id)}
            className={`relative min-h-[44px] rounded-md border p-5 text-left transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 focus-visible:ring-offset-2 focus-visible:ring-offset-surface-page disabled:cursor-default disabled:opacity-100 ${
              isCurrent
                ? 'border-gold-600 bg-gold-50/50'
                : 'border-surface-border bg-surface-card hover:border-surface-border-strong hover:bg-surface-subtle/40'
            }`}
          >
            <div className="flex items-start gap-3">
              <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-subtle text-gold-700">
                {workspace.type === 'group'
                  ? <Building2 className="h-4 w-4" aria-hidden="true" />
                  : <Store className="h-4 w-4" aria-hidden="true" />}
              </div>
              <div className="min-w-0 flex-1">
                <h3 className="break-words text-[15px] font-semibold text-surface-ink">{workspace.name}</h3>
              </div>
              {isCurrent && (
                <span className="inline-flex shrink-0 items-center gap-1 text-xs font-medium text-gold-700">
                  <Check className="h-3.5 w-3.5" aria-hidden="true" />
                  {t('workspace.current', { defaultValue: 'Current' })}
                </span>
              )}
            </div>
            {workspace.description && (
              <p className="mt-3 line-clamp-2 text-xs leading-relaxed text-surface-secondary">
                {workspaceDescription(workspace, t)}
              </p>
            )}
            {workspace.type === 'maison' && workspace.brands && (
              <div className="mt-4 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-surface-muted">
                <span>{workspace.brands.length} {t('workspace.brand')}</span>
              </div>
            )}
          </button>
        )
      })}
    </div>
  )
}
