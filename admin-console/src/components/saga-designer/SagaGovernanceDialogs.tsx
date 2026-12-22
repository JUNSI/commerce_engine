import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertCircle, AlertTriangle, PlayCircle } from 'lucide-react'
import { sagaApi } from '@/services/api'
import type { SagaDefinitionVersionRow, SagaDryRunResult, SagaImpact } from '@/types/saga'
import { useToast } from '@/contexts/ToastContext'
import Dialog from '@/components/ui/Dialog'
import Button from '@/components/ui/Button'
import TextArea from '@/components/ui/TextArea'
import Select from '@/components/ui/Select'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import PageState from '@/components/PageState'
import {
  extractBackendValidationErrors,
  formatSagaError,
  parseJsonObjectText,
  sagaStatusLabel,
  sagaStatusTone,
} from './sagaMeta'

function invalidateSagaQueries(qc: ReturnType<typeof useQueryClient>, sagaType: string) {
  void qc.invalidateQueries({ queryKey: ['saga-definitions-list'] })
  void qc.invalidateQueries({ queryKey: ['saga-definition', sagaType] })
  void qc.invalidateQueries({ queryKey: ['saga-definition-viewer', sagaType] })
  void qc.invalidateQueries({ queryKey: ['saga-definition-versions', sagaType] })
  void qc.invalidateQueries({ queryKey: ['saga-definition-impact', sagaType] })
}

function InlineError({ message }: { message: string | null }) {
  if (!message) return null
  return (
    <div
      className="flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg p-3 text-xs text-status-error"
      role="alert"
    >
      <AlertCircle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
      <span className="break-words">{message}</span>
    </div>
  )
}

// ---------------------------------------------------------------------------
// Deactivate / delete with impact guard
// ---------------------------------------------------------------------------

interface SagaDeactivateDialogProps {
  open: boolean
  sagaType: string
  sagaName?: string
  onClose: () => void
  onDeactivated: (result: Record<string, unknown>) => void
}

export function SagaDeactivateDialog({
  open,
  sagaType,
  sagaName,
  onClose,
  onDeactivated,
}: SagaDeactivateDialogProps) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const { showToast } = useToast()
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    setError(null)
  }, [open, sagaType])

  const impactQuery = useQuery({
    queryKey: ['saga-definition-impact', sagaType],
    queryFn: () => sagaApi.definitionImpact(sagaType) as Promise<SagaImpact>,
    enabled: open && Boolean(sagaType),
    retry: false,
  })

  const deleteMut = useMutation({
    mutationFn: () => sagaApi.deleteDefinition(sagaType) as Promise<Record<string, unknown>>,
    onSuccess: (result) => {
      invalidateSagaQueries(qc, sagaType)
      showToast(
        t('sm.deactivateSuccess', {
          defaultValue: 'Saga definition deactivated; runtime baseline preserved',
        }),
        'success',
      )
      onDeactivated(result || {})
    },
    onError: (mutationError) => {
      setError(formatSagaError(mutationError, t, 'sm.deleteFailed'))
      void qc.invalidateQueries({ queryKey: ['saga-definition-impact', sagaType] })
    },
  })

  const impact = impactQuery.data
  const activeCount = typeof impact?.activeInstanceCount === 'number' ? impact.activeInstanceCount : 0
  const blockedByInstances = Boolean(impact && activeCount > 0)
  const byStatus = impact?.activeInstancesByStatus || {}
  const busy = deleteMut.isPending

  const handleConfirm = () => {
    setError(null)
    if (blockedByInstances) return
    deleteMut.mutate()
  }

  return (
    <Dialog
      open={open}
      onClose={() => {
        if (!busy) onClose()
      }}
      title={t('sm.deactivateTitle', { defaultValue: 'Deactivate Saga definition' })}
      description={t('sd.deactivateDialogDesc', {
        defaultValue: 'Deactivate or archive this Saga definition. Active runtime behavior is preserved via the previous version or classpath baseline.',
      })}
      size="md"
      role="alertdialog"
      busy={busy}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={busy}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="danger"
            onClick={handleConfirm}
            loading={busy}
            disabled={busy || impactQuery.isLoading || blockedByInstances}
          >
            {t('sm.deactivate', { defaultValue: 'Deactivate' })}
          </Button>
        </>
      }
    >
      <div className="space-y-3 text-sm">
        <dl className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs">
          <div className="flex gap-2">
            <dt className="text-surface-muted shrink-0">{t('sm.sagaName')}:</dt>
            <dd className="text-surface-ink font-medium break-words">{sagaName || sagaType}</dd>
          </div>
          <div className="flex gap-2">
            <dt className="text-surface-muted shrink-0">{t('sm.sagaType')}:</dt>
            <dd className="font-mono text-surface-ink break-all">{sagaType}</dd>
          </div>
        </dl>

        {impactQuery.isLoading && (
          <PageState state="loading" title={t('sd.impactLoading', { defaultValue: 'Checking active instances' })} compact />
        )}

        {impactQuery.isError && (
          <div className="space-y-1.5">
            <InlineError message={formatSagaError(impactQuery.error, t, 'sd.impactLoadFailed')} />
            <p className="text-xs text-surface-muted">
              {t('sd.impactUnknownNote', {
                defaultValue: 'Impact could not be loaded; the server will still reject deactivation when active instances exist.',
              })}
            </p>
            <button type="button" className="text-xs underline font-medium text-status-info" onClick={() => void impactQuery.refetch()}>
              {t('common.retry')}
            </button>
          </div>
        )}

        {impact && (
          <div className="space-y-2 rounded-md border border-surface-border p-3" role="group" aria-label={t('sd.impactTitle', { defaultValue: 'Runtime impact' })}>
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone={activeCount > 0 ? 'warning' : 'success'} size="sm">
                {t('sd.activeInstances', { count: activeCount, defaultValue: '{{count}} active instance(s)' })}
              </Badge>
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
                  <Badge key={status} tone="warning" size="sm">{status}: {value}</Badge>
                ))}
              </div>
            )}
            {blockedByInstances ? (
              <p className="flex items-start gap-1.5 text-xs text-status-warning" role="status">
                <AlertTriangle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
                {t('sm.deactivateBlockedActive', {
                  count: activeCount,
                  defaultValue: 'Cannot deactivate: {{count}} active saga instance(s) still depend on this definition',
                })}
              </p>
            ) : (
              <p className="text-xs text-surface-muted">
                {t('sd.deactivateSafeNote', {
                  defaultValue: 'No active instances depend on this definition. The previous version or baseline remains available at runtime.',
                })}
              </p>
            )}
          </div>
        )}

        <InlineError message={error} />
      </div>
    </Dialog>
  )
}

// ---------------------------------------------------------------------------
// Approve (separate duties enforced by backend)
// ---------------------------------------------------------------------------

interface SagaApproveDialogProps {
  open: boolean
  sagaType: string
  version?: number | null
  onClose: () => void
  onApproved: (result: Record<string, unknown>) => void
}

export function SagaApproveDialog({ open, sagaType, version, onClose, onApproved }: SagaApproveDialogProps) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const { showToast } = useToast()
  const [comment, setComment] = useState('')
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    setComment('')
    setError(null)
  }, [open, sagaType, version])

  const approveMut = useMutation({
    mutationFn: () =>
      sagaApi.approveDefinition(sagaType, {
        version: version ?? undefined,
        comment: comment.trim(),
      }) as Promise<Record<string, unknown>>,
    onSuccess: (result) => {
      invalidateSagaQueries(qc, sagaType)
      showToast(t('sd.approveSuccess', { defaultValue: 'Saga draft approved' }), 'success')
      onApproved(result || {})
    },
    onError: (mutationError) => setError(formatSagaError(mutationError, t, 'sd.approveFailed')),
  })

  const handleApprove = () => {
    setError(null)
    if (!comment.trim()) {
      setError(t('sd.approvalCommentRequired', { defaultValue: 'Approval comment is required' }))
      return
    }
    approveMut.mutate()
  }

  return (
    <Dialog
      open={open}
      onClose={() => {
        if (!approveMut.isPending) onClose()
      }}
      title={t('sd.approveTitle', { defaultValue: 'Approve Saga definition' })}
      description={t('sd.approveSoDHint', {
        defaultValue: 'Approval is recorded with the current user. Separation of duties is enforced: the creator cannot approve their own draft.',
      })}
      size="md"
      busy={approveMut.isPending}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={approveMut.isPending}>
            {t('common.cancel')}
          </Button>
          <Button onClick={handleApprove} loading={approveMut.isPending} disabled={approveMut.isPending}>
            {t('sd.approve', { defaultValue: 'Approve' })}
          </Button>
        </>
      }
    >
      <div className="space-y-3">
        <dl className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs">
          <div className="flex gap-2">
            <dt className="text-surface-muted shrink-0">{t('sm.sagaType')}:</dt>
            <dd className="font-mono text-surface-ink break-all">{sagaType}</dd>
          </div>
          {version != null && (
            <div className="flex gap-2">
              <dt className="text-surface-muted shrink-0">{t('sm.version')}:</dt>
              <dd className="text-surface-ink">v{version}</dd>
            </div>
          )}
        </dl>
        <TextArea
          label={t('sd.approvalComment', { defaultValue: 'Approval comment' })}
          value={comment}
          onChange={(event) => {
            setComment(event.target.value)
            setError(null)
          }}
          rows={3}
          required
          placeholder={t('sd.approvalCommentPlaceholder', { defaultValue: 'Describe why this version is approved' })}
          error={error && !comment.trim() ? error : undefined}
        />
        {error && comment.trim() && <InlineError message={error} />}
      </div>
    </Dialog>
  )
}

// ---------------------------------------------------------------------------
// Rollback
// ---------------------------------------------------------------------------

interface SagaRollbackDialogProps {
  open: boolean
  sagaType: string
  activeVersion?: number | null
  onClose: () => void
  onRolledBack: (result: Record<string, unknown>) => void
}

export function SagaRollbackDialog({
  open,
  sagaType,
  activeVersion,
  onClose,
  onRolledBack,
}: SagaRollbackDialogProps) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const { showToast } = useToast()
  const [targetVersion, setTargetVersion] = useState('')
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    setTargetVersion('')
    setError(null)
  }, [open, sagaType, activeVersion])

  const versionsQuery = useQuery({
    queryKey: ['saga-definition-versions', sagaType],
    queryFn: () => sagaApi.definitionVersions(sagaType) as Promise<SagaDefinitionVersionRow[]>,
    enabled: open && Boolean(sagaType),
    retry: false,
  })

  const candidates = useMemo(() => {
    const versions = Array.isArray(versionsQuery.data) ? versionsQuery.data : []
    return versions.filter(
      (row) =>
        row.version !== activeVersion &&
        ['ACTIVE', 'SUPERSEDED', 'INACTIVE'].includes(String(row.status || '').toUpperCase()),
    )
  }, [versionsQuery.data, activeVersion])

  const effectiveTarget =
    targetVersion && candidates.some((row) => String(row.version) === targetVersion)
      ? targetVersion
      : candidates[0]
        ? String(candidates[0].version)
        : ''

  const rollbackMut = useMutation({
    mutationFn: (version: number) =>
      sagaApi.rollbackDefinition(sagaType, { targetVersion: version }) as Promise<Record<string, unknown>>,
    onSuccess: (result) => {
      invalidateSagaQueries(qc, sagaType)
      showToast(
        t('sd.rollbackSuccess', {
          version: effectiveTarget,
          defaultValue: 'Rolled back to version {{version}} as a new active version',
        }),
        'success',
      )
      onRolledBack(result || {})
    },
    onError: (mutationError) => setError(formatSagaError(mutationError, t, 'sd.rollbackFailed')),
  })

  const handleRollback = () => {
    setError(null)
    if (!effectiveTarget) return
    rollbackMut.mutate(Number(effectiveTarget))
  }

  return (
    <Dialog
      open={open}
      onClose={() => {
        if (!rollbackMut.isPending) onClose()
      }}
      title={t('sd.rollbackTitle', { defaultValue: 'Rollback Saga definition' })}
      description={t('sd.rollbackDesc', {
        defaultValue: 'Rollback activates a previously published version as a new immutable active version. The current active snapshot is retained in history.',
      })}
      size="md"
      role="alertdialog"
      busy={rollbackMut.isPending}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={rollbackMut.isPending}>
            {t('common.cancel')}
          </Button>
          <Button
            variant="danger"
            onClick={handleRollback}
            loading={rollbackMut.isPending}
            disabled={rollbackMut.isPending || versionsQuery.isLoading || !effectiveTarget}
          >
            {t('sd.rollback', { defaultValue: 'Rollback' })}
          </Button>
        </>
      }
    >
      <div className="space-y-3">
        <dl className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs">
          <div className="flex gap-2">
            <dt className="text-surface-muted shrink-0">{t('sm.sagaType')}:</dt>
            <dd className="font-mono text-surface-ink break-all">{sagaType}</dd>
          </div>
          <div className="flex gap-2">
            <dt className="text-surface-muted shrink-0">{t('sd.currentActiveVersion', { defaultValue: 'Current active version' })}:</dt>
            <dd className="text-surface-ink">{activeVersion != null ? `v${activeVersion}` : '—'}</dd>
          </div>
        </dl>

        {versionsQuery.isLoading && (
          <PageState state="loading" title={t('common.loadingTitle')} description={t('common.loadingDesc')} compact />
        )}
        {versionsQuery.isError && (
          <PageState
            state="error"
            title={t('sd.versionsLoadFailed', { defaultValue: 'Failed to load version history' })}
            description={formatSagaError(versionsQuery.error, t, 'sd.loadFailed')}
            onRetry={() => void versionsQuery.refetch()}
            compact
          />
        )}
        {!versionsQuery.isLoading && !versionsQuery.isError && candidates.length === 0 && (
          <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning" role="status">
            {t('sd.noRollbackTarget', { defaultValue: 'No previous published version is available for rollback.' })}
          </div>
        )}
        {candidates.length > 0 && (
          <Select
            label={t('sd.rollbackTarget', { defaultValue: 'Target version' })}
            value={effectiveTarget}
            onChange={(value) => {
              setTargetVersion(value)
              setError(null)
            }}
            options={candidates.map((row) => ({
              value: String(row.version),
              label: `v${row.version} · ${sagaStatusLabel(row.status, t)}${
                row.createdBy ? ` · ${row.createdBy}` : ''
              }`,
            }))}
            disabled={rollbackMut.isPending}
          />
        )}
        {error && <InlineError message={error} />}
      </div>
    </Dialog>
  )
}

// ---------------------------------------------------------------------------
// Dry-run
// ---------------------------------------------------------------------------

interface SagaDryRunDialogProps {
  open: boolean
  sagaType: string
  version?: number | null
  onClose: () => void
}

export function SagaDryRunDialog({ open, sagaType, version, onClose }: SagaDryRunDialogProps) {
  const { t } = useTranslation()
  const [payloadText, setPayloadText] = useState('{}')
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<SagaDryRunResult | null>(null)

  useEffect(() => {
    if (open) {
      setPayloadText('{}')
      setError(null)
      setResult(null)
    }
  }, [open, sagaType, version])

  const dryRunMut = useMutation({
    mutationFn: (payload: Record<string, unknown>) =>
      sagaApi.dryRunDefinition(sagaType, { version: version ?? undefined, payload }) as Promise<SagaDryRunResult>,
    onSuccess: (data) => {
      setResult(data || {})
      setError(null)
    },
    onError: (mutationError) => {
      setResult(null)
      const structured = extractBackendValidationErrors(mutationError)
      const base = formatSagaError(mutationError, t, 'sd.dryRunFailed')
      setError(structured.length > 0 ? `${base}: ${structured.map((entry) => entry.message).join('; ')}` : base)
    },
  })

  const handleRun = () => {
    setError(null)
    setResult(null)
    const parsed = parseJsonObjectText(payloadText)
    if (parsed.error || !parsed.value) {
      setError(t('sd.payloadInvalid', { message: parsed.error || '', defaultValue: 'Invalid payload JSON: {{message}}' }))
      return
    }
    dryRunMut.mutate(parsed.value)
  }

  const orderingValid = !result?.errors || result.errors.length === 0

  return (
    <Dialog
      open={open}
      onClose={() => {
        if (!dryRunMut.isPending) onClose()
      }}
      title={t('sd.dryRunTitle', { defaultValue: 'Dry-run saved version' })}
      description={t('sd.dryRunDesc', {
        defaultValue: 'Runs the saved version against a sample payload without changing runtime state.',
      })}
      size="lg"
      busy={dryRunMut.isPending}
      footer={
        <>
          <Button variant="secondary" onClick={onClose} disabled={dryRunMut.isPending}>
            {t('common.close')}
          </Button>
          <Button onClick={handleRun} loading={dryRunMut.isPending} disabled={dryRunMut.isPending}>
            <PlayCircle className="w-4 h-4" aria-hidden="true" />
            {t('sd.dryRun', { defaultValue: 'Dry-run' })}
          </Button>
        </>
      }
    >
      <div className="space-y-3">
        <dl className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs">
          <div className="flex gap-2">
            <dt className="text-surface-muted shrink-0">{t('sm.sagaType')}:</dt>
            <dd className="font-mono text-surface-ink break-all">{sagaType}</dd>
          </div>
          {version != null && (
            <div className="flex gap-2">
              <dt className="text-surface-muted shrink-0">{t('sm.version')}:</dt>
              <dd className="text-surface-ink">v{version}</dd>
            </div>
          )}
        </dl>
        <TextArea
          label={t('sd.dryRunPayload', { defaultValue: 'Sample payload (JSON object)' })}
          value={payloadText}
          onChange={(event) => setPayloadText(event.target.value)}
          rows={5}
          className="font-mono text-xs"
        />
        <InlineError message={error} />

        {result && (
          <div className="space-y-2 rounded-md border border-surface-border bg-surface-card p-3" role="status">
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone={result.valid === false ? 'danger' : 'success'} size="sm">
                {result.valid === false
                  ? t('sd.dryRunInvalid', { defaultValue: 'Invalid' })
                  : t('sd.dryRunValid', { defaultValue: 'Valid definition' })}
              </Badge>
              <Badge tone={result.canProceed ? 'success' : 'warning'} size="sm">
                {result.canProceed
                  ? t('sd.canProceed', { defaultValue: 'Can proceed' })
                  : t('sd.cannotProceed', { defaultValue: 'Cannot proceed' })}
              </Badge>
              {result.status && (
                <StatusBadge tone={sagaStatusTone(result.status)} label={sagaStatusLabel(result.status, t)} size="sm" />
              )}
            </div>
            {Array.isArray(result.predictedSteps) && result.predictedSteps.length > 0 && (
              <div>
                <div className="text-xs font-medium text-surface-secondary mb-1">
                  {t('sd.predictedSteps', { defaultValue: 'Predicted steps' })}
                </div>
                <ol className="list-decimal list-inside space-y-0.5 text-xs text-surface-ink">
                  {result.predictedSteps.map((step, index) => (
                    <li key={`${step}-${index}`} className="break-words">{step}</li>
                  ))}
                </ol>
              </div>
            )}
            {Array.isArray(result.risks) && result.risks.length > 0 && (
              <div>
                <div className="text-xs font-medium text-surface-secondary mb-1">
                  {t('sd.risks', { defaultValue: 'Risks' })}
                </div>
                <ul className="list-disc list-inside space-y-0.5 text-xs text-status-warning">
                  {result.risks.map((risk, index) => (
                    <li key={`${risk}-${index}`} className="break-words">{risk}</li>
                  ))}
                </ul>
              </div>
            )}
            {!orderingValid && result.errors && (
              <ul className="text-xs text-status-error space-y-0.5">
                {result.errors.map((entry, index) => (
                  <li key={index}>{entry.field ? `${entry.field}: ` : ''}{entry.message || entry.code}</li>
                ))}
              </ul>
            )}
          </div>
        )}
      </div>
    </Dialog>
  )
}
