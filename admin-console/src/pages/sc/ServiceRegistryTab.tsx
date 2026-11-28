import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import {
  Server, CheckCircle, XCircle, AlertCircle, RefreshCw,
  Save, FileText, Activity, Shield, Zap,
  ArrowRight, Download
} from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { serviceRegistryApi } from '@/services/api'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import Input from '@/components/ui/Input'
import TextArea from '@/components/ui/TextArea'

function HealthBadge({ status }: { status: string }) {
  if (status === 'UP' || status?.startsWith('UP')) {
    return <Badge tone="success"><CheckCircle className="w-3 h-3 mr-1" />UP</Badge>
  }
  if (status?.startsWith('DOWN')) {
    return <Badge tone="danger"><XCircle className="w-3 h-3 mr-1" />DOWN</Badge>
  }
  return <Badge tone="warning"><AlertCircle className="w-3 h-3 mr-1" />{status || 'UNKNOWN'}</Badge>
}

function TypeBadge({ type }: { type: string }) {
  const map: Record<string, { tone: any; icon: any }> = {
    'sync-query': { tone: 'info', icon: Zap },
    'saga-step': { tone: 'warning', icon: Activity },
    'event-subscription': { tone: 'success', icon: Shield },
  }
  const cfg = map[type] || { tone: 'default', icon: Server }
  const Icon = cfg.icon
  return <Badge tone={cfg.tone} size="sm"><Icon className="w-3 h-3 mr-1" />{type}</Badge>
}

export default function ServiceRegistryTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [subTab, setSubTab] = useState<'services' | 'dependencies' | 'yaml'>('services')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [search, setSearch] = useState('')
  const [detailService, setDetailService] = useState<string | null>(null)
  const [yamlText, setYamlText] = useState('')
  const [yamlPath, setYamlPath] = useState('')
  const [yamlError, setYamlError] = useState<string | null>(null)
  const [yamlDirty, setYamlDirty] = useState(false)

  const { data: servicesData, isLoading: servicesLoading, refetch: refetchServices } = useQuery({
    queryKey: ['service-registry-services', page, size],
    queryFn: () => serviceRegistryApi.listServices({ page, size }),
  })

  const { data: depsData, isLoading: depsLoading } = useQuery({
    queryKey: ['service-registry-dependencies', page, size],
    queryFn: () => serviceRegistryApi.listDependencies({ page, size }),
  })

  const { data: detailData, isLoading: detailLoading } = useQuery({
    queryKey: ['service-registry-detail', detailService],
    queryFn: () => serviceRegistryApi.getServiceDetail(detailService!),
    enabled: !!detailService,
  })

  const { data: yamlData } = useQuery({
    queryKey: ['service-registry-yaml'],
    queryFn: () => serviceRegistryApi.getDependenciesYaml(),
  })

  useEffect(() => {
    if (yamlData) {
      setYamlText(yamlData.yaml)
      setYamlPath(yamlData.path)
      setYamlDirty(false)
      setYamlError(null)
    }
  }, [yamlData])

  const validateMut = useMutation({
    mutationFn: (yaml: string) => serviceRegistryApi.validateDependenciesYaml(yaml),
    onSuccess: (res) => {
      if (res.valid) {
        toast.success(t('common.yamlValidationPassed'))
        setYamlError(null)
      } else {
        toast.error(res.message)
        setYamlError(res.message)
      }
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('common.validationFailed')),
  })

  const saveMut = useMutation({
    mutationFn: (yaml: string) => serviceRegistryApi.saveDependenciesYaml(yaml),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['service-registry-services'] })
      qc.invalidateQueries({ queryKey: ['service-registry-dependencies'] })
      qc.invalidateQueries({ queryKey: ['service-registry-yaml'] })
      setYamlDirty(false)
      toast.success(t('common.yamlSaved'))
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('common.saveFailed')),
  })

  const allServices = (servicesData?.data || []) as Array<{
    name: string
    health: { status: string; detail: string; responseTimeMs: number }
  }>

  const filteredServices = allServices.filter((s) =>
    !search || s.name.toLowerCase().includes(search.toLowerCase())
  )

  const serviceColumns = [
    {
      title: t('sc.service'),
      dataIndex: 'name',
      key: 'name',
      render: (v: string) => (
        <button
          onClick={() => setDetailService(v)}
          className="flex items-center gap-2 text-primary-600 hover:text-primary-700 font-medium"
        >
          <Server className="w-4 h-4" />
          {v}
        </button>
      ),
    },
    {
      title: t('sc.status'),
      key: 'health',
      render: (_: any, row: any) => <HealthBadge status={row.health?.status} />,
    },
    {
      title: t('sc.responseTime'),
      key: 'responseTime',
      render: (_: any, row: any) => <span className="text-xs text-slate-500">{row.health?.responseTimeMs || 0}ms</span>,
    },
    {
      title: t('sc.actions'),
      key: 'actions',
      render: (_: any, row: any) => (
        <Button size="sm" variant="ghost" onClick={() => setDetailService(row.name)}>
          <Activity className="w-3.5 h-3.5" />
        </Button>
      ),
    },
  ]

  const depColumns = [
    { title: 'Caller', dataIndex: 'caller', key: 'caller', render: (v: string, row: any) => v || row.subscriber || '-' },
    { title: 'Callee', dataIndex: 'callee', key: 'callee', render: (v: string, row: any) => v || row.event || '-' },
    {
      title: 'Type',
      dataIndex: 'type',
      key: 'type',
      render: (v: string) => <TypeBadge type={v} />,
    },
    { title: 'Interface', dataIndex: 'interface', key: 'interface', render: (v: string) => <span className="text-xs text-slate-500">{v || '-'}</span> },
    {
      title: 'Timeout',
      dataIndex: 'timeout',
      key: 'timeout',
      render: (v: string) => <span className="text-xs text-slate-500">{v || '-'}</span>,
    },
    {
      title: 'Compensation',
      dataIndex: 'compensation',
      key: 'compensation',
      render: (v: string) => v ? <Badge tone="warning" size="sm">{v}</Badge> : <span className="text-xs text-slate-400">-</span>,
    },
  ]

  const handleValidate = () => {
    validateMut.mutate(yamlText)
  }

  const handleSave = () => {
    confirmDialog({
      title: t('common.saveDependenciesYamlTitle'),
      content: t('common.saveDependenciesYamlContent'),
      onOk: () => saveMut.mutate(yamlText),
      okButtonProps: { danger: true },
    })
  }

  const handleExport = () => {
    const blob = new Blob([yamlText], { type: 'text/yaml' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'dependencies.yaml'
    a.click()
    URL.revokeObjectURL(url)
    toast.success(t('common.yamlExported'))
  }

  const detail = detailData as any

  return (
    <div className="space-y-4">
      {/* Sub tabs */}
      <div className="flex gap-1 p-1 bg-slate-100 rounded-xl w-fit">
        {[
          { key: 'services', label: t('sc.serviceRegistryTitle'), icon: Server },
          { key: 'dependencies', label: t('sc.dependencies'), icon: ArrowRight },
          { key: 'yaml', label: 'YAML', icon: FileText },
        ].map((tab) => (
          <button
            key={tab.key}
            onClick={() => setSubTab(tab.key as any)}
            className={`flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg transition ${
              subTab === tab.key
                ? 'bg-white text-slate-800 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            }`}
          >
            <tab.icon className="w-3.5 h-3.5" />
            {tab.label}
          </button>
        ))}
      </div>

      {/* Services Tab */}
      {subTab === 'services' && (
        <Card title={t('sc.serviceRegistryTitle')} extra={
          <Button size="sm" variant="ghost" onClick={() => refetchServices()}>
            <RefreshCw className="w-3.5 h-3.5 mr-1" />{t('common.refresh')}
          </Button>
        }>
          <div className="mb-4">
            <Input
              value={search}
              onChange={(e) => { setSearch(e.target.value); setPage(0) }}
              placeholder={t('common.searchService')}
              className="max-w-sm"
            />
          </div>
          <DataTable
            columns={serviceColumns}
            dataSource={filteredServices}
            rowKey="name"
            loading={servicesLoading}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: filteredServices.length,
              onChange: (p) => setPage(p - 1),
            }}
          />
        </Card>
      )}

      {/* Dependencies Tab */}
      {subTab === 'dependencies' && (
        <Card title={t('sc.dependencyEntries')}>
          <DataTable
            columns={depColumns}
            dataSource={depsData?.data || []}
            rowKey={(r: any) => `${r.caller || r.subscriber}-${r.callee || r.event}-${r.interface || r.event || ''}`}
            loading={depsLoading}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: depsData?.total || 0,
              onChange: (p) => setPage(p - 1),
            }}
          />
        </Card>
      )}

      {/* YAML Tab */}
      {subTab === 'yaml' && (
        <Card title={`dependencies.yaml — ${yamlPath}`} extra={
          <div className="flex items-center gap-2">
            <Button size="sm" variant="ghost" onClick={handleExport}>
              <Download className="w-3.5 h-3.5 mr-1" />Export
            </Button>
            <Button size="sm" variant="ghost" onClick={handleValidate} disabled={validateMut.isPending}>
              <CheckCircle className="w-3.5 h-3.5 mr-1" />Validate
            </Button>
            {canEdit && (
              <Button size="sm" onClick={handleSave} disabled={saveMut.isPending || !yamlDirty}>
                <Save className="w-3.5 h-3.5 mr-1" />Save
              </Button>
            )}
            {!canEdit && (
              <span className="text-xs text-slate-400">Read-only</span>
            )}
          </div>
        }>
          {yamlError && (
            <div className="mb-3 p-3 bg-rose-50 border border-rose-200 rounded-lg text-rose-700 text-xs">
              <AlertCircle className="w-3.5 h-3.5 inline mr-1" />{yamlError}
            </div>
          )}
          <TextArea
            value={yamlText}
            onChange={(e) => { setYamlText(e.target.value); setYamlDirty(true); setYamlError(null) }}
            rows={30}
            className="font-mono text-xs"
          />
        </Card>
      )}

      {/* Detail Modal */}
      <Modal open={!!detailService} title={detailService || ''} onClose={() => setDetailService(null)} footer={null}>
        {detailLoading ? (
          <div className="py-8 text-center text-slate-400 text-sm">Loading...</div>
        ) : detail ? (
          <div className="space-y-4">
            <div className="flex items-center gap-3">
              <HealthBadge status={detail.health?.status} />
              <span className="text-xs text-slate-500">{detail.health?.responseTimeMs || 0}ms</span>
            </div>

            <div className="grid grid-cols-2 gap-3">
              <div className="p-3 bg-slate-50 rounded-lg">
                <div className="text-xs text-slate-400">Incoming Dependencies</div>
                <div className="text-lg font-bold text-slate-800">{detail.incomingDependencies || 0}</div>
              </div>
              <div className="p-3 bg-slate-50 rounded-lg">
                <div className="text-xs text-slate-400">Outgoing Dependencies</div>
                <div className="text-lg font-bold text-slate-800">{detail.outgoingDependencies || 0}</div>
              </div>
            </div>

            {detail.interfaces?.length > 0 && (
              <div>
                <div className="text-xs font-medium text-slate-500 mb-1">Interfaces</div>
                <div className="flex flex-wrap gap-1">
                  {detail.interfaces.map((iface: string) => (
                    <Badge key={iface} tone="info" size="sm">{iface}</Badge>
                  ))}
                </div>
              </div>
            )}

            {detail.callTypes?.length > 0 && (
              <div>
                <div className="text-xs font-medium text-slate-500 mb-1">Call Types</div>
                <div className="flex flex-wrap gap-1">
                  {detail.callTypes.map((ct: string) => (
                    <TypeBadge key={ct} type={ct} />
                  ))}
                </div>
              </div>
            )}

            {detail.dependencies?.length > 0 && (
              <div>
                <div className="text-xs font-medium text-slate-500 mb-1">Incoming Relations</div>
                <div className="space-y-1 max-h-[200px] overflow-auto">
                  {detail.dependencies.map((dep: any, i: number) => (
                    <div key={i} className="flex items-center gap-2 text-xs p-2 bg-slate-50 rounded">
                      <span className="font-medium text-slate-700">{dep.caller || dep.subscriber}</span>
                      <ArrowRight className="w-3 h-3 text-slate-400" />
                      <span className="text-slate-500">{dep.interface || dep.event}</span>
                      <span className="ml-auto"><TypeBadge type={dep.type} /></span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : null}
      </Modal>
    </div>
  )
}
