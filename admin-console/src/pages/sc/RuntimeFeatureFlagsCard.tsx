import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { usePermission } from '@/hooks/usePermission'
import { useToast } from '@/contexts/ToastContext'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import Badge from '@/components/ui/Badge'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { runtimeFeatureFlagApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

function rowsOf(value: any): any[] {
  if (Array.isArray(value)) return value
  if (Array.isArray(value?.data)) return value.data
  return []
}

const FLAG_KEYS = [
  'CE_ORDER_ORCHESTRATION_ENABLED',
  'CE_INVENTORY_RESERVATION_ENABLED',
  'CE_RMA_EXTERNAL_CLOSURE_ENABLED',
  'CE_NOTIFICATION_TRANSPORT_WIRED',
  'CE_INTEGRATIONS_SYNC_OCP_ENABLED',
  'CE_ADMIN_HIGH_RISK_BREAK_GLASS_ENABLED',
]

export default function RuntimeFeatureFlagsCard({ isGroup }: { isGroup: boolean }) {
  const { t } = useTranslation()
  const { showToast } = useToast()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')

  const [flagKey, setFlagKey] = useState(FLAG_KEYS[0])
  const [channel, setChannel] = useState('web')
  const [enabled, setEnabled] = useState('false')
  const [killSwitch, setKillSwitch] = useState('false')
  const [rollout, setRollout] = useState('0')
  const [whitelist, setWhitelist] = useState('')
  const [evalChannel, setEvalChannel] = useState('web')
  const [evalUserId, setEvalUserId] = useState('')
  const [evalResult, setEvalResult] = useState<any>(null)
  const [historyKey, setHistoryKey] = useState(FLAG_KEYS[0])
  const [rollbackVersion, setRollbackVersion] = useState('')

  const flagsQuery = useQuery({
    queryKey: ['runtime-feature-flags'],
    queryFn: () => runtimeFeatureFlagApi.list(),
    enabled: !isGroup,
  })
  const driftQuery = useQuery({
    queryKey: ['runtime-feature-flags-drift'],
    queryFn: () => runtimeFeatureFlagApi.drift(),
    enabled: !isGroup,
  })
  const historyQuery = useQuery({
    queryKey: ['runtime-feature-flags-history', historyKey],
    queryFn: () => runtimeFeatureFlagApi.history(historyKey),
    enabled: !isGroup && Boolean(historyKey),
  })

  const upsertMut = useMutation({
    mutationFn: () => runtimeFeatureFlagApi.upsert({
      flagKey,
      channel: channel || '*',
      enabled: enabled === 'true',
      killSwitch: killSwitch === 'true',
      rolloutPercentage: Number(rollout) || 0,
      whitelist: whitelist.split(',').map((v) => v.trim()).filter(Boolean),
    }),
    onSuccess: () => {
      showToast(t('flags.saved', { defaultValue: 'Runtime feature flag saved' }), 'success')
      void qc.invalidateQueries({ queryKey: ['runtime-feature-flags'] })
      void qc.invalidateQueries({ queryKey: ['runtime-feature-flags-history'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'flags.actionFailed'), 'error'),
  })
  const evaluateMut = useMutation({
    mutationFn: () => runtimeFeatureFlagApi.evaluate({ flagKey, channel: evalChannel || undefined, userId: evalUserId.trim() || undefined }),
    onSuccess: (data) => setEvalResult(data),
    onError: (e) => showToast(apiErrorMessage(e, t, 'flags.actionFailed'), 'error'),
  })
  const rollbackMut = useMutation({
    mutationFn: () => runtimeFeatureFlagApi.rollback({ flagKey: historyKey, versionNo: Number(rollbackVersion) }),
    onSuccess: () => {
      showToast(t('flags.rolledBack', { defaultValue: 'Feature flag rolled back' }), 'success')
      void qc.invalidateQueries({ queryKey: ['runtime-feature-flags'] })
      void qc.invalidateQueries({ queryKey: ['runtime-feature-flags-history'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'flags.actionFailed'), 'error'),
  })

  const flags = rowsOf(flagsQuery.data)
  const history = rowsOf(historyQuery.data)
  const drift = driftQuery.data
  const driftChecks = rowsOf(drift?.checks)

  if (isGroup) {
    return (
      <Card title={t('flags.title', { defaultValue: 'Runtime Feature Flags & Rollout' })}>
        <p className="text-xs text-surface-muted">{t('flags.groupHint', { defaultValue: 'Switch to a Maison workspace to inspect and manage tenant/Maison/channel feature flags.' })}</p>
      </Card>
    )
  }

  return (
    <Card
      title={t('flags.title', { defaultValue: 'Runtime Feature Flags & Rollout' })}
      extra={(
        <Button size="sm" variant="secondary" onClick={() => { void flagsQuery.refetch(); void driftQuery.refetch() }}>
          {t('common.refresh', { defaultValue: 'Refresh' })}
        </Button>
      )}
    >
      <div className="space-y-4">
        <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {t('flags.notice', { defaultValue: 'Scoped by tenant/Maison/channel with whitelist and percentage rollout. Kill switch immediately forces OFF. Version history supports rollback; drift compares runtime defaults against config files.' })}
        </div>

        <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('flags.flagKey', { defaultValue: 'Flag key' })}</label>
            <NativeSelect value={flagKey} onChange={(e) => setFlagKey(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
              {FLAG_KEYS.map((key) => <option key={key} value={key}>{key}</option>)}
            </NativeSelect>
          </div>
          <Input label={t('flags.channel', { defaultValue: 'Channel' })} value={channel} onChange={(e) => setChannel(e.target.value)} placeholder="web or *" />
          <div>
            <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('flags.enabled', { defaultValue: 'Enabled' })}</label>
            <NativeSelect value={enabled} onChange={(e) => setEnabled(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
              <option value="false">false</option>
              <option value="true">true</option>
            </NativeSelect>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('flags.killSwitch', { defaultValue: 'Kill switch' })}</label>
            <NativeSelect value={killSwitch} onChange={(e) => setKillSwitch(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
              <option value="false">false</option>
              <option value="true">true</option>
            </NativeSelect>
          </div>
          <Input label={t('flags.rollout', { defaultValue: 'Rollout percentage' })} value={rollout} onChange={(e) => setRollout(e.target.value)} />
          <Input label={t('flags.whitelist', { defaultValue: 'Whitelist (comma separated user IDs)' })} value={whitelist} onChange={(e) => setWhitelist(e.target.value)} />
        </div>
        <Button size="sm" disabled={!canEdit} loading={upsertMut.isPending} onClick={() => upsertMut.mutate()}>
          {t('flags.save', { defaultValue: 'Save override' })}
        </Button>

        <div className="border-t border-surface-border pt-3">
          <h3 className="mb-2 text-sm font-medium text-surface-ink">{t('flags.currentTitle', { defaultValue: 'Current overrides' })}</h3>
          {flagsQuery.isLoading ? <PageState state="loading" compact /> : flagsQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(flagsQuery.error, t, 'flags.loadFailed')} onRetry={() => void flagsQuery.refetch()} />
          ) : flags.length === 0 ? <EmptyState variant="empty" compact /> : (
            <div className="overflow-x-auto">
              <table className="w-full text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    <th className="px-3 py-2 text-left">{t('flags.flagKey', { defaultValue: 'Flag key' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.channel', { defaultValue: 'Channel' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.enabled', { defaultValue: 'Enabled' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.killSwitch', { defaultValue: 'Kill switch' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.rollout', { defaultValue: 'Rollout percentage' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.whitelist', { defaultValue: 'Whitelist (comma separated user IDs)' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.version', { defaultValue: 'Version' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.updatedAt', { defaultValue: 'Updated at' })}</th>
                  </tr>
                </thead>
                <tbody>
                  {flags.map((f: any) => (
                    <tr key={`${f.flagKey}-${f.channel}-${f.maisonId}`} className="border-t border-surface-border/60">
                      <td className="px-3 py-2 font-mono">{f.flagKey}</td>
                      <td className="px-3 py-2">{f.channel}</td>
                      <td className="px-3 py-2"><Badge tone={f.enabled ? 'success' : 'default'} size="sm">{String(f.enabled)}</Badge></td>
                      <td className="px-3 py-2"><Badge tone={f.killSwitch ? 'danger' : 'default'} size="sm">{String(f.killSwitch)}</Badge></td>
                      <td className="px-3 py-2">{f.rolloutPercentage}%</td>
                      <td className="px-3 py-2 break-all">{Array.isArray(f.whitelist) ? f.whitelist.join(', ') : String(f.whitelist || '') || '—'}</td>
                      <td className="px-3 py-2">v{f.version}</td>
                      <td className="px-3 py-2 text-surface-muted">{f.updatedAt ? formatDateTime(f.updatedAt) : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>

        <div className="grid grid-cols-1 gap-4 border-t border-surface-border pt-3 lg:grid-cols-2">
          <div className="space-y-2">
            <h3 className="text-sm font-medium text-surface-ink">{t('flags.evaluateTitle', { defaultValue: 'Evaluate rollout decision' })}</h3>
            <div className="flex flex-wrap items-end gap-2">
              <div className="w-40"><Input label={t('flags.channel', { defaultValue: 'Channel' })} value={evalChannel} onChange={(e) => setEvalChannel(e.target.value)} /></div>
              <div className="min-w-[160px] flex-1"><Input label={t('flags.userId', { defaultValue: 'User ID (optional)' })} value={evalUserId} onChange={(e) => setEvalUserId(e.target.value)} /></div>
              <Button size="sm" variant="secondary" loading={evaluateMut.isPending} onClick={() => evaluateMut.mutate()}>{t('flags.evaluate', { defaultValue: 'Evaluate' })}</Button>
            </div>
            {evalResult && (
              <div role="status" className="rounded-md border border-surface-border bg-surface-subtle p-2 text-xs">
                <Badge tone={evalResult.enabled ? 'success' : 'default'} size="sm">{String(evalResult.enabled)}</Badge>
                <span className="ml-2">{evalResult.reason}</span>
                <span className="ml-2 text-surface-muted">source={evalResult.source} matched={evalResult.matchedOverride} v{evalResult.version ?? '—'}</span>
              </div>
            )}
          </div>

          <div className="space-y-2">
            <h3 className="text-sm font-medium text-surface-ink">{t('flags.driftTitle', { defaultValue: 'Config drift check' })}</h3>
            {driftQuery.isLoading ? <PageState state="loading" compact /> : driftQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(driftQuery.error, t, 'flags.loadFailed')} onRetry={() => void driftQuery.refetch()} />
            ) : (
              <>
                <div className="text-xs">
                  <Badge tone={drift?.drifted ? 'danger' : 'success'} size="sm">{drift?.drifted ? 'DRIFTED' : 'OK'}</Badge>
                  <span className="ml-2 text-surface-muted">{drift?.checked ?? 0} checked</span>
                </div>
                <ul className="space-y-1 text-xs">
                  {driftChecks.map((c: any) => (
                    <li key={c.flag} className="flex flex-wrap items-center gap-2">
                      <Badge tone={c.status === 'OK' ? 'success' : c.status === 'DRIFTED' ? 'danger' : 'warning'} size="sm">{c.status}</Badge>
                      <span className="font-mono">{c.flag}</span>
                      <span className="text-surface-muted">{c.detail}</span>
                    </li>
                  ))}
                </ul>
              </>
            )}
          </div>
        </div>

        <div className="border-t border-surface-border pt-3">
          <h3 className="mb-2 text-sm font-medium text-surface-ink">{t('flags.historyTitle', { defaultValue: 'Version history & rollback' })}</h3>
          <div className="mb-2 flex flex-wrap items-end gap-2">
            <div className="w-64">
              <NativeSelect aria-label={t('flags.flagKey', { defaultValue: 'Flag key' })} value={historyKey} onChange={(e) => setHistoryKey(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                {FLAG_KEYS.map((key) => <option key={key} value={key}>{key}</option>)}
              </NativeSelect>
            </div>
            <div className="w-32"><Input label={t('flags.version', { defaultValue: 'Version' })} value={rollbackVersion} onChange={(e) => setRollbackVersion(e.target.value)} /></div>
            <Button size="sm" variant="secondary" disabled={!canEdit || !rollbackVersion.trim()} loading={rollbackMut.isPending} onClick={() => rollbackMut.mutate()}>
              {t('flags.rollback', { defaultValue: 'Rollback' })}
            </Button>
          </div>
          {historyQuery.isLoading ? <PageState state="loading" compact /> : historyQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(historyQuery.error, t, 'flags.loadFailed')} onRetry={() => void historyQuery.refetch()} />
          ) : history.length === 0 ? <EmptyState variant="empty" compact /> : (
            <div className="overflow-x-auto">
              <table className="w-full text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    <th className="px-3 py-2 text-left">{t('flags.version', { defaultValue: 'Version' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.actionLabel', { defaultValue: 'Action' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.actor', { defaultValue: 'Actor' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.channel', { defaultValue: 'Channel' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.snapshot', { defaultValue: 'Snapshot' })}</th>
                    <th className="px-3 py-2 text-left">{t('flags.createdAt', { defaultValue: 'Created at' })}</th>
                  </tr>
                </thead>
                <tbody>
                  {history.slice(0, 20).map((h: any) => (
                    <tr key={h.id} className="border-t border-surface-border/60">
                      <td className="px-3 py-2">v{h.versionNo}</td>
                      <td className="px-3 py-2">{h.action}</td>
                      <td className="px-3 py-2">{h.actor || '—'}</td>
                      <td className="px-3 py-2">{h.channel}</td>
                      <td className="px-3 py-2 font-mono break-all">{JSON.stringify(h.snapshot)}</td>
                      <td className="px-3 py-2 text-surface-muted">{h.createdAt ? formatDateTime(h.createdAt) : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </Card>
  )
}
