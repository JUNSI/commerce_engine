import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { RefreshCw, ShieldCheck, Activity, Database, Waypoints } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Button from '@/components/ui/Button'
import Tag from '@/components/ui/Tag'
import StatusBadge from '@/components/ui/StatusBadge'
import { permissionApi, readinessApi } from '@/services/api'
import { formatDateTime } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'
import { useRoles } from '@/hooks/useRoles'
import { hasPermission } from '@/services/permissions'

function boolTag(value: any) {
  return value === true
}

export default function PlatformReadinessPage() {
  const { t } = useTranslation()
  const roles = useRoles()
  const readinessQuery = useQuery({
    queryKey: ['platform-transformation-readiness'],
    queryFn: () => readinessApi.get(),
    refetchInterval: 30000,
  })
  const effectiveQuery = useQuery({
    queryKey: ['permissions-effective'],
    queryFn: () => permissionApi.effective(),
  })

  const data = readinessQuery.data || {}
  const effective = effectiveQuery.data || {}
  const spokesReadiness = data?.spokes?.readiness?.data?.spokes || []
  const spokesTelemetry = data?.spokes?.telemetry?.data?.spokes || []
  const telemetryByKey = new Map<string, any>(spokesTelemetry.map((row: any) => [row.key, row]))
  const sync = data?.sync || {}
  const checkpoints = sync?.data?.checkpoints || []
  const modules = data?.modules || {}
  const runtimes = data?.events?.runtimes || []
  const pending = data?.events?.pendingEvents || {}
  const notificationStatus = data?.notificationStatus?.data || null
  const myaccessStatus = data?.myaccessStatus?.data || null
  const socialStatus = data?.socialLoginStatus?.data || null
  const highRisk = data?.permissions?.highRiskPermissions || []
  const effectivePermissions = Array.isArray(effective?.effectivePermissions) ? effective.effectivePermissions : []
  const stepUpPermissions = Array.isArray(effective?.stepUpPermissions) ? effective.stepUpPermissions : []

  const observedSpokes = spokesTelemetry.filter((row: any) => row.observed).length
  const healthyRuntimes = runtimes.filter((row: any) => row.available !== false).length

  const refresh = () => {
    void readinessQuery.refetch()
    void effectiveQuery.refetch()
  }

  const header = (
    <PageHeader
      eyebrow={t('menu.platformOperations')}
      title={t('menu.platformReadiness')}
      meta={(
        <span className="text-xs text-surface-muted">
          {t('readiness.subtitle')}
        </span>
      )}
      actions={(
        <div className="flex flex-wrap items-center gap-2">
          {readinessQuery.dataUpdatedAt > 0 && (
            <span className="text-xs text-surface-muted">
              {t('readiness.updatedAt', { time: formatDateTime(new Date(readinessQuery.dataUpdatedAt).toISOString()) })}
            </span>
          )}
          <Button size="sm" variant="secondary" loading={readinessQuery.isFetching || effectiveQuery.isFetching} onClick={refresh}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            {t('monitoring.refresh', { defaultValue: 'Refresh' })}
          </Button>
        </div>
      )}
    />
  )

  if (readinessQuery.isLoading && !readinessQuery.data) {
    return (
      <div className="space-y-6">
        {header}
        <PageState state="loading" />
      </div>
    )
  }

  if (readinessQuery.isError && !readinessQuery.data) {
    return (
      <div className="space-y-6">
        {header}
        <EmptyState
          variant="error"
          description={apiErrorMessage(readinessQuery.error, t, 'readiness.loadFailed')}
          onRetry={() => void readinessQuery.refetch()}
        />
      </div>
    )
  }

  return (
    <div className="space-y-6">
      {header}

      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
        <div className="rounded-md border border-surface-border bg-surface-card p-4">
          <div className="flex items-center gap-2 text-xs text-surface-muted"><Waypoints className="h-3.5 w-3.5" aria-hidden="true" />{t('readiness.cardSpokes')}</div>
          <div className="mt-1 text-2xl font-semibold text-surface-ink">{observedSpokes}<span className="text-sm text-surface-muted"> / {spokesReadiness.length || 6}</span></div>
          <div className="mt-1 text-xs text-surface-secondary">{t('readiness.cardSpokesDesc')}</div>
        </div>
        <div className="rounded-md border border-surface-border bg-surface-card p-4">
          <div className="flex items-center gap-2 text-xs text-surface-muted"><Database className="h-3.5 w-3.5" aria-hidden="true" />{t('readiness.cardSync')}</div>
          <div className="mt-1 text-2xl font-semibold text-surface-ink">{checkpoints.length}</div>
          <div className="mt-1 text-xs text-surface-secondary">{t('readiness.cardSyncDesc')}</div>
        </div>
        <div className="rounded-md border border-surface-border bg-surface-card p-4">
          <div className="flex items-center gap-2 text-xs text-surface-muted"><Activity className="h-3.5 w-3.5" aria-hidden="true" />{t('readiness.cardEvents')}</div>
          <div className="mt-1 text-2xl font-semibold text-surface-ink">{healthyRuntimes}<span className="text-sm text-surface-muted"> / {runtimes.length || 5}</span></div>
          <div className="mt-1 text-xs text-surface-secondary">{t('readiness.pendingEvents', { pending: pending.pending ?? '—', failed: pending.failed ?? '—' })}</div>
        </div>
        <div className="rounded-md border border-surface-border bg-surface-card p-4">
          <div className="flex items-center gap-2 text-xs text-surface-muted"><ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />{t('readiness.cardSecurity')}</div>
          <div className="mt-1 text-2xl font-semibold text-surface-ink">{highRisk.length}</div>
          <div className="mt-1 text-xs text-surface-secondary">{t('readiness.cardSecurityDesc')}</div>
        </div>
      </div>

      <section aria-labelledby="readiness-spokes" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="readiness-spokes" className="text-base font-semibold text-surface-ink">{t('readiness.spokesTitle')}</h2>
          {data?.spokes?.available === false && (
            <StatusBadge tone="warning" label={t('readiness.dependencyUnavailable')} size="sm" />
          )}
        </div>
        <div className="overflow-x-auto">
          <table className="w-full min-w-[760px] text-left text-xs">
            <thead className="bg-surface-subtle text-surface-muted">
              <tr>
                <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colSpoke')}</th>
                <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colMode')}</th>
                <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colConfig')}</th>
                <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colCalls')}</th>
                <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colOutcome')}</th>
                <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colLatency')}</th>
              </tr>
            </thead>
            <tbody>
              {spokesReadiness.map((spoke: any) => {
                const tel = telemetryByKey.get(spoke.key) || {}
                return (
                  <tr key={spoke.key} className="border-t border-surface-border">
                    <td className="px-3 py-2 font-mono font-medium text-surface-ink">{spoke.key}</td>
                    <td className="px-3 py-2"><Tag tone={spoke.mode === 'live' ? 'gold' : 'navy'}>{spoke.mode}</Tag></td>
                    <td className="px-3 py-2 text-surface-secondary">
                      {t('readiness.endpointCredential', {
                        endpoint: spoke.endpointConfigured ? t('common.yes') : t('common.no'),
                        credential: spoke.credentialConfigured ? t('common.yes') : t('common.no'),
                      })}
                      {spoke.failClosed && <StatusBadge tone="danger" label={t('readiness.failClosed')} size="sm" className="ml-2" />}
                    </td>
                    <td className="px-3 py-2 font-mono text-surface-secondary">{tel.totalRequests ?? 0}</td>
                    <td className="px-3 py-2 text-surface-secondary">
                      {tel.observed
                        ? t('readiness.callCounts', { success: tel.successCount ?? 0, failure: tel.failureCount ?? 0, retries: tel.retryCount ?? 0 })
                        : '—'}
                      {tel.circuitOpen && <StatusBadge tone="danger" label={t('readiness.circuitOpen')} size="sm" className="ml-2" />}
                    </td>
                    <td className="px-3 py-2 font-mono text-surface-secondary">{tel.lastLatencyMs != null ? `${tel.lastLatencyMs} ms` : '—'}</td>
                  </tr>
                )
              })}
              {spokesReadiness.length === 0 && (
                <tr><td colSpan={6} className="px-3 py-4 text-center text-surface-muted">{t('readiness.noSpokes')}</td></tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      <section aria-labelledby="readiness-sync" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="readiness-sync" className="text-base font-semibold text-surface-ink">{t('readiness.syncTitle')}</h2>
          <span className="text-xs text-surface-muted">
            {t('readiness.syncFlags', {
              ocp: boolTag(sync?.data?.ocpEnabled) ? t('readiness.enabled') : t('readiness.disabled'),
              marketplace: boolTag(sync?.data?.marketplace2Enabled) ? t('readiness.enabled') : t('readiness.disabled'),
            })}
          </span>
        </div>
        {sync?.available === false ? (
          <p className="rounded-md border border-surface-border bg-surface-page p-3 text-xs text-surface-secondary">
            {t('readiness.syncUnavailable', { status: sync?.status ?? '—', error: sync?.error ?? '' })}
          </p>
        ) : checkpoints.length === 0 ? (
          <p className="text-xs text-surface-muted">{t('readiness.noCheckpoints')}</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[680px] text-left text-xs">
              <thead className="bg-surface-subtle text-surface-muted">
                <tr>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colSyncKey')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colStatus')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colItems')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colCursor')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colLastSynced')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colStale')}</th>
                </tr>
              </thead>
              <tbody>
                {checkpoints.map((row: any) => (
                  <tr key={row.syncKey} className="border-t border-surface-border">
                    <td className="px-3 py-2 font-mono font-medium text-surface-ink">{row.syncKey}</td>
                    <td className="px-3 py-2">
                      <StatusBadge tone={row.status === 'SUCCESS' ? 'success' : row.status === 'FAILED' ? 'danger' : 'default'} label={row.status} size="sm" />
                      {row.lastError && <div className="mt-1 max-w-[260px] text-xs text-status-error">{row.lastError}</div>}
                    </td>
                    <td className="px-3 py-2 font-mono text-surface-secondary">{row.itemsSynced ?? 0}</td>
                    <td className="px-3 py-2 max-w-[180px] truncate font-mono text-surface-secondary" title={row.cursor || ''}>{row.cursor || '—'}</td>
                    <td className="px-3 py-2 text-surface-secondary">{row.lastSyncedAt ? formatDateTime(row.lastSyncedAt) : '—'}</td>
                    <td className="px-3 py-2">{row.stale ? <StatusBadge tone="warning" label={t('readiness.stale')} size="sm" /> : <span className="text-surface-muted">—</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <section aria-labelledby="readiness-modules" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
          <h2 id="readiness-modules" className="mb-3 text-base font-semibold text-surface-ink">{t('readiness.modulesTitle')}</h2>
          <div className="flex flex-wrap gap-2">
            {Object.entries(modules).map(([key, value]) => (
              <Tag key={key} tone={value ? 'gold' : 'navy'}>{key}: {value ? t('readiness.enabled') : t('readiness.disabled')}</Tag>
            ))}
          </div>
          <div className="mt-4 space-y-2 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-page px-3 py-2">
              <span className="font-medium text-surface-ink">{t('readiness.notification')}</span>
              <span className="text-surface-secondary">
                {notificationStatus
                  ? `${notificationStatus.enabled ? t('readiness.enabled') : t('readiness.disabled')} · ${notificationStatus.readyForDelivery ? t('readiness.ready') : t('readiness.notReady')}`
                  : t('readiness.dependencyUnavailable')}
              </span>
            </div>
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-page px-3 py-2">
              <span className="font-medium text-surface-ink">{t('readiness.myaccess')}</span>
              <span className="text-surface-secondary">
                {myaccessStatus
                  ? `${myaccessStatus.enabled ? t('readiness.enabled') : t('readiness.disabled')} · ${myaccessStatus.readyForSync ? t('readiness.ready') : t('readiness.notReady')}`
                  : t('readiness.dependencyUnavailable')}
              </span>
            </div>
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-page px-3 py-2">
              <span className="font-medium text-surface-ink">{t('readiness.socialLogin')}</span>
              <span className="text-surface-secondary">
                {socialStatus
                  ? `${socialStatus.enabled ? t('readiness.enabled') : t('readiness.disabled')} · ${socialStatus.ready ? t('readiness.ready') : t('readiness.notReady')}`
                  : t('readiness.dependencyUnavailable')}
              </span>
            </div>
          </div>
        </section>

        <section aria-labelledby="readiness-events" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
          <h2 id="readiness-events" className="mb-3 text-base font-semibold text-surface-ink">{t('readiness.eventsTitle')}</h2>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[420px] text-left text-xs">
              <thead className="bg-surface-subtle text-surface-muted">
                <tr>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colRuntime')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colOutbox')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colInbox')}</th>
                  <th scope="col" className="px-3 py-2 font-semibold">{t('readiness.colDlq')}</th>
                </tr>
              </thead>
              <tbody>
                {runtimes.map((row: any) => (
                  <tr key={row.service} className="border-t border-surface-border">
                    <td className="px-3 py-2 font-mono text-surface-ink">{row.service}</td>
                    {row.available === false ? (
                      <td colSpan={3} className="px-3 py-2 text-surface-muted">{t('readiness.dependencyUnavailable')} ({row.error || '—'})</td>
                    ) : (
                      <>
                        <td className="px-3 py-2 font-mono text-surface-secondary">{row.messaging?.outboxPending ?? '—'}</td>
                        <td className="px-3 py-2 font-mono text-surface-secondary">{row.messaging?.inboxPending ?? '—'}</td>
                        <td className="px-3 py-2 font-mono text-surface-secondary">{row.messaging?.dlqUnresolved ?? '—'}</td>
                      </>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      </div>

      <section aria-labelledby="readiness-effective" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 id="readiness-effective" className="text-base font-semibold text-surface-ink">{t('readiness.effectiveTitle')}</h2>
          {hasPermission(roles, 'sc:role:view') && (
            <Link to="/sc/permissions" className="text-xs font-medium text-status-info hover:underline">{t('readiness.openPermissions')}</Link>
          )}
        </div>
        {effectiveQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : effectiveQuery.isError ? (
          <EmptyState variant="error" compact description={apiErrorMessage(effectiveQuery.error, t, 'readiness.loadFailed')} onRetry={() => void effectiveQuery.refetch()} />
        ) : (
          <div className="grid grid-cols-1 gap-3 text-xs md:grid-cols-3">
            <div className="rounded-md border border-surface-border bg-surface-page p-3">
              <div className="text-surface-muted">{t('readiness.effectiveRoles')}</div>
              <div className="mt-1 flex flex-wrap gap-1">
                {(effective.roles || []).map((role: string) => <Tag key={role}>{role}</Tag>)}
                {(!effective.roles || effective.roles.length === 0) && <span className="text-surface-muted">—</span>}
              </div>
              <div className="mt-2 text-surface-secondary">
                {t('readiness.effectiveScope', { workspace: effective.workspaceId || '—', tenant: effective.tenantId || '—' })}
              </div>
            </div>
            <div className="rounded-md border border-surface-border bg-surface-page p-3">
              <div className="text-surface-muted">{t('readiness.effectivePermissions')}</div>
              <div className="mt-1 text-lg font-semibold text-surface-ink">{effectivePermissions.length}</div>
              <div className="mt-1 text-surface-secondary">
                {t('readiness.effectiveStepUp', { count: stepUpPermissions.length })}
              </div>
            </div>
            <div className="rounded-md border border-surface-border bg-surface-page p-3">
              <div className="text-surface-muted">{t('readiness.effectiveMfa')}</div>
              <div className="mt-1">
                <StatusBadge
                  tone={effective.mfaAuthenticated ? 'success' : 'warning'}
                  label={effective.mfaAuthenticated ? t('readiness.mfaYes') : t('readiness.mfaNo')}
                  size="sm"
                />
              </div>
              <div className="mt-2 text-surface-secondary">{data?.permissions?.stepUpPolicy || '—'}</div>
            </div>
          </div>
        )}
        {stepUpPermissions.length > 0 && (
          <div className="mt-3 flex flex-wrap gap-1.5">
            {stepUpPermissions.map((row: any) => (
              <Tag key={row.permCode} tone="gold" className="font-mono">{row.permCode}</Tag>
            ))}
          </div>
        )}
      </section>
    </div>
  )
}
