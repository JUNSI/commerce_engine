import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Fingerprint, Handshake, KeyRound } from 'lucide-react'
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
import { channelIdentityApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type IdentityTab = 'clients' | 'devices' | 'partners'

function rowsOf(value: any): any[] {
  if (Array.isArray(value)) return value
  if (Array.isArray(value?.data)) return value.data
  return []
}

export default function ChannelIdentityPage() {
  const { t } = useTranslation()
  const { showToast } = useToast()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [tab, setTab] = useState<IdentityTab>('clients')
  const [result, setResult] = useState<any>(null)

  const [clientChannel, setClientChannel] = useState('WEB')
  const [clientId, setClientId] = useState('')
  const [clientScopes, setClientScopes] = useState('order:read,order:write')
  const [clientStoreScope, setClientStoreScope] = useState('')
  const [clientQuota, setClientQuota] = useState('600')
  const [clientPartnerId, setClientPartnerId] = useState('')

  const [deviceId, setDeviceId] = useState('')
  const [deviceStoreCode, setDeviceStoreCode] = useState('')
  const [deviceChannel, setDeviceChannel] = useState('POS')
  const [deviceFingerprint, setDeviceFingerprint] = useState('')

  const [partnerName, setPartnerName] = useState('')
  const [partnerScopes, setPartnerScopes] = useState('order:read')

  const clientsQuery = useQuery({ queryKey: ['channel-clients'], queryFn: () => channelIdentityApi.listClients(), enabled: tab === 'clients' })
  const devicesQuery = useQuery({ queryKey: ['channel-devices'], queryFn: () => channelIdentityApi.listDevices(), enabled: tab === 'devices' })
  const partnersQuery = useQuery({ queryKey: ['channel-partners'], queryFn: () => channelIdentityApi.listPartners(), enabled: tab === 'partners' })

  const createClientMut = useMutation({
    mutationFn: () => channelIdentityApi.createClient({
      channel: clientChannel,
      clientId: clientId.trim() || undefined,
      scopes: clientScopes.trim() || undefined,
      storeScope: clientStoreScope.trim() || undefined,
      quotaPerMinute: Number(clientQuota) || 600,
      partnerId: clientPartnerId.trim() || undefined,
    }),
    onSuccess: (data) => {
      setResult(data)
      setClientId('')
      showToast(t('channelIdentity.clientCreated', { defaultValue: 'Channel client created; secret is shown once.' }), 'success')
      void qc.invalidateQueries({ queryKey: ['channel-clients'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'channelIdentity.actionFailed'), 'error'),
  })
  const revokeClientMut = useMutation({
    mutationFn: (id: string) => channelIdentityApi.revokeClient(id),
    onSuccess: () => { showToast(t('channelIdentity.clientRevoked', { defaultValue: 'Channel client revoked' }), 'success'); void qc.invalidateQueries({ queryKey: ['channel-clients'] }) },
    onError: (e) => showToast(apiErrorMessage(e, t, 'channelIdentity.actionFailed'), 'error'),
  })
  const bindDeviceMut = useMutation({
    mutationFn: () => channelIdentityApi.bindDevice({
      deviceId: deviceId.trim(), storeCode: deviceStoreCode.trim(), channel: deviceChannel, certificateFingerprint: deviceFingerprint.trim(),
    }),
    onSuccess: (data) => {
      setResult(data)
      setDeviceId('')
      setDeviceFingerprint('')
      showToast(t('channelIdentity.deviceBound', { defaultValue: 'Device bound' }), 'success')
      void qc.invalidateQueries({ queryKey: ['channel-devices'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'channelIdentity.actionFailed'), 'error'),
  })
  const revokeDeviceMut = useMutation({
    mutationFn: (id: string) => channelIdentityApi.revokeDevice(id),
    onSuccess: () => { showToast(t('channelIdentity.deviceRevoked', { defaultValue: 'Device revoked' }), 'success'); void qc.invalidateQueries({ queryKey: ['channel-devices'] }) },
    onError: (e) => showToast(apiErrorMessage(e, t, 'channelIdentity.actionFailed'), 'error'),
  })
  const registerPartnerMut = useMutation({
    mutationFn: () => channelIdentityApi.registerPartner({ name: partnerName.trim(), scopes: partnerScopes.trim() || undefined }),
    onSuccess: (data) => {
      setResult(data)
      setPartnerName('')
      showToast(t('channelIdentity.partnerRegistered', { defaultValue: 'Partner registered (pending approval)' }), 'success')
      void qc.invalidateQueries({ queryKey: ['channel-partners'] })
    },
    onError: (e) => showToast(apiErrorMessage(e, t, 'channelIdentity.actionFailed'), 'error'),
  })
  const partnerActionMut = useMutation({
    mutationFn: ({ partnerId, action }: { partnerId: string; action: 'approve' | 'suspend' | 'offboard' }) => {
      if (action === 'approve') return channelIdentityApi.approvePartner(partnerId)
      if (action === 'suspend') return channelIdentityApi.suspendPartner(partnerId)
      return channelIdentityApi.offboardPartner(partnerId)
    },
    onSuccess: () => { showToast(t('channelIdentity.partnerUpdated', { defaultValue: 'Partner updated' }), 'success'); void qc.invalidateQueries({ queryKey: ['channel-partners'] }) },
    onError: (e) => showToast(apiErrorMessage(e, t, 'channelIdentity.actionFailed'), 'error'),
  })

  const clients = rowsOf(clientsQuery.data)
  const devices = rowsOf(devicesQuery.data)
  const partners = rowsOf(partnersQuery.data)
  const tabs: Array<{ key: IdentityTab; label: string; icon: any }> = [
    { key: 'clients', label: t('channelIdentity.tabClients', { defaultValue: 'Channel Clients' }), icon: KeyRound },
    { key: 'devices', label: t('channelIdentity.tabDevices', { defaultValue: 'Device Bindings' }), icon: Fingerprint },
    { key: 'partners', label: t('channelIdentity.tabPartners', { defaultValue: 'Partners' }), icon: Handshake },
  ]

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.administration')}
        title={t('channelIdentity.title', { defaultValue: 'Channel & Partner Identity' })}
        meta={<span className="text-xs text-surface-muted">{t('channelIdentity.subtitle', { defaultValue: 'Channel clients, device certificate bindings and partner lifecycle with immediate revocation' })}</span>}
      />
      <div className="flex flex-wrap gap-2" role="tablist" aria-label={t('channelIdentity.title', { defaultValue: 'Channel & Partner Identity' })}>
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

      {result?.clientSecret && (
        <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-4 py-3 text-xs text-status-warning">
          <div className="font-medium">{t('channelIdentity.secretOnce', { defaultValue: 'Client secret (shown once):' })}</div>
          <div className="mt-1 font-mono break-all">{result.clientId} / {result.clientSecret}</div>
        </div>
      )}

      {tab === 'clients' && (
        <div className="space-y-4">
          <Card title={t('channelIdentity.createClient', { defaultValue: 'Create channel client' })}>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
              <div>
                <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('channelIdentity.channel', { defaultValue: 'Channel' })}</label>
                <NativeSelect value={clientChannel} onChange={(e) => setClientChannel(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                  {['WEB', 'MINI_PROGRAM', 'POS', 'CRC', 'RETAIL', 'PARTNER', 'MARKETPLACE', 'TMALL'].map((c) => <option key={c} value={c}>{c}</option>)}
                </NativeSelect>
              </div>
              <Input label={t('channelIdentity.clientId', { defaultValue: 'Client ID (optional)' })} value={clientId} onChange={(e) => setClientId(e.target.value)} />
              <Input label={t('channelIdentity.scopes', { defaultValue: 'Scopes' })} value={clientScopes} onChange={(e) => setClientScopes(e.target.value)} />
              <Input label={t('channelIdentity.storeScope', { defaultValue: 'Store scope (comma separated)' })} value={clientStoreScope} onChange={(e) => setClientStoreScope(e.target.value)} />
              <Input label={t('channelIdentity.quota', { defaultValue: 'Quota per minute' })} value={clientQuota} onChange={(e) => setClientQuota(e.target.value)} />
              <Input label={t('channelIdentity.partnerId', { defaultValue: 'Partner ID (optional)' })} value={clientPartnerId} onChange={(e) => setClientPartnerId(e.target.value)} />
            </div>
            <div className="mt-3">
              <Button size="sm" disabled={!canEdit} loading={createClientMut.isPending} onClick={() => createClientMut.mutate()}>
                {t('channelIdentity.create', { defaultValue: 'Create client' })}
              </Button>
            </div>
          </Card>
          <Card title={t('channelIdentity.clientsTitle', { defaultValue: 'Registered channel clients' })}>
            {clientsQuery.isLoading ? <PageState state="loading" compact /> : clientsQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(clientsQuery.error, t, 'channelIdentity.loadFailed')} onRetry={() => void clientsQuery.refetch()} />
            ) : clients.length === 0 ? <EmptyState variant="empty" compact /> : (
              <div className="overflow-x-auto">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.clientId', { defaultValue: 'Client ID' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.channel', { defaultValue: 'Channel' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.scopes', { defaultValue: 'Scopes' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.storeScope', { defaultValue: 'Store scope' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.status', { defaultValue: 'Status' })}</th>
                      <th className="px-3 py-2 text-right">{t('channelIdentity.actions', { defaultValue: 'Actions' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {clients.map((c: any) => (
                      <tr key={c.clientId} className="border-t border-surface-border/60">
                        <td className="px-3 py-2 font-mono">{c.clientId}</td>
                        <td className="px-3 py-2">{c.channel} {c.readOnly && <Badge tone="info" size="sm">RO</Badge>}</td>
                        <td className="px-3 py-2 break-all">{c.scopes || '—'}</td>
                        <td className="px-3 py-2 break-all">{c.storeScope || '—'}</td>
                        <td className="px-3 py-2"><Badge tone={c.status === 'ACTIVE' ? 'success' : 'default'} size="sm">{c.status}</Badge></td>
                        <td className="px-3 py-2 text-right">
                          {c.status === 'ACTIVE' && (
                            <Button size="sm" variant="danger" disabled={!canEdit} loading={revokeClientMut.isPending} onClick={() => revokeClientMut.mutate(c.clientId)}>
                              {t('channelIdentity.revoke', { defaultValue: 'Revoke' })}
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

      {tab === 'devices' && (
        <div className="space-y-4">
          <Card title={t('channelIdentity.bindDevice', { defaultValue: 'Bind device certificate' })}>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-4">
              <Input label={t('channelIdentity.deviceId', { defaultValue: 'Device ID' })} value={deviceId} onChange={(e) => setDeviceId(e.target.value)} />
              <Input label={t('channelIdentity.storeCode', { defaultValue: 'Store code' })} value={deviceStoreCode} onChange={(e) => setDeviceStoreCode(e.target.value)} />
              <div>
                <label className="mb-1 block text-xs font-medium text-surface-secondary">{t('channelIdentity.channel', { defaultValue: 'Channel' })}</label>
                <NativeSelect value={deviceChannel} onChange={(e) => setDeviceChannel(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                  {['POS', 'CRC', 'RETAIL'].map((c) => <option key={c} value={c}>{c}</option>)}
                </NativeSelect>
              </div>
              <Input label={t('channelIdentity.fingerprint', { defaultValue: 'Certificate fingerprint' })} value={deviceFingerprint} onChange={(e) => setDeviceFingerprint(e.target.value)} />
            </div>
            <div className="mt-3">
              <Button size="sm" disabled={!canEdit} loading={bindDeviceMut.isPending} onClick={() => bindDeviceMut.mutate()}>
                {t('channelIdentity.bind', { defaultValue: 'Bind device' })}
              </Button>
            </div>
          </Card>
          <Card title={t('channelIdentity.devicesTitle', { defaultValue: 'Bound devices' })}>
            {devicesQuery.isLoading ? <PageState state="loading" compact /> : devicesQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(devicesQuery.error, t, 'channelIdentity.loadFailed')} onRetry={() => void devicesQuery.refetch()} />
            ) : devices.length === 0 ? <EmptyState variant="empty" compact /> : (
              <div className="overflow-x-auto">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.deviceId', { defaultValue: 'Device ID' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.channel', { defaultValue: 'Channel' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.storeCode', { defaultValue: 'Store code' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.fingerprint', { defaultValue: 'Certificate fingerprint' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.status', { defaultValue: 'Status' })}</th>
                      <th className="px-3 py-2 text-right">{t('channelIdentity.actions', { defaultValue: 'Actions' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {devices.map((d: any) => (
                      <tr key={d.deviceId} className="border-t border-surface-border/60">
                        <td className="px-3 py-2 font-mono">{d.deviceId}</td>
                        <td className="px-3 py-2">{d.channel}</td>
                        <td className="px-3 py-2 font-mono">{d.storeCode}</td>
                        <td className="px-3 py-2 font-mono break-all">{d.certificateFingerprint}</td>
                        <td className="px-3 py-2"><Badge tone={d.status === 'ACTIVE' ? 'success' : 'default'} size="sm">{d.status}</Badge></td>
                        <td className="px-3 py-2 text-right">
                          {d.status === 'ACTIVE' && (
                            <Button size="sm" variant="danger" disabled={!canEdit} loading={revokeDeviceMut.isPending} onClick={() => revokeDeviceMut.mutate(d.deviceId)}>
                              {t('channelIdentity.revoke', { defaultValue: 'Revoke' })}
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

      {tab === 'partners' && (
        <div className="space-y-4">
          <Card title={t('channelIdentity.registerPartner', { defaultValue: 'Register partner' })}>
            <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
              <Input label={t('channelIdentity.partnerName', { defaultValue: 'Partner name' })} value={partnerName} onChange={(e) => setPartnerName(e.target.value)} />
              <Input label={t('channelIdentity.scopes', { defaultValue: 'Scopes' })} value={partnerScopes} onChange={(e) => setPartnerScopes(e.target.value)} />
            </div>
            <div className="mt-3">
              <Button size="sm" disabled={!canEdit || !partnerName.trim()} loading={registerPartnerMut.isPending} onClick={() => registerPartnerMut.mutate()}>
                {t('channelIdentity.register', { defaultValue: 'Register partner' })}
              </Button>
            </div>
          </Card>
          <Card title={t('channelIdentity.partnersTitle', { defaultValue: 'Registered partners' })}>
            {partnersQuery.isLoading ? <PageState state="loading" compact /> : partnersQuery.isError ? (
              <EmptyState variant="error" compact description={apiErrorMessage(partnersQuery.error, t, 'channelIdentity.loadFailed')} onRetry={() => void partnersQuery.refetch()} />
            ) : partners.length === 0 ? <EmptyState variant="empty" compact /> : (
              <div className="overflow-x-auto">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.partnerId', { defaultValue: 'Partner ID' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.partnerName', { defaultValue: 'Partner name' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.scopes', { defaultValue: 'Scopes' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.status', { defaultValue: 'Status' })}</th>
                      <th className="px-3 py-2 text-left">{t('channelIdentity.updatedAt', { defaultValue: 'Updated at' })}</th>
                      <th className="px-3 py-2 text-right">{t('channelIdentity.actions', { defaultValue: 'Actions' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {partners.map((p: any) => (
                      <tr key={p.partnerId} className="border-t border-surface-border/60">
                        <td className="px-3 py-2 font-mono">{p.partnerId}</td>
                        <td className="px-3 py-2">{p.name}</td>
                        <td className="px-3 py-2">{p.scopes || '—'}</td>
                        <td className="px-3 py-2"><Badge tone={p.status === 'ACTIVE' ? 'success' : p.status === 'PENDING' ? 'warning' : 'default'} size="sm">{p.status}</Badge></td>
                        <td className="px-3 py-2 text-surface-muted">{p.updatedAt ? formatDateTime(p.updatedAt) : '—'}</td>
                        <td className="px-3 py-2 text-right">
                          <div className="inline-flex flex-wrap justify-end gap-1.5">
                            {['PENDING', 'SUSPENDED'].includes(p.status) && (
                              <Button size="sm" variant="secondary" disabled={!canEdit} loading={partnerActionMut.isPending} onClick={() => partnerActionMut.mutate({ partnerId: p.partnerId, action: 'approve' })}>
                                {t('channelIdentity.approve', { defaultValue: 'Approve' })}
                              </Button>
                            )}
                            {p.status === 'ACTIVE' && (
                              <Button size="sm" variant="secondary" disabled={!canEdit} loading={partnerActionMut.isPending} onClick={() => partnerActionMut.mutate({ partnerId: p.partnerId, action: 'suspend' })}>
                                {t('channelIdentity.suspend', { defaultValue: 'Suspend' })}
                              </Button>
                            )}
                            {p.status !== 'OFFBOARDED' && (
                              <Button size="sm" variant="danger" disabled={!canEdit} loading={partnerActionMut.isPending} onClick={() => partnerActionMut.mutate({ partnerId: p.partnerId, action: 'offboard' })}>
                                {t('channelIdentity.offboard', { defaultValue: 'Offboard' })}
                              </Button>
                            )}
                          </div>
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
    </div>
  )
}
