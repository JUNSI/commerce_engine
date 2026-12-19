import { useCallback, useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  FlaskConical,
  RefreshCw,
  ShieldCheck,
  AlertTriangle,
  ChevronDown,
  ChevronUp,
  RotateCcw,
  Info,
  CheckCircle2,
  Clock,
} from 'lucide-react'
import PolicyInputForm, { type PolicyInput } from '@/components/business/policy/PolicyInputForm'
import ResultCard, { type PolicyResult } from '@/components/business/policy/ResultCard'
import PolicyComparison from '@/components/business/policy/PolicyComparison'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import { useConsole } from '@/contexts/ConsoleContext'
import { isStaleError, policyDecisionApi, policyReleaseApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney, formatPercent } from '@/utils/format'

interface PolicyFormState {
  allowedMethods: string[]
  maxAmount: string
  currency: string
  paymentChannels: { web: boolean; crc: boolean; retail: boolean }
  goldRate: string
  platinumRate: string
  discountChannels: string[]
  maxRate: string
  retailAllowed: boolean
}

const DEFAULT_FORM: PolicyFormState = {
  allowedMethods: ['ALIPAY', 'WECHAT_PAY', 'UNIONPAY'],
  maxAmount: '100000',
  currency: 'CNY',
  paymentChannels: { web: true, crc: true, retail: false },
  goldRate: '10',
  platinumRate: '15',
  discountChannels: ['web', 'crc'],
  maxRate: '20',
  retailAllowed: false,
}

const PAYMENT_METHODS = ['ALIPAY', 'WECHAT_PAY', 'UNIONPAY', 'COD']
const CURRENCIES = ['CNY', 'USD', 'EUR', 'HKD']

function formToJson(form: PolicyFormState): string {
  const percent = (value: string, fallback: number) => {
    const parsed = Number.parseFloat(value)
    return Number.isFinite(parsed) ? Math.max(0, parsed) / 100 : fallback
  }
  const maxAmount = Number.parseFloat(form.maxAmount)
  return JSON.stringify({
    payment: {
      allowedMethods: form.allowedMethods,
      maxAmount: Number.isFinite(maxAmount) ? maxAmount : 100000,
      currency: form.currency || 'CNY',
      channels: { ...form.paymentChannels },
    },
    discount: {
      tiers: {
        gold: percent(form.goldRate, 0.10),
        platinum: percent(form.platinumRate, 0.15),
      },
      channels: form.discountChannels,
      maxRate: percent(form.maxRate, 0.20),
      retailAllowed: form.retailAllowed,
    },
  }, null, 2)
}

function jsonToForm(json: string): PolicyFormState | null {
  try {
    const parsed = JSON.parse(json)
    const payment = parsed.payment || {}
    const discount = parsed.discount || {}
    const toPercent = (value: any, fallback: number) => {
      const numeric = Number(value)
      return Number.isFinite(numeric) ? String(Math.round(numeric * 100)) : String(Math.round(fallback * 100))
    }
    return {
      allowedMethods: Array.isArray(payment.allowedMethods) ? payment.allowedMethods : DEFAULT_FORM.allowedMethods,
      maxAmount: payment.maxAmount !== undefined ? String(payment.maxAmount) : DEFAULT_FORM.maxAmount,
      currency: payment.currency || DEFAULT_FORM.currency,
      paymentChannels: {
        web: payment.channels?.web ?? DEFAULT_FORM.paymentChannels.web,
        crc: payment.channels?.crc ?? DEFAULT_FORM.paymentChannels.crc,
        retail: payment.channels?.retail ?? DEFAULT_FORM.paymentChannels.retail,
      },
      goldRate: toPercent(discount.tiers?.gold, 0.10),
      platinumRate: toPercent(discount.tiers?.platinum, 0.15),
      discountChannels: Array.isArray(discount.channels) ? discount.channels : DEFAULT_FORM.discountChannels,
      maxRate: toPercent(discount.maxRate, 0.20),
      retailAllowed: discount.retailAllowed ?? DEFAULT_FORM.retailAllowed,
    }
  } catch {
    return null
  }
}

function PolicyStatusBadge({ status, t }: { status: string; t: (key: string) => string }) {
  const styles: Record<string, string> = {
    ACTIVE: 'bg-emerald-50 text-status-success',
    DRAFT: 'bg-slate-100 text-surface-muted',
    VALIDATED: 'bg-blue-50 text-status-info',
    APPROVED: 'bg-blue-50 text-status-info',
    PREPARED: 'bg-amber-50 text-status-warning',
    EXPIRED: 'bg-surface-page text-surface-muted',
    REVOKED: 'bg-rose-50 text-status-error',
  }
  const key = `policy.statuses.${status}`
  const translated = t(key)
  return (
    <span className={`inline-flex items-center px-2 py-0.5 rounded-full text-[11px] font-medium ${styles[status] || 'bg-surface-page text-surface-muted'}`}>
      {translated === key ? status : translated}
    </span>
  )
}

interface ConfirmState {
  title: string
  message: string
  danger?: boolean
  run: () => Promise<void>
}

export default function PolicySimulatorPage() {
  const { t } = useTranslation()
  const { state, setWorkspace } = useConsole()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const tenantId = workspace?.tenantId || ''
  const maisonId = workspace?.maisonId || workspace?.tenantId || ''
  const generation = state.generation

  const [result, setResult] = useState<PolicyResult | null>(null)
  const [baseline, setBaseline] = useState<PolicyResult | null>(null)
  const [channelResults, setChannelResults] = useState<Array<{ channel: string; result: PolicyResult }>>([])
  const [loading, setLoading] = useState(false)
  const [dirty, setDirty] = useState(false)
  const [simError, setSimError] = useState<string | null>(null)
  const [previewReleaseNo, setPreviewReleaseNo] = useState('')
  const [compareMeta, setCompareMeta] = useState<{ sideEffects: string; differences: any[] } | null>(null)

  const [releases, setReleases] = useState<any[]>([])
  const [activeRelease, setActiveRelease] = useState<any | null>(null)
  const [releasesLoading, setReleasesLoading] = useState(false)
  const [releasesError, setReleasesError] = useState<string | null>(null)
  const [form, setForm] = useState<PolicyFormState>(DEFAULT_FORM)
  const [draftContent, setDraftContent] = useState(() => formToJson(DEFAULT_FORM))
  const [advancedOpen, setAdvancedOpen] = useState(false)
  const [activeLoadedFor, setActiveLoadedFor] = useState<string | null>(null)
  const [busy, setBusy] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [actionMessage, setActionMessage] = useState<string | null>(null)
  const [verifyResult, setVerifyResult] = useState<any | null>(null)
  const [confirmState, setConfirmState] = useState<ConfirmState | null>(null)

  const reloadReleases = useCallback(async () => {
    if (!tenantId || !maisonId) return
    setReleasesLoading(true)
    setReleasesError(null)
    try {
      const list = await policyReleaseApi.list(tenantId, maisonId)
      setReleases(list || [])
      const active = (list || []).find((r: any) => r.status === 'ACTIVE') || null
      setActiveRelease(active)
      if (active && active.contentJson && activeLoadedFor !== workspace?.id) {
        const parsed = jsonToForm(active.contentJson)
        if (parsed) setForm(parsed)
        setDraftContent(active.contentJson)
        setActiveLoadedFor(workspace?.id || '')
      }
    } catch (error: any) {
      if (!isStaleError(error)) {
        setReleasesError(apiErrorMessage(error, t, 'policy.loadFailed'))
      }
    } finally {
      setReleasesLoading(false)
    }
  }, [tenantId, maisonId, workspace?.id, activeLoadedFor, t])

  useEffect(() => {
    setResult(null)
    setBaseline(null)
    setChannelResults([])
    setCompareMeta(null)
    setPreviewReleaseNo('')
    setVerifyResult(null)
    setActionError(null)
    setActionMessage(null)
    setActiveLoadedFor(null)
    setForm(DEFAULT_FORM)
    setDraftContent(formToJson(DEFAULT_FORM))
    setAdvancedOpen(false)
    if (workspace && !isGroup) {
      void reloadReleases()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [workspace?.id, isGroup, generation])

  const updateForm = (patch: Partial<PolicyFormState>) => {
    setForm((prev) => {
      const next = { ...prev, ...patch }
      if (!advancedOpen || !draftContent.trim()) {
        setDraftContent(formToJson(next))
      }
      return next
    })
  }

  const toggleArrayValue = (list: string[], value: string) =>
    list.includes(value) ? list.filter((item) => item !== value) : [...list, value]

  const applyAdvancedJson = () => {
    const parsed = jsonToForm(draftContent)
    if (!parsed) {
      setActionError(t('policy.invalidJson'))
      return
    }
    setForm(parsed)
    setActionError(null)
    setActionMessage(t('policy.jsonApplied'))
  }

  const resetToActive = () => {
    if (activeRelease?.contentJson) {
      const parsed = jsonToForm(activeRelease.contentJson)
      if (parsed) setForm(parsed)
      setDraftContent(activeRelease.contentJson)
    } else {
      setForm(DEFAULT_FORM)
      setDraftContent(formToJson(DEFAULT_FORM))
    }
    setActionError(null)
  }

  const handleSimulate = async (input: PolicyInput) => {
    if (isGroup || !tenantId) return
    setLoading(true)
    setSimError(null)
    setDirty(false)
    try {
      const baseRequest = {
        tenantId,
        maisonId,
        customerTier: input.customerTier,
        region: input.region,
        sku: input.sku,
        price: input.price,
        quantity: input.quantity,
        currency: 'CNY',
      }
      const channelsToQuery = ['web', 'crc', 'retail']
      const [selectedResult, channelOutcomes] = await Promise.all([
        previewReleaseNo
          ? policyDecisionApi.compare({ ...baseRequest, channel: input.channel, previewReleaseNo })
          : policyDecisionApi.evaluate({ ...baseRequest, channel: input.channel }),
        Promise.all(
          channelsToQuery.map(async (channel) => {
            try {
              const evaluated = await policyDecisionApi.evaluate({
                ...baseRequest,
                channel,
                ...(previewReleaseNo ? { previewReleaseNo } : {}),
              })
              return { channel, result: evaluated as PolicyResult }
            } catch {
              return null
            }
          })
        ),
      ])

      if (previewReleaseNo) {
        const comparison = selectedResult
        setBaseline(comparison.baseline as PolicyResult)
        setResult(comparison.draft as PolicyResult)
        setCompareMeta({ sideEffects: comparison.sideEffects || 'NONE', differences: comparison.differences || [] })
      } else {
        const evaluated = selectedResult as PolicyResult
        if (result) setBaseline(result)
        setResult(evaluated)
        setCompareMeta(null)
      }
      setChannelResults(channelOutcomes.filter((item): item is { channel: string; result: PolicyResult } => item !== null))
    } catch (error: any) {
      if (!isStaleError(error)) {
        setSimError(apiErrorMessage(error, t, 'policy.simulateFailed'))
      }
    } finally {
      setLoading(false)
    }
  }

  const handleReset = () => {
    setResult(null)
    setBaseline(null)
    setChannelResults([])
    setCompareMeta(null)
    setDirty(false)
    setSimError(null)
  }

  const runReleaseAction = async (labelKey: string, action: () => Promise<any>, successKey: string) => {
    setBusy(labelKey)
    setActionError(null)
    setActionMessage(null)
    try {
      const response = await action()
      setActionMessage(t(successKey, { releaseNo: response?.releaseNo || '' }))
      await reloadReleases()
      return response
    } catch (error: any) {
      if (!isStaleError(error)) {
        setActionError(apiErrorMessage(error, t, 'policy.actionFailed'))
      }
      return null
    } finally {
      setBusy(null)
    }
  }

  const requestConfirm = (title: string, message: string, danger: boolean, run: () => Promise<void>) => {
    setConfirmState({ title, message, danger, run })
  }

  const activeFormChanged = useMemo(() => {
    if (!activeRelease?.contentJson) return true
    return draftContent.trim() !== activeRelease.contentJson.trim()
  }, [activeRelease, draftContent])

  if (!workspace) {
    return <p className="text-sm text-surface-muted">{t('common.loading')}</p>
  }

  if (isGroup) {
    const maisonWorkspaces = state.workspaces.filter((w) => w.type === 'maison')
    return (
      <div className="space-y-4">
        <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('policy.title')}</h1>
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-5 text-sm text-status-warning space-y-3">
          <div className="flex gap-2">
            <AlertTriangle className="w-5 h-5 flex-shrink-0" />
            <span>{t('policy.groupRestricted')}</span>
          </div>
          {maisonWorkspaces.length > 0 && (
            <div className="flex flex-wrap gap-2">
              {maisonWorkspaces.map((ws) => (
                <button
                  key={ws.id}
                  onClick={() => void setWorkspace(ws.id)}
                  className="px-3 py-1.5 rounded-lg bg-white border border-amber-200 text-xs font-medium text-status-warning hover:bg-amber-100"
                >
                  {t('policy.switchToMaison', { name: ws.name })}
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-lg bg-primary-50 dark:bg-primary-900/30 flex items-center justify-center">
            <FlaskConical className="w-5 h-5 text-primary-600" />
          </div>
          <div>
            <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('policy.title')}</h1>
            <p className="text-sm text-surface-muted">{workspace.name} · {tenantId}</p>
          </div>
        </div>
        <button
          onClick={() => void reloadReleases()}
          disabled={releasesLoading}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border bg-white dark:bg-slate-900 text-xs font-medium text-surface-ink dark:text-slate-200 hover:bg-surface-page disabled:opacity-50"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${releasesLoading ? 'animate-spin' : ''}`} />
          {t('common.refresh')}
        </button>
      </div>

      {releasesError && (
        <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{releasesError}</div>
      )}
      {actionError && (
        <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{actionError}</div>
      )}
      {actionMessage && (
        <div role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-sm text-status-success flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4" /> {actionMessage}
        </div>
      )}

      <div className="rounded-xl border border-blue-200 bg-blue-50/70 px-4 py-3 text-xs text-status-info flex items-start gap-2">
        <Info className="w-4 h-4 flex-shrink-0 mt-0.5" />
        <span>{t('policy.independenceHint')}</span>
      </div>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5">
        <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('policy.activeRelease')}</h2>
          {activeRelease && (
            <span className="text-xs text-surface-muted flex items-center gap-2">
              <PolicyStatusBadge status={activeRelease.status} t={t} />
              <span className="font-mono">{activeRelease.releaseNo}</span>
              <span className="inline-flex items-center gap-1"><Clock className="w-3 h-3" />{formatDateTime(activeRelease.expiresAt)}</span>
            </span>
          )}
        </div>
        {activeRelease ? (
          <div className="grid grid-cols-1 md:grid-cols-3 gap-3 text-xs">
            <div>
              <div className="text-surface-muted">{t('policy.contentHash')}</div>
              <div className="font-mono break-all mt-0.5 text-surface-ink dark:text-slate-200">{activeRelease.contentHash}</div>
            </div>
            <div>
              <div className="text-surface-muted">{t('policy.createdBy')}</div>
              <div className="mt-0.5 text-surface-ink dark:text-slate-200">{activeRelease.createdBy || '-'}</div>
            </div>
            <div>
              <div className="text-surface-muted">{t('policy.approvedBy')}</div>
              <div className="mt-0.5 text-surface-ink dark:text-slate-200">{activeRelease.approvedBy || '-'}</div>
            </div>
          </div>
        ) : (
          <p className="text-sm text-surface-muted">{t('policy.noActiveRelease')}</p>
        )}
      </section>

      <section className="space-y-3">
        <div>
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('policy.simulation')}</h2>
          <p className="text-xs text-surface-muted mt-0.5">{t('policy.simulationHint')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <label htmlFor="preview-release" className="text-surface-muted">{t('policy.previewRelease')}</label>
          <select
            id="preview-release"
            value={previewReleaseNo}
            onChange={(e) => { setPreviewReleaseNo(e.target.value); setCompareMeta(null) }}
            className="rounded-lg border border-surface-border bg-white dark:bg-slate-900 px-2 py-1.5 text-xs text-surface-ink dark:text-slate-200"
          >
            <option value="">{t('policy.activeRelease')}</option>
            {releases.map((r) => (
              <option key={r.releaseNo} value={r.releaseNo}>
                {r.releaseNo} · {t(`policy.statuses.${r.status}`) === `policy.statuses.${r.status}` ? r.status : t(`policy.statuses.${r.status}`)}
              </option>
            ))}
          </select>
          {previewReleaseNo && <span className="text-surface-muted">{t('policy.compareHint')}</span>}
        </div>
        <PolicyInputForm
          onSimulate={(input) => void handleSimulate(input)}
          onReset={handleReset}
          onChange={() => { if (result && !dirty) setDirty(true) }}
          loading={loading}
        />
        {simError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{simError}</div>
        )}
      </section>

      {result && (
        <section className="space-y-4">
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('policy.result')}</h2>
          <ResultCard result={result} dirty={dirty} />
          {compareMeta && (
            <p className="text-xs text-surface-muted">
              {t('policy.sideEffects')}: {compareMeta.sideEffects === 'NONE' ? t('policy.noSideEffects') : compareMeta.sideEffects}
              {' · '}
              {t('policy.differences')}: {compareMeta.differences.filter((d: any) => d.changed).length}
            </p>
          )}
          {channelResults.length > 0 && (
            <div className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 overflow-x-auto">
              <div className="px-4 py-3 border-b border-surface-border dark:border-slate-700 text-sm font-medium text-surface-ink dark:text-slate-100">
                {t('policy.channelComparison')}
              </div>
              <table className="w-full text-xs">
                <thead className="bg-surface-page dark:bg-slate-800">
                  <tr>
                    <th className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.channel')}</th>
                    <th className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.eligibility')}</th>
                    <th className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.discount')}</th>
                    <th className="px-4 py-2 text-right font-medium text-surface-muted">{t('policy.finalPrice')}</th>
                    <th className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.reason')}</th>
                  </tr>
                </thead>
                <tbody>
                  {channelResults.map(({ channel, result: channelResult }) => (
                    <tr key={channel} className="border-t border-surface-border/60 dark:border-slate-800">
                      <td className="px-4 py-2 font-medium text-surface-ink dark:text-slate-200">{t(`policy.channels.${channel}`)}</td>
                      <td className={`px-4 py-2 ${channelResult.eligible ? 'text-status-success' : 'text-status-warning'}`}>
                        {channelResult.eligible ? t('policy.eligible') : t('policy.ineligible')}
                      </td>
                      <td className="px-4 py-2 tabular-nums">{formatPercent(channelResult.discountRate)}</td>
                      <td className="px-4 py-2 text-right tabular-nums">{formatMoney(channelResult.finalPrice, channelResult.currency || 'CNY')}</td>
                      <td className="px-4 py-2 text-surface-muted">{channelResult.reason || '-'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {baseline && result && (
        <section>
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100 mb-3">{t('policy.comparisonTitle')}</h2>
          <PolicyComparison baseline={baseline} current={result} />
        </section>
      )}

      <section className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('policy.releaseLifecycle')}</h2>
            <p className="text-xs text-surface-muted mt-0.5">{t('policy.releaseLifecycleHint')}</p>
          </div>
        </div>

        <div className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-medium text-surface-ink dark:text-slate-100">{t('policy.editorTitle')}</h3>
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={resetToActive}
                className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg border border-surface-border text-xs font-medium text-surface-muted hover:bg-surface-page"
              >
                <RotateCcw className="w-3.5 h-3.5" /> {t('policy.resetToActive')}
              </button>
              <button
                type="button"
                onClick={() => setAdvancedOpen((v) => !v)}
                className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg border border-surface-border text-xs font-medium text-surface-muted hover:bg-surface-page"
              >
                {advancedOpen ? <ChevronUp className="w-3.5 h-3.5" /> : <ChevronDown className="w-3.5 h-3.5" />}
                {t('policy.advancedJson')}
              </button>
            </div>
          </div>

          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <div className="rounded-lg border border-surface-border dark:border-slate-700 p-4 space-y-3">
              <h4 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">{t('policy.paymentSectionTitle')}</h4>
              <div>
                <span className="block text-xs text-surface-muted mb-1.5">{t('policy.allowedMethods')}</span>
                <div className="flex flex-wrap gap-2">
                  {PAYMENT_METHODS.map((method) => {
                    const checked = form.allowedMethods.includes(method)
                    return (
                      <label key={method} className={`inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border text-xs cursor-pointer ${
                        checked ? 'border-primary-300 bg-primary-50 text-primary-700' : 'border-surface-border text-surface-muted'
                      }`}>
                        <input
                          type="checkbox"
                          className="accent-primary-600"
                          checked={checked}
                          onChange={() => updateForm({ allowedMethods: toggleArrayValue(form.allowedMethods, method) })}
                        />
                        {t(`policy.methods.${method}`) === `policy.methods.${method}` ? method : t(`policy.methods.${method}`)}
                      </label>
                    )
                  })}
                </div>
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label htmlFor="policy-max-amount" className="block text-xs text-surface-muted mb-1">{t('policy.maxAmount')}</label>
                  <input
                    id="policy-max-amount"
                    type="number"
                    min={0}
                    value={form.maxAmount}
                    onChange={(e) => updateForm({ maxAmount: e.target.value })}
                    className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="policy-currency" className="block text-xs text-surface-muted mb-1">{t('policy.currency')}</label>
                  <select
                    id="policy-currency"
                    value={form.currency}
                    onChange={(e) => updateForm({ currency: e.target.value })}
                    className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm"
                  >
                    {CURRENCIES.map((currency) => <option key={currency} value={currency}>{currency}</option>)}
                  </select>
                </div>
              </div>
              <div>
                <span className="block text-xs text-surface-muted mb-1.5">{t('policy.paymentChannels')}</span>
                <div className="flex flex-wrap gap-2">
                  {(['web', 'crc', 'retail'] as const).map((ch) => (
                    <label key={ch} className="inline-flex items-center gap-1.5 text-xs text-surface-ink dark:text-slate-200">
                      <input
                        type="checkbox"
                        className="accent-primary-600"
                        checked={form.paymentChannels[ch]}
                        onChange={(e) => updateForm({ paymentChannels: { ...form.paymentChannels, [ch]: e.target.checked } })}
                      />
                      {t(`policy.channels.${ch}`)}
                    </label>
                  ))}
                </div>
              </div>
            </div>

            <div className="rounded-lg border border-surface-border dark:border-slate-700 p-4 space-y-3">
              <h4 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">{t('policy.discountSectionTitle')}</h4>
              <div className="grid grid-cols-3 gap-3">
                <div>
                  <label htmlFor="policy-gold-rate" className="block text-xs text-surface-muted mb-1">{t('policy.goldRate')}</label>
                  <input
                    id="policy-gold-rate"
                    type="number"
                    min={0}
                    max={100}
                    value={form.goldRate}
                    onChange={(e) => updateForm({ goldRate: e.target.value })}
                    className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="policy-platinum-rate" className="block text-xs text-surface-muted mb-1">{t('policy.platinumRate')}</label>
                  <input
                    id="policy-platinum-rate"
                    type="number"
                    min={0}
                    max={100}
                    value={form.platinumRate}
                    onChange={(e) => updateForm({ platinumRate: e.target.value })}
                    className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="policy-max-rate" className="block text-xs text-surface-muted mb-1">{t('policy.maxRate')}</label>
                  <input
                    id="policy-max-rate"
                    type="number"
                    min={0}
                    max={100}
                    value={form.maxRate}
                    onChange={(e) => updateForm({ maxRate: e.target.value })}
                    className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm"
                  />
                </div>
              </div>
              <div>
                <span className="block text-xs text-surface-muted mb-1.5">{t('policy.discountChannels')}</span>
                <div className="flex flex-wrap gap-2">
                  {(['web', 'crc', 'retail'] as const).map((ch) => {
                    const checked = form.discountChannels.includes(ch)
                    return (
                      <label key={ch} className={`inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg border text-xs cursor-pointer ${
                        checked ? 'border-primary-300 bg-primary-50 text-primary-700' : 'border-surface-border text-surface-muted'
                      }`}>
                        <input
                          type="checkbox"
                          className="accent-primary-600"
                          checked={checked}
                          onChange={() => updateForm({ discountChannels: toggleArrayValue(form.discountChannels, ch) })}
                        />
                        {t(`policy.channels.${ch}`)}
                      </label>
                    )
                  })}
                </div>
              </div>
              <label className="inline-flex items-center gap-2 text-xs text-surface-ink dark:text-slate-200">
                <input
                  type="checkbox"
                  className="accent-primary-600"
                  checked={form.retailAllowed}
                  onChange={(e) => updateForm({ retailAllowed: e.target.checked })}
                />
                {t('policy.retailAllowed')}
              </label>
            </div>
          </div>

          {advancedOpen && (
            <div className="space-y-2">
              <label htmlFor="policy-content" className="block text-xs font-medium text-surface-muted">
                {t('policy.advancedJson')}
              </label>
              <textarea
                id="policy-content"
                rows={10}
                value={draftContent}
                onChange={(e) => setDraftContent(e.target.value)}
                className="w-full rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-3 font-mono text-xs text-surface-ink dark:text-slate-100 focus:outline-none focus:ring-2 focus:ring-primary-500"
                spellCheck={false}
              />
              <button
                type="button"
                onClick={applyAdvancedJson}
                className="px-2.5 py-1 rounded-lg border border-surface-border text-xs font-medium text-surface-muted hover:bg-surface-page"
              >
                {t('policy.applyJson')}
              </button>
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
            <div className="text-xs text-surface-muted">
              {activeFormChanged ? t('policy.draftDiffers') : t('policy.draftMatchesActive')}
            </div>
            <button
              disabled={busy !== null || !draftContent.trim()}
              onClick={() => {
                try {
                  JSON.parse(draftContent)
                } catch {
                  setActionError(t('policy.invalidJson'))
                  return
                }
                void runReleaseAction('create', () =>
                  policyReleaseApi.createDraft({ tenantId, maisonId, contentJson: draftContent }),
                  'policy.createdDraft')
              }}
              className="px-4 py-2 rounded-lg bg-primary-600 text-white text-sm font-medium hover:bg-primary-700 disabled:opacity-50"
            >
              {busy === 'create' ? t('common.processing') : t('policy.createDraft')}
            </button>
          </div>
          {verifyResult && (
            <div className="rounded-lg bg-surface-page dark:bg-slate-800 p-3 text-xs space-y-1">
              <div className="flex flex-wrap items-center gap-2">
                <ShieldCheck className="w-3.5 h-3.5 text-status-success" />
                <span>{t('policy.verifyResult')}: {verifyResult.valid ? t('common.yes') : t('common.no')}</span>
                <span>· {t('policy.signature')}: {verifyResult.signatureValid ? t('common.yes') : t('common.no')}</span>
                <span>· {t('policy.hash')}: {verifyResult.hashValid ? t('common.yes') : t('common.no')}</span>
                <span>· {t('policy.expired')}: {verifyResult.expired ? t('common.yes') : t('common.no')}</span>
              </div>
              {verifyResult.reason && <div className="text-status-error">{verifyResult.reason}</div>}
            </div>
          )}
        </div>

        {releases.length === 0 && !releasesLoading && (
          <div className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 p-5 text-sm text-surface-muted">
            {t('policy.noReleases')}
          </div>
        )}

        {releases.length > 0 && (
          <div className="bg-white dark:bg-slate-900 border border-surface-border dark:border-slate-700 rounded-xl overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-surface-page dark:bg-slate-800 border-b border-surface-border dark:border-slate-700">
                <tr>
                  <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.releaseNo')}</th>
                  <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.status')}</th>
                  <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.createdBy')}</th>
                  <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.approvedBy')}</th>
                  <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.actions')}</th>
                </tr>
              </thead>
              <tbody>
                {releases.map((release) => (
                  <tr key={release.releaseNo} className="border-b border-surface-border/60 dark:border-slate-800 align-top">
                    <td className="px-4 py-3">
                      <div className="font-mono text-xs text-surface-ink dark:text-slate-200">{release.releaseNo}</div>
                      <div className="text-[10px] text-surface-muted mt-0.5">{formatDateTime(release.createdAt)}</div>
                    </td>
                    <td className="px-4 py-3"><PolicyStatusBadge status={release.status} t={t} /></td>
                    <td className="px-4 py-3 text-xs text-surface-ink dark:text-slate-200">{release.createdBy || '-'}</td>
                    <td className="px-4 py-3 text-xs text-surface-ink dark:text-slate-200">{release.approvedBy || '-'}</td>
                    <td className="px-4 py-3">
                      <div className="flex flex-wrap gap-1.5">
                        {release.status === 'DRAFT' && (
                          <ActionButton
                            label={t('policy.validate')}
                            disabled={busy !== null}
                            onClick={() => void runReleaseAction('validate', () => policyReleaseApi.validate(release.releaseNo), 'policy.validated')}
                          />
                        )}
                        {(release.status === 'DRAFT' || release.status === 'VALIDATED') && (
                          <ActionButton
                            label={t('policy.approve')}
                            disabled={busy !== null}
                            onClick={() => void runReleaseAction('approve', () => policyReleaseApi.approve(release.releaseNo, 'approved via console'), 'policy.approved')}
                          />
                        )}
                        {release.status === 'APPROVED' && (
                          <ActionButton
                            label={t('policy.prepare')}
                            disabled={busy !== null}
                            onClick={() => void runReleaseAction('prepare', () => policyReleaseApi.prepare(release.releaseNo), 'policy.prepared')}
                          />
                        )}
                        {release.status === 'PREPARED' && (
                          <ActionButton
                            label={t('policy.activate')}
                            primary
                            disabled={busy !== null}
                            onClick={() => requestConfirm(
                              t('policy.activate'),
                              t('policy.confirmActivate'),
                              false,
                              async () => { await runReleaseAction('activate', () => policyReleaseApi.activate(release.releaseNo), 'policy.activated') }
                            )}
                          />
                        )}
                        {release.status === 'ACTIVE' && (
                          <ActionButton
                            label={t('policy.revoke')}
                            danger
                            disabled={busy !== null}
                            onClick={() => requestConfirm(
                              t('policy.revoke'),
                              t('policy.confirmRevoke'),
                              true,
                              async () => { await runReleaseAction('revoke', () => policyReleaseApi.revoke(release.releaseNo), 'policy.revoked') }
                            )}
                          />
                        )}
                        {(release.status === 'ACTIVE' || release.status === 'EXPIRED' || release.status === 'REVOKED') && (
                          <ActionButton
                            label={t('policy.rollback')}
                            disabled={busy !== null}
                            onClick={() => requestConfirm(
                              t('policy.rollback'),
                              t('policy.confirmRollback'),
                              false,
                              async () => {
                                const created = await runReleaseAction('rollback', async () => {
                                  const response = await policyReleaseApi.rollback({ tenantId, maisonId, targetReleaseNo: release.releaseNo })
                                  setPreviewReleaseNo(response.releaseNo)
                                  return response
                                }, 'policy.rollbackDraft')
                                if (created) setPreviewReleaseNo(created.releaseNo)
                              }
                            )}
                          />
                        )}
                        {release.status !== 'DRAFT' && (
                          <ActionButton
                            label={t('policy.verify')}
                            disabled={busy !== null}
                            onClick={() => void runReleaseAction('verify', async () => {
                              const response = await policyReleaseApi.verify(release.releaseNo, { tenantId, maisonId })
                              setVerifyResult(response)
                              return response
                            }, 'policy.verifyDone')}
                          />
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <ConfirmDialog
        open={!!confirmState}
        title={confirmState?.title || ''}
        message={confirmState?.message || ''}
        danger={confirmState?.danger}
        busy={busy !== null}
        onCancel={() => setConfirmState(null)}
        onConfirm={() => {
          const current = confirmState
          if (!current) return
          setConfirmState(null)
          void current.run()
        }}
      />
    </div>
  )
}

function ActionButton({
  label,
  onClick,
  disabled,
  primary,
  danger,
}: {
  label: string
  onClick: () => void
  disabled?: boolean
  primary?: boolean
  danger?: boolean
}) {
  return (
    <button
      type="button"
      disabled={disabled}
      onClick={onClick}
      className={`px-2.5 py-1 rounded-lg text-[11px] font-medium border transition-colors disabled:opacity-50 ${
        primary
          ? 'bg-primary-600 border-primary-600 text-white hover:bg-primary-700'
          : danger
            ? 'border-rose-200 text-status-error hover:bg-rose-50'
            : 'border-surface-border text-surface-ink dark:text-slate-200 hover:bg-surface-page dark:hover:bg-slate-800'
      }`}
    >
      {label}
    </button>
  )
}
