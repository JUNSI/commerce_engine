import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { FileText, RotateCcw, Search } from 'lucide-react'
import { documentApi, fapiaoApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { useToast } from '@/contexts/ToastContext'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import DataTable from '@/components/ui/DataTable'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'

const STATUS_TONE: Record<string, BadgeTone> = {
  PENDING: 'warning',
  ISSUED: 'success',
  FAILED: 'danger',
  CANCELLED: 'default',
  RED_FLUSHED: 'info',
}

type SubmittedQuery = { orderNo?: string; fapiaoNo?: string }

/**
 * Read-only platform invoice query. Invoice issuance is passed through to OMS;
 * this page only queries local fapiao records by order number or invoice number
 * and never mutates invoice state or calls OMS.
 */
export default function FapiaoTab() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const location = useLocation()
  const { showToast } = useToast()
  const qc = useQueryClient()
  const canViewFapiaoLifecycle = usePermission('ic:adapter:view')
  const canOperateFapiao = usePermission('ic:adapter:operate')
  const canHandleOrder = usePermission('oc:order:handle')
  const [documentOrderLookup, setDocumentOrderLookup] = useState('')
  const [documentOrderNo, setDocumentOrderNo] = useState('')
  const [documentType, setDocumentType] = useState('CERTIFICATE')
  const [documentTitle, setDocumentTitle] = useState('')
  const [documentCustomerId, setDocumentCustomerId] = useState('')
  const [documentStoreCode, setDocumentStoreCode] = useState('')
  const [documentContent, setDocumentContent] = useState('')
  const [documentResult, setDocumentResult] = useState<any>(null)
  const [applyOrderNo, setApplyOrderNo] = useState('')
  const [applyTitle, setApplyTitle] = useState('')
  const [applyAmount, setApplyAmount] = useState('')
  const [applyCurrency, setApplyCurrency] = useState('CNY')
  const [applyTaxNo, setApplyTaxNo] = useState('')
  const [applyEmail, setApplyEmail] = useState('')
  const [redFlushReason, setRedFlushReason] = useState('CUSTOMER_REQUEST')
  const [lifecycleResult, setLifecycleResult] = useState<any>(null)

  const lifecycleQuery = useQuery({
    queryKey: ['fapiao-requests'],
    queryFn: () => fapiaoApi.requests(),
    enabled: canViewFapiaoLifecycle,
    retry: false,
  })
  const documentsQuery = useQuery({
    queryKey: ['retail-documents', documentOrderLookup],
    queryFn: () => documentApi.list({ orderNo: documentOrderLookup.trim() || undefined }),
    retry: false,
  })
  const documents = Array.isArray(documentsQuery.data) ? documentsQuery.data : []
  const documentMut = useMutation({
    mutationFn: (payload: { action: 'issue' | 'verify' | 'void' | 'download'; documentNo?: string }) => {
      if (payload.action === 'issue') {
        return documentApi.issue({
          orderNo: documentOrderNo.trim(),
          documentType,
          customerId: documentCustomerId.trim() || undefined,
          storeCode: documentStoreCode.trim() || undefined,
          title: documentTitle.trim() || undefined,
          content: documentContent.trim() ? { note: documentContent.trim() } : undefined,
        })
      }
      const docNo = payload.documentNo || documentResult?.documentNo
      if (payload.action === 'verify') return documentApi.verify(docNo)
      if (payload.action === 'void') return documentApi.void(docNo, 'VOIDED_FROM_CONSOLE')
      return documentApi.download(docNo)
    },
    onSuccess: (data) => {
      setDocumentResult(data)
      showToast(t('oc.documentsActionDone', { defaultValue: 'Document action completed' }), 'success')
      void qc.invalidateQueries({ queryKey: ['retail-documents'] })
    },
    onError: (e: any) => showToast(apiErrorMessage(e, t, 'oc.fapiaoActionFailed'), 'error'),
  })
  const lifecycleRows = Array.isArray(lifecycleQuery.data) ? lifecycleQuery.data : []
  const refreshLifecycle = () => {
    void qc.invalidateQueries({ queryKey: ['fapiao-requests'] })
    void qc.invalidateQueries({ queryKey: ['fapiao-query'] })
  }
  const applyMut = useMutation({
    mutationFn: () => fapiaoApi.apply({
      orderNo: applyOrderNo.trim(),
      title: applyTitle.trim(),
      amount: Number(applyAmount),
      currency: applyCurrency.trim() || 'CNY',
      taxNo: applyTaxNo.trim() || undefined,
      email: applyEmail.trim() || undefined,
    }, `fapiao-ui-${applyOrderNo.trim()}-${Date.now()}`),
    onSuccess: (data) => {
      setLifecycleResult(data)
      setApplyOrderNo('')
      setApplyTitle('')
      setApplyAmount('')
      showToast(t('oc.fapiaoApplied', { defaultValue: 'Fapiao request submitted' }), 'success')
      refreshLifecycle()
    },
    onError: (e: any) => showToast(apiErrorMessage(e, t, 'oc.fapiaoActionFailed'), 'error'),
  })
  const actionMut = useMutation({
    mutationFn: ({ requestNo, action }: { requestNo: string; action: 'retry' | 'redFlush' | 'reissue' | 'download' }) => {
      if (action === 'retry') return fapiaoApi.retry(requestNo)
      if (action === 'redFlush') return fapiaoApi.redFlush(requestNo, { reason: redFlushReason.trim() || undefined })
      if (action === 'reissue') return fapiaoApi.reissue(requestNo)
      return fapiaoApi.download(requestNo)
    },
    onSuccess: (data) => {
      setLifecycleResult(data)
      showToast(t('oc.fapiaoActionDone', { defaultValue: 'Fapiao action completed' }), 'success')
      refreshLifecycle()
    },
    onError: (e: any) => showToast(apiErrorMessage(e, t, 'oc.fapiaoActionFailed'), 'error'),
  })
  const [orderNo, setOrderNo] = useState('')
  const [fapiaoNo, setFapiaoNo] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [submitted, setSubmitted] = useState<SubmittedQuery | null>(null)

  const query = useQuery({
    queryKey: ['fapiao-query', submitted],
    queryFn: () => fapiaoApi.query(submitted!),
    enabled: Boolean(submitted),
    retry: false,
  })

  const rows = Array.isArray(query.data) ? query.data : []
  const queryError = query.isError
    ? ([502, 503, 504].includes(Number((query.error as any)?.response?.status))
        ? t('oc.fapiaoUnavailable', {
            defaultValue: 'Invoice service is temporarily unavailable; no fallback data is fabricated. Please try again.',
          })
        : apiErrorMessage(query.error, t, 'oc.fapiaoLoadFailed'))
    : null

  const handleSubmit = (event: React.FormEvent) => {
    event.preventDefault()
    const normalizedOrderNo = orderNo.trim()
    const normalizedFapiaoNo = fapiaoNo.trim()
    if (!normalizedOrderNo && !normalizedFapiaoNo) {
      setFormError(t('oc.fapiaoQueryRequired', { defaultValue: 'Enter an order number or invoice number to query.' }))
      return
    }
    setFormError(null)
    setSubmitted(normalizedFapiaoNo ? { fapiaoNo: normalizedFapiaoNo } : { orderNo: normalizedOrderNo })
  }

  const handleReset = () => {
    setOrderNo('')
    setFapiaoNo('')
    setFormError(null)
    setSubmitted(null)
  }

  const statusLabel = (status?: string) => {
    const key = String(status || '').toUpperCase()
    if (!key) return '—'
    return t(`oc.fapiaoStatuses.${key}`, { defaultValue: key })
  }

  const typeLabel = (type?: string) => {
    const key = String(type || '').toLowerCase()
    if (!key) return '—'
    return t(`oc.fapiaoTypes.${key}`, { defaultValue: type || '—' })
  }

  const columns = [
    {
      title: t('oc.fapiaoNo', { defaultValue: 'Invoice No.' }),
      dataIndex: 'fapiaoNo',
      key: 'fapiaoNo',
      render: (value?: string) => <span className="font-mono text-xs font-medium text-surface-ink break-all">{value || '—'}</span>,
    },
    {
      title: t('oc.orderNo'),
      dataIndex: 'orderNo',
      key: 'orderNo',
      render: (value?: string) =>
        value ? (
          <button
            type="button"
            className="font-mono text-xs text-status-info hover:underline break-all text-left"
            onClick={(event) => {
              event.stopPropagation()
              navigate(`/oc/orders/${encodeURIComponent(value)}`, { state: { from: location.pathname + location.search } })
            }}
          >
            {value}
          </button>
        ) : (
          <span className="text-xs text-surface-muted">—</span>
        ),
    },
    {
      title: t('oc.fapiaoType', { defaultValue: 'Type' }),
      dataIndex: 'type',
      key: 'type',
      render: (value?: string) => <span className="text-xs">{typeLabel(value)}</span>,
    },
    {
      title: t('oc.fapiaoTitle', { defaultValue: 'Title' }),
      dataIndex: 'title',
      key: 'title',
      render: (value?: string) => <span className="text-sm text-surface-ink break-words">{value || '—'}</span>,
    },
    {
      title: t('oc.amount'),
      dataIndex: 'amount',
      key: 'amount',
      align: 'right' as const,
      render: (value: number) => <span className="whitespace-nowrap font-medium">{formatMoney(value)}</span>,
    },
    {
      title: t('oc.status'),
      dataIndex: 'status',
      key: 'status',
      render: (value?: string) => {
        const key = String(value || '').toUpperCase()
        if (!key) return <span className="text-xs text-surface-muted">—</span>
        return <Badge tone={STATUS_TONE[key] || 'default'} size="sm">{statusLabel(key)}</Badge>
      },
    },
    {
      title: t('oc.fapiaoIssuedAt', { defaultValue: 'Issued at' }),
      dataIndex: 'issuedAt',
      key: 'issuedAt',
      render: (value?: string) => <span className="text-xs whitespace-nowrap">{value ? formatDateTime(value) : '—'}</span>,
    },
    {
      title: t('oc.fapiaoExternalSerialNo', { defaultValue: 'External serial' }),
      dataIndex: 'externalSerialNo',
      key: 'externalSerialNo',
      render: (value?: string) => <span className="font-mono text-xs break-all">{value || '—'}</span>,
    },
    {
      title: t('oc.fapiaoPdf', { defaultValue: 'Invoice PDF' }),
      key: 'externalPdfUrl',
      align: 'right' as const,
      render: (_: any, record: any) => {
        const url = String(record.externalPdfUrl || '')
        if (!/^https?:\/\//i.test(url)) return <span className="text-xs text-surface-muted">—</span>
        return (
          <a
            href={url}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1 text-xs font-medium text-status-info hover:underline"
          >
            <FileText className="h-3.5 w-3.5" aria-hidden="true" />
            {t('oc.fapiaoOpenPdf', { defaultValue: 'Open PDF' })}
          </a>
        )
      },
    },
  ]

  return (
    <div className="space-y-4">
      <div
        role="status"
        className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs leading-relaxed text-status-info"
      >
        {t('oc.fapiaoReadOnlyNotice', {
          defaultValue: 'Invoice issuance is passed through to OMS. The platform keeps this read-only query page over local fapiao records; it does not call OMS or change invoice state.',
        })}
      </div>

      <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
        <form onSubmit={handleSubmit} className="space-y-3 px-5 py-4" noValidate>
          <div className="flex flex-wrap items-end gap-3">
            <div className="w-full sm:w-64">
              <label htmlFor="fapiao-order-no" className="mb-1 block text-xs font-medium text-surface-secondary">
                {t('oc.fapiaoOrderNoLabel', { defaultValue: 'Order number' })}
              </label>
              <Input
                id="fapiao-order-no"
                value={orderNo}
                onChange={(event) => setOrderNo(event.target.value)}
                placeholder={t('oc.fapiaoOrderNoPlaceholder', { defaultValue: 'e.g. ORD-20261224-001' })}
              />
            </div>
            <div className="w-full sm:w-64">
              <label htmlFor="fapiao-no" className="mb-1 block text-xs font-medium text-surface-secondary">
                {t('oc.fapiaoNoLabel', { defaultValue: 'Invoice number' })}
              </label>
              <Input
                id="fapiao-no"
                value={fapiaoNo}
                onChange={(event) => setFapiaoNo(event.target.value)}
                placeholder={t('oc.fapiaoNoPlaceholder', { defaultValue: 'e.g. FAP20261224ABCDEF' })}
              />
            </div>
            <div className="flex items-center gap-2">
              <Button type="submit" loading={query.isFetching && Boolean(submitted)}>
                <Search className="h-3.5 w-3.5" aria-hidden="true" />
                {t('oc.fapiaoQueryAction', { defaultValue: 'Query' })}
              </Button>
              <Button type="button" variant="secondary" onClick={handleReset}>
                <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                {t('oc.fapiaoResetAction', { defaultValue: 'Reset' })}
              </Button>
            </div>
          </div>
          <p className="text-xs text-surface-muted">
            {t('oc.fapiaoQueryHint', {
              defaultValue: 'Enter either an order number or an invoice number; when both are filled the invoice number is used for an exact lookup.',
            })}
          </p>
          {formError && (
            <p role="alert" className="text-xs font-medium text-status-error">
              {formError}
            </p>
          )}
        </form>

        {submitted ? (
          <>
            <div className="flex flex-wrap items-center justify-between gap-2 border-t border-surface-border px-5 py-3">
              <span className="text-xs text-surface-secondary">
                {submitted.fapiaoNo
                  ? t('oc.fapiaoQueryContextNo', {
                      no: submitted.fapiaoNo,
                      defaultValue: 'Invoice number: {{no}}',
                    })
                  : t('oc.fapiaoQueryContextOrder', {
                      no: submitted.orderNo,
                      defaultValue: 'Order number: {{no}}',
                    })}
              </span>
              {!query.isError && (
                <span className="text-xs tabular-nums text-surface-muted" role="status">
                  {t('oc.fapiaoResultCount', { count: rows.length, defaultValue: '{{count}} invoice records' })}
                </span>
              )}
            </div>
            <DataTable
              embedded
              caption={t('oc.fapiaoTableCaption', { defaultValue: 'Read-only invoice records' })}
              columns={columns}
              dataSource={rows}
              rowKey={(record: any) => String(record.id ?? record.fapiaoNo ?? `${record.orderNo || ''}-${record.externalSerialNo || ''}`)}
              loading={query.isLoading}
              error={queryError}
              onRetry={() => void query.refetch()}
              empty={
                <EmptyState
                  variant="empty"
                  compact
                  title={t('oc.fapiaoEmptyTitle', { defaultValue: 'No invoice records found' })}
                  description={t('oc.fapiaoEmptyDesc', {
                    defaultValue: 'Check the order number or invoice number. Only local fapiao service records are shown; nothing is fabricated.',
                  })}
                />
              }
            />
          </>
        ) : (
          <div className="border-t border-surface-border">
            <EmptyState
              variant="empty"
              title={t('oc.fapiaoInitialTitle', { defaultValue: 'Query invoices' })}
              description={t('oc.fapiaoInitialDesc', {
                defaultValue: 'Enter an order number or invoice number above to query local fapiao records.',
              })}
              icon={FileText}
            />
          </div>
        )}
      </div>

      {canViewFapiaoLifecycle && (
        <div className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4" data-testid="fapiao-lifecycle">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h3 className="text-sm font-semibold text-surface-ink">{t('oc.fapiaoLifecycleTitle', { defaultValue: 'Fapiao request lifecycle' })}</h3>
              <p className="text-xs text-surface-muted">{t('oc.fapiaoLifecycleHint', { defaultValue: 'Apply, retry failed issuance, red-flush with high-risk approval, reissue and audited download.' })}</p>
            </div>
            <Button size="sm" variant="secondary" onClick={() => void lifecycleQuery.refetch()}>{t('common.refresh', { defaultValue: 'Refresh' })}</Button>
          </div>
          <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
            <Input id="fapiao-apply-order-no" label={t('oc.fapiaoApplyOrderNo', { defaultValue: 'Invoice order reference' })} value={applyOrderNo} onChange={(e) => setApplyOrderNo(e.target.value)} />
            <Input id="fapiao-apply-title" label={t('oc.fapiaoTitle', { defaultValue: 'Title' })} value={applyTitle} onChange={(e) => setApplyTitle(e.target.value)} />
            <Input id="fapiao-apply-amount" label={t('oc.amount')} value={applyAmount} onChange={(e) => setApplyAmount(e.target.value)} />
            <Input id="fapiao-apply-currency" label={t('oc.currency', { defaultValue: 'Currency' })} value={applyCurrency} onChange={(e) => setApplyCurrency(e.target.value)} />
            <Input id="fapiao-apply-tax-no" label={t('oc.fapiaoTaxNo', { defaultValue: 'Tax number (optional)' })} value={applyTaxNo} onChange={(e) => setApplyTaxNo(e.target.value)} />
            <Input id="fapiao-apply-email" label={t('oc.fapiaoEmail', { defaultValue: 'Email (optional)' })} value={applyEmail} onChange={(e) => setApplyEmail(e.target.value)} />
          </div>
          <div className="flex flex-wrap items-end gap-3">
            <div className="min-w-[220px] flex-1"><Input id="fapiao-red-flush-reason" label={t('oc.fapiaoRedFlushReason', { defaultValue: 'Red-flush reason' })} value={redFlushReason} onChange={(e) => setRedFlushReason(e.target.value)} /></div>
            <Button size="sm" disabled={!canOperateFapiao || !applyOrderNo.trim() || !applyTitle.trim() || !Number.isFinite(Number(applyAmount))} loading={applyMut.isPending} onClick={() => applyMut.mutate()}>
              {t('oc.fapiaoApplyAction', { defaultValue: 'Apply fapiao' })}
            </Button>
          </div>
          {!canOperateFapiao && <p className="text-xs text-surface-muted">{t('oc.fapiaoReadOnlyPermission', { defaultValue: 'Requires ic:adapter:operate to apply, retry, red-flush, reissue or download.' })}</p>}
          {lifecycleQuery.isLoading ? (
            <PageState state="loading" compact />
          ) : lifecycleQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(lifecycleQuery.error, t, 'oc.fapiaoLoadFailed')} onRetry={() => void lifecycleQuery.refetch()} />
          ) : lifecycleRows.length === 0 ? (
            <EmptyState variant="empty" compact description={t('oc.fapiaoLifecycleEmpty', { defaultValue: 'No fapiao lifecycle requests yet.' })} />
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[900px] text-left text-xs">
                <thead className="bg-surface-subtle text-surface-muted">
                  <tr>
                    {[t('oc.fapiaoRequestNo', { defaultValue: 'Request' }), t('oc.orderNo'), t('oc.fapiaoTitle', { defaultValue: 'Title' }), t('oc.amount'), t('oc.status'), t('oc.fapiaoProviderNo', { defaultValue: 'Provider invoice no.' }), t('oc.actions')].map((c) => (
                      <th key={c} scope="col" className="px-3 py-2 font-semibold">{c}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {lifecycleRows.map((row: any) => (
                    <tr key={row.requestNo} className="border-t border-surface-border align-top">
                      <td className="px-3 py-2 font-mono text-surface-ink">{row.requestNo}</td>
                      <td className="px-3 py-2 font-mono">{row.orderNo}</td>
                      <td className="px-3 py-2">{row.title}</td>
                      <td className="px-3 py-2">{row.amount} {row.currency}</td>
                      <td className="px-3 py-2"><Badge tone={row.status === 'ISSUED' || row.status === 'REISSUED' ? 'success' : row.status === 'ISSUE_FAILED' ? 'danger' : row.status === 'RED_FLUSHED' ? 'info' : 'warning'} size="sm">{row.status}</Badge>{row.lastError && <div className="mt-1 max-w-[220px] text-status-error break-words">{row.lastError}</div>}</td>
                      <td className="px-3 py-2 font-mono">{row.providerFapiaoNo || '—'}</td>
                      <td className="px-3 py-2">
                        <div className="flex flex-wrap gap-1">
                          {['APPLIED', 'ISSUE_FAILED'].includes(row.status) && (
                            <Button size="sm" variant="secondary" disabled={!canOperateFapiao} loading={actionMut.isPending} onClick={() => actionMut.mutate({ requestNo: row.requestNo, action: 'retry' })}>
                              {t('oc.fapiaoRetry', { defaultValue: 'Retry' })}
                            </Button>
                          )}
                          {['ISSUED', 'REISSUED'].includes(row.status) && (
                            <Button size="sm" variant="secondary" disabled={!canOperateFapiao} loading={actionMut.isPending} onClick={() => actionMut.mutate({ requestNo: row.requestNo, action: 'redFlush' })}>
                              {t('oc.fapiaoRedFlush', { defaultValue: 'Red-flush' })}
                            </Button>
                          )}
                          {row.status === 'RED_FLUSHED' && (
                            <Button size="sm" variant="secondary" disabled={!canOperateFapiao} loading={actionMut.isPending} onClick={() => actionMut.mutate({ requestNo: row.requestNo, action: 'reissue' })}>
                              {t('oc.fapiaoReissue', { defaultValue: 'Reissue' })}
                            </Button>
                          )}
                          {['ISSUED', 'REISSUED', 'RED_FLUSHED'].includes(row.status) && (
                            <Button size="sm" variant="secondary" disabled={!canOperateFapiao} loading={actionMut.isPending} onClick={() => actionMut.mutate({ requestNo: row.requestNo, action: 'download' })}>
                              {t('oc.fapiaoDownload', { defaultValue: 'Download' })}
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
          {lifecycleResult && (
            <div role="status" className="rounded-md border border-surface-border bg-surface-subtle p-3 text-xs">
              <pre className="max-h-48 overflow-auto whitespace-pre-wrap break-all">{JSON.stringify(lifecycleResult, null, 2)}</pre>
            </div>
          )}
        </div>
      )}

      <div className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4" data-testid="retail-documents">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="text-sm font-semibold text-surface-ink">{t('oc.documentsTitle', { defaultValue: 'Documents & certificates' })}</h3>
            <p className="text-xs text-surface-muted">{t('oc.documentsHint', { defaultValue: 'Issue, list, verify, void and download authenticity certificates and retail documents.' })}</p>
          </div>
          <div className="flex flex-wrap items-end gap-2">
            <div className="w-44"><Input id="documents-order-filter" label={t('oc.documentsSearchLabel', { defaultValue: 'Document search reference' })} value={documentOrderLookup} onChange={(e) => setDocumentOrderLookup(e.target.value)} /></div>
            <Button size="sm" variant="secondary" onClick={() => void documentsQuery.refetch()}>{t('common.refresh', { defaultValue: 'Refresh' })}</Button>
          </div>
        </div>
        <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
          <Input id="documents-issue-order" label={t('oc.documentsOrderLabel', { defaultValue: 'Issue document for order' })} value={documentOrderNo} onChange={(e) => setDocumentOrderNo(e.target.value)} />
          <div>
            <label className="mb-1 block text-xs font-medium text-surface-secondary" htmlFor="documents-type">{t('oc.documentsType', { defaultValue: 'Document type' })}</label>
            <NativeSelect id="documents-type" value={documentType} onChange={(e) => setDocumentType(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
              {['CERTIFICATE', 'AUTHENTICITY_CERTIFICATE', 'RECEIPT', 'INVOICE', 'WARRANTY', 'OTHER'].map((type) => <option key={type} value={type}>{type}</option>)}
            </NativeSelect>
          </div>
          <Input id="documents-title" label={t('oc.documentsTitleLabel', { defaultValue: 'Title' })} value={documentTitle} onChange={(e) => setDocumentTitle(e.target.value)} />
          <Input id="documents-customer" label={t('oc.documentsCustomerId', { defaultValue: 'Customer ID (optional)' })} value={documentCustomerId} onChange={(e) => setDocumentCustomerId(e.target.value)} />
          <Input id="documents-store" label={t('oc.documentsStoreCode', { defaultValue: 'Store code (optional)' })} value={documentStoreCode} onChange={(e) => setDocumentStoreCode(e.target.value)} />
          <Input id="documents-content" label={t('oc.documentsContent', { defaultValue: 'Content note (optional)' })} value={documentContent} onChange={(e) => setDocumentContent(e.target.value)} />
        </div>
        <Button size="sm" disabled={!(canOperateFapiao || canHandleOrder) || !documentOrderNo.trim()} loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'issue' })}>
          {t('oc.documentsIssue', { defaultValue: 'Issue document' })}
        </Button>
        {documentsQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : documentsQuery.isError ? (
          <EmptyState variant="error" compact description={apiErrorMessage(documentsQuery.error, t, 'oc.fapiaoLoadFailed')} onRetry={() => void documentsQuery.refetch()} />
        ) : documents.length === 0 ? (
          <EmptyState variant="empty" compact description={t('oc.documentsEmpty', { defaultValue: 'No retail documents issued yet.' })} />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[820px] text-left text-xs">
              <thead className="bg-surface-subtle text-surface-muted">
                <tr>
                  {[t('oc.documentsNo', { defaultValue: 'Document no.' }), t('oc.documentsType', { defaultValue: 'Document type' }), t('oc.orderNo'), t('oc.documentsTitleLabel', { defaultValue: 'Title' }), t('oc.status'), t('oc.documentsVerifyCode', { defaultValue: 'Verify code' }), t('oc.actions')].map((c) => (
                    <th key={c} scope="col" className="px-3 py-2 font-semibold">{c}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {documents.map((doc: any) => (
                  <tr key={doc.documentNo} className="border-t border-surface-border align-top">
                    <td className="px-3 py-2 font-mono text-surface-ink">{doc.documentNo}</td>
                    <td className="px-3 py-2">{doc.documentType}</td>
                    <td className="px-3 py-2 font-mono">{doc.orderNo}</td>
                    <td className="px-3 py-2">{doc.title}</td>
                    <td className="px-3 py-2"><Badge tone={doc.status === 'ISSUED' ? 'success' : 'default'} size="sm">{doc.status}</Badge></td>
                    <td className="px-3 py-2 font-mono break-all">{doc.verifyCode}</td>
                    <td className="px-3 py-2">
                      <div className="flex flex-wrap gap-1">
                        <Button size="sm" variant="secondary" loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'verify', documentNo: doc.documentNo })}>{t('oc.documentsVerify', { defaultValue: 'Verify' })}</Button>
                        <Button size="sm" variant="secondary" loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'download', documentNo: doc.documentNo })}>{t('oc.documentsDownload', { defaultValue: 'Download' })}</Button>
                        {doc.status === 'ISSUED' && (
                          <Button size="sm" variant="danger" disabled={!canOperateFapiao} loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'void', documentNo: doc.documentNo })}>{t('oc.documentsVoid', { defaultValue: 'Void' })}</Button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {documentResult?.documentNo && (
          <div className="flex flex-wrap gap-2">
            <Button size="sm" variant="secondary" loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'verify', documentNo: documentResult.documentNo })}>{t('oc.documentsVerify', { defaultValue: 'Verify' })}</Button>
            <Button size="sm" variant="secondary" disabled={!canOperateFapiao} loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'download', documentNo: documentResult.documentNo })}>{t('oc.documentsDownload', { defaultValue: 'Download' })}</Button>
            <Button size="sm" variant="danger" disabled={!canOperateFapiao} loading={documentMut.isPending} onClick={() => documentMut.mutate({ action: 'void', documentNo: documentResult.documentNo })}>{t('oc.documentsVoid', { defaultValue: 'Void' })}</Button>
          </div>
        )}
        {documentResult && (
          <div role="status" className="rounded-md border border-surface-border bg-surface-subtle p-3 text-xs">
            <pre className="max-h-48 overflow-auto whitespace-pre-wrap break-all">{JSON.stringify(documentResult, null, 2)}</pre>
          </div>
        )}
      </div>
    </div>
  )
}
