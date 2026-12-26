import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { KeyRound, RefreshCw, ShieldCheck, Users } from 'lucide-react'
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
import { accessGovernanceApi, myAccessApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type AccessTab = 'pdp' | 'delegations' | 'reviews' | 'sessions' | 'myaccess'

function asRows(value: any): any[] {
  if (Array.isArray(value)) return value
  if (Array.isArray(value?.data)) return value.data
  if (Array.isArray(value?.content)) return value.content
  return []
}

export default function AccessGovernancePage() {
  const { t } = useTranslation()
  const { showToast } = useToast()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:role:edit')
  const [tab, setTab] = useState<AccessTab>('pdp')

  const [permission, setPermission] = useState('oc:order:view')
  const [pdpChannel, setPdpChannel] = useState('web')
  const [storeCode, setStoreCode] = useState('')
  const [sellingEntityId, setSellingEntityId] = useState('')
  const [region, setRegion] = useState('')
  const [fields, setFields] = useState('phone,email')
  const [pdpResult, setPdpResult] = useState<any>(null)

  const [delegatee, setDelegatee] = useState('')
  const [delegatePermissions, setDelegatePermissions] = useState('oc:order:view')
  const [delegateScope, setDelegateScope] = useState('{}')
  const [delegateHours, setDelegateHours] = useState('24')
  const [delegationResult, setDelegationResult] = useState<any>(null)

  const [campaignName, setCampaignName] = useState('')
  const [campaignDays, setCampaignDays] = useState('7')
  const [selectedCampaign, setSelectedCampaign] = useState<string | null>(null)
  const [reviewResult, setReviewResult] = useState<any>(null)

  const [sessionReason, setSessionReason] = useState('operator revoke')
  const [myAccessResult, setMyAccessResult] = useState<any>(null)

  const pdpMut = useMutation({
    mutationFn: () => accessGovernanceApi.evaluatePdp({
      permission,
      channel: pdpChannel || undefined,
      storeCode: storeCode.trim() || undefined,
      sellingEntityId: sellingEntityId.trim() || undefined,
      region: region.trim() || undefined,
      fields: fields.split(',').map((v) => v.trim()).filter(Boolean),
    }),
    onSuccess: (data) => setPdpResult(data),
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.evaluateFailed'), 'error'),
  })

  const delegationsQuery = useQuery({
    queryKey: ['pdp-delegations'],
    queryFn: () => accessGovernanceApi.listDelegations(),
    enabled: tab === 'delegations',
  })
  const createDelegationMut = useMutation({
    mutationFn: () => {
      let scope: any = {}
      try { scope = delegateScope.trim() ? JSON.parse(delegateScope) : {} } catch { throw new Error('Scope must be valid JSON') }
      return accessGovernanceApi.createDelegation({
        delegatee: delegatee.trim(),
        permissions: delegatePermissions.split(',').map((v) => v.trim()).filter(Boolean),
        scope,
        expiresInHours: Number(delegateHours) || 24,
      })
    },
    onSuccess: (data) => {
      setDelegationResult(data)
      setDelegatee('')
      showToast(t('access.delegationCreated', { defaultValue: 'Delegation created' }), 'success')
      void qc.invalidateQueries({ queryKey: ['pdp-delegations'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.delegationFailed'), 'error'),
  })
  const revokeDelegationMut = useMutation({
    mutationFn: (delegationNo: string) => accessGovernanceApi.revokeDelegation(delegationNo),
    onSuccess: () => {
      showToast(t('access.delegationRevoked', { defaultValue: 'Delegation revoked' }), 'success')
      void qc.invalidateQueries({ queryKey: ['pdp-delegations'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.delegationRevokeFailed'), 'error'),
  })

  const reviewsQuery = useQuery({
    queryKey: ['access-reviews'],
    queryFn: () => accessGovernanceApi.listAccessReviews(),
    enabled: tab === 'reviews',
  })
  const reviewDetailQuery = useQuery({
    queryKey: ['access-review-detail', selectedCampaign],
    queryFn: () => accessGovernanceApi.getAccessReview(selectedCampaign!),
    enabled: tab === 'reviews' && Boolean(selectedCampaign),
  })
  const createReviewMut = useMutation({
    mutationFn: () => accessGovernanceApi.createAccessReview({
      name: campaignName.trim() || undefined,
      dueInDays: Number(campaignDays) || 7,
    }),
    onSuccess: (data) => {
      setCampaignName('')
      setSelectedCampaign(data?.campaignNo || null)
      setReviewResult(data)
      showToast(t('access.reviewCreated', { defaultValue: 'Access review campaign created' }), 'success')
      void qc.invalidateQueries({ queryKey: ['access-reviews'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.reviewFailed'), 'error'),
  })
  const reviewDecisionMut = useMutation({
    mutationFn: ({ itemId, action }: { itemId: number; action: 'certify' | 'revoke' }) =>
      action === 'certify'
        ? accessGovernanceApi.certifyAccessReviewItem(itemId, 'certified from console')
        : accessGovernanceApi.revokeAccessReviewItem(itemId, 'revoked from console'),
    onSuccess: (data) => {
      setReviewResult(data)
      showToast(t('access.reviewUpdated', { defaultValue: 'Access review item updated' }), 'success')
      void qc.invalidateQueries({ queryKey: ['access-reviews'] })
      if (selectedCampaign) void qc.invalidateQueries({ queryKey: ['access-review-detail', selectedCampaign] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.reviewDecisionFailed'), 'error'),
  })

  const sessionsQuery = useQuery({
    queryKey: ['admin-sessions'],
    queryFn: () => accessGovernanceApi.listSessions(),
    enabled: tab === 'sessions',
  })
  const revokeSessionMut = useMutation({
    mutationFn: (jti: string) => accessGovernanceApi.revokeSession(jti, sessionReason.trim() || undefined),
    onSuccess: () => {
      showToast(t('access.sessionRevoked', { defaultValue: 'Session revoked' }), 'success')
      void qc.invalidateQueries({ queryKey: ['admin-sessions'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.sessionRevokeFailed'), 'error'),
  })

  const myAccessStatusQuery = useQuery({
    queryKey: ['myaccess-status'],
    queryFn: () => myAccessApi.status(),
    enabled: tab === 'myaccess',
  })
  const reconcileMut = useMutation({
    mutationFn: () => myAccessApi.reconcile({}),
    onSuccess: (data) => {
      setMyAccessResult(data)
      showToast(t('access.reconcileDone', { defaultValue: 'SCIM reconciliation completed' }), 'success')
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'access.reconcileFailed'), 'error'),
  })

  const delegations = asRows(delegationsQuery.data)
  const campaigns = asRows(reviewsQuery.data)
  const sessions = asRows(sessionsQuery.data?.sessions)
  const detail = reviewDetailQuery.data || campaigns.find((c: any) => c.campaignNo === selectedCampaign)
  const detailItems = useMemo(() => asRows(detail?.items), [detail])

  const tabs: Array<{ key: AccessTab; label: string; icon: any }> = [
    { key: 'pdp', label: t('access.tabPdp', { defaultValue: 'PDP Evaluate' }), icon: ShieldCheck },
    { key: 'delegations', label: t('access.tabDelegations', { defaultValue: 'Delegations' }), icon: Users },
    { key: 'reviews', label: t('access.tabReviews', { defaultValue: 'Access Reviews' }), icon: KeyRound },
    { key: 'sessions', label: t('access.tabSessions', { defaultValue: 'Admin Sessions' }), icon: KeyRound },
    { key: 'myaccess', label: t('access.tabMyAccess', { defaultValue: 'MyAccess SCIM' }), icon: RefreshCw },
  ]

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.administration')}
        title={t('access.title', { defaultValue: 'Access & Identity Governance' })}
        meta={<span className="text-xs text-surface-muted">{t('access.subtitle', { defaultValue: 'Unified PDP, delegated administration, access reviews, OIDC sessions and SCIM reconciliation' })}</span>}
      />
      <div className="flex flex-wrap gap-2" role="tablist" aria-label={t('access.title', { defaultValue: 'Access & Identity Governance' })}>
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

      {tab === 'pdp' && (
        <Card title={t('access.pdpTitle', { defaultValue: 'Policy Decision Point evaluation' })}>
          <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
            <Input label={t('access.permission', { defaultValue: 'Permission' })} value={permission} onChange={(e) => setPermission(e.target.value)} placeholder="oc:order:view" />
            <div>
              <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('access.channel', { defaultValue: 'Channel' })}</label>
              <NativeSelect value={pdpChannel} onChange={(e) => setPdpChannel(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                {['', 'web', 'crc', 'retail', 'mini_program'].map((c) => <option key={c || 'all'} value={c}>{c || t('common.all', { defaultValue: 'All' })}</option>)}
              </NativeSelect>
            </div>
            <Input label={t('access.storeCode', { defaultValue: 'Store code' })} value={storeCode} onChange={(e) => setStoreCode(e.target.value)} />
            <Input label={t('access.sellingEntity', { defaultValue: 'Selling entity' })} value={sellingEntityId} onChange={(e) => setSellingEntityId(e.target.value)} />
            <Input label={t('access.region', { defaultValue: 'Region' })} value={region} onChange={(e) => setRegion(e.target.value)} />
            <Input label={t('access.fields', { defaultValue: 'Fields (comma separated)' })} value={fields} onChange={(e) => setFields(e.target.value)} />
          </div>
          <div className="mt-3 flex items-center gap-2">
            <Button loading={pdpMut.isPending} onClick={() => pdpMut.mutate()}>{t('access.evaluate', { defaultValue: 'Evaluate' })}</Button>
            {pdpResult && (
              <Badge tone={pdpResult.allowed ? 'success' : 'danger'}>
                {pdpResult.allowed ? t('access.allowed', { defaultValue: 'Allowed' }) : t('access.denied', { defaultValue: 'Denied' })}
              </Badge>
            )}
          </div>
          {pdpResult && (
            <div className="mt-4 space-y-2 rounded-md border border-surface-border bg-surface-subtle p-3 text-xs">
              <div className="flex flex-wrap gap-2">
                <span>{t('access.risk', { defaultValue: 'Risk' })}: <b>{pdpResult.risk || '—'}</b></span>
                <span>{t('access.stepUpRequired', { defaultValue: 'Step-up required' })}: <b>{pdpResult.stepUpRequired ? t('common.yes', { defaultValue: 'Yes' }) : t('common.no', { defaultValue: 'No' })}</b></span>
                <span>{t('access.subject', { defaultValue: 'Subject' })}: <b>{pdpResult.subject || '—'}</b></span>
              </div>
              {Array.isArray(pdpResult.reasons) && pdpResult.reasons.length > 0 && (
                <div>{t('access.reasons', { defaultValue: 'Reasons' })}: {pdpResult.reasons.join(', ')}</div>
              )}
              {Array.isArray(pdpResult.fieldDecisions) && pdpResult.fieldDecisions.length > 0 && (
                <div className="flex flex-wrap gap-1.5">
                  {pdpResult.fieldDecisions.map((fd: any) => (
                    <Badge key={fd.field} tone={fd.allowed ? 'success' : 'warning'} size="sm">
                      {fd.field}: {fd.display}
                    </Badge>
                  ))}
                </div>
              )}
            </div>
          )}
        </Card>
      )}

      {tab === 'delegations' && (
        <div className="space-y-4">
          <Card title={t('access.createDelegation', { defaultValue: 'Create delegated admin grant' })}>
            {!canEdit && <div className="mb-3 text-xs text-status-warning">{t('access.readOnlyEdit', { defaultValue: 'Requires sc:role:edit permission to modify delegations.' })}</div>}
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
              <Input label={t('access.delegatee', { defaultValue: 'Delegatee' })} value={delegatee} onChange={(e) => setDelegatee(e.target.value)} placeholder="ops_lead" />
              <Input label={t('access.permissions', { defaultValue: 'Permissions (comma separated)' })} value={delegatePermissions} onChange={(e) => setDelegatePermissions(e.target.value)} />
              <Input label={t('access.scopeJson', { defaultValue: 'Scope JSON' })} value={delegateScope} onChange={(e) => setDelegateScope(e.target.value)} placeholder='{"stores":["SH001"]}' />
              <Input label={t('access.expiresHours', { defaultValue: 'Expires in hours' })} value={delegateHours} onChange={(e) => setDelegateHours(e.target.value)} />
            </div>
            <div className="mt-3">
              <Button disabled={!canEdit || !delegatee.trim()} loading={createDelegationMut.isPending} onClick={() => createDelegationMut.mutate()}>
                {t('access.create', { defaultValue: 'Create delegation' })}
              </Button>
            </div>
            {delegationResult && (
              <div role="status" className="mt-3 rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-xs text-status-success">
                {delegationResult.delegationNo} · {delegationResult.status}
              </div>
            )}
          </Card>
          <Card title={t('access.delegationsTitle', { defaultValue: 'Active delegations' })}>
            {delegationsQuery.isLoading ? <PageState state="loading" compact /> : delegationsQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(delegationsQuery.error, t, 'access.loadFailed')} onRetry={() => void delegationsQuery.refetch()} />
            ) : delegations.length === 0 ? <EmptyState variant="empty" compact /> : (
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead className="bg-surface-subtle text-xs text-surface-muted">
                    <tr>
                      <th className="px-3 py-2 text-left">{t('access.delegationNo', { defaultValue: 'Delegation' })}</th>
                      <th className="px-3 py-2 text-left">{t('access.delegatee', { defaultValue: 'Delegatee' })}</th>
                      <th className="px-3 py-2 text-left">{t('access.permissions', { defaultValue: 'Permissions' })}</th>
                      <th className="px-3 py-2 text-left">{t('access.status', { defaultValue: 'Status' })}</th>
                      <th className="px-3 py-2 text-left">{t('access.expiresAt', { defaultValue: 'Expires at' })}</th>
                      <th className="px-3 py-2 text-right">{t('access.actions', { defaultValue: 'Actions' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {delegations.map((d: any) => (
                      <tr key={d.delegationNo} className="border-t border-surface-border">
                        <td className="px-3 py-2 font-mono text-xs">{d.delegationNo}</td>
                        <td className="px-3 py-2 text-xs">{d.delegatee}</td>
                        <td className="px-3 py-2 text-xs break-all">{d.permissions}</td>
                        <td className="px-3 py-2"><Badge tone={d.status === 'ACTIVE' ? 'success' : 'default'} size="sm">{d.status}</Badge></td>
                        <td className="px-3 py-2 text-xs text-surface-muted">{d.expiresAt ? formatDateTime(d.expiresAt) : '—'}</td>
                        <td className="px-3 py-2 text-right">
                          {d.status === 'ACTIVE' && (
                            <Button size="sm" variant="secondary" disabled={!canEdit} loading={revokeDelegationMut.isPending} onClick={() => revokeDelegationMut.mutate(d.delegationNo)}>
                              {t('access.revoke', { defaultValue: 'Revoke' })}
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
        </div>
      )}

      {tab === 'reviews' && (
        <div className="space-y-4">
          <Card title={t('access.createReview', { defaultValue: 'Launch access review campaign' })}>
            <div className="flex flex-wrap items-end gap-3">
              <div className="min-w-[220px] flex-1"><Input label={t('access.campaignName', { defaultValue: 'Campaign name' })} value={campaignName} onChange={(e) => setCampaignName(e.target.value)} placeholder="Q4 access review" /></div>
              <div className="w-36"><Input label={t('access.dueDays', { defaultValue: 'Due in days' })} value={campaignDays} onChange={(e) => setCampaignDays(e.target.value)} /></div>
              <Button disabled={!canEdit} loading={createReviewMut.isPending} onClick={() => createReviewMut.mutate()}>{t('access.launchReview', { defaultValue: 'Launch campaign' })}</Button>
            </div>
            {reviewResult?.campaignNo && (
              <div role="status" className="mt-3 text-xs text-status-success">{t('access.reviewCreatedNo', { defaultValue: 'Created campaign' })}: {reviewResult.campaignNo}</div>
            )}
          </Card>
          <Card title={t('access.reviewsTitle', { defaultValue: 'Access review campaigns' })}>
            {reviewsQuery.isLoading ? <PageState state="loading" compact /> : reviewsQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(reviewsQuery.error, t, 'access.loadFailed')} onRetry={() => void reviewsQuery.refetch()} />
            ) : campaigns.length === 0 ? <EmptyState variant="empty" compact /> : (
              <div className="space-y-2">
                {campaigns.map((campaign: any) => (
                  <div key={campaign.campaignNo} className={`rounded-md border p-3 ${selectedCampaign === campaign.campaignNo ? 'border-status-info bg-status-info-bg/30' : 'border-surface-border'}`}>
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <button type="button" className="font-mono text-xs text-status-info hover:underline" onClick={() => setSelectedCampaign(campaign.campaignNo)}>
                        {campaign.campaignNo}
                      </button>
                      <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
                        <span>{campaign.name}</span>
                        <Badge tone={campaign.status === 'COMPLETED' ? 'success' : 'warning'} size="sm">{campaign.status}</Badge>
                        <span>{t('access.pending', { defaultValue: 'Pending' })}: {campaign.pendingCount ?? 0}</span>
                        <span>{t('access.certified', { defaultValue: 'Certified' })}: {campaign.certifiedCount ?? 0}</span>
                        <span>{t('access.revoked', { defaultValue: 'Revoked' })}: {campaign.revokedCount ?? 0}</span>
                      </div>
                    </div>
                    {selectedCampaign === campaign.campaignNo && (
                      <div className="mt-3 overflow-x-auto">
                        <table className="w-full text-xs">
                          <thead className="bg-surface-subtle text-surface-muted">
                            <tr>
                              <th className="px-2 py-1.5 text-left">{t('access.itemSubject', { defaultValue: 'Subject' })}</th>
                              <th className="px-2 py-1.5 text-left">{t('access.itemRoles', { defaultValue: 'Roles' })}</th>
                              <th className="px-2 py-1.5 text-left">{t('access.status', { defaultValue: 'Status' })}</th>
                              <th className="px-2 py-1.5 text-right">{t('access.actions', { defaultValue: 'Actions' })}</th>
                            </tr>
                          </thead>
                          <tbody>
                            {detailItems.map((item: any) => (
                              <tr key={item.id} className="border-t border-surface-border/60">
                                <td className="px-2 py-1.5">{item.username || item.subject} <span className="text-surface-muted">({item.subject})</span></td>
                                <td className="px-2 py-1.5">{item.roles || '—'}</td>
                                <td className="px-2 py-1.5"><Badge tone={item.status === 'CERTIFIED' ? 'success' : item.status === 'REVOKED' ? 'danger' : 'warning'} size="sm">{item.status}</Badge></td>
                                <td className="px-2 py-1.5 text-right">
                                  {item.status === 'PENDING' && (
                                    <div className="inline-flex gap-1.5">
                                      <Button size="sm" variant="secondary" disabled={!canEdit} loading={reviewDecisionMut.isPending} onClick={() => reviewDecisionMut.mutate({ itemId: item.id, action: 'certify' })}>
                                        {t('access.certify', { defaultValue: 'Certify' })}
                                      </Button>
                                      <Button size="sm" variant="danger" disabled={!canEdit} loading={reviewDecisionMut.isPending} onClick={() => reviewDecisionMut.mutate({ itemId: item.id, action: 'revoke' })}>
                                        {t('access.revoke', { defaultValue: 'Revoke' })}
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
                  </div>
                ))}
              </div>
            )}
          </Card>
        </div>
      )}

      {tab === 'sessions' && (
        <Card title={t('access.sessionsTitle', { defaultValue: 'Admin OIDC / session registry' })}>
          <div className="mb-3 flex flex-wrap items-end gap-3">
            <div className="min-w-[220px] flex-1"><Input label={t('access.revokeReason', { defaultValue: 'Revoke reason' })} value={sessionReason} onChange={(e) => setSessionReason(e.target.value)} /></div>
            <Button variant="secondary" onClick={() => void sessionsQuery.refetch()}>{t('common.refresh', { defaultValue: 'Refresh' })}</Button>
          </div>
          {sessionsQuery.isLoading ? <PageState state="loading" compact /> : sessionsQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(sessionsQuery.error, t, 'access.loadFailed')} onRetry={() => void sessionsQuery.refetch()} />
          ) : sessions.length === 0 ? <EmptyState variant="empty" compact /> : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead className="bg-surface-subtle text-xs text-surface-muted">
                  <tr>
                    <th className="px-3 py-2 text-left">JTI</th>
                    <th className="px-3 py-2 text-left">{t('access.subject', { defaultValue: 'Subject' })}</th>
                    <th className="px-3 py-2 text-left">{t('access.username', { defaultValue: 'Username' })}</th>
                    <th className="px-3 py-2 text-left">{t('access.expiresAt', { defaultValue: 'Expires at' })}</th>
                    <th className="px-3 py-2 text-right">{t('access.actions', { defaultValue: 'Actions' })}</th>
                  </tr>
                </thead>
                <tbody>
                  {sessions.map((s: any) => (
                    <tr key={s.jti} className="border-t border-surface-border">
                      <td className="px-3 py-2 font-mono text-xs break-all">{s.jti}</td>
                      <td className="px-3 py-2 text-xs">{s.subject || '—'}</td>
                      <td className="px-3 py-2 text-xs">{s.username || '—'}</td>
                      <td className="px-3 py-2 text-xs text-surface-muted">{s.expiresAt ? formatDateTime(s.expiresAt) : '—'}</td>
                      <td className="px-3 py-2 text-right">
                        <Button size="sm" variant="danger" disabled={!canEdit} loading={revokeSessionMut.isPending} onClick={() => revokeSessionMut.mutate(s.jti)}>
                          {t('access.revoke', { defaultValue: 'Revoke' })}
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}

      {tab === 'myaccess' && (
        <Card title={t('access.myAccessTitle', { defaultValue: 'MyAccess / SCIM staff reconciliation' })}>
          {myAccessStatusQuery.isLoading ? <PageState state="loading" compact /> : myAccessStatusQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(myAccessStatusQuery.error, t, 'access.loadFailed')} onRetry={() => void myAccessStatusQuery.refetch()} />
          ) : (
            <div className="mb-3 rounded-md border border-surface-border bg-surface-subtle p-3 text-xs">
              <pre className="whitespace-pre-wrap break-all">{JSON.stringify(myAccessStatusQuery.data, null, 2)}</pre>
            </div>
          )}
          <Button disabled={!canEdit} loading={reconcileMut.isPending} onClick={() => reconcileMut.mutate()}>
            {t('access.runReconcile', { defaultValue: 'Run SCIM reconciliation' })}
          </Button>
          {myAccessResult && (
            <div role="status" className="mt-3 rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-xs text-status-success">
              <pre className="whitespace-pre-wrap break-all">{JSON.stringify(myAccessResult, null, 2)}</pre>
            </div>
          )}
        </Card>
      )}
    </div>
  )
}
