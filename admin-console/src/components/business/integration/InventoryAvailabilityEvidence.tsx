import { useEffect, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, Database, FlaskConical, Info, PackageSearch, RefreshCw, ShieldAlert } from 'lucide-react'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import StatusBadge from '@/components/ui/StatusBadge'
import { integrationApi, isStaleError, type ApiWorkspaceScope } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import {
  availabilityPresentation,
  availabilityRetryable,
  sourceBadgeTone,
  sourceKind,
  type SourceKind,
} from './integrationUtils'

interface InventoryAvailabilityEvidenceProps {
  sku: string
  quantity: number
  channel: string
  nodeCode: string
  sellingEntityId?: string
  workspaceScope?: ApiWorkspaceScope
  resetKey?: string
}

interface AvailabilityQueryPayload {
  sku: string
  quantity: number
  channel: string
  nodeCode: string
  sellingEntityId?: string
}

function ResultField({ label, children, testId }: { label: string; children: React.ReactNode; testId?: string }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 break-words text-xs text-surface-ink" data-testid={testId}>{children}</dd>
    </div>
  )
}

export default function InventoryAvailabilityEvidence({
  sku,
  quantity,
  channel,
  nodeCode,
  sellingEntityId,
  workspaceScope,
  resetKey,
}: InventoryAvailabilityEvidenceProps) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canQuery = usePermission('ic:adapter:availability')
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState<any | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [cacheLoading, setCacheLoading] = useState(false)
  const [cacheResult, setCacheResult] = useState<any | null>(null)
  const [cacheError, setCacheError] = useState<string | null>(null)
  const [lastPayload, setLastPayload] = useState<AvailabilityQueryPayload | null>(null)
  const lastPayloadRef = useRef<AvailabilityQueryPayload | null>(null)
  const querySeqRef = useRef(0)
  const cacheSeqRef = useRef(0)
  const mountedRef = useRef(true)
  const effectiveResetKey = resetKey || `${sku}|${quantity}|${channel}|${nodeCode}|${sellingEntityId || ''}`

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  useEffect(() => {
    querySeqRef.current += 1
    cacheSeqRef.current += 1
    setLoading(false)
    setResult(null)
    setError(null)
    setLastPayload(null)
    lastPayloadRef.current = null
    setCacheLoading(false)
    setCacheResult(null)
    setCacheError(null)
  }, [effectiveResetKey])

  const trimmedSku = sku.trim()
  const disabled = !trimmedSku || !canQuery

  const readCachedProjection = async (payload: AvailabilityQueryPayload) => {
    const seq = ++cacheSeqRef.current
    setCacheLoading(true)
    setCacheError(null)
    try {
      const cached = await integrationApi.cachedSellable({
        sku: payload.sku,
        channel: payload.channel,
        nodeCode: payload.nodeCode,
        ...(payload.sellingEntityId ? { sellingEntityId: payload.sellingEntityId } : {}),
      }, workspaceScope)
      if (!mountedRef.current || seq !== cacheSeqRef.current) return
      setCacheResult(cached || null)
    } catch (err: any) {
      if (!mountedRef.current || seq !== cacheSeqRef.current || isStaleError(err)) return
      setCacheResult(null)
      if (err?.response?.status === 404) {
        setCacheError(t('commerce.availabilityCacheMissing'))
      } else {
        setCacheError(apiErrorMessage(err, t, 'commerce.availabilityCacheReadFailed'))
      }
    } finally {
      if (mountedRef.current && seq === cacheSeqRef.current) setCacheLoading(false)
    }
  }

  const executeQuery = async (payload: AvailabilityQueryPayload) => {
    if (disabled) return
    const seq = ++querySeqRef.current
    setLoading(true)
    setError(null)
    setLastPayload(payload)
    lastPayloadRef.current = payload
    setCacheResult(null)
    setCacheError(null)
    try {
      // Never send a client simulation override: the bound OMS/connector path is authoritative.
      const response = await integrationApi.availability({
        sku: payload.sku,
        quantity: payload.quantity,
        channel: payload.channel,
        nodeCode: payload.nodeCode,
        ...(payload.sellingEntityId ? { sellingEntityId: payload.sellingEntityId } : {}),
      }, workspaceScope)
      if (!mountedRef.current || seq !== querySeqRef.current) return
      setResult(response || null)
      void qc.invalidateQueries({ queryKey: ['ic-operations'] })
      void qc.invalidateQueries({ queryKey: ['ic-landscape'] })
      if (response && (response.cacheable === true || response.projectionId != null)) {
        void readCachedProjection(payload)
      }
    } catch (err: any) {
      if (isStaleError(err)) return
      if (!mountedRef.current || seq !== querySeqRef.current) return
      setResult(null)
      setError(apiErrorMessage(err, t, 'commerce.availabilityQueryFailed'))
    } finally {
      if (mountedRef.current && seq === querySeqRef.current) setLoading(false)
    }
  }

  const handleQuery = () => {
    if (disabled) return
    const payload: AvailabilityQueryPayload = {
      sku: trimmedSku,
      quantity: Math.max(1, Math.floor(quantity || 1)),
      channel: channel || 'web',
      nodeCode: nodeCode.trim() || 'DEFAULT',
      ...(sellingEntityId?.trim() ? { sellingEntityId: sellingEntityId.trim() } : {}),
    }
    void executeQuery(payload)
  }

  const handleRetry = () => {
    if (lastPayloadRef.current) void executeQuery(lastPayloadRef.current)
  }

  const status = result ? String(result.status || 'UNKNOWN').toUpperCase() : ''
  const presentation = result ? availabilityPresentation(status) : null
  const retryable = result ? availabilityRetryable(result) : false
  const resultSourceKind: SourceKind = result
    ? sourceKind({
        source: result.source,
        simulated: typeof result.simulated === 'boolean' ? result.simulated : undefined,
      })
    : 'unverified'
  const cacheMismatch = Boolean(cacheResult && result && (
    (cacheResult.source && result.source && String(cacheResult.source) !== String(result.source))
    || (cacheResult.version && result.version && String(cacheResult.version) !== String(result.version))
    || (cacheResult.connectorId && result.connectorId && String(cacheResult.connectorId) !== String(result.connectorId))
  ))
  const yesNo = (value: unknown) => value === true ? t('common.yes') : value === false ? t('common.no') : '-'
  const meaningClass = !presentation
    ? ''
    : presentation.tone === 'success'
      ? 'border-status-success-border bg-status-success-bg text-status-success'
      : presentation.tone === 'warning'
        ? 'border-status-warning-border bg-status-warning-bg text-status-warning'
        : presentation.tone === 'danger'
          ? 'border-status-error-border bg-status-error-bg text-status-error'
          : 'border-surface-border bg-surface-subtle text-surface-secondary'

  return (
    <section
      aria-labelledby="sales-availability-title"
      data-testid="inventory-availability-panel"
      className="space-y-3 rounded-md border border-surface-border bg-surface-card p-3 text-xs"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex min-w-0 flex-wrap items-center gap-2">
          <PackageSearch className="h-4 w-4 shrink-0 text-status-info" aria-hidden="true" />
          <h4 id="sales-availability-title" className="text-[13px] font-semibold text-surface-ink">
            {t('commerce.inventoryAvailability')}
          </h4>
          <Badge tone="default" size="sm">{t('commerce.availabilityNoPromiseBadge')}</Badge>
        </div>
        <Button
          type="button"
          id="sales-check-availability"
          size="sm"
          variant="secondary"
          loading={loading}
          disabled={disabled || loading}
          onClick={handleQuery}
          title={!canQuery ? t('commerce.availabilityPermissionRequired') : undefined}
        >
          {!loading && <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
          {loading ? t('common.processing') : t('commerce.checkAvailability')}
        </Button>
      </div>
      <p className="flex items-start gap-1.5 leading-relaxed text-surface-muted">
        <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
        <span>{t('commerce.availabilityHint')}</span>
      </p>
      {!canQuery && (
        <div role="note" className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-status-warning">
          <ShieldAlert className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          <span>{t('commerce.availabilityPermissionRequired')}</span>
        </div>
      )}

      {error && (
        <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-status-error">
          <span className="flex items-start gap-1.5">
            <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            {error}
          </span>
          {lastPayload && (
            <button type="button" onClick={handleRetry} disabled={loading} className="underline disabled:opacity-60">
              {t('common.retry')}
            </button>
          )}
        </div>
      )}

      {result && presentation && (
        <div data-testid="availability-result" className="space-y-3 rounded-md border border-surface-border bg-surface-page p-3">
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge tone={presentation.tone} label={t(presentation.statusKey, { defaultValue: status })} size="sm" />
            <Badge tone={sourceBadgeTone(resultSourceKind)} size="sm">
              {resultSourceKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
              {resultSourceKind === 'simulated'
                ? t('integration.simulated')
                : resultSourceKind === 'live'
                  ? t('integration.live')
                  : t('integration.sourceUnverified')}
            </Badge>
            <span className="font-mono text-surface-secondary" data-testid="availability-connector">
              {result.connectorName || result.connectorId || '-'} v{result.version || '-'}
            </span>
            {retryable && (
              <button type="button" onClick={handleRetry} disabled={loading} data-testid="availability-retry" className="ml-auto inline-flex items-center gap-1 underline disabled:opacity-60">
                <RefreshCw className="h-3 w-3" aria-hidden="true" /> {t('commerce.availabilityRetry')}
              </button>
            )}
          </div>
          <div className={`rounded-md border px-3 py-2 font-medium ${meaningClass}`}>
            {t(presentation.meaningKey, { defaultValue: presentation.meaningDefault })}
          </div>

          <dl className="grid grid-cols-1 gap-x-3 gap-y-2 sm:grid-cols-2 xl:grid-cols-4">
            <ResultField label={t('commerce.sku')}>{result.sku || '-'}</ResultField>
            <ResultField label={t('commerce.quantity')}>{result.quantity ?? '-'}</ResultField>
            <ResultField label={t('commerce.channel')}>{result.channel || '-'}</ResultField>
            <ResultField label={t('commerce.availabilityNode')}>{result.nodeCode || '-'}</ResultField>
            <ResultField label={t('commerce.availabilitySource')} testId="availability-source">
              <span className="font-mono">{result.source || '-'}</span>
            </ResultField>
            <ResultField label={t('commerce.availabilityVersion')} testId="availability-version">{result.version || '-'}</ResultField>
            <ResultField label={t('commerce.availabilityMappedFrom')}>{result.mappedFrom || '-'}</ResultField>
            <ResultField label={t('commerce.availabilityInstance')}>
              <span className="font-mono">{result.instanceId || '-'}</span>
            </ResultField>
            <ResultField label={t('commerce.availabilitySellingEntity')}>{result.sellingEntityId || '-'}</ResultField>
            <ResultField label={t('commerce.availabilityObservedAt')}>{result.observedAt ? formatDateTime(result.observedAt) : '-'}</ResultField>
            <ResultField label={t('commerce.availabilityValidUntil')}>{result.expiresAt ? formatDateTime(result.expiresAt) : '-'}</ResultField>
            <ResultField label={t('commerce.availabilityInventoryPromise')}>{yesNo(result.inventoryPromise)}</ResultField>
          </dl>

          <details className="rounded-md border border-surface-border bg-surface-card px-3 py-2 text-surface-secondary">
            <summary className="cursor-pointer font-medium text-surface-ink">{t('commerce.availabilityTechnical')}</summary>
            <dl className="mt-2 grid grid-cols-1 gap-x-3 gap-y-2 sm:grid-cols-2 xl:grid-cols-4">
              <ResultField label={t('commerce.availabilityOperationOutcome')}>
                {result.operationStatus || '-'} · {yesNo(result.operationSucceeded)}
              </ResultField>
              <ResultField label={t('commerce.availabilityExplicitReject')}>{yesNo(result.explicitReject)}</ResultField>
              <ResultField label={t('commerce.availabilityRetryable')}>{yesNo(typeof result.retryable === 'boolean' ? result.retryable : retryable)}</ResultField>
              <ResultField label={t('commerce.availabilityCacheable')}>{yesNo(result.cacheable)}</ResultField>
              <ResultField label={t('commerce.availabilityAllocationImplemented')}>{yesNo(result.allocationImplemented)}</ResultField>
              <ResultField label={t('commerce.availabilityProjectionId')}>{result.projectionId ?? '-'}</ResultField>
              {result.message && (
                <ResultField label={t('commerce.availabilityMessage')}>{String(result.message)}</ResultField>
              )}
            </dl>
          </details>

          {(result.cacheable || result.projectionId != null || cacheResult || cacheError) && (
            <div className="space-y-2 rounded-md border border-surface-border bg-surface-card p-3" data-testid="availability-cache">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-1.5 font-semibold text-surface-secondary">
                  <Database className="h-3.5 w-3.5" aria-hidden="true" />
                  {t('commerce.availabilityCache')}
                </div>
                {lastPayload && (
                  <Button
                    type="button"
                    id="sales-read-cached-availability"
                    size="sm"
                    variant="ghost"
                    loading={cacheLoading}
                    onClick={() => void readCachedProjection(lastPayload)}
                  >
                    {t('commerce.availabilityReadCache')}
                  </Button>
                )}
              </div>
              {cacheMismatch && (
                <div data-testid="availability-cache-mismatch" role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-status-warning">
                  {t('commerce.availabilityCacheMismatch', {
                    cachedSource: cacheResult.source || '-',
                    cachedVersion: cacheResult.version || '-',
                    currentSource: result.source || '-',
                    currentVersion: result.version || '-',
                  })}
                </div>
              )}
              {cacheError ? (
                <p role="status" className="text-surface-muted">{cacheError}</p>
              ) : cacheResult ? (
                <dl data-testid="availability-cache-result" className="grid grid-cols-1 gap-x-3 gap-y-2 sm:grid-cols-2 xl:grid-cols-4">
                  <ResultField label={t('commerce.availabilityProjectionId')}>{cacheResult.projectionId ?? '-'}</ResultField>
                  <ResultField label={t('commerce.availabilityCacheStatus')}>{cacheResult.status || '-'}</ResultField>
                  <ResultField label={t('commerce.quantity')}>{cacheResult.quantity ?? '-'}</ResultField>
                  <ResultField label={t('commerce.availabilitySource')}>
                    <span className="font-mono">{cacheResult.source || '-'}</span>
                  </ResultField>
                  <ResultField label={t('commerce.availabilityVersion')}>{cacheResult.version || '-'}</ResultField>
                  <ResultField label={t('commerce.availabilityObservedAt')}>
                    {cacheResult.observedAt ? formatDateTime(cacheResult.observedAt) : '-'}
                  </ResultField>
                  <ResultField label={t('commerce.availabilityValidUntil')}>
                    {cacheResult.expiresAt ? formatDateTime(cacheResult.expiresAt) : '-'}
                  </ResultField>
                  <ResultField label={t('commerce.availabilityCacheSimulated')}>{yesNo(cacheResult.simulated)}</ResultField>
                </dl>
              ) : (
                <p className="text-surface-muted">{t('commerce.availabilityCachePending')}</p>
              )}
            </div>
          )}
        </div>
      )}

      {!result && lastPayload && !loading && !error && (
        <p className="text-surface-muted">{t('commerce.availabilityNoResult')}</p>
      )}
    </section>
  )
}
