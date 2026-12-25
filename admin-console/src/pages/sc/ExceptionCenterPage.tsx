import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { RefreshCw, AlertTriangle, Scale, Send } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Button from '@/components/ui/Button'
import Tag from '@/components/ui/Tag'
import StatusBadge from '@/components/ui/StatusBadge'
import NativeSelect from '@/components/ui/NativeSelect'
import Input from '@/components/ui/Input'
import { exceptionApi, notificationGovernanceApi, notificationOpsApi, reconciliationCenterApi } from '@/services/api'
import { useToast } from '@/contexts/ToastContext'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import { downloadCSVText } from '@/utils/export'

type TabKey = 'exceptions' | 'reconciliation' | 'notifications'

function FilterSelect({ label, value, onChange, options }: {
  label: string
  value: string
  onChange: (value: string) => void
  options: Array<{ value: string; label: string }>
}) {
  return (
    <NativeSelect aria-label={label} value={value} onChange={(e) => onChange(e.target.value)}>
      {options.map((option) => (
        <option key={option.value} value={option.value}>{option.label}</option>
      ))}
    </NativeSelect>
  )
}

function badgeTone(status: string) {
  const s = String(status || '').toUpperCase()
  if (['OPEN', 'FAILED', 'STALE', 'EXPIRED'].includes(s)) return 'warning' as const
  if (['HIGH', 'CRITICAL'].includes(s)) return 'danger' as const
  if (['CLOSED', 'RESOLVED', 'SENT', 'DELIVERED', 'SUCCESS'].includes(s)) return 'success' as const
  return 'default' as const
}

export default function ExceptionCenterPage() {
  const { t } = useTranslation()
  const { showToast } = useToast()
  const queryClient = useQueryClient()
  const [tab, setTab] = useState<TabKey>('exceptions')
  const [exceptionType, setExceptionType] = useState('')
  const [exceptionStatus, setExceptionStatus] = useState('')
  const [reconStatus, setReconStatus] = useState('')
  const [reconDomain, setReconDomain] = useState('')
  const [reason, setReason] = useState('')
  const [templateCode, setTemplateCode] = useState('ORDER_SHIPPED')
  const [templateChannel, setTemplateChannel] = useState('EMAIL')
  const [templateLocale, setTemplateLocale] = useState('zh-CN')
  const [templateSubject, setTemplateSubject] = useState('Order {{orderNo}} shipped')
  const [templateContent, setTemplateContent] = useState('Your order {{orderNo}} has been shipped.')
  const [templateResult, setTemplateResult] = useState<any>(null)

  const exceptionsQuery = useQuery({
    queryKey: ['exception-center', exceptionType, exceptionStatus],
    queryFn: () => exceptionApi.list({ type: exceptionType || undefined, status: exceptionStatus || undefined, size: 100 }),
    enabled: tab === 'exceptions',
    refetchInterval: 30000,
  })
  const exceptionSummaryQuery = useQuery({
    queryKey: ['exception-center-summary'],
    queryFn: () => exceptionApi.summary(),
    enabled: tab === 'exceptions',
  })
  const reconciliationQuery = useQuery({
    queryKey: ['reconciliation-center', reconStatus, reconDomain],
    queryFn: () => reconciliationCenterApi.list({ status: reconStatus || undefined, domain: reconDomain || undefined, size: 100 }),
    enabled: tab === 'reconciliation',
  })
  const reconciliationSummaryQuery = useQuery({
    queryKey: ['reconciliation-center-summary'],
    queryFn: () => reconciliationCenterApi.summary(),
    enabled: tab === 'reconciliation',
  })
  const notificationSummaryQuery = useQuery({
    queryKey: ['notification-ops-summary'],
    queryFn: () => notificationOpsApi.summary(),
    enabled: tab === 'notifications',
    refetchInterval: 30000,
  })
  const templatesQuery = useQuery({
    queryKey: ['notification-templates-governance'],
    queryFn: () => notificationGovernanceApi.list(),
    enabled: tab === 'notifications',
  })

  const invalidateAll = () => {
    void queryClient.invalidateQueries({ queryKey: ['exception-center'] })
    void queryClient.invalidateQueries({ queryKey: ['exception-center-summary'] })
    void queryClient.invalidateQueries({ queryKey: ['reconciliation-center'] })
    void queryClient.invalidateQueries({ queryKey: ['reconciliation-center-summary'] })
    void queryClient.invalidateQueries({ queryKey: ['notification-ops-summary'] })
    void queryClient.invalidateQueries({ queryKey: ['notification-templates-governance'] })
  }

  const exceptionAction = useMutation({
    mutationFn: (payload: { type: string; id: string; action: string }) =>
      exceptionApi.act({ ...payload, reason: reason.trim() || 'operator triage' }),
    onSuccess: () => {
      showToast(t('exceptions.actionSuccess'), 'success')
      invalidateAll()
    },
    onError: (error) => showToast(apiErrorMessage(error, t, 'exceptions.actionFailed'), 'error'),
  })

  const reconcileRun = useMutation({
    mutationFn: (domain: string) => reconciliationCenterApi.run(domain),
    onSuccess: () => {
      showToast(t('exceptions.reconcileRunSuccess'), 'success')
      invalidateAll()
    },
    onError: (error) => showToast(apiErrorMessage(error, t, 'exceptions.actionFailed'), 'error'),
  })

  const workItemAction = useMutation({
    mutationFn: (payload: { id: number; action: string }) => {
      if (payload.action === 'retry') return reconciliationCenterApi.retry(payload.id)
      if (payload.action === 'ignore') return reconciliationCenterApi.ignore(payload.id, reason.trim() || 'operator ignored')
      return reconciliationCenterApi.close(payload.id, reason.trim() || undefined)
    },
    onSuccess: () => {
      showToast(t('exceptions.actionSuccess'), 'success')
      invalidateAll()
    },
    onError: (error) => showToast(apiErrorMessage(error, t, 'exceptions.actionFailed'), 'error'),
  })

  const notificationRetry = useMutation({
    mutationFn: (notificationNo: string) => notificationOpsApi.retry(notificationNo),
    onSuccess: () => {
      showToast(t('exceptions.actionSuccess'), 'success')
      invalidateAll()
    },
    onError: (error) => showToast(apiErrorMessage(error, t, 'exceptions.actionFailed'), 'error'),
  })

  const templateDraft = useMutation({
    mutationFn: () => notificationGovernanceApi.createDraft({
      templateCode: templateCode.trim(),
      channel: templateChannel.trim(),
      locale: templateLocale.trim(),
      subjectTemplate: templateSubject.trim() || undefined,
      contentTemplate: templateContent.trim(),
    }),
    onSuccess: (data) => {
      setTemplateResult(data)
      showToast(t('exceptions.actionSuccess'), 'success')
      invalidateAll()
    },
    onError: (error) => showToast(apiErrorMessage(error, t, 'exceptions.actionFailed'), 'error'),
  })

  const templateAction = useMutation({
    mutationFn: ({ id, action }: { id: number; action: 'approve' | 'activate' }) =>
      action === 'approve' ? notificationGovernanceApi.approve(id) : notificationGovernanceApi.activate(id),
    onSuccess: (data) => {
      setTemplateResult(data)
      showToast(t('exceptions.actionSuccess'), 'success')
      invalidateAll()
    },
    onError: (error) => showToast(apiErrorMessage(error, t, 'exceptions.actionFailed'), 'error'),
  })

  const exceptionRows = useMemo(() => exceptionsQuery.data?.data || [], [exceptionsQuery.data])
  const sources = exceptionsQuery.data?.sources || {}
  const exceptionColumns = [
    t('exceptions.colType'),
    t('exceptions.colStatus'),
    t('exceptions.colSeverity'),
    t('exceptions.colTitle'),
    t('exceptions.colExternalRef'),
    t('exceptions.colOrder'),
    t('exceptions.colDetail'),
    t('exceptions.colActions'),
  ]
  const workItems = reconciliationQuery.data?.data || []
  const failedNotifications = notificationSummaryQuery.data?.failed || []
  const templates = Array.isArray(templatesQuery.data) ? templatesQuery.data : []

  const header = (
    <PageHeader
      eyebrow={t('menu.platformOperations')}
      title={t('exceptions.title')}
      meta={<span className="text-xs text-surface-muted">{t('exceptions.subtitle')}</span>}
      actions={(
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" variant="secondary" onClick={invalidateAll}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            {t('exceptions.refresh')}
          </Button>
        </div>
      )}
    />
  )

  return (
    <div className="space-y-6">
      {header}
      <div className="flex flex-wrap gap-2" role="tablist" aria-label={t('exceptions.title')}>
        {([
          ['exceptions', 'exceptions.tabExceptions', AlertTriangle],
          ['reconciliation', 'exceptions.tabReconciliation', Scale],
          ['notifications', 'exceptions.tabNotifications', Send],
        ] as Array<[TabKey, string, any]>).map(([key, label, Icon]) => (
          <button
            key={key}
            type="button"
            role="tab"
            aria-selected={tab === key}
            onClick={() => setTab(key)}
            className={`inline-flex min-h-[36px] items-center gap-1.5 rounded-md border px-3 py-1.5 text-sm font-medium ${
              tab === key
                ? 'border-primary-700 bg-primary-700 text-white'
                : 'border-surface-border bg-surface-card text-surface-ink hover:bg-surface-subtle'
            }`}
          >
            <Icon className="h-4 w-4" aria-hidden="true" />
            {t(label)}
          </button>
        ))}
      </div>

      <div className="flex flex-wrap items-end gap-3 rounded-md border border-surface-border bg-surface-card p-3">
        <div className="min-w-[220px] flex-1">
          <label htmlFor="exception-reason" className="mb-1 block text-xs font-medium text-surface-secondary">{t('exceptions.reasonLabel')}</label>
          <Input id="exception-reason" value={reason} onChange={(e) => setReason(e.target.value)} placeholder={t('exceptions.reasonPlaceholder')} />
        </div>
      </div>

      {tab === 'exceptions' && (
        <section aria-label={t('exceptions.tabExceptions')} className="space-y-4">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-4">
            <div className="rounded-md border border-surface-border bg-surface-card p-4">
              <div className="text-xs text-surface-muted">{t('exceptions.totalOpen')}</div>
              <div className="mt-1 text-2xl font-semibold text-surface-ink">{exceptionSummaryQuery.data?.total ?? '—'}</div>
            </div>
            {Object.entries(exceptionSummaryQuery.data?.byType || {}).slice(0, 3).map(([type, count]) => (
              <div key={type} className="rounded-md border border-surface-border bg-surface-card p-4">
                <div className="text-xs text-surface-muted">{type}</div>
                <div className="mt-1 text-2xl font-semibold text-surface-ink">{String(count)}</div>
              </div>
            ))}
          </div>
          <div className="flex flex-wrap gap-3 rounded-md border border-surface-border bg-surface-card p-3">
            <FilterSelect label={t('exceptions.colType')} value={exceptionType} onChange={setExceptionType} options={[{ value: '', label: t('exceptions.filterAllTypes') }, { value: 'DLQ', label: 'DLQ' }, { value: 'RECONCILIATION', label: 'RECONCILIATION' }, { value: 'PENDING_EVENT', label: 'PENDING_EVENT' }, { value: 'HIGH_RISK_APPROVAL', label: 'HIGH_RISK_APPROVAL' }, { value: 'SYNC_FAILURE', label: 'SYNC_FAILURE' }, { value: 'NOTIFICATION_FAILED', label: 'NOTIFICATION_FAILED' }, { value: 'CARRIER_ANOMALY', label: 'CARRIER_ANOMALY' }]} />
            <FilterSelect label={t('exceptions.colStatus')} value={exceptionStatus} onChange={setExceptionStatus} options={[{ value: '', label: t('exceptions.filterAllStatuses') }, { value: 'OPEN', label: 'OPEN' }, { value: 'FAILED', label: 'FAILED' }, { value: 'STALE', label: 'STALE' }, { value: 'EXPIRED', label: 'EXPIRED' }]} />
          </div>
          {exceptionsQuery.isLoading ? (
            <PageState state="loading" />
          ) : exceptionsQuery.isError ? (
            <EmptyState variant="error" description={apiErrorMessage(exceptionsQuery.error, t, 'exceptions.loadFailed')} onRetry={() => void exceptionsQuery.refetch()} />
          ) : (
            <div className="overflow-x-auto rounded-md border border-surface-border bg-surface-card">
              <table className="w-full min-w-[1080px] text-left text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    {exceptionColumns.map((col) => <th key={col} scope="col" className="px-3 py-2 font-semibold">{col}</th>)}
                  </tr>
                </thead>
                <tbody>
                  {exceptionRows.map((row: any) => (
                    <tr key={`${row.type}-${row.id}`} className="border-t border-surface-border align-top">
                      <td className="px-3 py-2 font-mono text-surface-ink">{row.type}</td>
                      <td className="px-3 py-2"><StatusBadge tone={badgeTone(row.status)} label={String(row.status)} size="sm" /></td>
                      <td className="px-3 py-2"><Tag tone={row.severity === 'HIGH' ? 'gold' : 'neutral'}>{row.severity}</Tag></td>
                      <td className="px-3 py-2 text-surface-ink">{row.title}</td>
                      <td className="px-3 py-2 font-mono text-surface-secondary">{row.externalRef || '—'}</td>
                      <td className="px-3 py-2 font-mono text-surface-secondary">{row.orderNo || '—'}</td>
                      <td className="max-w-[240px] px-3 py-2 text-surface-secondary">{row.detail || '—'}</td>
                      <td className="px-3 py-2">
                        <div className="flex flex-wrap gap-1">
                          {(row.availableActions || []).map((action: string) => (
                            <Button
                              key={action}
                              size="sm"
                              variant="secondary"
                              loading={exceptionAction.isPending}
                              onClick={() => exceptionAction.mutate({ type: row.type, id: row.id, action })}
                            >
                              {t(`exceptions.action.${action}`, { defaultValue: action })}
                            </Button>
                          ))}
                        </div>
                      </td>
                    </tr>
                  ))}
                  {exceptionRows.length === 0 && (
                    <tr><td colSpan={exceptionColumns.length} className="px-3 py-6 text-center text-surface-muted">{t('exceptions.empty')}</td></tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
          <div className="flex flex-wrap gap-2 text-xs">
            {Object.entries(sources).map(([key, value]: any) => (
              <Tag key={key} tone={value?.available ? 'navy' : 'neutral'}>
                {key}: {value?.available ? `${value.count ?? 0}` : t('exceptions.sourceUnavailable')}
              </Tag>
            ))}
          </div>
        </section>
      )}

      {tab === 'reconciliation' && (
        <section aria-label={t('exceptions.tabReconciliation')} className="space-y-4">
          <div className="flex flex-wrap items-center gap-2 rounded-md border border-surface-border bg-surface-card p-3">
            <span className="text-xs font-medium text-surface-secondary">{t('exceptions.runReconcile')}</span>
            {['inventory', 'payment', 'marketplace', 'fapiao', 'notification', 'sync'].map((domain) => (
              <Button key={domain} size="sm" variant="secondary" loading={reconcileRun.isPending} onClick={() => reconcileRun.mutate(domain)}>
                {domain}
              </Button>
            ))}
            <Button
              size="sm"
              variant="secondary"
              onClick={async () => {
                const res = await reconciliationCenterApi.exportCsv({ status: reconStatus || undefined, domain: reconDomain || undefined })
                downloadCSVText(res.filename || 'reconciliation-work-items.csv', res.csv || '')
              }}
            >
              {t('exceptions.export')}
            </Button>
          </div>
          <div className="flex flex-wrap gap-3 rounded-md border border-surface-border bg-surface-card p-3">
            <FilterSelect label={t('exceptions.colStatus')} value={reconStatus} onChange={setReconStatus} options={[{ value: '', label: t('exceptions.filterAllStatuses') }, { value: 'OPEN', label: 'OPEN' }, { value: 'IN_PROGRESS', label: 'IN_PROGRESS' }, { value: 'RETRYING', label: 'RETRYING' }, { value: 'IGNORED', label: 'IGNORED' }, { value: 'CLOSED', label: 'CLOSED' }]} />
            <FilterSelect label={t('exceptions.colDomain')} value={reconDomain} onChange={setReconDomain} options={[{ value: '', label: t('exceptions.filterAllDomains') }, { value: 'INVENTORY', label: 'INVENTORY' }, { value: 'PAYMENT', label: 'PAYMENT' }, { value: 'MARKETPLACE', label: 'MARKETPLACE' }, { value: 'FAPIAO', label: 'FAPIAO' }, { value: 'NOTIFICATION', label: 'NOTIFICATION' }, { value: 'SYNC', label: 'SYNC' }]} />
            <span className="text-xs text-surface-muted">{t('exceptions.workItemTotal', { total: reconciliationSummaryQuery.data?.total ?? 0, open: reconciliationSummaryQuery.data?.open ?? 0 })}</span>
          </div>
          {reconciliationQuery.isLoading ? (
            <PageState state="loading" />
          ) : reconciliationQuery.isError ? (
            <EmptyState variant="error" description={apiErrorMessage(reconciliationQuery.error, t, 'exceptions.loadFailed')} onRetry={() => void reconciliationQuery.refetch()} />
          ) : (
            <div className="overflow-x-auto rounded-md border border-surface-border bg-surface-card">
              <table className="w-full min-w-[980px] text-left text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    {[t('exceptions.colWorkItem'), t('exceptions.colDomain'), t('exceptions.colType'), t('exceptions.colStatus'), t('exceptions.colExternalRef'), t('exceptions.colOrder'), t('exceptions.colDetail'), t('exceptions.colActions')].map((c) => (
                      <th key={c} scope="col" className="px-3 py-2 font-semibold">{c}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {workItems.map((item: any) => (
                    <tr key={item.id} className="border-t border-surface-border align-top">
                      <td className="px-3 py-2 font-mono text-surface-ink">{item.workItemNo}</td>
                      <td className="px-3 py-2"><Tag>{item.domain}</Tag></td>
                      <td className="px-3 py-2 font-mono text-surface-secondary">{item.discrepancyType}</td>
                      <td className="px-3 py-2"><StatusBadge tone={badgeTone(item.status)} label={item.status} size="sm" /></td>
                      <td className="px-3 py-2 font-mono text-surface-secondary">{item.externalRef || '—'}</td>
                      <td className="px-3 py-2 font-mono text-surface-secondary">{item.orderNo || '—'}</td>
                      <td className="max-w-[240px] px-3 py-2 text-surface-secondary">{item.reason || '—'}</td>
                      <td className="px-3 py-2">
                        <div className="flex flex-wrap gap-1">
                          {['OPEN', 'RETRYING'].includes(item.status) && (
                            <>
                              <Button size="sm" variant="secondary" loading={workItemAction.isPending} onClick={() => workItemAction.mutate({ id: item.id, action: 'retry' })}>
                                {t('exceptions.action.retry')}
                              </Button>
                              <Button size="sm" variant="secondary" loading={workItemAction.isPending} onClick={() => workItemAction.mutate({ id: item.id, action: 'ignore' })}>
                                {t('exceptions.action.ignore')}
                              </Button>
                            </>
                          )}
                          {item.status !== 'CLOSED' && (
                            <Button size="sm" variant="secondary" loading={workItemAction.isPending} onClick={() => workItemAction.mutate({ id: item.id, action: 'close' })}>
                              {t('exceptions.action.close')}
                            </Button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                  {workItems.length === 0 && (
                    <tr><td colSpan={8} className="px-3 py-6 text-center text-surface-muted">{t('exceptions.empty')}</td></tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {tab === 'notifications' && (
        <section aria-label={t('exceptions.tabNotifications')} className="space-y-4">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-4">
            <div className="rounded-md border border-surface-border bg-surface-card p-4">
              <div className="text-xs text-surface-muted">{t('exceptions.notificationFailed')}</div>
              <div className="mt-1 text-2xl font-semibold text-surface-ink">{notificationSummaryQuery.data?.failedCount ?? '—'}</div>
            </div>
            <div className="rounded-md border border-surface-border bg-surface-card p-4">
              <div className="text-xs text-surface-muted">{t('exceptions.notificationSent')}</div>
              <div className="mt-1 text-2xl font-semibold text-surface-ink">{notificationSummaryQuery.data?.sentCount ?? '—'}</div>
            </div>
            <div className="rounded-md border border-surface-border bg-surface-card p-4">
              <div className="text-xs text-surface-muted">{t('exceptions.notificationPending')}</div>
              <div className="mt-1 text-2xl font-semibold text-surface-ink">{notificationSummaryQuery.data?.pendingCount ?? '—'}</div>
            </div>
            <div className="rounded-md border border-surface-border bg-surface-card p-4">
              <div className="text-xs text-surface-muted">{t('exceptions.preferenceCount')}</div>
              <div className="mt-1 text-2xl font-semibold text-surface-ink">{notificationSummaryQuery.data?.preferenceCount ?? '—'}</div>
            </div>
          </div>
          {notificationSummaryQuery.isLoading ? (
            <PageState state="loading" />
          ) : notificationSummaryQuery.isError ? (
            <EmptyState variant="error" description={apiErrorMessage(notificationSummaryQuery.error, t, 'exceptions.loadFailed')} onRetry={() => void notificationSummaryQuery.refetch()} />
          ) : (
            <div className="overflow-x-auto rounded-md border border-surface-border bg-surface-card">
              <table className="w-full min-w-[860px] text-left text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    {[t('exceptions.colNotification'), t('exceptions.colChannel'), t('exceptions.colRecipient'), t('exceptions.colStatus'), t('exceptions.colDetail'), t('exceptions.colActions')].map((c) => (
                      <th key={c} scope="col" className="px-3 py-2 font-semibold">{c}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {failedNotifications.map((row: any) => (
                    <tr key={row.notificationNo} className="border-t border-surface-border align-top">
                      <td className="px-3 py-2 font-mono text-surface-ink">{row.notificationNo}</td>
                      <td className="px-3 py-2"><Tag>{row.channel}</Tag></td>
                      <td className="px-3 py-2 font-mono text-surface-secondary">{row.recipientMasked || '—'}</td>
                      <td className="px-3 py-2"><StatusBadge tone={badgeTone(row.status)} label={row.status} size="sm" /></td>
                      <td className="max-w-[260px] px-3 py-2 text-surface-secondary">{row.failureReason || '—'}</td>
                      <td className="px-3 py-2">
                        <Button size="sm" variant="secondary" loading={notificationRetry.isPending} onClick={() => notificationRetry.mutate(row.notificationNo)}>
                          {t('exceptions.action.retry_notification')}
                        </Button>
                      </td>
                    </tr>
                  ))}
                  {failedNotifications.length === 0 && (
                    <tr><td colSpan={6} className="px-3 py-6 text-center text-surface-muted">{t('exceptions.emptyNotifications')}</td></tr>
                  )}
                </tbody>
              </table>
            </div>
          )}
          {notificationSummaryQuery.data?.generatedAt && (
            <div className="text-xs text-surface-muted">{formatDateTime(notificationSummaryQuery.data.generatedAt)}</div>
          )}

          <div className="rounded-md border border-surface-border bg-surface-card p-4">
            <h3 className="text-sm font-semibold text-surface-ink">{t('exceptions.templatesTitle', { defaultValue: 'Notification templates (maker-checker)' })}</h3>
            <div className="mt-3 grid grid-cols-1 gap-2 md:grid-cols-3">
              <Input label={t('exceptions.templateCode', { defaultValue: 'Template code' })} value={templateCode} onChange={(e) => setTemplateCode(e.target.value)} />
              <Input label={t('exceptions.templateChannel', { defaultValue: 'Channel' })} value={templateChannel} onChange={(e) => setTemplateChannel(e.target.value)} />
              <Input label={t('exceptions.templateLocale', { defaultValue: 'Locale' })} value={templateLocale} onChange={(e) => setTemplateLocale(e.target.value)} />
              <Input label={t('exceptions.templateSubject', { defaultValue: 'Subject template' })} value={templateSubject} onChange={(e) => setTemplateSubject(e.target.value)} />
              <div className="md:col-span-2"><Input label={t('exceptions.templateContent', { defaultValue: 'Content template' })} value={templateContent} onChange={(e) => setTemplateContent(e.target.value)} /></div>
            </div>
            <div className="mt-2">
              <Button size="sm" loading={templateDraft.isPending} onClick={() => templateDraft.mutate()}>{t('exceptions.templateCreate', { defaultValue: 'Create draft' })}</Button>
            </div>
            {templatesQuery.isLoading ? (
              <div className="mt-3"><PageState state="loading" compact /></div>
            ) : templatesQuery.isError ? (
              <div className="mt-3"><EmptyState variant="error" compact description={apiErrorMessage(templatesQuery.error, t, 'exceptions.loadFailed')} onRetry={() => void templatesQuery.refetch()} /></div>
            ) : templates.length > 0 ? (
              <div className="mt-3 overflow-x-auto">
                <table className="w-full min-w-[760px] text-left text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      {[t('exceptions.templateCode', { defaultValue: 'Template code' }), t('exceptions.templateChannel', { defaultValue: 'Channel' }), t('exceptions.templateLocale', { defaultValue: 'Locale' }), t('exceptions.colStatus'), t('exceptions.colActions')].map((c) => (
                        <th key={c} scope="col" className="px-3 py-2 font-semibold">{c}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {templates.map((tpl: any) => (
                      <tr key={tpl.id} className="border-t border-surface-border align-top">
                        <td className="px-3 py-2 font-mono">{tpl.templateCode} v{tpl.versionNo}</td>
                        <td className="px-3 py-2"><Tag>{tpl.channel}</Tag></td>
                        <td className="px-3 py-2">{tpl.locale}</td>
                        <td className="px-3 py-2"><StatusBadge tone={badgeTone(tpl.status)} label={tpl.status} size="sm" /></td>
                        <td className="px-3 py-2">
                          <div className="flex flex-wrap gap-1">
                            {tpl.status === 'DRAFT' && (
                              <Button size="sm" variant="secondary" loading={templateAction.isPending} onClick={() => templateAction.mutate({ id: tpl.id, action: 'approve' })}>
                                {t('exceptions.templateApprove', { defaultValue: 'Approve' })}
                              </Button>
                            )}
                            {['APPROVED', 'RETIRED'].includes(tpl.status) && (
                              <Button size="sm" variant="secondary" loading={templateAction.isPending} onClick={() => templateAction.mutate({ id: tpl.id, action: 'activate' })}>
                                {t('exceptions.templateActivate', { defaultValue: 'Activate' })}
                              </Button>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : null}
            {templateResult && (
              <div role="status" className="mt-2 text-xs text-status-success">
                {templateResult.templateCode} v{templateResult.versionNo} · {templateResult.status}
              </div>
            )}
          </div>
        </section>
      )}
    </div>
  )
}
