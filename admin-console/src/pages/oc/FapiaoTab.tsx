import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { FileText, RotateCcw, Search } from 'lucide-react'
import { fapiaoApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import DataTable from '@/components/ui/DataTable'
import Input from '@/components/ui/Input'
import EmptyState from '@/components/EmptyState'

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
              <Button type="submit" size="sm" loading={query.isFetching && Boolean(submitted)}>
                <Search className="h-3.5 w-3.5" aria-hidden="true" />
                {t('oc.fapiaoQueryAction', { defaultValue: 'Query' })}
              </Button>
              <Button type="button" size="sm" variant="secondary" onClick={handleReset}>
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
    </div>
  )
}
