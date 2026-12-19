import { Building2, Store } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import type { Workspace } from './WorkspaceSelector'

interface WorkspaceOverviewProps {
  workspaces: Workspace[]
  onSelectWorkspace: (id: string) => void
}

export default function WorkspaceOverview({ workspaces, onSelectWorkspace }: WorkspaceOverviewProps) {
  const { t } = useTranslation()

  return (
    <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
      {workspaces.map((workspace) => (
        <button
          key={workspace.id}
          onClick={() => onSelectWorkspace(workspace.id)}
          className="text-left bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl p-5 hover:shadow-md transition-shadow"
        >
          <div className="flex items-center gap-3 mb-3">
            <div className="w-10 h-10 rounded-lg bg-primary-50 dark:bg-primary-900/30 flex items-center justify-center">
              {workspace.type === 'group' ? (
                <Building2 className="w-5 h-5 text-primary-600" />
              ) : (
                <Store className="w-5 h-5 text-primary-600" />
              )}
            </div>
            <div>
              <h3 className="text-sm font-semibold text-slate-800 dark:text-slate-100">{workspace.name}</h3>
              <span className="text-[10px] text-slate-400 uppercase">
                {workspace.type === 'group' ? t('workspace.group') : t('workspace.maison')}
              </span>
            </div>
          </div>
          {workspace.description && (
            <p className="text-xs text-surface-muted mb-2 line-clamp-2">{workspace.description}</p>
          )}
          <div className="text-xs text-surface-muted flex items-center gap-2">
            {workspace.brands ? `${workspace.brands.length} ${t('workspace.brand')}` : ''}
            {workspace.synthetic && (
              <span className="inline-flex items-center px-1.5 py-0.5 rounded bg-amber-50 text-status-warning text-[10px] font-medium">
                {t('workspace.synthetic')}
              </span>
            )}
          </div>
        </button>
      ))}
    </div>
  )
}
