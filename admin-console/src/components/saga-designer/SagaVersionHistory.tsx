import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { CheckCircle2, Clock, GitCommit, User } from 'lucide-react'
import { sagaApi } from '@/services/api'
import type { SagaDefinitionVersionRow, SagaImpact } from '@/types/saga'
import { formatDateTime } from '@/utils/format'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import PageState from '@/components/PageState'
import Select from '@/components/ui/Select'
import { computeLineDiff } from '@/pages/sc/service-registry/utils'
import { formatSagaError, sagaStatusLabel, sagaStatusTone } from './sagaMeta'

interface SagaVersionHistoryProps {
  sagaType?: string
  activeVersion?: number | null
  selectedVersion?: number | null
  onSelectVersion?: (row: SagaDefinitionVersionRow) => void
  showImpact?: boolean
  className?: string
}

function ImpactSummary({ sagaType }: { sagaType: string }) {
  const { t } = useTranslation()
  const impactQuery = useQuery({
    queryKey: ['saga-definition-impact', sagaType],
    queryFn: () => sagaApi.definitionImpact(sagaType) as Promise<SagaImpact>,
    enabled: Boolean(sagaType),
    retry: false,
  })

  if (impactQuery.isLoading) {
    return (
      <div className="rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs text-surface-muted" role="status">
        {t('common.loading')}
      </div>
    )
  }
  if (impactQuery.isError) {
    return (
      <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning space-y-1.5" role="alert">
        <div>{formatSagaError(impactQuery.error, t, 'sd.impactLoadFailed')}</div>
        <button
          type="button"
          className="underline font-medium"
          onClick={() => void impactQuery.refetch()}
        >
          {t('common.retry')}
        </button>
      </div>
    )
  }
  const impact = impactQuery.data || {}
  const count = typeof impact.activeInstanceCount === 'number' ? impact.activeInstanceCount : 0
  const byStatus = impact.activeInstancesByStatus || {}
  const safe = impact.safeToDeactivate ?? count === 0

  return (
    <div className="rounded-md border border-surface-border bg-surface-subtle/50 p-3 space-y-2" role="group" aria-label={t('sd.impactTitle', { defaultValue: 'Runtime impact' })}>
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-xs font-medium text-surface-secondary">{t('sd.impactTitle', { defaultValue: 'Runtime impact' })}</span>
        <Badge tone={safe ? 'success' : 'warning'} size="sm">
          {t('sd.activeInstances', { count, defaultValue: '{{count}} active instance(s)' })}
        </Badge>
        {impact.runtimeActive != null && (
          <Badge tone={impact.runtimeActive ? 'success' : 'default'} size="sm">
            {impact.runtimeActive
              ? t('sd.runtimeActive', { defaultValue: 'Runtime active' })
              : t('sd.runtimeInactive', { defaultValue: 'Runtime inactive' })}
          </Badge>
        )}
        {impact.activeVersion != null && (
          <Badge tone="info" size="sm">
            {t('sd.activeVersionBadge', { version: impact.activeVersion, defaultValue: 'Active v{{version}}' })}
          </Badge>
        )}
        {impact.latestVersion != null && (
          <Badge tone="default" size="sm">
            {t('sd.latestVersionBadge', { version: impact.latestVersion, defaultValue: 'Latest v{{version}}' })}
          </Badge>
        )}
      </div>
      {Object.keys(byStatus).length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {Object.entries(byStatus).map(([status, value]) => (
            <Badge key={status} tone="warning" size="sm">
              {status}: {value}
            </Badge>
          ))}
        </div>
      )}
      <p className={`text-xs ${safe ? 'text-surface-muted' : 'text-status-warning'}`}>
        {safe
          ? t('sd.safeToDeactivate', { defaultValue: 'No active saga instances depend on this definition.' })
          : t('sd.unsafeToDeactivate', { defaultValue: 'Active instances exist; deactivation will be rejected until they finish.' })}
      </p>
    </div>
  )
}

export default function SagaVersionHistory({
  sagaType,
  selectedVersion,
  onSelectVersion,
  showImpact = true,
  className = '',
}: SagaVersionHistoryProps) {
  const { t } = useTranslation()
  const [baseVersion, setBaseVersion] = useState<number | null>(null)
  const [targetVersion, setTargetVersion] = useState<number | null>(null)
  const versionsQuery = useQuery({
    queryKey: ['saga-definition-versions', sagaType],
    queryFn: () => sagaApi.definitionVersions(sagaType as string) as Promise<SagaDefinitionVersionRow[]>,
    enabled: Boolean(sagaType),
    retry: false,
  })

  const versions = Array.isArray(versionsQuery.data) ? versionsQuery.data : []
  const activeRow = versions.find((row) => String(row.status).toUpperCase() === 'ACTIVE') || versions[0]
  const baseRow = versions.find((row) => row.version === (baseVersion ?? activeRow?.version))
  const targetRow = versions.find((row) => row.version === (targetVersion ?? versions[0]?.version))
  const versionDiff = useMemo(() => {
    if (!baseRow || !targetRow || baseRow.version === targetRow.version) return null
    return computeLineDiff(baseRow.yamlContent || '', targetRow.yamlContent || '')
  }, [baseRow, targetRow])
  const changedLines = versionDiff ? versionDiff.lines.filter((line) => line.kind !== 'same').slice(0, 80) : []

  if (!sagaType) {
    return (
      <div className={`space-y-3 ${className}`}>
        <p className="text-xs text-surface-muted" role="status">
          {t('sd.versionsNeedSaved', { defaultValue: 'Save a draft to start version history.' })}
        </p>
      </div>
    )
  }

  if (versionsQuery.isLoading) {
    return (
      <div className={`space-y-3 ${className}`}>
        <PageState state="loading" title={t('common.loadingTitle')} description={t('common.loadingDesc')} compact />
      </div>
    )
  }

  if (versionsQuery.isError) {
    return (
      <div className={`space-y-3 ${className}`}>
        <PageState
          state="error"
          title={t('sd.versionsLoadFailed', { defaultValue: 'Failed to load version history' })}
          description={formatSagaError(versionsQuery.error, t, 'sd.loadFailed')}
          onRetry={() => void versionsQuery.refetch()}
          compact
        />
      </div>
    )
  }

  return (
    <div className={`space-y-3 ${className}`}>
      {showImpact && <ImpactSummary sagaType={sagaType} />}

      {versions.length > 1 && (
        <details className="rounded-md border border-surface-border bg-surface-subtle/40 p-3">
          <summary className="cursor-pointer text-xs font-medium text-surface-secondary">
            {t('sd.compareVersions', { defaultValue: 'Compare versions' })}
          </summary>
          <div className="mt-3 grid grid-cols-1 gap-2 sm:grid-cols-2">
            <Select
              label={t('sd.compareBase', { defaultValue: 'Base version' })}
              value={String(baseRow?.version ?? '')}
              onChange={(value) => setBaseVersion(Number(value))}
              options={versions.map((row) => ({
                value: String(row.version),
                label: `v${row.version} · ${sagaStatusLabel(row.status, t)}`,
              }))}
            />
            <Select
              label={t('sd.compareTarget', { defaultValue: 'Target version' })}
              value={String(targetRow?.version ?? '')}
              onChange={(value) => setTargetVersion(Number(value))}
              options={versions.map((row) => ({
                value: String(row.version),
                label: `v${row.version} · ${sagaStatusLabel(row.status, t)}`,
              }))}
            />
          </div>
          {versionDiff && (
            <div className="mt-3 space-y-2">
              <div className="text-xs text-surface-secondary">
                {t('sd.compareSummary', {
                  base: baseRow?.version ?? '',
                  target: targetRow?.version ?? '',
                  added: versionDiff.added,
                  removed: versionDiff.removed,
                  defaultValue: 'v{{base}} → v{{target}}: {{added}} line(s) added, {{removed}} line(s) removed',
                })}
              </div>
              {changedLines.length > 0 ? (
                <pre className="max-h-52 overflow-auto rounded-md border border-surface-border bg-surface-card p-2.5 text-xs font-mono whitespace-pre-wrap break-all">
                  {changedLines.map((line, index) => (
                    <div key={`${index}-${line.kind}`} className={line.kind === 'add' ? 'text-status-success' : 'text-status-error'}>
                      {line.kind === 'add' ? '+ ' : '- '}{line.text || ' '}
                    </div>
                  ))}
                </pre>
              ) : (
                <p className="text-xs text-surface-muted">{t('sd.compareNoChanges', { defaultValue: 'No YAML differences between these versions.' })}</p>
              )}
            </div>
          )}
        </details>
      )}

      {versions.length === 0 ? (
        <p className="text-xs text-surface-muted" role="status">
          {t('sd.noVersions', { defaultValue: 'No versions recorded yet.' })}
        </p>
      ) : (
        <ol className="space-y-2">
          {versions.map((row) => {
            const selectable = Boolean(onSelectVersion)
            const selected = selectedVersion != null && row.version === selectedVersion
            const content = (
              <>
                <div className="flex flex-wrap items-center gap-1.5">
                  <span className="text-sm font-semibold text-surface-ink">v{row.version}</span>
                  <StatusBadge tone={sagaStatusTone(row.status)} label={sagaStatusLabel(row.status, t)} size="sm" />
                  {row.active && (
                    <Badge tone="success" size="sm">{t('sm.active')}</Badge>
                  )}
                  {row.rollbackOfVersion != null && (
                    <Badge tone="info" size="sm">
                      {t('sd.rollbackOf', { version: row.rollbackOfVersion, defaultValue: 'rollback of v{{version}}' })}
                    </Badge>
                  )}
                </div>
                {row.sagaName && (
                  <div className="text-xs text-surface-ink">{row.sagaName}</div>
                )}
                {row.description && (
                  <div className="text-xs text-surface-muted break-words">{row.description}</div>
                )}
                <dl className="grid grid-cols-1 gap-1 text-xs text-surface-muted">
                  <div className="flex items-center gap-1.5">
                    <User className="w-3 h-3 shrink-0" aria-hidden="true" />
                    <span>
                      {t('sd.versionCreated', {
                        by: row.createdBy || '—',
                        at: formatDateTime(row.createdAt),
                        defaultValue: 'Created by {{by}} at {{at}}',
                      })}
                    </span>
                  </div>
                  {row.validatedBy && (
                    <div className="flex items-center gap-1.5">
                      <CheckCircle2 className="w-3 h-3 shrink-0" aria-hidden="true" />
                      <span>
                        {t('sd.versionValidated', {
                          by: row.validatedBy,
                          at: formatDateTime(row.validatedAt),
                          defaultValue: 'Validated by {{by}} at {{at}}',
                        })}
                      </span>
                    </div>
                  )}
                  {row.approvedBy && (
                    <div className="flex items-center gap-1.5">
                      <CheckCircle2 className="w-3 h-3 shrink-0" aria-hidden="true" />
                      <span>
                        {t('sd.versionApproved', {
                          by: row.approvedBy,
                          at: formatDateTime(row.approvedAt),
                          defaultValue: 'Approved by {{by}} at {{at}}',
                        })}
                      </span>
                    </div>
                  )}
                  {row.activatedBy && (
                    <div className="flex items-center gap-1.5">
                      <GitCommit className="w-3 h-3 shrink-0" aria-hidden="true" />
                      <span>
                        {t('sd.versionActivated', {
                          by: row.activatedBy,
                          at: formatDateTime(row.activatedAt),
                          defaultValue: 'Activated by {{by}} at {{at}}',
                        })}
                      </span>
                    </div>
                  )}
                  {row.updatedAt && (
                    <div className="flex items-center gap-1.5">
                      <Clock className="w-3 h-3 shrink-0" aria-hidden="true" />
                      <span>{formatDateTime(row.updatedAt)}</span>
                    </div>
                  )}
                </dl>
                {row.approvalComment && (
                  <div className="text-xs text-surface-secondary break-words">
                    {t('sd.approvalCommentLabel', { defaultValue: 'Approval comment' })}: {row.approvalComment}
                  </div>
                )}
                {row.contentHash && (
                  <div className="text-xs font-mono text-surface-muted truncate" title={row.contentHash}>
                    sha256:{row.contentHash.slice(0, 16)}…
                  </div>
                )}
              </>
            )
            return (
              <li key={`${row.version}-${row.id ?? ''}`}>
                {selectable ? (
                  <button
                    type="button"
                    aria-pressed={selected}
                    onClick={() => onSelectVersion?.(row)}
                    className={`w-full text-left rounded-md border p-3 space-y-1.5 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                      selected
                        ? 'border-primary-500 bg-status-info-bg/60'
                        : 'border-surface-border bg-surface-card hover:bg-surface-subtle/60'
                    }`}
                  >
                    {content}
                  </button>
                ) : (
                  <div
                    className={`rounded-md border p-3 space-y-1.5 ${
                      selected ? 'border-primary-500 bg-status-info-bg/60' : 'border-surface-border bg-surface-card'
                    }`}
                  >
                    {content}
                  </div>
                )}
              </li>
            )
          })}
        </ol>
      )}
    </div>
  )
}
