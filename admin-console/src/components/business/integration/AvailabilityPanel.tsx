import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  Database,
  FlaskConical,
  Info,
  Lock,
  PackageSearch,
  RefreshCw,
  ShieldAlert,
} from 'lucide-react'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Button from '@/components/ui/Button'
import StatusBadge from '@/components/ui/StatusBadge'
import Badge from '@/components/ui/Badge'
import { integrationApi, isStaleError, type ApiWorkspaceScope } from '@/services/api'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import {
  availabilityPresentation,
  availabilityRetryable,
  sourceBadgeTone,
  sourceKind,
  type SourceKind,
} from './integrationUtils'

interface AvailabilityPanelProps {
  isGroup: boolean
  canQuery: boolean
  resetKey: string
  simulatorAllowed?: boolean
  workspaceScope?: ApiWorkspaceScope
  onAvailabilitySuccess?: () => void
}

const SIMULATE_OPTIONS = [
  'available',
  'out_of_stock',
  'timeout',
  'unavailable',
  'auth_error',
  'config_error',
  'unknown',
]

const CHANNEL_OPTIONS = ['web', 'crc', 'retail']
// R2.1 extended channels; only exposed when platform module channelsExtended is enabled.
const EXTENDED_CHANNEL_OPTIONS = ['mini_program', 'popup', 'family']

function ResultField({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 break-words text-sm text-surface-ink">{children}</dd>
    </div>
  )
}

export default function AvailabilityPanel({
  isGroup,
  canQuery,
  resetKey,
  simulatorAllowed = false,
  workspaceScope,
  onAvailabilitySuccess,
}: AvailabilityPanelProps) {
  const { t } = useTranslation()
  const [sku, setSku] = useState('RING-001')
  const [quantity, setQuantity] = useState(1)
  const [channel, setChannel] = useState('web')
  const [nodeCode, setNodeCode] = useState('DEFAULT')
  const [sellingEntityId, setSellingEntityId] = useState('')
  const [simulateResult, setSimulateResult] = useState('available')
  const [loading, setLoading] = useState(false)
  const [availability, setAvailability] = useState<any | null>(null)
  const [availabilityError, setAvailabilityError] = useState<string | null>(null)
  const [cacheLoading, setCacheLoading] = useState(false)
  const [cacheResult, setCacheResult] = useState<any | null>(null)
  const [cacheError, setCacheError] = useState<string | null>(null)
  const lastQueryRef = useRef<any | null>(null)
  const [lastQuery, setLastQuery] = useState<any | null>(null)
  const mountedRef = useRef(true)
  const querySeqRef = useRef(0)
  const cacheSeqRef = useRef(0)

  const { data: moduleAvailability } = useModuleAvailability()
  const channelsExtended = moduleAvailability?.channelsExtended === true
  const channelOptions = channelsExtended
    ? [...CHANNEL_OPTIONS, ...EXTENDED_CHANNEL_OPTIONS]
    : CHANNEL_OPTIONS

  // If the gate closes while an extended channel is selected, fall back to the base default.
  useEffect(() => {
    if (!channelOptions.includes(channel)) setChannel('web')
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [channelsExtended, channel])

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  useEffect(() => {
    querySeqRef.current += 1
    setLoading(false)
    setAvailability(null)
    setAvailabilityError(null)
    setLastQuery(null)
    setCacheResult(null)
    setCacheError(null)
    setCacheLoading(false)
    lastQueryRef.current = null
  }, [resetKey])

  const disabled = isGroup || !canQuery

  const checkCache = async (payload: any) => {
    if (!payload?.sku) return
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
      if (!mountedRef.current || seq !== cacheSeqRef.current) return
      if (isStaleError(err)) return
      setCacheResult(null)
      if (err?.response?.status === 404) {
        setCacheError(
          t('integration.cacheNoActive', {
            defaultValue: 'No active cached AVAILABLE projection for this scope (expired, absent, or invalidated by a non-available result).',
          }),
        )
      } else {
        setCacheError(apiErrorMessage(err, t, 'integration.cacheReadFailed'))
      }
    } finally {
      if (mountedRef.current && seq === cacheSeqRef.current) setCacheLoading(false)
    }
  }

  const executeQuery = async (payload: any) => {
    if (disabled) return
    const seq = ++querySeqRef.current
    setLoading(true)
    setAvailabilityError(null)
    setLastQuery(payload)
    lastQueryRef.current = payload
    try {
      const result = await integrationApi.availability(payload, workspaceScope)
      if (!mountedRef.current || seq !== querySeqRef.current) return
      setAvailability(result)
      setCacheResult(null)
      setCacheError(null)
      if (result && String(result.status || '').toUpperCase() === 'AVAILABLE' && result.cacheable) {
        void checkCache(payload)
      }
      onAvailabilitySuccess?.()
    } catch (err: any) {
      if (isStaleError(err)) return
      if (!mountedRef.current || seq !== querySeqRef.current) return
      setAvailability(null)
      const raw = String(err?.response?.data?.message || '')
      setAvailabilityError(
        /no oms connector bound/i.test(raw)
          ? t('integration.availabilityNoBound', {
              defaultValue:
                'No OMS connector is bound for this Maison workspace; bind an authorized OMS before querying availability.',
            })
          : apiErrorMessage(err, t, 'integration.availabilityFailed'),
      )
    } finally {
      if (mountedRef.current && seq === querySeqRef.current) setLoading(false)
    }
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    if (disabled) return
    const trimmedSku = sku.trim()
    if (!trimmedSku) return
    const safeQuantity = Number.isFinite(quantity) ? Math.max(1, Math.floor(quantity)) : 1
    const trimmedSellingEntity = sellingEntityId.trim()
    const payload = {
      sku: trimmedSku,
      quantity: safeQuantity,
      channel: channel.trim() || 'web',
      nodeCode: nodeCode.trim() || 'DEFAULT',
      ...(trimmedSellingEntity ? { sellingEntityId: trimmedSellingEntity } : {}),
      ...(simulatorAllowed && simulateResult && simulateResult !== 'available' ? { simulateResult } : {}),
    }
    void executeQuery(payload)
  }

  const handleRetry = () => {
    if (!lastQueryRef.current) return
    void executeQuery(lastQueryRef.current)
  }

  const result = availability
  const status = result ? String(result.status || 'UNKNOWN').toUpperCase() : ''
  const presentation = result ? availabilityPresentation(status) : null
  const retryable = result ? availabilityRetryable(result) : false
  const resultSourceKind: SourceKind =
    result
      ? sourceKind({
          source: result.source,
          simulated: typeof result.simulated === 'boolean' ? result.simulated : undefined,
        })
      : 'unverified'
  const yesNo = (value: unknown) =>
    value === true ? t('common.yes') : value === false ? t('common.no') : '-'
  const intValue = (value: unknown) =>
    typeof value === 'number' && Number.isFinite(value)
      ? value.toLocaleString()
      : value !== undefined && value !== null && value !== ''
        ? String(value)
        : '-'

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
      aria-labelledby="availability-title"
      className="space-y-4 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-2">
          <PackageSearch className="h-4 w-4 text-status-info" aria-hidden="true" />
          <h2 id="availability-title" className="text-base font-semibold text-surface-ink">
            {t('integration.availabilityTitle')}
          </h2>
          {simulatorAllowed ? (
            <Badge tone="warning" size="sm">
              <FlaskConical className="h-3 w-3" aria-hidden="true" />
              {t('integration.toolNonProd')}
            </Badge>
          ) : (
            <Badge tone="default" size="sm">
              {t('integration.simulatorDisabled', { defaultValue: 'Simulator disabled' })}
            </Badge>
          )}
        </div>
        <span className="text-xs text-surface-muted">{t('integration.noExclusivePromiseShort')}</span>
      </div>

      <p className="text-xs leading-relaxed text-surface-muted">{t('integration.availabilityHint')}</p>

      {isGroup && (
        <div
          role="note"
          className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info"
        >
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>
            {t('integration.groupReadOnlyAvailability', {
              defaultValue:
                'Group workspace is read-only. Switch to a Maison workspace to query commercial sellable availability.',
            })}
          </span>
        </div>
      )}
      {!isGroup && !canQuery && (
        <div
          role="note"
          className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning"
        >
          <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>
            {t('integration.noAvailabilityPermission', {
              defaultValue:
                'Your role does not have the ic:adapter:availability permission required to run availability queries.',
            })}
          </span>
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-3" aria-busy={loading || undefined}>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
          <Input
            id="availability-sku"
            label={t('integration.sku')}
            value={sku}
            onChange={(e) => setSku(e.target.value)}
            disabled={disabled}
            required
          />
          <Input
            id="availability-qty"
            label={t('integration.quantity')}
            type="number"
            min={1}
            value={quantity}
            onChange={(e) => setQuantity(Math.max(1, parseInt(e.target.value, 10) || 1))}
            disabled={disabled}
          />
          <Select
            id="availability-channel"
            label={t('integration.channel', { defaultValue: 'Channel' })}
            value={channel}
            onChange={setChannel}
            disabled={disabled}
            options={channelOptions.map((value) => ({
              value,
              label: t(`integration.channels.${value}`, { defaultValue: value }),
            }))}
          />
          <Input
            id="availability-node"
            label={t('integration.nodeCode', { defaultValue: 'Node Code' })}
            value={nodeCode}
            onChange={(e) => setNodeCode(e.target.value)}
            disabled={disabled}
            placeholder="DEFAULT"
          />
          <Input
            id="availability-selling-entity"
            label={t('integration.sellingEntityId', { defaultValue: 'Selling Entity' })}
            value={sellingEntityId}
            onChange={(e) => setSellingEntityId(e.target.value)}
            disabled={disabled}
            placeholder={t('integration.sellingEntityPlaceholder', {
              defaultValue: 'Default from current scope',
            })}
          />
          {simulatorAllowed ? (
            <Select
              id="availability-simulate"
              label={
                t('integration.simulateResult') +
                ` (${t('integration.toolNonProd')})`
              }
              value={simulateResult}
              onChange={setSimulateResult}
              disabled={disabled}
              options={SIMULATE_OPTIONS.map((opt) => ({
                value: opt,
                label: t(`integration.simulate.${opt}`),
              }))}
              hint={t('integration.simulatorHint', {
                defaultValue:
                  'Simulation overrides are non-production only; when disabled by runtime configuration this control is hidden and queries use the bound OMS source.',
              })}
            />
          ) : (
            <div className="rounded-md border border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-secondary">
              <div className="font-medium text-surface-ink">
                {t('integration.simulateResult')}
              </div>
              <p className="mt-1">
                {t('integration.simulatorUnavailable', {
                  defaultValue:
                    'Simulation overrides are disabled in this environment; the query always uses the bound OMS/simulated connector path returned by the runtime.',
                })}
              </p>
            </div>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button
            type="submit"
            size="md"
            variant="primary"
            loading={loading}
            disabled={disabled || !sku.trim()}
          >
            {!loading && <PackageSearch className="h-4 w-4" aria-hidden="true" />}
            {loading ? t('common.querying') : t('integration.queryAvailability')}
          </Button>
          <span className="text-xs text-surface-muted">
            {t('integration.availabilityFormHint', {
              defaultValue: 'Source, mapping and scope fields come directly from the Integration Runtime response.',
            })}
          </span>
        </div>
      </form>

      {availabilityError && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
        >
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{availabilityError}</span>
        </div>
      )}

      {result && presentation && (
        <div
          data-testid="availability-result"
          role="status"
          aria-live="polite"
          className="space-y-4 rounded-md border border-surface-border bg-surface-page p-4"
        >
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge
              tone={presentation.tone}
              label={t(presentation.statusKey, { defaultValue: status })}
              icon={presentation.icon}
            />
            <Badge tone={sourceBadgeTone(resultSourceKind)}>
              {resultSourceKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
              {resultSourceKind === 'simulated'
                ? t('integration.simulated')
                : resultSourceKind === 'live'
                  ? t('integration.live')
                  : t('integration.sourceUnverified', { defaultValue: 'Unverified' })}
            </Badge>
            <span className="text-xs text-surface-muted">
              {result.connectorName || result.connectorId || '-'} v{result.version || '-'}
            </span>
            {retryable && (
              <Button
                type="button"
                size="md"
                variant="secondary"
                className="ml-auto"
                loading={loading}
                onClick={handleRetry}
              >
                {!loading && <RefreshCw className="h-4 w-4" aria-hidden="true" />}
                {t('integration.retryQuery', { defaultValue: 'Retry Query' })}
              </Button>
            )}
          </div>

          <div className={`rounded-md border px-3 py-2 text-sm font-medium ${meaningClass}`}>
            {t(presentation.meaningKey, { defaultValue: presentation.meaningDefault })}
          </div>

          <section>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">
              {t('integration.resultSectionDecision', { defaultValue: 'Decision & Source' })}
            </h3>
            <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
              <ResultField label={t('integration.sku')}>{result.sku || '-'}</ResultField>
              <ResultField label={t('integration.quantity')}>{intValue(result.quantity)}</ResultField>
              {result.operationStatus && (
                <ResultField label={t('integration.operationOutcome', { defaultValue: 'Operation Outcome' })}>
                  {result.operationStatus} · {yesNo(result.operationSucceeded)}
                </ResultField>
              )}
              <ResultField label={t('integration.source')}>
                <span className="break-all font-mono text-xs">{result.source || '-'}</span>
              </ResultField>
              <ResultField label={t('integration.mappedFrom', { defaultValue: 'Mapped From' })}>
                {result.mappedFrom || '-'}
              </ResultField>
              <ResultField label={t('integration.connector', { defaultValue: 'Connector' })}>
                {result.connectorName || result.connectorId || '-'}
              </ResultField>
              <ResultField label={t('integration.connectorId', { defaultValue: 'Connector ID' })}>
                <span className="break-all font-mono text-xs">{result.connectorId || '-'}</span>
              </ResultField>
              <ResultField label={t('integration.version')}>{result.version || '-'}</ResultField>
              <ResultField label={t('integration.instance')}>
                <span className="break-all font-mono text-xs">{result.instanceId || '-'}</span>
              </ResultField>
            </dl>
          </section>

          <section>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">
              {t('integration.resultSectionScope', { defaultValue: 'Ownership Scope' })}
            </h3>
            <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
              <ResultField label={t('integration.tenant', { defaultValue: 'Tenant' })}>
                {result.tenantId || '-'}
              </ResultField>
              <ResultField label={t('integration.maison', { defaultValue: 'Maison' })}>
                {result.maisonId || '-'}
              </ResultField>
              <ResultField label={t('integration.market', { defaultValue: 'Market' })}>
                {result.marketId || '-'}
              </ResultField>
              <ResultField label={t('integration.sellingEntityId', { defaultValue: 'Selling Entity' })}>
                {result.sellingEntityId || '-'}
              </ResultField>
              <ResultField label={t('integration.nodeCode', { defaultValue: 'Node Code' })}>
                {result.nodeCode || '-'}
              </ResultField>
              <ResultField label={t('integration.channel', { defaultValue: 'Channel' })}>
                {result.channel || '-'}
              </ResultField>
            </dl>
          </section>

          <section>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">
              {t('integration.resultSectionTiming', { defaultValue: 'Timing' })}
            </h3>
            <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
              <ResultField label={t('integration.observedAt')}>
                {formatDateTime(result.observedAt)}
              </ResultField>
              <ResultField label={t('integration.validUntil')}>
                {formatDateTime(result.expiresAt)}
              </ResultField>
            </dl>
          </section>

          <section>
            <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">
              {t('integration.resultSectionSemantics', { defaultValue: 'Retry & Cache Semantics' })}
            </h3>
            <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
              <ResultField label={t('integration.retryable', { defaultValue: 'Retryable' })}>
                {yesNo(typeof result.retryable === 'boolean' ? result.retryable : retryable)}
              </ResultField>
              <ResultField label={t('integration.explicitReject', { defaultValue: 'Explicit Reject' })}>
                {yesNo(result.explicitReject)}
              </ResultField>
              <ResultField label={t('integration.cacheable', { defaultValue: 'Cacheable' })}>
                {yesNo(result.cacheable)}
              </ResultField>
              <ResultField label={t('integration.inventoryPromise', { defaultValue: 'Inventory Promise' })}>
                {yesNo(result.inventoryPromise)}
              </ResultField>
              <ResultField
                label={t('integration.allocationImplemented', {
                  defaultValue: 'Allocation Implemented',
                })}
              >
                {yesNo(result.allocationImplemented)}
              </ResultField>
            </dl>
          </section>

          {(result.cacheable || result.projectionId || cacheResult || cacheError) && (
            <section className="space-y-2 rounded-md border border-surface-border bg-surface-card p-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-surface-muted">
                  <Database className="h-3.5 w-3.5" aria-hidden="true" />
                  {t('integration.cacheProjectionTitle', { defaultValue: 'Cached Sellable Projection' })}
                </h3>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  loading={cacheLoading}
                  onClick={() => void checkCache(lastQueryRef.current)}
                  disabled={!lastQueryRef.current?.sku}
                >
                  {!cacheLoading && <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />}
                  {t('integration.readCache', { defaultValue: 'Read Cached Projection' })}
                </Button>
              </div>
              {cacheError ? (
                <p role="status" className="text-xs text-surface-muted">{cacheError}</p>
              ) : cacheResult ? (
                <dl className="grid grid-cols-1 gap-x-4 gap-y-2 text-xs sm:grid-cols-2 lg:grid-cols-3">
                  <ResultField label="Projection ID">{cacheResult.projectionId ?? '-'}</ResultField>
                  <ResultField label={t('integration.cacheStatus', { defaultValue: 'Cache Status' })}>
                    {cacheResult.status || '-'}
                  </ResultField>
                  <ResultField label={t('integration.quantity')}>{intValue(cacheResult.quantity)}</ResultField>
                  <ResultField label={t('integration.source')}>
                    <span className="break-all font-mono">{cacheResult.source || '-'}</span>
                  </ResultField>
                  <ResultField label={t('integration.validUntil')}>
                    {cacheResult.expiresAt ? formatDateTime(cacheResult.expiresAt) : '-'}
                  </ResultField>
                  <ResultField label={t('integration.cacheSimulated', { defaultValue: 'Simulated Cache Entry' })}>
                    {yesNo(cacheResult.simulated)}
                  </ResultField>
                </dl>
              ) : (
                <p className="text-xs text-surface-muted">
                  {result.projectionId
                    ? t('integration.cacheProjectionIdOnly', {
                        defaultValue: 'Projection {{id}} was written; read the cached projection to verify its TTL and source.',
                        id: result.projectionId,
                      })
                    : t('integration.noResultYet', { defaultValue: 'No availability result yet.' })}
                </p>
              )}
            </section>
          )}

          {result.message && (
            <details className="rounded-md border border-surface-border bg-surface-card px-3 py-2 text-xs text-surface-secondary">
              <summary className="cursor-pointer font-medium text-surface-ink">
                {t('integration.technicalMessage', { defaultValue: 'Technical Details' })}
              </summary>
              <p className="mt-2 whitespace-pre-wrap break-words">{result.message}</p>
            </details>
          )}

          <p className="flex items-start gap-2 text-xs text-surface-muted">
            <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            <span>{t('integration.noExclusivePromise')}</span>
          </p>
        </div>
      )}

      {!result && lastQuery && !loading && !availabilityError && (
        <p className="text-xs text-surface-muted">
          {t('integration.noResultYet', { defaultValue: 'No availability result yet.' })}
        </p>
      )}
    </section>
  )
}
