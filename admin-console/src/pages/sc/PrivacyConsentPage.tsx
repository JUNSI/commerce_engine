import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { Database, FileLock2, UserX } from 'lucide-react'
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
import { ciamApi, consentApi, privacyApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type PrivacyTab = 'lifecycle' | 'consent' | 'sessions'

function rowsOf(value: any): any[] {
  if (Array.isArray(value)) return value
  if (Array.isArray(value?.data)) return value.data
  return []
}

export default function PrivacyConsentPage() {
  const { t } = useTranslation()
  const { showToast } = useToast()
  const qc = useQueryClient()
  const [searchParams] = useSearchParams()
  const canEditCustomer = usePermission('oc:customer:edit')
  const canEditConfig = usePermission('sc:config:edit')
  const canViewConfig = usePermission('sc:config:view')
  const canViewAudit = usePermission('sc:audit:view')
  const canViewCustomer = usePermission('oc:customer:view')
  const canView = canViewConfig || canViewAudit || canViewCustomer

  const [tab, setTab] = useState<PrivacyTab>('lifecycle')
  const [customerId, setCustomerId] = useState(searchParams.get('customerId') || '')
  const [lookupId, setLookupId] = useState(searchParams.get('customerId') || '')

  const [subjectName, setSubjectName] = useState('')
  const [subjectPhone, setSubjectPhone] = useState('')
  const [subjectEmail, setSubjectEmail] = useState('')
  const [holdReason, setHoldReason] = useState('')
  const [eraseReason, setEraseReason] = useState('PIPL_ERASURE_REQUEST')
  const [actionResult, setActionResult] = useState<any>(null)
  const [actionError, setActionError] = useState<string | null>(null)

  const [consentSubject, setConsentSubject] = useState('')
  const [consentChannel, setConsentChannel] = useState('EMAIL')
  const [consentRecipient, setConsentRecipient] = useState('')
  const [consentPurpose, setConsentPurpose] = useState('NOTIFICATION')
  const [consentStatus, setConsentStatus] = useState<'GRANTED' | 'WITHDRAWN'>('WITHDRAWN')
  const [consentPolicyVersion, setConsentPolicyVersion] = useState('')
  const [propagationSubject, setPropagationSubject] = useState('')

  const [sessionCustomerId, setSessionCustomerId] = useState(searchParams.get('customerId') || '')
  const [sessionLookupId, setSessionLookupId] = useState(searchParams.get('customerId') || '')
  const [sessionReason, setSessionReason] = useState('operator revoke')

  const privacyQuery = useQuery({
    queryKey: ['privacy-status', lookupId],
    queryFn: () => privacyApi.status(lookupId.trim() || undefined),
    enabled: tab === 'lifecycle' && canView,
  })
  const registerMut = useMutation({
    mutationFn: () => privacyApi.registerSubject({
      name: subjectName.trim(),
      phone: subjectPhone.trim() || undefined,
      email: subjectEmail.trim() || undefined,
      customerNo: customerId.trim() || undefined,
    }),
    onSuccess: (data) => {
      setActionResult(data)
      setActionError(null)
      setSubjectName('')
      setSubjectPhone('')
      setSubjectEmail('')
      showToast(t('privacy.subjectRegistered', { defaultValue: 'Privacy subject registered' }), 'success')
      void qc.invalidateQueries({ queryKey: ['privacy-status'] })
    },
    onError: (e) => { setActionError(apiErrorMessage(e, t, 'privacy.actionFailed')); showToast(apiErrorMessage(e, t, 'privacy.actionFailed'), 'error') },
  })
  const legalHoldMut = useMutation({
    mutationFn: () => privacyApi.setLegalHold(customerId.trim(), holdReason.trim()),
    onSuccess: (data) => {
      setActionResult(data)
      setActionError(null)
      setHoldReason('')
      showToast(t('privacy.holdSet', { defaultValue: 'Legal hold created' }), 'success')
      void qc.invalidateQueries({ queryKey: ['privacy-status'] })
    },
    onError: (e) => { setActionError(apiErrorMessage(e, t, 'privacy.actionFailed')); showToast(apiErrorMessage(e, t, 'privacy.actionFailed'), 'error') },
  })
  const releaseHoldMut = useMutation({
    mutationFn: (id: number) => privacyApi.releaseLegalHold(id, 'released from console'),
    onSuccess: (data) => {
      setActionResult(data)
      showToast(t('privacy.holdReleased', { defaultValue: 'Legal hold released' }), 'success')
      void qc.invalidateQueries({ queryKey: ['privacy-status'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'privacy.actionFailed'), 'error'),
  })
  const eraseMut = useMutation({
    mutationFn: () => privacyApi.erase(customerId.trim(), eraseReason.trim() || undefined),
    onSuccess: (data) => {
      setActionResult(data)
      setActionError(null)
      showToast(t('privacy.erased', { defaultValue: 'Subject anonymized' }), 'success')
      void qc.invalidateQueries({ queryKey: ['privacy-status'] })
    },
    onError: (e) => { setActionError(apiErrorMessage(e, t, 'privacy.actionFailed')); showToast(apiErrorMessage(e, t, 'privacy.actionFailed'), 'error') },
  })

  const consentQuery = useQuery({
    queryKey: ['consent-records', consentSubject],
    queryFn: () => consentApi.list({ subject: consentSubject.trim() || undefined }),
    enabled: tab === 'consent' && canView,
  })
  const propagationQuery = useQuery({
    queryKey: ['consent-propagation', propagationSubject],
    queryFn: () => consentApi.propagation(propagationSubject.trim() || undefined),
    enabled: tab === 'consent' && canView,
  })
  const consentMut = useMutation({
    mutationFn: (action: 'upsert' | 'withdraw') => {
      const body = {
        subject: consentSubject.trim() || undefined,
        channel: consentChannel.trim(),
        recipient: consentRecipient.trim(),
        purpose: consentPurpose.trim(),
        status: action === 'withdraw' ? 'WITHDRAWN' : consentStatus,
        policyVersion: consentPolicyVersion.trim() || undefined,
        evidence: 'console',
      }
      return action === 'withdraw' ? consentApi.withdraw(body) : consentApi.upsert(body)
    },
    onSuccess: () => {
      showToast(t('privacy.consentUpdated', { defaultValue: 'Consent ledger updated' }), 'success')
      void qc.invalidateQueries({ queryKey: ['consent-records'] })
      void qc.invalidateQueries({ queryKey: ['consent-propagation'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'privacy.consentFailed'), 'error'),
  })

  const sessionsQuery = useQuery({
    queryKey: ['ciam-sessions', sessionLookupId],
    queryFn: () => ciamApi.sessions(sessionLookupId.trim()),
    enabled: tab === 'sessions' && Boolean(sessionLookupId.trim()) && canView,
  })
  const revokeSessionMut = useMutation({
    mutationFn: (sessionId: string) => ciamApi.revokeSession(sessionId, sessionReason.trim() || undefined),
    onSuccess: () => {
      showToast(t('privacy.sessionRevoked', { defaultValue: 'Customer session revoked' }), 'success')
      void qc.invalidateQueries({ queryKey: ['ciam-sessions'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'privacy.sessionRevokeFailed'), 'error'),
  })
  const deleteCustomerMut = useMutation({
    mutationFn: () => ciamApi.deleteCustomer(sessionLookupId.trim()),
    onSuccess: (data) => {
      setActionResult(data)
      showToast(t('privacy.customerDeleted', { defaultValue: 'Customer sessions deleted' }), 'success')
      void qc.invalidateQueries({ queryKey: ['ciam-sessions'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'privacy.deleteFailed'), 'error'),
  })

  const privacyStatus = privacyQuery.data
  const holds = rowsOf(privacyStatus?.legalHolds)
  const erasures = rowsOf(privacyStatus?.erasures)
  const consents = rowsOf(consentQuery.data)
  const propagation = rowsOf(propagationQuery.data)
  const sessions = rowsOf(sessionsQuery.data)
  const tabs: Array<{ key: PrivacyTab; label: string; icon: any }> = useMemo(() => [
    { key: 'lifecycle', label: t('privacy.tabLifecycle', { defaultValue: 'Privacy Lifecycle' }), icon: FileLock2 },
    { key: 'consent', label: t('privacy.tabConsent', { defaultValue: 'Consent Ledger' }), icon: Database },
    { key: 'sessions', label: t('privacy.tabSessions', { defaultValue: 'Customer Sessions' }), icon: UserX },
  ], [t])

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.administration')}
        title={t('privacy.title', { defaultValue: 'Privacy & Consent' })}
        meta={<span className="text-xs text-surface-muted">{t('privacy.subtitle', { defaultValue: 'Subject registry, legal hold, PIPL erasure, consent propagation and customer CIAM sessions' })}</span>}
      />
      {!canView && (
        <div role="alert" className="rounded-md border border-status-warning-border bg-status-warning-bg px-4 py-3 text-sm text-status-warning">
          {t('privacy.noViewPermission', { defaultValue: 'You do not have permission to view privacy or consent data.' })}
        </div>
      )}
      <div className="flex flex-wrap gap-2" role="tablist" aria-label={t('privacy.title', { defaultValue: 'Privacy & Consent' })}>
        {tabs.map(({ key, label, icon: Icon }) => (
          <button
            key={key}
            type="button"
            role="tab"
            aria-selected={tab === key}
            onClick={() => setTab(key)}
            className={`inline-flex min-h-[36px] items-center gap-1.5 rounded-md border px-3 py-1.5 text-sm font-medium ${
              tab === key ? 'border-primary-700 bg-primary-700 text-white' : 'border-surface-border bg-surface-card text-surface-ink hover:bg-surface-subtle'
            }`}
          >
            <Icon className="h-4 w-4" aria-hidden="true" />
            {label}
          </button>
        ))}
      </div>

      {tab === 'lifecycle' && (
        <div className="space-y-4">
          <Card title={t('privacy.subjectTitle', { defaultValue: 'Privacy subject lookup & registration' })}>
            <div className="flex flex-wrap items-end gap-3">
              <div className="min-w-[220px] flex-1">
                <Input label={t('privacy.customerId', { defaultValue: 'Customer ID / customer no.' })} value={lookupId} onChange={(e) => { setLookupId(e.target.value); setCustomerId(e.target.value) }} placeholder="1 or CUST-001" />
              </div>
              <Button variant="secondary" onClick={() => void privacyQuery.refetch()}>{t('privacy.lookup', { defaultValue: 'Lookup status' })}</Button>
            </div>
            {actionError && <div role="alert" className="mt-3 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>}
            {privacyQuery.isLoading ? <div className="mt-4"><PageState state="loading" compact /></div> : privacyQuery.isError ? (
              <div className="mt-4"><EmptyState variant="error" compact description={apiErrorMessage(privacyQuery.error, t, 'privacy.loadFailed')} onRetry={() => void privacyQuery.refetch()} /></div>
            ) : privacyStatus ? (
              <div className="mt-4 space-y-3">
                <div className="flex flex-wrap items-center gap-3 text-xs text-surface-secondary">
                  <span>{t('privacy.tenant', { defaultValue: 'Tenant' })}: <b>{privacyStatus.tenantId || '—'}</b></span>
                  <span>{t('privacy.activeLegalHolds', { defaultValue: 'Active legal holds' })}: <b>{privacyStatus.activeLegalHolds ?? 0}</b></span>
                  <span>{t('privacy.customerId', { defaultValue: 'Customer ID' })}: <b>{privacyStatus.customerId || '—'}</b></span>
                </div>
                {holds.length > 0 && (
                  <div className="overflow-x-auto rounded-md border border-surface-border">
                    <table className="w-full text-xs">
                      <thead className="bg-surface-subtle text-surface-muted">
                        <tr>
                          <th className="px-3 py-2 text-left">ID</th>
                          <th className="px-3 py-2 text-left">{t('privacy.customerId', { defaultValue: 'Customer ID' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.reason', { defaultValue: 'Reason' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.status', { defaultValue: 'Status' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.createdAt', { defaultValue: 'Created at' })}</th>
                          <th className="px-3 py-2 text-right">{t('privacy.actions', { defaultValue: 'Actions' })}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {holds.map((h: any) => (
                          <tr key={h.id} className="border-t border-surface-border/60">
                            <td className="px-3 py-2 font-mono">{h.id}</td>
                            <td className="px-3 py-2 font-mono">{h.customerId}</td>
                            <td className="px-3 py-2">{h.reason || '—'}</td>
                            <td className="px-3 py-2"><Badge tone={h.status === 'ACTIVE' ? 'warning' : 'default'} size="sm">{h.status}</Badge></td>
                            <td className="px-3 py-2 text-surface-muted">{h.createdAt ? formatDateTime(h.createdAt) : '—'}</td>
                            <td className="px-3 py-2 text-right">
                              {h.status === 'ACTIVE' && (
                                <Button size="sm" variant="secondary" disabled={!canEditConfig} loading={releaseHoldMut.isPending} onClick={() => releaseHoldMut.mutate(h.id)}>
                                  {t('privacy.releaseHold', { defaultValue: 'Release' })}
                                </Button>
                              )}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
                {erasures.length > 0 && (
                  <div className="overflow-x-auto rounded-md border border-surface-border">
                    <table className="w-full text-xs">
                      <thead className="bg-surface-subtle text-surface-muted">
                        <tr>
                          <th className="px-3 py-2 text-left">{t('privacy.erasureNo', { defaultValue: 'Erasure' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.customerId', { defaultValue: 'Customer ID' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.reason', { defaultValue: 'Reason' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.status', { defaultValue: 'Status' })}</th>
                          <th className="px-3 py-2 text-left">{t('privacy.createdAt', { defaultValue: 'Created at' })}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {erasures.map((row: any, idx: number) => (
                          <tr key={row.erasureNo || idx} className="border-t border-surface-border/60">
                            <td className="px-3 py-2 font-mono">{row.erasureNo || '—'}</td>
                            <td className="px-3 py-2 font-mono">{row.customerId || '—'}</td>
                            <td className="px-3 py-2">{row.reason || '—'}</td>
                            <td className="px-3 py-2"><Badge tone={row.status === 'EXECUTED' ? 'success' : row.status === 'BLOCKED_LEGAL_HOLD' ? 'warning' : 'default'} size="sm">{row.status}</Badge></td>
                            <td className="px-3 py-2 text-surface-muted">{row.createdAt ? formatDateTime(row.createdAt) : '—'}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            ) : null}
          </Card>

          <Card title={t('privacy.actionsTitle', { defaultValue: 'Governance actions' })}>
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
              <div className="space-y-2 rounded-md border border-surface-border p-3">
                <h3 className="text-sm font-medium text-surface-ink">{t('privacy.registerSubject', { defaultValue: 'Register subject' })}</h3>
                <Input label={t('privacy.customerId', { defaultValue: 'Customer ID / customer no.' })} value={customerId} onChange={(e) => setCustomerId(e.target.value)} />
                <Input label={t('privacy.name', { defaultValue: 'Name' })} value={subjectName} onChange={(e) => setSubjectName(e.target.value)} />
                <Input label={t('privacy.phone', { defaultValue: 'Phone' })} value={subjectPhone} onChange={(e) => setSubjectPhone(e.target.value)} />
                <Input label={t('privacy.email', { defaultValue: 'Email' })} value={subjectEmail} onChange={(e) => setSubjectEmail(e.target.value)} />
                <Button size="sm" disabled={!canEditCustomer || !subjectName.trim()} loading={registerMut.isPending} onClick={() => registerMut.mutate()}>
                  {t('privacy.register', { defaultValue: 'Register' })}
                </Button>
              </div>
              <div className="space-y-2 rounded-md border border-surface-border p-3">
                <h3 className="text-sm font-medium text-surface-ink">{t('privacy.legalHold', { defaultValue: 'Set legal hold' })}</h3>
                <Input label={t('privacy.reason', { defaultValue: 'Reason' })} value={holdReason} onChange={(e) => setHoldReason(e.target.value)} placeholder="Litigation hold" />
                <Button size="sm" variant="secondary" disabled={!canEditConfig || !customerId.trim() || !holdReason.trim()} loading={legalHoldMut.isPending} onClick={() => legalHoldMut.mutate()}>
                  {t('privacy.setHold', { defaultValue: 'Set legal hold' })}
                </Button>
                <p className="text-xs text-surface-muted">{t('privacy.holdHint', { defaultValue: 'Active legal holds block erasure (409).' })}</p>
              </div>
              <div className="space-y-2 rounded-md border border-surface-border p-3">
                <h3 className="text-sm font-medium text-surface-ink">{t('privacy.eraseTitle', { defaultValue: 'PIPL erasure / anonymization' })}</h3>
                <Input label={t('privacy.reason', { defaultValue: 'Reason' })} value={eraseReason} onChange={(e) => setEraseReason(e.target.value)} />
                <Button size="sm" variant="danger" disabled={!canEditConfig || !customerId.trim()} loading={eraseMut.isPending} onClick={() => eraseMut.mutate()}>
                  {t('privacy.erase', { defaultValue: 'Erase & anonymize' })}
                </Button>
                <p className="text-xs text-surface-muted">{t('privacy.eraseHint', { defaultValue: 'Irreversibly anonymizes name, phone, email and store code; blocked while a legal hold is active.' })}</p>
              </div>
            </div>
            {actionResult && (
              <div role="status" className="mt-3 rounded-md border border-surface-border bg-surface-subtle p-3 text-xs">
                <pre className="max-h-52 overflow-auto whitespace-pre-wrap break-all">{JSON.stringify(actionResult, null, 2)}</pre>
              </div>
            )}
          </Card>
        </div>
      )}

      {tab === 'consent' && (
        <div className="space-y-4">
          <Card title={t('privacy.consentTitle', { defaultValue: 'Consent records' })}>
            <div className="flex flex-wrap items-end gap-3">
              <div className="min-w-[220px] flex-1"><Input label={t('privacy.subject', { defaultValue: 'Subject' })} value={consentSubject} onChange={(e) => setConsentSubject(e.target.value)} placeholder="customerId or recipient" /></div>
              <Button variant="secondary" onClick={() => void consentQuery.refetch()}>{t('privacy.refreshConsent', { defaultValue: 'Refresh' })}</Button>
            </div>
            {consentQuery.isLoading ? <div className="mt-3"><PageState state="loading" compact /></div> : consentQuery.isError ? (
              <div className="mt-3"><EmptyState variant="error" compact description={apiErrorMessage(consentQuery.error, t, 'privacy.loadFailed')} onRetry={() => void consentQuery.refetch()} /></div>
            ) : consents.length === 0 ? <div className="mt-3"><EmptyState variant="empty" compact /></div> : (
              <div className="mt-3 overflow-x-auto rounded-md border border-surface-border">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      <th className="px-3 py-2 text-left">{t('privacy.subject', { defaultValue: 'Subject' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.channel', { defaultValue: 'Channel' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.recipient', { defaultValue: 'Recipient' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.purpose', { defaultValue: 'Purpose' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.status', { defaultValue: 'Status' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.updatedAt', { defaultValue: 'Updated at' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {consents.map((row: any) => (
                      <tr key={row.id} className="border-t border-surface-border/60">
                        <td className="px-3 py-2 break-all">{row.subject}</td>
                        <td className="px-3 py-2">{row.channel}</td>
                        <td className="px-3 py-2 break-all">{row.recipient}</td>
                        <td className="px-3 py-2">{row.purpose}</td>
                        <td className="px-3 py-2"><Badge tone={row.status === 'GRANTED' ? 'success' : 'warning'} size="sm">{row.status}</Badge></td>
                        <td className="px-3 py-2 text-surface-muted">{row.updatedAt ? formatDateTime(row.updatedAt) : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            <div className="mt-4 grid grid-cols-1 gap-3 rounded-md border border-surface-border p-3 md:grid-cols-3">
              <Input label={t('privacy.subject', { defaultValue: 'Subject' })} value={consentSubject} onChange={(e) => setConsentSubject(e.target.value)} />
              <Input label={t('privacy.channel', { defaultValue: 'Channel' })} value={consentChannel} onChange={(e) => setConsentChannel(e.target.value)} placeholder="EMAIL" />
              <Input label={t('privacy.recipient', { defaultValue: 'Recipient' })} value={consentRecipient} onChange={(e) => setConsentRecipient(e.target.value)} placeholder="user@example.com" />
              <Input label={t('privacy.purpose', { defaultValue: 'Purpose' })} value={consentPurpose} onChange={(e) => setConsentPurpose(e.target.value)} />
              <div>
                <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('privacy.status', { defaultValue: 'Status' })}</label>
                <NativeSelect value={consentStatus} onChange={(e) => setConsentStatus(e.target.value as 'GRANTED' | 'WITHDRAWN')} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                  <option value="GRANTED">GRANTED</option>
                  <option value="WITHDRAWN">WITHDRAWN</option>
                </NativeSelect>
              </div>
              <Input label={t('privacy.policyVersion', { defaultValue: 'Policy version' })} value={consentPolicyVersion} onChange={(e) => setConsentPolicyVersion(e.target.value)} />
            </div>
            <div className="mt-3 flex flex-wrap gap-2">
              <Button size="sm" disabled={!canEditConfig || !consentRecipient.trim()} loading={consentMut.isPending} onClick={() => consentMut.mutate('upsert')}>
                {t('privacy.upsertConsent', { defaultValue: 'Save consent' })}
              </Button>
              <Button size="sm" variant="danger" disabled={!canEditConfig || !consentRecipient.trim()} loading={consentMut.isPending} onClick={() => consentMut.mutate('withdraw')}>
                {t('privacy.withdrawConsent', { defaultValue: 'Withdraw consent' })}
              </Button>
            </div>
          </Card>

          <Card title={t('privacy.propagationTitle', { defaultValue: 'Consent propagation trace' })}>
            <div className="mb-3 flex flex-wrap items-end gap-3">
              <div className="min-w-[220px] flex-1"><Input label={t('privacy.subject', { defaultValue: 'Subject' })} value={propagationSubject} onChange={(e) => setPropagationSubject(e.target.value)} /></div>
              <Button size="sm" variant="secondary" onClick={() => void propagationQuery.refetch()}>{t('privacy.refreshPropagation', { defaultValue: 'Refresh trace' })}</Button>
            </div>
            {propagationQuery.isLoading ? <PageState state="loading" compact /> : propagationQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(propagationQuery.error, t, 'privacy.loadFailed')} onRetry={() => void propagationQuery.refetch()} />
            ) : propagation.length === 0 ? <EmptyState variant="empty" compact /> : (
              <div className="overflow-x-auto rounded-md border border-surface-border">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      <th className="px-3 py-2 text-left">{t('privacy.subject', { defaultValue: 'Subject' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.target', { defaultValue: 'Target' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.result', { defaultValue: 'Outcome' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.detail', { defaultValue: 'Detail' })}</th>
                      <th className="px-3 py-2 text-left">{t('privacy.createdAt', { defaultValue: 'Created at' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {propagation.map((row: any) => (
                      <tr key={row.id} className="border-t border-surface-border/60">
                        <td className="px-3 py-2 break-all">{row.subject}</td>
                        <td className="px-3 py-2">{row.target}</td>
                        <td className="px-3 py-2"><Badge tone={row.consentStatus === 'GRANTED' ? 'success' : 'warning'} size="sm">{row.outcome}</Badge></td>
                        <td className="px-3 py-2 break-all">{row.detail || '—'}</td>
                        <td className="px-3 py-2 text-surface-muted">{row.createdAt ? formatDateTime(row.createdAt) : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </Card>
        </div>
      )}

      {tab === 'sessions' && (
        <Card title={t('privacy.sessionsTitle', { defaultValue: 'Customer CIAM sessions' })}>
          <div className="flex flex-wrap items-end gap-3">
            <div className="min-w-[220px] flex-1"><Input label={t('privacy.customerId', { defaultValue: 'Customer ID' })} value={sessionCustomerId} onChange={(e) => setSessionCustomerId(e.target.value)} /></div>
            <Button variant="secondary" onClick={() => setSessionLookupId(sessionCustomerId.trim())}>{t('privacy.lookupSessions', { defaultValue: 'Lookup sessions' })}</Button>
            <Button variant="danger" disabled={!canEditCustomer || !sessionLookupId.trim()} loading={deleteCustomerMut.isPending} onClick={() => deleteCustomerMut.mutate()}>
              {t('privacy.deleteCustomer', { defaultValue: 'Delete customer sessions' })}
            </Button>
          </div>
          <div className="mt-3 mb-3 min-w-[220px]"><Input label={t('privacy.revokeReason', { defaultValue: 'Revoke reason' })} value={sessionReason} onChange={(e) => setSessionReason(e.target.value)} /></div>
          {!sessionLookupId.trim() ? <EmptyState variant="empty" compact description={t('privacy.lookupHint', { defaultValue: 'Enter a customer ID to list CIAM sessions.' })} /> : sessionsQuery.isLoading ? <PageState state="loading" compact /> : sessionsQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(sessionsQuery.error, t, 'privacy.loadFailed')} onRetry={() => void sessionsQuery.refetch()} />
          ) : sessions.length === 0 ? <EmptyState variant="empty" compact /> : (
            <div className="overflow-x-auto rounded-md border border-surface-border">
              <table className="w-full text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    <th className="px-3 py-2 text-left">{t('privacy.sessionId', { defaultValue: 'Session' })}</th>
                    <th className="px-3 py-2 text-left">{t('privacy.channel', { defaultValue: 'Channel' })}</th>
                    <th className="px-3 py-2 text-left">{t('privacy.status', { defaultValue: 'Status' })}</th>
                    <th className="px-3 py-2 text-left">{t('privacy.expiresAt', { defaultValue: 'Expires at' })}</th>
                    <th className="px-3 py-2 text-right">{t('privacy.actions', { defaultValue: 'Actions' })}</th>
                  </tr>
                </thead>
                <tbody>
                  {sessions.map((s: any) => (
                    <tr key={s.sessionId} className="border-t border-surface-border/60">
                      <td className="px-3 py-2 font-mono break-all">{s.sessionId}</td>
                      <td className="px-3 py-2">{s.channel}</td>
                      <td className="px-3 py-2"><Badge tone={s.status === 'ACTIVE' ? 'success' : 'default'} size="sm">{s.status}</Badge></td>
                      <td className="px-3 py-2 text-surface-muted">{s.expiresAt ? formatDateTime(s.expiresAt) : '—'}</td>
                      <td className="px-3 py-2 text-right">
                        {s.status === 'ACTIVE' && (
                          <Button size="sm" variant="danger" disabled={!canEditCustomer} loading={revokeSessionMut.isPending} onClick={() => revokeSessionMut.mutate(s.sessionId)}>
                            {t('privacy.revokeSession', { defaultValue: 'Revoke' })}
                          </Button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}
    </div>
  )
}
