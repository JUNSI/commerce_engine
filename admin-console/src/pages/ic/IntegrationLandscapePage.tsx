import { useCallback, useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { RefreshCw, PackageSearch, FlaskConical, AlertTriangle, CheckCircle2 } from 'lucide-react'
import IntegrationLandscape from '@/components/business/integration/IntegrationLandscape'
import type { IntegrationCardProps } from '@/components/business/integration/IntegrationCard'
import EmptyState from '@/components/EmptyState'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import { useConsole } from '@/contexts/ConsoleContext'
import { integrationApi, isStaleError } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

const SIMULATE_OPTIONS = ['available', 'out_of_stock', 'timeout', 'unavailable', 'auth_error', 'config_error', 'unknown']

function parseIntegration(row: any): IntegrationCardProps {
  return {
    id: row.connectorId || row.id,
    name: row.name,
    type: row.type,
    status: row.status,
    version: row.version || '-',
    simulated: row.simulated,
    owner: row.owner,
    authorized: row.authorized,
    bound: row.bound,
    instanceId: row.instanceId,
    environment: row.environment,
    description: row.description,
    lastOperation: row.lastOperation,
  }
}

export default function IntegrationLandscapePage() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const workspace = state.currentWorkspace
  const workspaceId = state.workspaceId
  const generation = state.generation

  const [integrations, setIntegrations] = useState<IntegrationCardProps[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [switchingId, setSwitchingId] = useState<string | null>(null)
  const [pendingSwitch, setPendingSwitch] = useState<IntegrationCardProps | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [actionMessage, setActionMessage] = useState<string | null>(null)

  const [sku, setSku] = useState('RING-001')
  const [quantity, setQuantity] = useState(1)
  const [simulateResult, setSimulateResult] = useState('available')
  const [availabilityLoading, setAvailabilityLoading] = useState(false)
  const [availability, setAvailability] = useState<any | null>(null)
  const [availabilityError, setAvailabilityError] = useState<string | null>(null)

  const loadLandscape = useCallback(async () => {
    if (!workspaceId) return
    setLoading(true)
    setError(null)
    try {
      const rows = await integrationApi.landscape()
      setIntegrations((rows || []).map(parseIntegration))
    } catch (err: any) {
      if (!isStaleError(err)) {
        setError(apiErrorMessage(err, t, 'integration.loadFailed'))
      }
    } finally {
      setLoading(false)
    }
  }, [workspaceId, generation, t])

  useEffect(() => {
    setIntegrations([])
    setAvailability(null)
    setAvailabilityError(null)
    setActionError(null)
    setActionMessage(null)
    void loadLandscape()
  }, [loadLandscape])

  const executeSwitch = async () => {
    const target = pendingSwitch
    if (!target) return
    setPendingSwitch(null)
    setSwitchingId(target.id)
    setActionError(null)
    setActionMessage(null)
    try {
      await integrationApi.switchOms(target.id)
      setActionMessage(t('integration.switchSuccess', { name: target.name }))
      await loadLandscape()
    } catch (err: any) {
      if (!isStaleError(err)) {
        setActionError(apiErrorMessage(err, t, 'integration.switchFailed'))
      }
    } finally {
      setSwitchingId(null)
    }
  }

  const handleAvailability = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!sku.trim()) return
    setAvailabilityLoading(true)
    setAvailabilityError(null)
    try {
      const result = await integrationApi.availability({
        sku: sku.trim(),
        quantity,
        ...(simulateResult !== 'available' ? { simulateResult } : {}),
      })
      setAvailability(result)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setAvailability(null)
        setAvailabilityError(apiErrorMessage(err, t, 'integration.availabilityFailed'))
      }
    } finally {
      setAvailabilityLoading(false)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-surface-ink dark:text-slate-100">{t('integration.title')}</h1>
          <p className="text-sm text-surface-muted mt-1">
            {workspace ? `${workspace.name} · ${t('integration.subtitle')}` : t('common.loading')}
          </p>
        </div>
        <button
          onClick={() => void loadLandscape()}
          disabled={loading}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border bg-white dark:bg-slate-900 text-xs font-medium text-surface-ink dark:text-slate-200 hover:bg-surface-page disabled:opacity-50"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
          {t('common.refresh')}
        </button>
      </div>

      {actionError && (
        <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{actionError}</div>
      )}
      {actionMessage && (
        <div role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-status-success flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4" /> {actionMessage}
        </div>
      )}

      {loading && integrations.length === 0 && (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4" aria-busy="true">
          {[0, 1, 2, 3].map((i) => <div key={i} className="h-32 rounded-xl bg-slate-200 dark:bg-slate-800 animate-pulse" />)}
        </div>
      )}
      {error && (
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-status-error flex items-center justify-between gap-3">
          <span>{error}</span>
          <button onClick={() => void loadLandscape()} className="text-xs font-medium underline shrink-0">{t('common.retry')}</button>
        </div>
      )}
      {!loading && !error && integrations.length === 0 && (
        <EmptyState variant="empty" title={t('integration.noIntegrations')} />
      )}

      {integrations.length > 0 && (
        <IntegrationLandscape
          integrations={integrations}
          switchingId={switchingId}
          onSwitchOver={(id) => {
            const target = integrations.find((item) => item.id === id) || null
            setPendingSwitch(target)
          }}
        />
      )}

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <PackageSearch className="w-4 h-4 text-primary-600" />
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('integration.availabilityTitle')}</h2>
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-amber-50 text-status-warning text-[10px] font-medium">
              <FlaskConical className="w-3 h-3" /> {t('integration.toolNonProd')}
            </span>
          </div>
          <span className="text-xs text-surface-muted">{t('integration.noExclusivePromiseShort')}</span>
        </div>
        <p className="text-xs text-surface-muted">{t('integration.availabilityHint')}</p>
        <form onSubmit={(e) => void handleAvailability(e)} className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 items-end">
          <div>
            <label htmlFor="availability-sku" className="block text-xs text-surface-muted mb-1">{t('integration.sku')}</label>
            <input
              id="availability-sku"
              value={sku}
              onChange={(e) => setSku(e.target.value)}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            />
          </div>
          <div>
            <label htmlFor="availability-qty" className="block text-xs text-surface-muted mb-1">{t('integration.quantity')}</label>
            <input
              id="availability-qty"
              type="number"
              min={1}
              value={quantity}
              onChange={(e) => setQuantity(Math.max(1, parseInt(e.target.value) || 1))}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            />
          </div>
          <div>
            <label htmlFor="availability-simulate" className="block text-xs text-surface-muted mb-1">
              <span className="inline-flex items-center gap-1"><FlaskConical className="w-3 h-3" />{t('integration.simulateResult')}</span>
            </label>
            <select
              id="availability-simulate"
              value={simulateResult}
              onChange={(e) => setSimulateResult(e.target.value)}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            >
              {SIMULATE_OPTIONS.map((opt) => (
                <option key={opt} value={opt}>{t(`integration.simulate.${opt}`)}</option>
              ))}
            </select>
          </div>
          <button
            type="submit"
            disabled={availabilityLoading}
            className="px-4 py-2 rounded-lg bg-primary-600 text-white text-sm font-medium hover:bg-primary-700 disabled:opacity-50"
          >
            {availabilityLoading ? t('common.querying') : t('integration.queryAvailability')}
          </button>
        </form>

        {availabilityError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error flex gap-2">
            <AlertTriangle className="w-4 h-4 flex-shrink-0" /> {availabilityError}
          </div>
        )}
        {availability && (
          <div data-testid="availability-result" className="rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-4 space-y-3 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              <span className={`px-2 py-0.5 rounded-full font-medium ${
                availability.status === 'AVAILABLE' ? 'bg-emerald-100 text-status-success' : 'bg-amber-100 text-status-warning'
              }`}>
                {t(`integration.availabilityStatus.${availability.status}`, { defaultValue: availability.status })}
              </span>
              {availability.simulated && (
                <span className="px-2 py-0.5 rounded-full bg-amber-50 text-status-warning inline-flex items-center gap-1">
                  <FlaskConical className="w-3 h-3" /> {t('integration.simulated')}
                </span>
              )}
              <span className="text-surface-muted">{t('integration.source')}: {availability.connectorName} v{availability.version}</span>
            </div>
            <p className="text-surface-ink dark:text-slate-200">{availability.message}</p>
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-surface-muted">
              <div>{t('integration.sku')}: <span className="font-mono text-surface-ink dark:text-slate-200">{availability.sku}</span></div>
              <div>{t('integration.available')}: {availability.available ? t('common.yes') : t('common.no')}</div>
              {availability.quantity !== undefined && <div>{t('integration.quantity')}: {availability.quantity}</div>}
              <div>{t('integration.instance')}: <span className="font-mono">{availability.instanceId || '-'}</span></div>
              <div>{t('integration.observedAt')}: {formatDateTime(availability.observedAt)}</div>
              <div>{t('integration.validUntil')}: {formatDateTime(availability.expiresAt)}</div>
            </div>
            <p className="text-surface-muted">{t('integration.noExclusivePromise')}</p>
          </div>
        )}
      </section>

      <ConfirmDialog
        open={!!pendingSwitch}
        title={t('integration.switchOver')}
        message={t('integration.confirmSwitch', { name: pendingSwitch?.name || '' })}
        confirmLabel={t('integration.switchOver')}
        busy={switchingId !== null}
        onCancel={() => setPendingSwitch(null)}
        onConfirm={() => void executeSwitch()}
      />
    </div>
  )
}
