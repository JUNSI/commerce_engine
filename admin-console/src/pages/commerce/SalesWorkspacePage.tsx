import { useCallback, useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  ShoppingBag,
  ReceiptText,
  RefreshCw,
  CreditCard,
  AlertTriangle,
  ShieldAlert,
  Clock,
  CheckCircle2,
  Info,
  FlaskConical,
  Copy,
  Check,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import {
  commerceOrderApi,
  continuityApi,
  isStaleError,
  paymentIntentApi,
  quoteApi,
} from '@/services/api'
import { formatDateTime, formatMoney } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'

function statusBadgeClass(status: string): string {
  switch (status) {
    case 'ACTIVE':
    case 'SUCCEEDED':
    case 'SUCCESS':
    case 'RECOVERED':
      return 'bg-emerald-100 text-status-success'
    case 'FAILED':
    case 'DECLINED':
      return 'bg-rose-100 text-status-error'
    case 'UNKNOWN':
    case 'TIMEOUT':
    case 'PENDING_CONFIRMATION':
    case 'PROCESSING':
      return 'bg-amber-100 text-status-warning'
    case 'CONSUMED':
    case 'CANCELLED':
    case 'CLOSED':
      return 'bg-slate-100 text-surface-muted'
    default:
      return 'bg-blue-100 text-status-info'
  }
}

function CopyButton({ value }: { value: string }) {
  const { t } = useTranslation()
  const [copied, setCopied] = useState(false)
  const copy = () => {
    if (!value) return
    void navigator.clipboard?.writeText(value).then(() => {
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    }).catch(() => undefined)
  }
  return (
    <button
      type="button"
      onClick={copy}
      className="p-1 rounded text-surface-muted hover:bg-slate-100 dark:hover:bg-slate-800"
      aria-label={t('common.copy')}
      title={copied ? t('common.copied') : t('common.copy')}
    >
      {copied ? <Check className="w-3 h-3 text-status-success" /> : <Copy className="w-3 h-3" />}
    </button>
  )
}

export default function SalesWorkspacePage() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const workspaceKey = workspace?.id || ''
  const generation = state.generation

  const [priceBook, setPriceBook] = useState<any[]>([])
  const [priceLoading, setPriceLoading] = useState(false)
  const [priceError, setPriceError] = useState<string | null>(null)
  const [sku, setSku] = useState('')
  const [quantity, setQuantity] = useState(1)
  const [tier, setTier] = useState('standard')
  const [channel, setChannel] = useState('web')

  const [quote, setQuote] = useState<any | null>(null)
  const [quoteLoading, setQuoteLoading] = useState(false)
  const [quoteError, setQuoteError] = useState<string | null>(null)

  const [order, setOrder] = useState<any | null>(null)
  const [orderLoading, setOrderLoading] = useState(false)
  const [orderError, setOrderError] = useState<string | null>(null)
  const [savedOrderNo, setSavedOrderNo] = useState<string>('')
  const [orderLookupError, setOrderLookupError] = useState<string | null>(null)

  const [intent, setIntent] = useState<any | null>(null)
  const [intentLoading, setIntentLoading] = useState(false)
  const [intentError, setIntentError] = useState<string | null>(null)

  const [failureType, setFailureType] = useState('TIMEOUT')
  const [continuityDecision, setContinuityDecision] = useState<any | null>(null)
  const [continuityError, setContinuityError] = useState<string | null>(null)
  const [continuityBusy, setContinuityBusy] = useState(false)
  const [pendingRequests, setPendingRequests] = useState<any[]>([])

  const loadPending = useCallback(async () => {
    if (!workspaceKey) return
    try {
      const rows = await continuityApi.list()
      setPendingRequests(rows || [])
    } catch (err: any) {
      if (!isStaleError(err)) {
        setPendingRequests([])
      }
    }
  }, [workspaceKey])

  const loadPriceBook = useCallback(async () => {
    if (!workspaceKey || isGroup) return
    setPriceLoading(true)
    setPriceError(null)
    try {
      const rows = await quoteApi.priceBook()
      const items = rows || []
      setPriceBook(items)
      if (items.length > 0) setSku((prev) => prev || items[0].sku)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setPriceError(apiErrorMessage(err, t, 'commerce.priceBookFailed'))
      }
    } finally {
      setPriceLoading(false)
    }
  }, [workspaceKey, isGroup, t])

  useEffect(() => {
    if (!workspaceKey || isGroup) return
    void loadPriceBook()

    setQuote(null)
    setOrder(null)
    setIntent(null)
    setContinuityDecision(null)
    setOrderError(null)
    setQuoteError(null)
    setIntentError(null)
    setContinuityError(null)
    setOrderLookupError(null)
    const stored = localStorage.getItem(`ce:sales:last-order:${workspaceKey}`) || ''
    setSavedOrderNo(stored)
    void loadPending()
  }, [workspaceKey, isGroup, generation, loadPriceBook, loadPending])

  const lookupOrder = useCallback(async (orderNo: string) => {
    if (!orderNo) return
    setOrderLoading(true)
    setOrderLookupError(null)
    try {
      const found = await commerceOrderApi.get(orderNo)
      setOrder(found)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setOrderLookupError(apiErrorMessage(err, t, 'commerce.orderLookupFailed'))
        setSavedOrderNo('')
      }
    } finally {
      setOrderLoading(false)
    }
  }, [t])

  useEffect(() => {
    if (savedOrderNo && !order) {
      void lookupOrder(savedOrderNo)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [savedOrderNo])

  const handleCreateQuote = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!sku) return
    setQuoteLoading(true)
    setQuoteError(null)
    setOrderError(null)
    setIntent(null)
    setIntentError(null)
    try {
      const created = await quoteApi.create({
        channel,
        customerTier: tier,
        currency: 'CNY',
        items: [{ sku, quantity }],
      })
      setQuote(created)
      setOrder(null)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setQuote(null)
        setQuoteError(apiErrorMessage(err, t, 'commerce.quoteFailed'))
      }
    } finally {
      setQuoteLoading(false)
    }
  }

  const handleCreateOrder = async () => {
    if (!quote) return
    setOrderLoading(true)
    setOrderError(null)
    try {
      const idempotencyKey = `ord-${quote.quoteNo}`
      const payload = {
        quoteId: quote.quoteNo,
        channel: quote.channel,
        currency: quote.currency,
        items: (quote.lines || []).map((line: any) => ({
          sku: line.sku,
          quantity: line.quantity,
          price: line.unitPrice,
        })),
      }
      const created = await commerceOrderApi.create(payload, idempotencyKey)
      setOrder(created)
      setSavedOrderNo(created.orderNo)
      localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, created.orderNo)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setOrderError(apiErrorMessage(err, t, 'commerce.orderFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }

  const handleCreateIntent = async () => {
    if (!quote && !order) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const created = await paymentIntentApi.create({
        quoteNo: quote?.quoteNo,
        orderNo: order?.orderNo,
        amount: order?.totalAmount ?? quote?.totalAmount,
        currency: order?.currency ?? quote?.currency,
        channel: quote?.channel || 'web',
        paymentMethod: 'ALIPAY',
        policyReleaseId: quote?.policyReleaseId || order?.policyReleaseId,
        policyVersion: quote?.policyVersion || order?.policyVersion,
      }, `pint-${quote?.quoteNo || order?.orderNo || 'draft'}`)
      setIntent(created)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setIntentError(apiErrorMessage(err, t, 'commerce.intentFailed'))
      }
    } finally {
      setIntentLoading(false)
    }
  }

  const handleAttempt = async (simulateResult: string) => {
    if (!intent?.intentNo) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const updated = await paymentIntentApi.attempt(
        intent.intentNo,
        { provider: 'alipay', simulateResult },
        `att-${intent.intentNo}-${simulateResult}-${intent.attemptCount || 0}`,
      )
      setIntent(updated)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setIntentError(apiErrorMessage(err, t, 'commerce.attemptFailed'))
      }
    } finally {
      setIntentLoading(false)
    }
  }

  const handleQueryIntent = async (queryResult?: string) => {
    if (!intent?.intentNo) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const updated = await paymentIntentApi.query(intent.intentNo, queryResult ? { queryResult } : {})
      setIntent(updated)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setIntentError(apiErrorMessage(err, t, 'commerce.queryFailed'))
      }
    } finally {
      setIntentLoading(false)
    }
  }

  const handleEvaluateContinuity = async () => {
    setContinuityBusy(true)
    setContinuityError(null)
    try {
      const decision = await continuityApi.evaluate({
        failureType,
        quoteNo: quote?.quoteNo,
        orderNo: order?.orderNo,
      })
      setContinuityDecision(decision)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.continuityFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const handleCreatePending = async () => {
    setContinuityBusy(true)
    setContinuityError(null)
    try {
      const created = await continuityApi.create({
        failureType,
        quoteNo: quote?.quoteNo,
        orderNo: order?.orderNo,
        message: continuityDecision?.message,
      }, `pnd-${quote?.quoteNo || order?.orderNo || sku}-${failureType}`)
      setContinuityDecision(created.decision || continuityDecision)
      await loadPending()
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.pendingFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const handleResolvePending = async (requestNo: string) => {
    setContinuityBusy(true)
    try {
      await continuityApi.resolve(requestNo, 'RECOVERED')
      await loadPending()
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.pendingFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const statusLabel = (code: string, keyPrefix: string) => {
    const key = `${keyPrefix}.${code}`
    const translated = t(key)
    return translated === key ? code : translated
  }

  const actionLabel = (action: string) => t(`trace.actions.${action}`, { defaultValue: action })

  if (!workspace) {
    return <p className="text-sm text-surface-muted">{t('common.loading')}</p>
  }

  if (isGroup) {
    return (
      <div className="space-y-4">
        <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('commerce.title')}</h1>
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-5 text-sm text-status-warning flex gap-2">
          <AlertTriangle className="w-5 h-5 flex-shrink-0" />
          <span>{t('commerce.groupRestricted')}</span>
        </div>
      </div>
    )
  }

  const selectedProduct = priceBook.find((item) => item.sku === sku)

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('commerce.title')}</h1>
        <p className="text-sm text-surface-muted mt-1">{workspace.name} · {t('commerce.subtitle')}</p>
      </div>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="w-6 h-6 rounded-full bg-primary-600 text-white text-[11px] font-semibold flex items-center justify-center">1</span>
            <ShoppingBag className="w-4 h-4 text-primary-600" />
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.quoteSection')}</h2>
          </div>
          {selectedProduct && (
            <span className="text-xs text-surface-muted">{t('commerce.priceSource')}: {selectedProduct.source}</span>
          )}
        </div>
        {priceError && (
          <div role="alert" className="flex items-center justify-between gap-2 text-xs text-status-error">
            <span>{priceError}</span>
            <button onClick={() => void loadPriceBook()} className="underline">{t('common.retry')}</button>
          </div>
        )}
        {priceLoading && <p className="text-xs text-surface-muted">{t('common.loading')}</p>}
        <form onSubmit={(e) => void handleCreateQuote(e)} className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3 items-end">
          <div className="lg:col-span-2">
            <label htmlFor="sales-sku" className="block text-xs text-surface-muted mb-1">{t('commerce.product')}</label>
            <select
              id="sales-sku"
              value={sku}
              onChange={(e) => setSku(e.target.value)}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            >
              {priceBook.length === 0 && <option value="">{t('common.noData')}</option>}
              {priceBook.map((item) => (
                <option key={item.sku} value={item.sku}>
                  {item.sku} · {item.productName} · {formatMoney(item.unitPrice, item.currency)}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label htmlFor="sales-qty" className="block text-xs text-surface-muted mb-1">{t('commerce.quantity')}</label>
            <input
              id="sales-qty"
              type="number"
              min={1}
              value={quantity}
              onChange={(e) => setQuantity(Math.max(1, parseInt(e.target.value) || 1))}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            />
          </div>
          <div>
            <label htmlFor="sales-tier" className="block text-xs text-surface-muted mb-1">{t('policy.customerTier')}</label>
            <select
              id="sales-tier"
              value={tier}
              onChange={(e) => setTier(e.target.value)}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            >
              <option value="standard">{t('policy.tiers.standard')}</option>
              <option value="gold">{t('policy.tiers.gold')}</option>
              <option value="platinum">{t('policy.tiers.platinum')}</option>
            </select>
          </div>
          <div>
            <label htmlFor="sales-channel" className="block text-xs text-surface-muted mb-1">{t('policy.channel')}</label>
            <select
              id="sales-channel"
              value={channel}
              onChange={(e) => setChannel(e.target.value)}
              className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            >
              <option value="web">{t('policy.channels.web')}</option>
              <option value="crc">{t('policy.channels.crc')}</option>
              <option value="retail">{t('policy.channels.retail')}</option>
            </select>
          </div>
          <div className="lg:col-span-5">
            <button
              type="submit"
              disabled={quoteLoading || !sku}
              className="px-4 py-2 rounded-lg bg-primary-600 text-white text-sm font-medium hover:bg-primary-700 disabled:opacity-50"
            >
              {quoteLoading ? t('common.processing') : t('commerce.createQuote')}
            </button>
          </div>
        </form>
        {quoteError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{quoteError}</div>
        )}
        {quote && (
          <div className="rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-4 space-y-3 text-xs" data-testid="quote-result">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono font-semibold text-surface-ink dark:text-slate-100">{quote.quoteNo}</span>
              <CopyButton value={quote.quoteNo} />
              <span className={`px-2 py-0.5 rounded-full font-medium ${statusBadgeClass(quote.status)}`}>
                {statusLabel(quote.status, 'commerce.quoteStatuses')}
              </span>
              <span className="text-surface-muted">{t('commerce.expiresAt')}: {formatDateTime(quote.expiresAt)}</span>
              <span className="text-surface-muted">{t('commerce.policyRelease')}: {quote.policyReleaseId || '-'}</span>
            </div>
            <table className="w-full text-xs bg-white dark:bg-slate-900 rounded-lg border border-surface-border overflow-hidden">
              <thead className="bg-surface-page dark:bg-slate-800">
                <tr>
                  <th className="px-3 py-2 text-left">{t('commerce.sku')}</th>
                  <th className="px-3 py-2 text-left">{t('commerce.product')}</th>
                  <th className="px-3 py-2 text-right">{t('commerce.quantity')}</th>
                  <th className="px-3 py-2 text-right">{t('commerce.unitPrice')}</th>
                  <th className="px-3 py-2 text-right">{t('commerce.lineTotal')}</th>
                </tr>
              </thead>
              <tbody>
                {(quote.lines || []).map((line: any) => (
                  <tr key={line.lineId} className="border-t border-surface-border">
                    <td className="px-3 py-2 font-mono">{line.sku}</td>
                    <td className="px-3 py-2">{line.productName}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{line.quantity}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatMoney(line.unitPrice, line.currency)}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatMoney(line.lineTotal, line.currency)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="border-t border-surface-border font-semibold">
                  <td className="px-3 py-2" colSpan={4}>{t('commerce.total')}</td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatMoney(quote.totalAmount, quote.currency)}</td>
                </tr>
              </tfoot>
            </table>
            <div className="flex flex-wrap items-center gap-2 pt-1">
              <button
                onClick={() => void handleCreateOrder()}
                disabled={orderLoading || quote.status !== 'ACTIVE'}
                className="px-3 py-1.5 rounded-lg bg-primary-600 text-white font-medium hover:bg-primary-700 disabled:opacity-50"
              >
                {orderLoading ? t('common.processing') : t('commerce.createOrder')}
              </button>
              <span className="text-surface-muted">
                {t('commerce.idempotencyKey')}: <span className="font-mono">ord-{quote.quoteNo}</span>
              </span>
            </div>
            {orderError && (
              <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-status-error">{orderError}</div>
            )}
            {quote.status !== 'ACTIVE' && (
              <div className="text-surface-muted flex items-center gap-1.5">
                <Info className="w-3.5 h-3.5" /> {t('commerce.quoteConsumedHint')}
              </div>
            )}
          </div>
        )}

        {order && (
          <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-xs space-y-2" data-testid="order-result">
            <div className="flex flex-wrap items-center gap-2">
              <CheckCircle2 className="w-4 h-4 text-status-success" />
              <span className="font-semibold text-status-success">{t('commerce.orderCreated')}</span>
              <span className="font-mono text-surface-ink dark:text-slate-100">{order.orderNo}</span>
              <CopyButton value={order.orderNo} />
              <span className="px-2 py-0.5 rounded-full bg-white text-surface-muted">{statusLabel(order.status, 'commerce.orderStatuses')}</span>
              <span className="tabular-nums font-medium text-surface-ink dark:text-slate-100">{formatMoney(order.totalAmount, order.currency)}</span>
            </div>
            <div className="text-surface-muted">
              {t('commerce.quoteNo')}: <span className="font-mono">{order.quoteNo || quote?.quoteNo}</span> · {t('commerce.policyRelease')}: <span className="font-mono">{order.policyReleaseId || quote?.policyReleaseId || '-'}</span>
            </div>
            {(order.items || []).length > 0 && (
              <div className="flex flex-wrap gap-2">
                {order.items.map((item: any, idx: number) => (
                  <span key={idx} className="px-2 py-0.5 rounded bg-white border border-emerald-200">
                    {item.sku} × {item.quantity}
                  </span>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="w-6 h-6 rounded-full bg-surface-page dark:bg-slate-800 text-surface-muted text-[11px] font-semibold flex items-center justify-center">2</span>
            <ReceiptText className="w-4 h-4 text-primary-600" />
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.orderReadback')}</h2>
          </div>
          <button
            onClick={() => void lookupOrder(savedOrderNo || order?.orderNo || '')}
            disabled={orderLoading || !(savedOrderNo || order?.orderNo)}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border text-xs font-medium text-surface-ink dark:text-slate-200 disabled:opacity-50"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${orderLoading ? 'animate-spin' : ''}`} />
            {t('commerce.requeryOrder')}
          </button>
        </div>
        <p className="text-xs text-surface-muted">
          {t('commerce.lastOrder')}: <span className="font-mono">{savedOrderNo || '-'}</span>
        </p>
        {orderLookupError && (
          <div role="alert" className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-status-warning">
            {orderLookupError}
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <span className="w-6 h-6 rounded-full bg-primary-600 text-white text-[11px] font-semibold flex items-center justify-center">3</span>
          <CreditCard className="w-4 h-4 text-primary-600" />
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.paymentSection')}</h2>
        </div>
        {!intent && (
          <div className="flex flex-wrap items-center gap-3">
            <button
              onClick={() => void handleCreateIntent()}
              disabled={intentLoading || (!quote && !order)}
              className="px-3 py-1.5 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700 disabled:opacity-50"
            >
              {intentLoading ? t('common.processing') : t('commerce.createIntent')}
            </button>
            <span className="text-xs text-surface-muted">{t('commerce.paymentHint')}</span>
          </div>
        )}
        {intentError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-status-error">{intentError}</div>
        )}
        {intent && (
          <div data-testid="intent-result" className="rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-4 space-y-4 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono font-semibold text-surface-ink dark:text-slate-100">{intent.intentNo}</span>
              <CopyButton value={intent.intentNo} />
              <span className={`px-2 py-0.5 rounded-full font-medium ${statusBadgeClass(intent.status)}`}>
                {statusLabel(intent.status, 'commerce.intentStatuses')}
              </span>
              <span className="text-surface-muted">{t('commerce.merchant')}: {intent.merchantId}</span>
              <span className="text-surface-muted">{t('commerce.amount')}: {formatMoney(intent.amount, intent.currency)}</span>
              <span className="font-mono text-surface-muted">{intent.paymentNo}</span>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <span className="text-surface-muted">{t('commerce.allowedActions')}:</span>
              {intent.allowedActions?.length
                ? intent.allowedActions.map((action: string) => (
                    <span key={action} className="px-2 py-0.5 rounded-full bg-white dark:bg-slate-900 border border-surface-border">
                      {actionLabel(action)}
                    </span>
                  ))
                : <span className="text-surface-muted">-</span>}
            </div>

            {(intent.attempts || []).length > 0 && (
              <table className="w-full text-xs bg-white dark:bg-slate-900 rounded-lg border border-surface-border overflow-hidden">
                <thead className="bg-surface-page dark:bg-slate-800">
                  <tr>
                    <th className="px-3 py-1.5 text-left">{t('commerce.attemptNo')}</th>
                    <th className="px-3 py-1.5 text-left">{t('commerce.provider')}</th>
                    <th className="px-3 py-1.5 text-left">{t('commerce.status')}</th>
                    <th className="px-3 py-1.5 text-left">{t('commerce.message')}</th>
                  </tr>
                </thead>
                <tbody>
                  {intent.attempts.map((attempt: any) => (
                    <tr key={attempt.attemptNo} className="border-t border-surface-border">
                      <td className="px-3 py-1.5 font-mono">{attempt.attemptNo}</td>
                      <td className="px-3 py-1.5">
                        {attempt.provider}{attempt.simulated ? ` · ${t('integration.simulated')}` : ''}
                      </td>
                      <td className="px-3 py-1.5">
                        <span className={`px-1.5 py-0.5 rounded ${statusBadgeClass(attempt.status)}`}>
                          {statusLabel(attempt.status, 'commerce.attemptStatuses')}
                        </span>
                      </td>
                      <td className="px-3 py-1.5 text-surface-muted">{attempt.responseMessage}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {intent.status === 'UNKNOWN' && (
              <div className="rounded-lg border border-amber-200 bg-amber-50 p-3 space-y-2">
                <div className="text-status-warning font-medium flex items-center gap-1.5">
                  <Info className="w-3.5 h-3.5" /> {t('commerce.unknownHint')}
                </div>
                <div className="flex flex-wrap gap-2">
                  <button
                    onClick={() => void handleQueryIntent()}
                    disabled={intentLoading}
                    className="px-3 py-1.5 rounded-lg bg-primary-600 text-white font-medium hover:bg-primary-700 disabled:opacity-50"
                  >{t('commerce.queryOriginal')}</button>
                  <button
                    onClick={() => void handleQueryIntent('unknown')}
                    disabled={intentLoading}
                    className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                  >{t('commerce.queryStillUnknown')}</button>
                </div>
              </div>
            )}

            {intent.status === 'FAILED' && (
              <div className="flex flex-wrap gap-2">
                <button
                  onClick={() => void handleAttempt('success')}
                  disabled={intentLoading}
                  className="px-3 py-1.5 rounded-lg bg-primary-600 text-white font-medium hover:bg-primary-700 disabled:opacity-50"
                >{t('commerce.retryPayment')}</button>
              </div>
            )}

            <div className="border-t border-surface-border pt-3 space-y-2">
              <div className="flex items-center gap-1.5 text-surface-muted font-medium">
                <FlaskConical className="w-3.5 h-3.5" /> {t('commerce.simulatorTitle')}
              </div>
              <p className="text-surface-muted">{t('commerce.simulatorHint')}</p>
              <div className="flex flex-wrap gap-2">
                <button
                  onClick={() => void handleAttempt('success')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateSuccess')}</button>
                <button
                  onClick={() => void handleAttempt('declined')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED' || intent.status === 'UNKNOWN'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateDeclined')}</button>
                <button
                  onClick={() => void handleAttempt('unknown')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED' || intent.status === 'UNKNOWN'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateUnknown')}</button>
                <button
                  onClick={() => void handleAttempt('timeout')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED' || intent.status === 'UNKNOWN'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateTimeout')}</button>
              </div>
            </div>

            <div className="flex items-center gap-1.5 text-surface-muted pt-1 border-t border-surface-border">
              <ShieldAlert className="w-3.5 h-3.5" />
              <span>{intent.refund?.reason || t('commerce.refundDeferred')}</span>
            </div>
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <span className="w-6 h-6 rounded-full bg-surface-page dark:bg-slate-800 text-surface-muted text-[11px] font-semibold flex items-center justify-center">4</span>
          <Clock className="w-4 h-4 text-primary-600" />
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.continuitySection')}</h2>
        </div>
        <div className="flex flex-wrap items-end gap-2">
          <div>
            <label htmlFor="continuity-failure" className="block text-xs text-surface-muted mb-1">{t('commerce.failureType')}</label>
            <select
              id="continuity-failure"
              value={failureType}
              onChange={(e) => setFailureType(e.target.value)}
              className="rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            >
              {['OUT_OF_STOCK', 'TIMEOUT', 'UNAVAILABLE', 'UNKNOWN', 'AUTH_ERROR', 'CONFIG_ERROR', 'NORMAL'].map((type) => (
                <option key={type} value={type}>{t(`commerce.failures.${type}`)}</option>
              ))}
            </select>
          </div>
          <button
            onClick={() => void handleEvaluateContinuity()}
            disabled={continuityBusy}
            className="px-3 py-2 rounded-lg border border-surface-border text-xs font-medium text-surface-ink dark:text-slate-200 disabled:opacity-50"
          >{t('commerce.evaluateContinuity')}</button>
          <button
            onClick={() => void handleCreatePending()}
            disabled={continuityBusy}
            className="px-3 py-2 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700 disabled:opacity-50"
          >{t('commerce.createPending')}</button>
        </div>
        {continuityError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-status-error">{continuityError}</div>
        )}
        {continuityDecision && (
          <div data-testid="continuity-result" className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-xs space-y-1">
            <div className="font-medium text-status-warning flex flex-wrap items-center gap-2">
              <span>{statusLabel(continuityDecision.decision, 'commerce.decisions')}</span>
            </div>
            <div className="text-surface-ink dark:text-slate-200">{continuityDecision.message}</div>
            <div className="text-surface-muted">
              {t('commerce.allowedActions')}: {(continuityDecision.allowedActions || []).map(actionLabel).join('、') || '-'}
              {' · '}{t('commerce.inventoryPromise')}: {continuityDecision.inventoryPromise ? t('common.yes') : t('common.no')}
            </div>
          </div>
        )}
        <div className="space-y-2">
          <div className="text-xs font-medium text-surface-muted">{t('commerce.pendingList')} ({pendingRequests.length})</div>
          {pendingRequests.length === 0 && <p className="text-xs text-surface-muted">{t('common.noData')}</p>}
          {pendingRequests.map((req) => (
            <div key={req.requestNo} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-surface-border px-3 py-2 text-xs">
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-mono text-surface-ink dark:text-slate-200">{req.requestNo}</span>
                <span className={`px-2 py-0.5 rounded-full ${statusBadgeClass(req.status)}`}>
                  {statusLabel(req.status, 'commerce.pendingStatuses')}
                </span>
                <span>{t(`commerce.failures.${req.failureType}`, { defaultValue: req.failureType })}</span>
                <span className="text-surface-muted">{req.quoteNo || req.orderNo || '-'}</span>
              </div>
              {req.status === 'PENDING_CONFIRMATION' && (
                <button
                  onClick={() => void handleResolvePending(req.requestNo)}
                  disabled={continuityBusy}
                  className="px-2.5 py-1 rounded-lg border border-surface-border text-[11px] font-medium disabled:opacity-50"
                >{t('commerce.markRecovered')}</button>
              )}
            </div>
          ))}
        </div>
      </section>
    </div>
  )
}
