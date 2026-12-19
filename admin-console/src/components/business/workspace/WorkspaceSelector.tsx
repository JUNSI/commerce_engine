import { useState, useRef, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, Building2, Store } from 'lucide-react'
import EmptyState from '@/components/EmptyState'

export interface Workspace {
  id: string
  name: string
  type: 'group' | 'maison'
  tenantId?: string
  maisonId?: string | null
  description?: string
  synthetic?: boolean
  brands?: { id: string; name: string }[]
}

interface WorkspaceSelectorProps {
  workspaces: Workspace[]
  currentWorkspaceId?: string | null
  onChange: (workspaceId: string) => void
  disabled?: boolean
}

export default function WorkspaceSelector({
  workspaces,
  currentWorkspaceId,
  onChange,
  disabled = false,
}: WorkspaceSelectorProps) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const containerRef = useRef<HTMLDivElement>(null)

  const current = workspaces.find(w => w.id === currentWorkspaceId)

  useEffect(() => {
    function handleClickOutside(event: MouseEvent) {
      if (containerRef.current && !containerRef.current.contains(event.target as Node)) {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', handleClickOutside)
    return () => document.removeEventListener('mousedown', handleClickOutside)
  }, [])

  if (workspaces.length === 0) {
    return (
      <EmptyState
        variant="empty"
        title={t('workspace.noWorkspaces')}
      />
    )
  }

  return (
    <div ref={containerRef} className="relative">
      <button
        onClick={() => !disabled && setOpen(!open)}
        disabled={disabled}
        className={`w-full flex items-center justify-between gap-2 px-3 py-2 rounded-lg border text-sm transition-colors ${
          disabled
            ? 'bg-slate-50 dark:bg-slate-800 border-slate-200 dark:border-slate-700 text-slate-400 cursor-not-allowed'
            : 'bg-white dark:bg-slate-900 border-slate-300 dark:border-slate-600 text-slate-700 dark:text-slate-200 hover:border-slate-400 dark:hover:border-slate-500'
        }`}
        aria-haspopup="listbox"
        aria-expanded={open}
      >
        <div className="flex items-center gap-2 min-w-0">
          {current?.type === 'group' ? (
            <Building2 className="w-4 h-4 text-slate-500 flex-shrink-0" />
          ) : (
            <Store className="w-4 h-4 text-slate-500 flex-shrink-0" />
          )}
          <span className="truncate">
            {current?.name || t('workspace.selectWorkspace')}
          </span>
        </div>
        <ChevronDown className={`w-4 h-4 text-slate-400 flex-shrink-0 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>

      {open && (
        <div
          className="absolute left-0 right-0 top-full mt-1 bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-lg shadow-lg z-50 max-h-60 overflow-auto"
          role="listbox"
        >
          {workspaces.map((workspace) => (
            <button
              key={workspace.id}
              onClick={() => {
                onChange(workspace.id)
                setOpen(false)
              }}
              className={`w-full flex items-center gap-2 px-3 py-2.5 text-sm transition-colors ${
                workspace.id === currentWorkspaceId
                  ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400'
                  : 'text-slate-700 dark:text-slate-200 hover:bg-slate-50 dark:hover:bg-slate-800'
              }`}
              role="option"
              aria-selected={workspace.id === currentWorkspaceId}
            >
              {workspace.type === 'group' ? (
                <Building2 className="w-4 h-4 flex-shrink-0" />
              ) : (
                <Store className="w-4 h-4 flex-shrink-0" />
              )}
              <span className="truncate">{workspace.name}</span>
              <span className="ml-auto text-[10px] text-slate-400 uppercase">
                {workspace.type === 'group' ? t('workspace.group') : t('workspace.maison')}
              </span>
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
