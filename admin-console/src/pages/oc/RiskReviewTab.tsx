import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ShieldCheck, ShieldX, Eye } from 'lucide-react'
import { riskReviewApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import { useNavigate } from 'react-router-dom'

export default function RiskReviewTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const canHandle = usePermission('oc:order:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [detailOrder, setDetailOrder] = useState<any>(null)

  const { data, isLoading } = useQuery({
    queryKey: ['risk-review-orders', page, size],
    queryFn: () => riskReviewApi.list({ page, size }),
  })

  const approveMut = useMutation({
    mutationFn: ({ id, reason }: { id: number; reason: string }) => riskReviewApi.decision(id, 'APPROVE', reason),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['risk-review-orders'] })
      toast.success(t('common.orderApproved'))
      setDetailOrder(null)
    },
  })

  const rejectMut = useMutation({
    mutationFn: ({ id, reason }: { id: number; reason: string }) => riskReviewApi.decision(id, 'REJECT', reason),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['risk-review-orders'] })
      toast.success(t('common.orderRejected'))
      setDetailOrder(null)
    },
  })

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('oc.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone="warning">{s}</Badge> },
    { title: t('oc.customerId'), dataIndex: 'customerId', key: 'customerId' },
    { title: t('oc.amount'), dataIndex: 'totalAmount', key: 'totalAmount', render: (v: number, r: any) => `${v} ${r.currency}` },
    { title: t('oc.createdAt'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v?.replace('T', ' ') },
    {
      title: t('oc.actions'),
      key: 'actions',
      render: (_: any, row: any) => (
        <div className="flex items-center gap-2">
          <Button size="sm" variant="ghost" onClick={() => navigate(`/oc/orders/${row.id}`)}>
            <Eye className="w-3.5 h-3.5" />
          </Button>
          {canHandle && (
            <>
              <Button size="sm" variant="secondary" onClick={() => setDetailOrder(row)}>
                <ShieldCheck className="w-3.5 h-3.5 mr-1" /> {t('oc.review')}
              </Button>
            </>
          )}
        </div>
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-lg font-semibold text-slate-800">{t('oc.riskReviewWorkbench')}</h2>
          <p className="text-sm text-slate-500">{t('oc.riskReviewSubtitle')}</p>
        </div>
      </div>
      <DataTable
        columns={columns}
        dataSource={data?.data || []}
        rowKey="id"
        loading={isLoading}
        pagination={data ? { current: page + 1, pageSize: size, total: data.total, onChange: (p) => setPage(p - 1) } : undefined}
      />

      {detailOrder && (
        <Modal
          open={true}
          title={t('oc.riskReviewWorkbench') + ': ' + detailOrder.orderNo}
          onClose={() => setDetailOrder(null)}
          footer={
            <div className="flex justify-end gap-2">
              <Button size="sm" variant="secondary" onClick={() => setDetailOrder(null)}>{t('common.cancel')}</Button>
              <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => {
                confirmDialog({ title: t('common.rejectOrderTitle'), content: t('common.cancelOrderContent', { orderNo: detailOrder.orderNo }), onOk: () => rejectMut.mutate({ id: detailOrder.id, reason: 'Manual rejection' }), okButtonProps: { danger: true } })
              }} disabled={rejectMut.isPending}>
                <ShieldX className="w-3.5 h-3.5 mr-1" /> {t('oc.reject')}
              </Button>
              <Button size="sm" onClick={() => {
                confirmDialog({ title: t('common.approveOrderTitle'), content: t('common.cancelOrderContent', { orderNo: detailOrder.orderNo }), onOk: () => approveMut.mutate({ id: detailOrder.id, reason: 'Manual approval' }) })
              }} disabled={approveMut.isPending}>
                <ShieldCheck className="w-3.5 h-3.5 mr-1" /> {t('oc.approve')}
              </Button>
            </div>
          }
        >
          <div className="space-y-3 text-sm">
            <div className="flex justify-between"><span className="text-slate-500">Order No</span><span className="font-medium">{detailOrder.orderNo}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">Amount</span><span className="font-medium">{detailOrder.totalAmount} {detailOrder.currency}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">Customer</span><span>{detailOrder.customerId}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">Status</span><Badge tone="warning">{detailOrder.status}</Badge></div>
            <p className="text-slate-500 text-xs mt-2">This order was flagged by the risk detection system. Please review and make a decision.</p>
          </div>
        </Modal>
      )}
    </div>
  )
}
