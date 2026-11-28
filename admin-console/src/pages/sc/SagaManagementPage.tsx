import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, Search, Workflow } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { sagaApi } from '@/services/api'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'

export default function SagaManagementPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')

  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [search, setSearch] = useState('')
  const [activeFilter, setActiveFilter] = useState<string>('')

  const { data, isLoading } = useQuery({
    queryKey: ['saga-definitions-list', page, size],
    queryFn: () => sagaApi.definitions({ page, size }),
  })

  const deleteMut = useMutation({
    mutationFn: (type: string) => sagaApi.deleteDefinition(type),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['saga-definitions-list'] })
      toast.success(t('sm.deleteSuccess'))
    },
    onError: (e: any) => {
      toast.error(e.response?.data?.message || t('sm.deleteFailed'))
    },
  })

  const allItems = (data?.data || []) as Array<{
    id: number
    sagaType: string
    sagaName: string
    description: string
    version: number
    active: boolean
    createdAt: string
    updatedAt: string
  }>

  const filteredItems = allItems.filter((item) => {
    const matchesSearch =
      !search ||
      (item.sagaType || '').toLowerCase().includes(search.toLowerCase()) ||
      (item.sagaName || '').toLowerCase().includes(search.toLowerCase()) ||
      (item.description || '').toLowerCase().includes(search.toLowerCase())
    const matchesActive =
      activeFilter === '' ||
      (activeFilter === 'true' && item.active) ||
      (activeFilter === 'false' && !item.active)
    return matchesSearch && matchesActive
  })

  const paginatedItems = filteredItems.slice(page * size, (page + 1) * size)

  const handleDelete = (row: any) => {
    confirmDialog({
      title: t('sm.confirmDeleteTitle'),
      content: t('sm.confirmDeleteDesc', { name: row.sagaName || row.sagaType }),
      onOk: () => deleteMut.mutate(row.sagaType),
      okButtonProps: { danger: true },
    })
  }

  const columns = [
    { title: t('sm.sagaType'), dataIndex: 'sagaType', key: 'sagaType' },
    { title: t('sm.sagaName'), dataIndex: 'sagaName', key: 'sagaName' },
    {
      title: t('sm.status'),
      dataIndex: 'active',
      key: 'active',
      render: (v: boolean) => (
        <Badge tone={v ? 'success' : 'default'} size="sm">
          {v ? t('sm.active') : t('sm.inactive')}
        </Badge>
      ),
    },
    { title: t('sm.version'), dataIndex: 'version', key: 'version' },
    {
      title: t('sm.description'),
      dataIndex: 'description',
      key: 'description',
      render: (v: string) => (
        <span className="text-slate-500 dark:text-slate-400 text-xs truncate max-w-[200px] inline-block">
          {v || '-'}
        </span>
      ),
    },
    {
      title: t('sm.updatedAt'),
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      render: (v: string) => (
        <span className="text-slate-500 dark:text-slate-400 text-xs">
          {v ? new Date(v).toLocaleString() : '-'}
        </span>
      ),
    },
    {
      title: t('sc.actions'),
      key: 'actions',
      render: (_: any, row: any) => (
        <div className="flex items-center gap-2">
          <Button
            size="sm"
            variant="ghost"
            onClick={() => navigate(`/sc/saga-designer?type=${encodeURIComponent(row.sagaType)}`)}
            title={t('sm.edit')}
          >
            <Pencil className="w-3.5 h-3.5" />
          </Button>
          {canEdit && (
            <Button
              size="sm"
              variant="ghost"
              className="text-red-600 hover:text-red-700 hover:bg-red-50"
              onClick={() => handleDelete(row)}
              title={t('sm.delete')}
            >
              <Trash2 className="w-3.5 h-3.5" />
            </Button>
          )}
        </div>
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-2">
          <Workflow className="w-5 h-5 text-primary-600" />
          <h1 className="text-xl font-semibold text-slate-800 dark:text-slate-100">
            {t('sm.title')}
          </h1>
        </div>
        {canEdit && (
          <Button size="sm" onClick={() => navigate('/sc/saga-designer')}>
            <Plus className="w-3.5 h-3.5 mr-1" />
            {t('sm.addSaga')}
          </Button>
        )}
      </div>

      <Card>
        <div className="flex flex-col sm:flex-row gap-3 mb-4">
          <div className="relative flex-1">
            <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
            <Input
              value={search}
              onChange={(e) => { setSearch(e.target.value); setPage(0) }}
              placeholder={t('sm.searchPlaceholder')}
              className="pl-9"
            />
          </div>
          <Select
            value={activeFilter}
            onChange={(v) => { setActiveFilter(v); setPage(0) }}
            options={[
              { value: '', label: t('sm.allStatus') },
              { value: 'true', label: t('sm.active') },
              { value: 'false', label: t('sm.inactive') },
            ]}
            className="w-40"
          />
        </div>

        <DataTable
          columns={columns}
          dataSource={paginatedItems}
          rowKey="id"
          loading={isLoading}
          pagination={{
            current: page + 1,
            pageSize: size,
            total: filteredItems.length,
            onChange: (p) => setPage(p - 1),
          }}
        />
      </Card>
    </div>
  )
}
