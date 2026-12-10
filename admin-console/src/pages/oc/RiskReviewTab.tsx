import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { ShieldCheck, ShieldX, Eye, CreditCard } from 'lucide-react'
import { riskReviewApi, paymentApi } from '@/services/api'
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
  const tx = (key: string, fallback: string) => { const v = t(key); return v === key ? fallback : v }
  const statusMap: Record<string, string> = { RISK_REVIEW: '风控复核', MANUAL_REVIEW: '人工复核', APPROVED: '已通过', REJECTED: '已驳回' }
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

  const { data: paymentData } = useQuery({
    queryKey: ['payments-for-risk-review'],
    queryFn: () => paymentApi.list({ size: 1000 }),
  })

  const paymentMap = useMemo(() => {
    const map: Record<string, any> = {}
    const payments = paymentData?.data || []
    payments.forEach((p: any) => {
      if (p.orderNo) map[p.orderNo] = p
    })
    return map
  }, [paymentData])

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
    { title: t('oc.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone="warning">{statusMap[s] || tx(`oc.${s}`, s)}</Badge> },
    { title: t('oc.customerId'), dataIndex: 'customerId', key: 'customerId' },
    { title: t('oc.amount'), dataIndex: 'totalAmount', key: 'totalAmount', render: (v: number, r: any) => `${v} ${r.currency}` },
    { title: t('oc.paymentChannel'), key: 'paymentChannel', render: (_: any, r: any) => {
      const pay = paymentMap[r.orderNo]
      if (!pay) return <span className="text-slate-400 text-xs">—</span>
      return (
        <div className="flex items-center gap-1 text-xs">
          <CreditCard className="w-3 h-3 text-slate-400" />
          <span className="text-slate-600">{pay.paymentMethod}</span>
          <Badge tone={pay.status === 'SUCCESS' ? 'success' : pay.status === 'FAILED' ? 'danger' : 'warning'} size="sm">{pay.status}</Badge>
        </div>
      )
    }},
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
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.orderNo')}</span><span className="font-medium">{detailOrder.orderNo}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.totalAmount')}</span><span className="font-medium">{detailOrder.totalAmount} {detailOrder.currency}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.customerId')}</span><span>{detailOrder.customerId}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.status')}</span><Badge tone="warning">{statusMap[detailOrder.status] || tx(`oc.${detailOrder.status}`, detailOrder.status)}</Badge></div>
            {paymentMap[detailOrder.orderNo] && (
              <div className="flex justify-between items-center">
                <span className="text-slate-500">{t('oc.paymentChannel')}</span>
                <div className="flex items-center gap-1">
                  <CreditCard className="w-3 h-3 text-slate-400" />
                  <span className="text-slate-800">{paymentMap[detailOrder.orderNo].paymentMethod}</span>
                  <Badge tone={paymentMap[detailOrder.orderNo].status === 'SUCCESS' ? 'success' : 'danger'} size="sm">{paymentMap[detailOrder.orderNo].status}</Badge>
                </div>
              </div>
            )}
            <p className="text-slate-500 text-xs mt-2">{t('oc.riskReviewFlagHint') || '该订单已被风险检测系统标记，请复核后做出决策。'}</p>
          </div>
        </Modal>
      )}
    </div>
  )
}
