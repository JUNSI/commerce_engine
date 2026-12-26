import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { CheckCircle2, RefreshCw, ShieldAlert } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import Badge from '@/components/ui/Badge'
import { usePermission } from '@/hooks/usePermission'
import { useToast } from '@/contexts/ToastContext'
import { highRiskApprovalApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

const ACTIONS = ['REFUND', 'POLICY_ACTIVATE', 'POLICY_ROLLBACK', 'ADAPTER_CONFIG', 'ADAPTER_SWITCH', 'INVENTORY_ADJUST', 'INVOICE_RED_FLUSH', 'AUDIT_EXPORT', 'DLQ_REPLAY', 'MANUAL_RISK_RELEASE']

function rowsOf(value: any): any[] {
  if (Array.isArray(value)) return value
  if (Array.isArray(value?.data)) return value.data
  return []
}

export default function HighRiskApprovalsPage() {
  const { t } = useTranslation()
  const { showToast } = useToast()
  const qc = useQueryClient()
  const canHandle = usePermission('sc:approval:handle')
  const [status, setStatus] = useState('')
  const [comment, setComment] = useState('')
  const [actionType, setActionType] = useState('INVENTORY_ADJUST')
  const [targetType, setTargetType] = useState('INVENTORY')
  const [targetId, setTargetId] = useState('')
  const [amount, setAmount] = useState('')
  const [reason, setReason] = useState('')
  const [expiresInSeconds, setExpiresInSeconds] = useState('')
  const [lastResult, setLastResult] = useState<any>(null)

  const listQuery = useQuery({
    queryKey: ['high-risk-approvals', status],
    queryFn: () => highRiskApprovalApi.list({ page: 0, size: 100, status: status || undefined }),
  })
  const anomaliesQuery = useQuery({
    queryKey: ['high-risk-approval-anomalies'],
    queryFn: () => highRiskApprovalApi.anomalies(),
  })

  const invalidate = () => {
    void qc.invalidateQueries({ queryKey: ['high-risk-approvals'] })
    void qc.invalidateQueries({ queryKey: ['high-risk-approval-anomalies'] })
  }

  const requestMut = useMutation({
    mutationFn: () => highRiskApprovalApi.request({
      actionType,
      targetType: targetType.trim(),
      targetId: targetId.trim(),
      amount: amount.trim() ? Number(amount) : undefined,
      currency: amount.trim() ? 'CNY' : undefined,
      reason: reason.trim() || undefined,
      expiresInSeconds: expiresInSeconds.trim() ? Number(expiresInSeconds) : undefined,
    }),
    onSuccess: (data) => {
      setLastResult(data)
      setTargetId('')
      setReason('')
      setAmount('')
      showToast(data?.required === false ? t('highRisk.belowThreshold', { defaultValue: 'Approval not required (below threshold)' }) : t('highRisk.requestCreated', { defaultValue: 'High-risk approval request created' }), 'success')
      invalidate()
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'highRisk.actionFailed'), 'error'),
  })
  const decisionMut = useMutation({
    mutationFn: ({ id, action }: { id: number; action: 'approve' | 'reject' }) =>
      action === 'approve' ? highRiskApprovalApi.approve(id, comment.trim() || undefined) : highRiskApprovalApi.reject(id, comment.trim() || undefined),
    onSuccess: () => {
      showToast(t('highRisk.decisionSaved', { defaultValue: 'Approval decision recorded' }), 'success')
      invalidate()
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'highRisk.actionFailed'), 'error'),
  })
  const expireMut = useMutation({
    mutationFn: () => highRiskApprovalApi.expire(),
    onSuccess: (data) => {
      setLastResult(data)
      showToast(t('highRisk.expiredCount', { defaultValue: 'Expired {{count}} request(s)', count: data?.expired ?? 0 }), 'success')
      invalidate()
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'highRisk.actionFailed'), 'error'),
  })

  const rows = rowsOf(listQuery.data)
  const anomalies = rowsOf(anomaliesQuery.data?.anomalies)
  const enforcementEnabled = anomaliesQuery.data?.enforcementEnabled

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.administration')}
        title={t('highRisk.title', { defaultValue: 'High-Risk Approvals' })}
        meta={<span className="text-xs text-surface-muted">{t('highRisk.subtitle', { defaultValue: 'Maker-checker approvals, break-glass, expiry sweep and anomaly detection' })}</span>}
        actions={(
          <Button size="sm" variant="secondary" loading={expireMut.isPending} disabled={!canHandle} onClick={() => expireMut.mutate()}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            {t('highRisk.expireDue', { defaultValue: 'Expire due requests' })}
          </Button>
        )}
      />
      {enforcementEnabled !== undefined && (
        <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
          {t('highRisk.enforcement', { defaultValue: 'Enforcement' })}: {enforcementEnabled ? t('highRisk.enabled', { defaultValue: 'Enabled' }) : t('highRisk.disabled', { defaultValue: 'Disabled (default)' })}
        </div>
      )}

      <Card title={t('highRisk.anomaliesTitle', { defaultValue: 'Anomaly scan' })}>
        {anomaliesQuery.isLoading ? <PageState state="loading" compact /> : anomaliesQuery.isError ? (
          <EmptyState variant="error" compact description={apiErrorMessage(anomaliesQuery.error, t, 'highRisk.loadFailed')} onRetry={() => void anomaliesQuery.refetch()} />
        ) : anomalies.length === 0 ? (
          <div className="flex items-center gap-2 text-xs text-status-success"><CheckCircle2 className="h-4 w-4" aria-hidden="true" />{t('highRisk.noAnomalies', { defaultValue: 'No anomalies detected' })}</div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead className="bg-surface-subtle text-surface-muted">
                <tr>
                  <th className="px-3 py-2 text-left">{t('highRisk.rule', { defaultValue: 'Rule' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.severity', { defaultValue: 'Severity' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.requestNo', { defaultValue: 'Request' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.detail', { defaultValue: 'Detail' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.detectedAt', { defaultValue: 'Detected at' })}</th>
                </tr>
              </thead>
              <tbody>
                {anomalies.map((a: any, idx: number) => (
                  <tr key={`${a.rule}-${a.requestNo || idx}`} className="border-t border-surface-border/60">
                    <td className="px-3 py-2"><Badge tone={a.severity === 'HIGH' ? 'danger' : 'warning'} size="sm">{a.rule}</Badge></td>
                    <td className="px-3 py-2">{a.severity}</td>
                    <td className="px-3 py-2 font-mono">{a.requestNo || '—'}</td>
                    <td className="px-3 py-2">{a.detail}</td>
                    <td className="px-3 py-2 text-surface-muted">{a.detectedAt ? formatDateTime(a.detectedAt) : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      <Card title={t('highRisk.requestTitle', { defaultValue: 'Request high-risk approval' })}>
        <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('highRisk.actionType', { defaultValue: 'Action type' })}</label>
            <NativeSelect value={actionType} onChange={(e) => setActionType(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
              {ACTIONS.map((a) => <option key={a} value={a}>{a}</option>)}
            </NativeSelect>
          </div>
          <Input label={t('highRisk.targetType', { defaultValue: 'Target type' })} value={targetType} onChange={(e) => setTargetType(e.target.value)} />
          <Input label={t('highRisk.targetId', { defaultValue: 'Target ID' })} value={targetId} onChange={(e) => setTargetId(e.target.value)} />
          <Input label={t('highRisk.amount', { defaultValue: 'Amount (optional)' })} value={amount} onChange={(e) => setAmount(e.target.value)} />
          <Input label={t('highRisk.expiresInSeconds', { defaultValue: 'Expires in seconds (optional)' })} value={expiresInSeconds} onChange={(e) => setExpiresInSeconds(e.target.value)} />
          <Input label={t('highRisk.reason', { defaultValue: 'Reason' })} value={reason} onChange={(e) => setReason(e.target.value)} />
        </div>
        <div className="mt-3 flex items-center gap-2">
          <Button size="sm" loading={requestMut.isPending} disabled={!targetType.trim() || !targetId.trim()} onClick={() => requestMut.mutate()}>
            {t('highRisk.requestApproval', { defaultValue: 'Create request' })}
          </Button>
          {lastResult && (
            <span role="status" className="text-xs text-status-success">
              {lastResult.requestNo || lastResult.outcome || 'OK'}{lastResult.status ? ` · ${lastResult.status}` : ''}{lastResult.expired !== undefined ? ` · expired=${lastResult.expired}` : ''}
            </span>
          )}
        </div>
      </Card>

      <Card title={t('highRisk.listTitle', { defaultValue: 'High-risk approval requests' })}>
        <div className="mb-3 flex flex-wrap items-end gap-3">
          <div className="w-48">
            <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('highRisk.status', { defaultValue: 'Status' })}</label>
            <NativeSelect value={status} onChange={(e) => setStatus(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
              {['', 'PENDING', 'APPROVED', 'REJECTED', 'EXPIRED'].map((s) => <option key={s || 'all'} value={s}>{s || t('common.all', { defaultValue: 'All' })}</option>)}
            </NativeSelect>
          </div>
          <div className="min-w-[220px] flex-1"><Input label={t('highRisk.comment', { defaultValue: 'Decision comment' })} value={comment} onChange={(e) => setComment(e.target.value)} /></div>
          <Button size="sm" variant="secondary" onClick={() => void listQuery.refetch()}>{t('common.refresh', { defaultValue: 'Refresh' })}</Button>
        </div>
        {listQuery.isLoading ? <PageState state="loading" compact /> : listQuery.isError ? (
          <EmptyState variant="error" compact description={apiErrorMessage(listQuery.error, t, 'highRisk.loadFailed')} onRetry={() => void listQuery.refetch()} />
        ) : rows.length === 0 ? <EmptyState variant="empty" compact /> : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs">
              <thead className="bg-surface-subtle text-surface-muted">
                <tr>
                  <th className="px-3 py-2 text-left">{t('highRisk.requestNo', { defaultValue: 'Request' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.actionType', { defaultValue: 'Action type' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.target', { defaultValue: 'Target' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.amount', { defaultValue: 'Amount' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.requester', { defaultValue: 'Requester' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.status', { defaultValue: 'Status' })}</th>
                  <th className="px-3 py-2 text-left">{t('highRisk.expiresAt', { defaultValue: 'Expires at' })}</th>
                  <th className="px-3 py-2 text-right">{t('highRisk.actions', { defaultValue: 'Actions' })}</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row: any) => (
                  <tr key={row.id} className="border-t border-surface-border/60">
                    <td className="px-3 py-2 font-mono">{row.requestNo}</td>
                    <td className="px-3 py-2"><Badge tone={row.actionType === 'REFUND' ? 'danger' : 'info'} size="sm">{row.actionType}</Badge></td>
                    <td className="px-3 py-2 font-mono">{row.targetType}:{row.targetId}</td>
                    <td className="px-3 py-2">{row.amount != null ? `${row.amount} ${row.currency || ''}` : '—'}</td>
                    <td className="px-3 py-2">{row.requester || '—'}</td>
                    <td className="px-3 py-2"><Badge tone={row.status === 'APPROVED' ? 'success' : row.status === 'REJECTED' || row.status === 'EXPIRED' ? 'default' : 'warning'} size="sm">{row.status}</Badge>{row.breakGlass && <Badge tone="danger" size="sm">BREAK_GLASS</Badge>}</td>
                    <td className="px-3 py-2 text-surface-muted">{row.expiresAt ? formatDateTime(row.expiresAt) : '—'}</td>
                    <td className="px-3 py-2 text-right">
                      {row.status === 'PENDING' && (
                        <div className="inline-flex gap-1.5">
                          <Button size="sm" variant="secondary" disabled={!canHandle} loading={decisionMut.isPending} onClick={() => decisionMut.mutate({ id: row.id, action: 'approve' })}>
                            {t('highRisk.approve', { defaultValue: 'Approve' })}
                          </Button>
                          <Button size="sm" variant="danger" disabled={!canHandle} loading={decisionMut.isPending} onClick={() => decisionMut.mutate({ id: row.id, action: 'reject' })}>
                            {t('highRisk.reject', { defaultValue: 'Reject' })}
                          </Button>
                        </div>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
      <div className="flex items-start gap-2 rounded-md border border-surface-border bg-surface-subtle px-3 py-2 text-xs text-surface-muted">
        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
        <span>{t('highRisk.sodHint', { defaultValue: 'Separation of duties: requester cannot approve their own request. Break-glass is disabled unless explicitly enabled and is audited/anomaly-scanned.' })}</span>
      </div>
    </div>
  )
}
