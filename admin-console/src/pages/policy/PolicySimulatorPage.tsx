import NativeSelect from '@/components/ui/NativeSelect'
import Input from '@/components/ui/Input'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import {
  ShieldCheck,
  AlertTriangle,
  ChevronDown,
  ChevronUp,
  RotateCcw,
  Info,
  CheckCircle2,
  Clock,
  Search,
} from 'lucide-react'
import PolicyInputForm, { type PolicyInput } from '@/components/business/policy/PolicyInputForm'
import ResultCard, { type PolicyResult } from '@/components/business/policy/ResultCard'
import PolicyComparison from '@/components/business/policy/PolicyComparison'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import Dialog from '@/components/ui/Dialog'
import Drawer from '@/components/ui/Drawer'
import ApprovalChainViewer, { type ApprovalStep } from '@/components/ApprovalChainViewer'
import Button from '@/components/ui/Button'
import ActionButton from '@/components/ActionButton'
import StatusBadge from '@/components/ui/StatusBadge'
import Badge from '@/components/ui/Badge'
import PageHeader from '@/components/PageHeader'
import EmptyState from '@/components/EmptyState'
import { useConsole } from '@/contexts/ConsoleContext'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
import { configApi, isStaleError, policyDecisionApi, policyReleaseApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney, formatPercent } from '@/utils/format'
import { useRoles } from '@/hooks/useRoles'
import { hasPermission } from '@/services/permissions'
import { getToken, parseToken } from '@/services/auth'

type PolicyChannel = 'web' | 'crc' | 'retail' | 'mini_program' | 'popup' | 'family'

interface PolicyFormState {
  allowedMethods: string[]
  maxAmount: string
  currency: string
  paymentChannels: Record<PolicyChannel, boolean>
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
  paymentChannels: { web: true, crc: true, retail: false, mini_program: false, popup: false, family: false },
  goldRate: '10',
  platinumRate: '15',
  discountChannels: ['web', 'crc'],
  maxRate: '20',
  retailAllowed: false,
}

const ALL_PAYMENT_METHODS = ['ALIPAY', 'WECHAT_PAY', 'UNIONPAY', 'COD']
const FALLBACK_CURRENCIES = ['CNY', 'USD', 'EUR', 'HKD']
const CHANNELS = ['web', 'crc', 'retail']
// R2.1 extended channels; only exposed when platform module channelsExtended is enabled.
const EXTENDED_CHANNELS = ['mini_program', 'popup', 'family']

interface PolicyConstraints {
  allowedMethods: string[]
  currencies: string[]
  maxRatePercent: number
  maxAmount: number
  loaded: boolean
}

const DEFAULT_CONSTRAINTS: PolicyConstraints = {
  allowedMethods: ['ALIPAY', 'WECHAT_PAY', 'UNIONPAY'],
  currencies: FALLBACK_CURRENCIES,
  maxRatePercent: 20,
  maxAmount: 100000,
  loaded: false,
}

const STATUS_TONE: Record<string, 'success' | 'warning' | 'danger' | 'info' | 'default'> = {
  ACTIVE: 'success',
  DRAFT: 'default',
  VALIDATED: 'info',
  APPROVED: 'info',
  PREPARED: 'warning',
  EXPIRED: 'default',
  REVOKED: 'danger',
  REJECTED: 'danger',
  DISCARDED: 'default',
}

function validatePolicyJson(json: string): string | null {
  try {
    const parsed = JSON.parse(json)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return 'Policy content must be a JSON object'
    return null
  } catch (error: any) {
    return error?.message || 'Invalid JSON'
  }
}

function percentToNumber(value: string): number | null {
  if (value.trim() === '') return null
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed / 100 : null
}

function toPercentString(value: any): string {
  const numeric = Number(value)
  if (!Number.isFinite(numeric)) return ''
  return String(Number((numeric * 100).toFixed(6)))
}

function formToJson(form: PolicyFormState, baseJson = '', includeExtendedChannels = false): string {
  let parsed: any = {}
  if (baseJson.trim()) {
    try {
      const value = JSON.parse(baseJson)
      if (value && typeof value === 'object' && !Array.isArray(value)) parsed = value
    } catch {
      parsed = {}
    }
  }
  const payment = parsed.payment && typeof parsed.payment === 'object' ? parsed.payment : {}
  const discount = parsed.discount && typeof parsed.discount === 'object' ? parsed.discount : {}
  // With the gate closed, never introduce extended channel keys into the policy JSON;
  // keys already present in the base content are preserved untouched.
  const channelFlags: Record<string, boolean> = includeExtendedChannels
    ? { ...form.paymentChannels }
    : { web: form.paymentChannels.web, crc: form.paymentChannels.crc, retail: form.paymentChannels.retail }
  const next = {
    ...parsed,
    payment: {
      ...payment,
      allowedMethods: [...form.allowedMethods],
      maxAmount: Number(form.maxAmount),
      currency: form.currency || payment.currency || 'CNY',
      channels: { ...(payment.channels || {}), ...channelFlags },
    },
    discount: {
      ...discount,
      tiers: {
        ...(discount.tiers || {}),
        gold: percentToNumber(form.goldRate),
        platinum: percentToNumber(form.platinumRate),
      },
      channels: [...form.discountChannels],
      maxRate: percentToNumber(form.maxRate),
      retailAllowed: form.retailAllowed,
    },
  }
  return JSON.stringify(next, null, 2)
}

function jsonToForm(json: string): PolicyFormState | null {
  try {
    const parsed = JSON.parse(json)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
    const payment = parsed.payment && typeof parsed.payment === 'object' ? parsed.payment : {}
    const discount = parsed.discount && typeof parsed.discount === 'object' ? parsed.discount : {}
    return {
      allowedMethods: Array.isArray(payment.allowedMethods) ? payment.allowedMethods : [],
      maxAmount: payment.maxAmount !== undefined && payment.maxAmount !== null ? String(payment.maxAmount) : '',
      currency: payment.currency || DEFAULT_FORM.currency,
      paymentChannels: {
        web: payment.channels?.web ?? DEFAULT_FORM.paymentChannels.web,
        crc: payment.channels?.crc ?? DEFAULT_FORM.paymentChannels.crc,
        retail: payment.channels?.retail ?? DEFAULT_FORM.paymentChannels.retail,
        mini_program: payment.channels?.mini_program ?? DEFAULT_FORM.paymentChannels.mini_program,
        popup: payment.channels?.popup ?? DEFAULT_FORM.paymentChannels.popup,
        family: payment.channels?.family ?? DEFAULT_FORM.paymentChannels.family,
      },
      goldRate: toPercentString(discount.tiers?.gold),
      platinumRate: toPercentString(discount.tiers?.platinum),
      discountChannels: Array.isArray(discount.channels) ? discount.channels : [],
      maxRate: toPercentString(discount.maxRate),
      retailAllowed: discount.retailAllowed ?? DEFAULT_FORM.retailAllowed,
    }
  } catch {
    return null
  }
}

function validateForm(form: PolicyFormState, constraints: PolicyConstraints): Record<string, string> {
  const errors: Record<string, string> = {}
  const maxAmount = Number(form.maxAmount)
  if (form.maxAmount.trim() === '' || !Number.isFinite(maxAmount) || maxAmount < 0) {
    errors.maxAmount = 'validation.maxAmount'
  }
  const maxRate = percentToNumber(form.maxRate)
  const gold = percentToNumber(form.goldRate)
  const platinum = percentToNumber(form.platinumRate)
  if (maxRate === null || maxRate < 0) errors.maxRate = 'validation.rate'
  else if (maxRate * 100 > constraints.maxRatePercent + 1e-9) errors.maxRate = 'validation.maxRateLimit'
  if (gold === null || gold < 0) errors.goldRate = 'validation.rate'
  else if (gold * 100 > constraints.maxRatePercent + 1e-9) errors.goldRate = 'validation.maxRateLimit'
  if (platinum === null || platinum < 0) errors.platinumRate = 'validation.rate'
  else if (platinum * 100 > constraints.maxRatePercent + 1e-9) errors.platinumRate = 'validation.maxRateLimit'
  if (form.allowedMethods.length === 0) errors.allowedMethods = 'validation.allowedMethodsRequired'
  else if (form.allowedMethods.some((m) => !constraints.allowedMethods.includes(m))) errors.allowedMethods = 'validation.allowedMethodsConstraint'
  if (!constraints.currencies.includes(form.currency)) errors.currency = 'validation.currencyConstraint'
  return errors
}

const EDITOR_PREVIEW = '__EDITOR__'

type JsonDiffItem = { path: string; before: string; after: string }

function normalizeContent(text?: string): string {
  if (!text) return ''
  try {
    return JSON.stringify(JSON.parse(text))
  } catch {
    return text.trim()
  }
}

function parseContent(text?: string): any {
  if (!text) return null
  try {
    return JSON.parse(text)
  } catch {
    return null
  }
}

function displayDiffValue(value: any): string {
  if (value === undefined) return '—'
  if (value === null) return 'null'
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

function collectJsonDiff(before: any, after: any, prefix = '', out: JsonDiffItem[] = []): JsonDiffItem[] {
  if (out.length >= 120) return out
  if (JSON.stringify(before) === JSON.stringify(after)) return out
  const bothObjects = before && after && typeof before === 'object' && typeof after === 'object' && !Array.isArray(before) && !Array.isArray(after)
  if (bothObjects) {
    const keys = Array.from(new Set([...Object.keys(before), ...Object.keys(after)])).sort()
    for (const key of keys) {
      collectJsonDiff(before[key], after[key], prefix ? `${prefix}.${key}` : key, out)
    }
    return out
  }
  out.push({
    path: prefix || '(root)',
    before: displayDiffValue(before),
    after: displayDiffValue(after),
  })
  return out
}

interface ConfirmState {
  title: string
  message: string
  danger?: boolean
  requiresExpiry?: boolean
  expiresAt?: string
  run: (expiresAt?: string) => Promise<boolean | void>
}

export default function PolicySimulatorPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const deepReleaseId = (searchParams.get('releaseId') || '').trim()
  const { t } = useTranslation()
  const { state, setWorkspace } = useConsole()
  const roles = useRoles()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const tenantId = workspace?.tenantId || ''
  const maisonId = workspace?.maisonId || workspace?.tenantId || ''
  const generation = state.generation
  const can = useCallback((permission: string) => hasPermission(roles, permission), [roles])
  const currentUser = parseToken(getToken())?.sub || localStorage.getItem('user_id') || ''

  const { data: moduleAvailability } = useModuleAvailability()
  const channelsExtended = moduleAvailability?.channelsExtended === true
  const channels = useMemo(
    () => (channelsExtended ? [...CHANNELS, ...EXTENDED_CHANNELS] : CHANNELS),
    [channelsExtended],
  )

  const [activeTab, setActiveTab] = useState<'simulate' | 'edit' | 'releases'>('simulate')
  const [result, setResult] = useState<PolicyResult | null>(null)
  const [baseline, setBaseline] = useState<PolicyResult | null>(null)
  const [channelResults, setChannelResults] = useState<Array<{ channel: string; result: PolicyResult }>>([])
  const [channelErrors, setChannelErrors] = useState<string[]>([])
  const [loading, setLoading] = useState(false)
  const [dirty, setDirty] = useState(false)
  const [simError, setSimError] = useState<string | null>(null)
  const [previewReleaseNo, setPreviewReleaseNo] = useState('')
  const [compareMeta, setCompareMeta] = useState<{ sideEffects: string; differences: any[] } | null>(null)

  const [releases, setReleases] = useState<any[]>([])
  const [activeRelease, setActiveRelease] = useState<any | null>(null)
  const [releasesLoading, setReleasesLoading] = useState(false)
  const [releasesError, setReleasesError] = useState<string | null>(null)
  const [releaseSearch, setReleaseSearch] = useState('')
  const [releaseStatusFilter, setReleaseStatusFilter] = useState('')
  const [constraints, setConstraints] = useState<PolicyConstraints>(DEFAULT_CONSTRAINTS)
  const [form, setForm] = useState<PolicyFormState>(DEFAULT_FORM)
  const [draftContent, setDraftContent] = useState(() => formToJson(DEFAULT_FORM))
  const [editorBaselineContent, setEditorBaselineContent] = useState('')
  const [editorSourceReleaseNo, setEditorSourceReleaseNo] = useState('')
  const [releaseChannel, setReleaseChannel] = useState('')
  const [releaseStoreCode, setReleaseStoreCode] = useState('')
  const [advancedOpen, setAdvancedOpen] = useState(false)
  const [formErrors, setFormErrors] = useState<Record<string, string>>({})
  const [jsonError, setJsonError] = useState<string | null>(null)
  const activeLoadedKeyRef = useRef<string | null>(null)
  const [busy, setBusy] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [actionMessage, setActionMessage] = useState<string | null>(null)
  const [verifyResult, setVerifyResult] = useState<any | null>(null)
  const [confirmState, setConfirmState] = useState<ConfirmState | null>(null)
  const [approvalTarget, setApprovalTarget] = useState<any | null>(null)
  const [approvalComment, setApprovalComment] = useState('')
  const [approvalError, setApprovalError] = useState<string | null>(null)
  const [approvalBusy, setApprovalBusy] = useState(false)
  const [detailRelease, setDetailRelease] = useState<any | null>(null)
  const [historyTarget, setHistoryTarget] = useState<any | null>(null)
  const [historyRows, setHistoryRows] = useState<any[]>([])
  const [historyLoading, setHistoryLoading] = useState(false)
  const [historyError, setHistoryError] = useState<string | null>(null)

  useEffect(() => {
    let active = true
    configApi.definitions()
      .then((defs: any[]) => {
        if (!active || !Array.isArray(defs)) return
        const findDef = (key: string) => defs.find((d: any) => (d.key || d.definition?.key) === key) || {}
        const allowedDef = findDef('payment.allowed_methods')
        const maxRateDef = findDef('discount.max_rate')
        const currencyDef = findDef('payment.currency')
        const maxAmountDef = findDef('payment.max_amount')
        const parseCsv = (value: any) => typeof value === 'string' ? value.split(',').map((s) => s.trim()).filter(Boolean) : []
        const allowedMethods = parseCsv(allowedDef.allowedValues)
        const currencies = parseCsv(currencyDef.allowedValues)
        const maxRate = Number(maxRateDef.max)
        const maxAmount = Number(maxAmountDef.max)
        setConstraints({
          allowedMethods: allowedMethods.length ? allowedMethods : DEFAULT_CONSTRAINTS.allowedMethods,
          currencies: currencies.length ? currencies : FALLBACK_CURRENCIES,
          maxRatePercent: Number.isFinite(maxRate) ? maxRate * 100 : DEFAULT_CONSTRAINTS.maxRatePercent,
          maxAmount: Number.isFinite(maxAmount) ? maxAmount : DEFAULT_CONSTRAINTS.maxAmount,
          loaded: true,
        })
      })
      .catch(() => { if (active) setConstraints((prev) => ({ ...prev, loaded: true })) })
    return () => { active = false }
  }, [])

  const hydrateActive = useCallback((active: any) => {
    if (!active?.contentJson) return
    const key = `${active.releaseNo}:${active.contentHash || ''}`
    if (activeLoadedKeyRef.current === key) return
    const parsed = jsonToForm(active.contentJson)
    if (parsed) setForm(parsed)
    setDraftContent(active.contentJson)
    setEditorBaselineContent(active.contentJson)
    setEditorSourceReleaseNo(active.releaseNo || '')
    setPreviewReleaseNo('')
    setFormErrors({})
    setJsonError(null)
    setDirty(false)
    activeLoadedKeyRef.current = key
  }, [])

  const reloadReleases = useCallback(async () => {
    if (!tenantId || !maisonId) return
    setReleasesLoading(true)
    setReleasesError(null)
    try {
      const list = await policyReleaseApi.list(tenantId, maisonId)
      const rows = list || []
      setReleases(rows)
      const active = rows.find((r: any) => r.status === 'ACTIVE') || null
      setActiveRelease(active)
      if (active) hydrateActive(active)
    } catch (error: any) {
      if (!isStaleError(error)) setReleasesError(apiErrorMessage(error, t, 'policy.loadFailed'))
    } finally {
      setReleasesLoading(false)
    }
  }, [tenantId, maisonId, t, hydrateActive])

  useEffect(() => {
    setActiveTab('simulate')
    setResult(null)
    setBaseline(null)
    setChannelResults([])
    setChannelErrors([])
    setCompareMeta(null)
    setPreviewReleaseNo('')
    setVerifyResult(null)
    setActionError(null)
    setActionMessage(null)
    setReleasesError(null)
    setReleases([])
    setActiveRelease(null)
    setReleaseSearch('')
    setReleaseStatusFilter('')
    setForm(DEFAULT_FORM)
    setDraftContent(formToJson(DEFAULT_FORM, '', channelsExtended))
    setEditorBaselineContent('')
    setEditorSourceReleaseNo('')
    setDetailRelease(null)
    setFormErrors({})
    setJsonError(null)
    setAdvancedOpen(false)
    setDirty(false)
    activeLoadedKeyRef.current = null
    if (workspace && !isGroup) {
      void reloadReleases()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [workspace?.id, isGroup, generation])

  useEffect(() => {
    if (!deepReleaseId || releases.length === 0) return
    const target = releases.find((r: any) => r.releaseNo === deepReleaseId || (r.id != null && String(r.id) === deepReleaseId))
    if (!target) return
    setActiveTab('releases')
    setDetailRelease(target)
    const next = new URLSearchParams(searchParams)
    next.delete('releaseId')
    setSearchParams(next, { replace: true })
  }, [deepReleaseId, releases, searchParams, setSearchParams])

  const activeFormChanged = useMemo(() => {
    if (!activeRelease?.contentJson) return true
    return normalizeContent(draftContent) !== normalizeContent(activeRelease.contentJson)
  }, [activeRelease, draftContent])

  const editorDirty = useMemo(() => {
    if (!editorBaselineContent) return draftContent.trim().length > 0
    return normalizeContent(draftContent) !== normalizeContent(editorBaselineContent)
  }, [draftContent, editorBaselineContent])

  const requestConfirm = (title: string, message: string, danger: boolean, run: (expiresAt?: string) => Promise<boolean | void>, requiresExpiry = false) => {
    setConfirmState({ title, message, danger, requiresExpiry, expiresAt: '', run })
  }

  const updateForm = (patch: Partial<PolicyFormState>) => {
    const next = { ...form, ...patch }
    setForm(next)
    setDirty(true)
    const nextErrors = validateForm(next, constraints)
    setFormErrors(nextErrors)
    if (Object.keys(nextErrors).length === 0) {
      try {
        const serialized = formToJson(next, draftContent, channelsExtended)
        validatePolicyJson(serialized)
        setDraftContent(serialized)
        setPreviewReleaseNo(EDITOR_PREVIEW)
        setJsonError(null)
      } catch {
        setJsonError(t('policy.invalidJson'))
      }
    }
  }

  const toggleArrayValue = (list: string[], value: string) =>
    list.includes(value) ? list.filter((item) => item !== value) : [...list, value]

  const handleDraftContentChange = (value: string) => {
    setDraftContent(value)
    setDirty(true)
    setPreviewReleaseNo(EDITOR_PREVIEW)
    const error = validatePolicyJson(value)
    setJsonError(error ? t('policy.invalidJsonWithDetail', { detail: error, defaultValue: 'Invalid JSON: {{detail}}' }) : null)
    if (!error) {
      const parsed = jsonToForm(value)
      if (parsed) {
        setForm(parsed)
        setFormErrors(validateForm(parsed, constraints))
      }
    }
  }

  const resetToActiveContent = () => {
    if (activeRelease?.contentJson) {
      const parsed = jsonToForm(activeRelease.contentJson)
      if (parsed) setForm(parsed)
      setDraftContent(activeRelease.contentJson)
      setEditorBaselineContent(activeRelease.contentJson)
      setEditorSourceReleaseNo(activeRelease.releaseNo || '')
      setFormErrors({})
      setJsonError(null)
      setDirty(false)
    } else {
      setForm(DEFAULT_FORM)
      setDraftContent(formToJson(DEFAULT_FORM, '', channelsExtended))
      setEditorBaselineContent('')
      setEditorSourceReleaseNo('')
      setFormErrors({})
      setJsonError(null)
      setDirty(true)
    }
    setPreviewReleaseNo('')
    setActionError(null)
  }

  const handleResetToActive = () => {
    if (editorDirty || activeFormChanged) {
      requestConfirm(
        t('policy.resetConfirmTitle', { defaultValue: 'Reset editor to active release?' }),
        t('policy.resetConfirmMessage', { defaultValue: 'Unsaved policy editor changes will be lost. This does not change any release.' }),
        true,
        async () => {
          resetToActiveContent()
          return true
        },
      )
      return
    }
    resetToActiveContent()
  }

  const handleSimulate = async (input: PolicyInput) => {
    if (isGroup || !tenantId) return
    const inlineEditor = previewReleaseNo === EDITOR_PREVIEW
    if (inlineEditor && (jsonError || Object.keys(formErrors).length > 0)) {
      setSimError(t('policy.invalidDraftCannotSimulate', { defaultValue: 'Fix JSON or form validation errors before simulating the editor draft.' }))
      return
    }
    if (!activeRelease && !previewReleaseNo) {
      setSimError(t('policy.noActiveReleaseHint', { defaultValue: 'No active policy release. Create or select a preview release before simulating.' }))
      return
    }
    setLoading(true)
    setSimError(null)
    setChannelErrors([])
    setResult(null)
    setBaseline(null)
    setChannelResults([])
    setCompareMeta(null)
    try {
      const baseRequest = {
        tenantId,
        maisonId,
        customerTier: input.customerTier,
        region: input.region,
        sku: input.sku,
        price: input.price,
        quantity: input.quantity,
        currency: form.currency || 'CNY',
        ...(releaseStoreCode.trim() ? { storeCode: releaseStoreCode.trim() } : {}),
      }
      const previewPayload: Record<string, any> = inlineEditor
        ? { previewContentJson: draftContent }
        : previewReleaseNo
          ? { previewReleaseNo }
          : {}
      const selectedRequest = inlineEditor
        ? (activeRelease
            ? policyDecisionApi.compare({ ...baseRequest, channel: input.channel, previewContentJson: draftContent })
            : policyDecisionApi.evaluate({ ...baseRequest, channel: input.channel, previewContentJson: draftContent }))
        : previewReleaseNo
          ? policyDecisionApi.compare({ ...baseRequest, channel: input.channel, previewReleaseNo })
          : policyDecisionApi.evaluate({ ...baseRequest, channel: input.channel })
      const otherChannels = channels.filter((ch) => ch !== input.channel)
      const [selectedSettled, ...otherSettled] = await Promise.allSettled([
        selectedRequest,
        ...otherChannels.map((channel) => policyDecisionApi.evaluate({
          ...baseRequest,
          channel,
          ...previewPayload,
        })),
      ])
      if (selectedSettled.status === 'rejected') throw selectedSettled.reason
      const selectedResult: any = selectedSettled.value
      const failedChannels: string[] = []
      const channelOutcomes: Array<{ channel: string; result: PolicyResult }> = []
      otherSettled.forEach((settled, index) => {
        const channel = otherChannels[index]
        if (settled.status === 'fulfilled') channelOutcomes.push({ channel, result: settled.value as PolicyResult })
        else failedChannels.push(channel)
      })
      const comparingAgainstBaseline = (Boolean(previewReleaseNo) && !inlineEditor) || (inlineEditor && Boolean(activeRelease))
      if (comparingAgainstBaseline) {
        setBaseline(selectedResult.baseline as PolicyResult)
        setResult(selectedResult.draft as PolicyResult)
        setCompareMeta({ sideEffects: selectedResult.sideEffects || 'NONE', differences: selectedResult.differences || [] })
        if (selectedResult.draft) channelOutcomes.unshift({ channel: input.channel, result: selectedResult.draft as PolicyResult })
      } else {
        setResult(selectedResult as PolicyResult)
        channelOutcomes.unshift({ channel: input.channel, result: selectedResult as PolicyResult })
        setCompareMeta(null)
      }
      setChannelResults(channelOutcomes)
      setChannelErrors(failedChannels)
      setDirty(false)
    } catch (error: any) {
      if (!isStaleError(error)) setSimError(apiErrorMessage(error, t, 'policy.simulateFailed'))
    } finally {
      setLoading(false)
    }
  }

  const handleReset = () => {
    setResult(null)
    setBaseline(null)
    setChannelResults([])
    setChannelErrors([])
    setCompareMeta(null)
    setDirty(false)
    setSimError(null)
  }

  const applyReleaseResponse = (releaseNo: string, response: any, action: string) => {
    const previous = releases.find((r) => r.releaseNo === releaseNo)
    const merged = { ...(previous || {}), ...(response || {}), releaseNo: response?.releaseNo || releaseNo, status: response?.status || previous?.status || 'DRAFT' }
    setReleases((prev) => {
      if (action === 'rollback' && merged.releaseNo && !prev.some((r) => r.releaseNo === merged.releaseNo)) {
        return [merged, ...prev]
      }
      return prev.map((r) => (r.releaseNo === releaseNo ? merged : r))
    })
    if (detailRelease?.releaseNo === releaseNo) {
      setDetailRelease(merged)
    }
    if (action === 'activate') {
      setActiveRelease(merged)
      setReleases((prev) => prev.map((r) => (r.status === 'ACTIVE' && r.releaseNo !== merged.releaseNo ? { ...r, status: 'SUPERSEDED' } : r)))
      hydrateActive(merged)
    } else if (action === 'revoke' && activeRelease?.releaseNo === releaseNo) {
      setActiveRelease(null)
    }
  }

  const runReleaseAction = async (
    action: string,
    releaseNo: string,
    fn: () => Promise<any>,
    successKey: string,
    release?: any,
  ) => {
    const key = `${action}:${releaseNo}`
    setBusy(key)
    setActionError(null)
    setActionMessage(null)
    try {
      const response = await fn()
      const effectiveReleaseNo = response?.releaseNo || releaseNo
      setActionMessage(t(successKey, { releaseNo: effectiveReleaseNo || release?.releaseNo || '' }))
      applyReleaseResponse(releaseNo, response, action)
      return response
    } catch (error: any) {
      if (!isStaleError(error)) setActionError(apiErrorMessage(error, t, 'policy.actionFailed'))
      return null
    } finally {
      setBusy(null)
    }
  }

  const openHistory = async (release: any) => {
    setHistoryTarget(release)
    setHistoryRows([])
    setHistoryError(null)
    setHistoryLoading(true)
    try {
      const rows = await policyReleaseApi.audit(release.releaseNo)
      setHistoryRows(Array.isArray(rows) ? rows : [])
    } catch (err: any) {
      setHistoryError(apiErrorMessage(err, t, 'policy.historyLoadFailed'))
    } finally {
      setHistoryLoading(false)
    }
  }

  const historySteps = (): ApprovalStep[] => historyRows.map((row, index) => {
    const action = String(row.action || '').toUpperCase()
    const roleKey = `policy.auditRole.${action.toLowerCase()}`
    const role = t(roleKey, { defaultValue: action || '—' })
    const rejected = ['REVOKE', 'REJECT', 'DISCARD'].includes(action)
    return {
      id: String(row.id ?? `${action}-${index}`),
      role,
      actor: row.actor || undefined,
      status: rejected ? 'rejected' : 'approved',
      timestamp: row.createdAt ? formatDateTime(row.createdAt) : undefined,
      rejectionReason: rejected ? (row.comment || undefined) : undefined,
      note: !rejected ? (row.comment || undefined) : undefined,
    }
  })

  const openApproval = (release: any) => {
    setApprovalTarget(release)
    setApprovalComment('')
    setApprovalError(null)
    if (release.createdBy && currentUser && release.createdBy === currentUser) {
      setApprovalError(t('errors.selfApproval'))
    } else if ((release.approvals || []).some((item: any) => item?.actor === currentUser)) {
      setApprovalError(t('policy.alreadyApprovedByUser', { defaultValue: 'You have already approved this release; another independent reviewer is required.' }))
    }
  }

  const submitApproval = async () => {
    if (!approvalTarget) return
    if (!approvalComment.trim()) {
      setApprovalError(t('policy.approvalCommentRequired', { defaultValue: 'Approval comment is required' }))
      return
    }
    if (approvalTarget.createdBy && currentUser && approvalTarget.createdBy === currentUser) {
      setApprovalError(t('errors.selfApproval'))
      return
    }
    setApprovalBusy(true)
    setApprovalError(null)
    setActionError(null)
    setActionMessage(null)
    try {
      const response = await policyReleaseApi.approve(approvalTarget.releaseNo, approvalComment.trim())
      if ((response?.status || approvalTarget.status) === 'VALIDATED') {
        setActionMessage(t('policy.approvalRecorded', {
          releaseNo: response?.releaseNo || approvalTarget.releaseNo,
          count: response?.approvalCount ?? approvalTarget.approvalCount ?? 0,
          required: response?.requiredApprovals ?? approvalTarget.requiredApprovals ?? 2,
        }))
      } else {
        setActionMessage(t('policy.approved', { releaseNo: response?.releaseNo || approvalTarget.releaseNo }))
      }
      applyReleaseResponse(approvalTarget.releaseNo, response, 'approve')
      setApprovalTarget(null)
    } catch (error: any) {
      if (!isStaleError(error)) setApprovalError(apiErrorMessage(error, t, 'policy.actionFailed'))
    } finally {
      setApprovalBusy(false)
    }
  }

  const submitRejection = async () => {
    if (!approvalTarget) return
    if (!approvalComment.trim()) {
      setApprovalError(t('policy.rejectionReasonRequired', { defaultValue: 'Rejection reason is required' }))
      return
    }
    if (approvalTarget.createdBy && currentUser && approvalTarget.createdBy === currentUser) {
      setApprovalError(t('errors.selfApproval'))
      return
    }
    setApprovalBusy(true)
    setApprovalError(null)
    setActionError(null)
    setActionMessage(null)
    try {
      const response = await policyReleaseApi.reject(approvalTarget.releaseNo, approvalComment.trim())
      setActionMessage(t('policy.rejected', { releaseNo: response?.releaseNo || approvalTarget.releaseNo }))
      applyReleaseResponse(approvalTarget.releaseNo, response, 'reject')
      setApprovalTarget(null)
    } catch (error: any) {
      if (!isStaleError(error)) setApprovalError(apiErrorMessage(error, t, 'policy.actionFailed'))
    } finally {
      setApprovalBusy(false)
    }
  }

  const loadReleaseIntoEditor = (release: any) => {
    if (!release?.contentJson) return
    const perform = () => {
      const parsed = jsonToForm(release.contentJson)
      if (parsed) setForm(parsed)
      setDraftContent(release.contentJson)
      setEditorBaselineContent(release.contentJson)
      setEditorSourceReleaseNo(release.releaseNo || '')
      setPreviewReleaseNo(release.status === 'ACTIVE' ? '' : (release.releaseNo || ''))
      setFormErrors({})
      setJsonError(null)
      setAdvancedOpen(false)
      setDirty(false)
      setActiveTab('edit')
      setDetailRelease(null)
      setActionError(null)
      setActionMessage(t('policy.loadedIntoEditor', { releaseNo: release.releaseNo }))
    }
    if (editorDirty) {
      requestConfirm(
        t('policy.loadIntoEditorConfirmTitle', { defaultValue: 'Replace editor content?' }),
        t('policy.loadIntoEditorConfirmMessage', { defaultValue: 'Unsaved editor changes will be replaced by release {{releaseNo}}.', releaseNo: release.releaseNo }),
        true,
        async () => { perform(); return true },
      )
      return
    }
    perform()
  }

  const simulateReleaseVersion = (release: any) => {
    setPreviewReleaseNo(release.status === 'ACTIVE' ? '' : (release.releaseNo || ''))
    setActiveTab('simulate')
    setResult(null)
    setBaseline(null)
    setChannelResults([])
    setChannelErrors([])
    setCompareMeta(null)
    setDirty(false)
    setDetailRelease(null)
    setActionMessage(t('policy.previewSelected', { defaultValue: 'Selected {{releaseNo}} as simulation preview.', releaseNo: release.releaseNo }))
  }

  const filteredReleases = useMemo(() => {
    const query = releaseSearch.trim().toLowerCase()
    return releases.filter((release) => {
      const matchesQuery = !query
        || String(release.releaseNo || '').toLowerCase().includes(query)
        || String(release.createdBy || '').toLowerCase().includes(query)
        || String(release.approvedBy || '').toLowerCase().includes(query)
        || String(release.rejectedBy || '').toLowerCase().includes(query)
        || String(release.contentHash || '').toLowerCase().includes(query)
      const matchesStatus = !releaseStatusFilter || release.status === releaseStatusFilter
      return matchesQuery && matchesStatus
    })
  }, [releases, releaseSearch, releaseStatusFilter])

  const previewOptions = useMemo(
    () => releases.filter((r) => r.status !== 'ACTIVE' && r.status !== 'DISCARDED'),
    [releases],
  )

  const approvalDiff = useMemo(() => {
    if (!approvalTarget) return []
    if (!activeRelease?.contentJson) return []
    return collectJsonDiff(parseContent(activeRelease.contentJson), parseContent(approvalTarget.contentJson))
  }, [approvalTarget, activeRelease])

  const detailDiff = useMemo(() => {
    if (!detailRelease) return []
    if (!activeRelease?.contentJson) return []
    if (detailRelease.releaseNo === activeRelease.releaseNo) return []
    return collectJsonDiff(parseContent(activeRelease.contentJson), parseContent(detailRelease.contentJson))
  }, [detailRelease, activeRelease])

  if (!workspace) {
    return <p className="text-sm text-surface-muted">{t('common.loading')}</p>
  }

  if (isGroup) {
    const maisonWorkspaces = state.workspaces.filter((w) => w.type === 'maison')
    return (
      <div className="space-y-4">
        <PageHeader eyebrow={t('menu.businessPolicies')} title={t('policy.title')} />
        <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-5 text-sm text-status-warning space-y-3">
          <div className="flex gap-2">
            <AlertTriangle className="w-5 h-5 flex-shrink-0" aria-hidden="true" />
            <span>{t('policy.groupRestricted')}</span>
          </div>
          {maisonWorkspaces.length > 0 && (
            <div className="flex flex-wrap gap-2">
              {maisonWorkspaces.map((ws) => (
                <button
                  key={ws.id}
                  type="button"
                  onClick={() => void setWorkspace(ws.id)}
                  className="min-h-[40px] px-3 py-1.5 rounded-md bg-surface-card border border-status-warning-border text-xs font-medium text-status-warning hover:bg-surface-subtle"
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

  const formErrorText = (key: string) => {
    const code = formErrors[key]
    if (!code) return undefined
    if (code.startsWith('validation.')) {
      return t(`policy.${code}`, {
        defaultValue: code === 'validation.maxRateLimit'
          ? `Must not exceed Group hard constraint ${constraints.maxRatePercent}%`
          : code === 'validation.allowedMethodsConstraint'
            ? `Only Group-allowed methods are permitted: ${constraints.allowedMethods.join(', ')}`
            : t('errors.validationFailed'),
        max: constraints.maxRatePercent,
        methods: constraints.allowedMethods.join(', '),
        limit: constraints.maxAmount,
      })
    }
    return code
  }

  const editorSimulationBlocked = previewReleaseNo === EDITOR_PREVIEW && Boolean(jsonError) || (previewReleaseNo === EDITOR_PREVIEW && Object.keys(formErrors).length > 0)
  const canSimulate = Boolean(activeRelease || previewReleaseNo) && !editorSimulationBlocked
  const releaseActionKey = (action: string, releaseNo: string) => `${action}:${releaseNo}`
  const busyFor = (action: string, releaseNo: string) => busy === releaseActionKey(action, releaseNo)

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.businessPolicies')}
        title={t('policy.title')}
      />

      {releasesError && (
        <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error flex items-center justify-between gap-2">
          <span>{releasesError}</span>
          <button type="button" onClick={() => void reloadReleases()} className="underline text-xs">{t('common.retry')}</button>
        </div>
      )}

      <div className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info flex items-start gap-2">
        <Info className="w-4 h-4 flex-shrink-0 mt-0.5" aria-hidden="true" />
        <span>{t('policy.independenceHint')}</span>
      </div>

      <section className="rounded-md border border-surface-border bg-surface-card p-5">
        <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
          <h2 className="flex items-center gap-2 text-[16px] font-semibold leading-snug text-surface-ink"><span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />{t('policy.activeRelease')}</h2>
          {activeRelease && (
            <span className="text-xs text-surface-muted flex flex-wrap items-center gap-2">
              <StatusBadge
                tone={STATUS_TONE[activeRelease.status] || 'default'}
                label={t(`policy.statuses.${activeRelease.status}`, { defaultValue: activeRelease.status })}
                size="sm"
              />
              <span className="font-mono text-surface-ink">{activeRelease.releaseNo}</span>
              <span className="inline-flex items-center gap-1"><Clock className="w-3.5 h-3.5" aria-hidden="true" />{formatDateTime(activeRelease.expiresAt)}</span>
            </span>
          )}
        </div>
        {releasesLoading && !activeRelease ? (
          <div className="h-16 rounded-md bg-surface-subtle animate-pulse" role="status" aria-label={t('common.loading')} />
        ) : activeRelease ? (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4 rounded-md border border-surface-border/70 bg-surface-subtle/30 p-4 text-xs">
            <div className="sm:col-span-2 min-w-0">
              <div className="text-surface-muted">{t('policy.contentHash')}</div>
              <div className="font-mono break-all mt-1 leading-relaxed text-surface-ink">{activeRelease.contentHash}</div>
              <div className="mt-1 text-surface-muted">
                {t('policy.scope')}: {activeRelease.tenantId || '—'} / {activeRelease.maisonId || '—'}
                {activeRelease.marketId ? ` · ${activeRelease.marketId}` : ''}
                {activeRelease.sellingEntityId ? ` · ${activeRelease.sellingEntityId}` : ''}
                {activeRelease.channel ? ` · ${activeRelease.channel}` : ''}
                {activeRelease.storeCode ? ` · ${activeRelease.storeCode}` : ''}
              </div>
            </div>
            <div>
              <div className="text-surface-muted">{t('policy.createdBy')}</div>
              <div className="mt-1 font-medium text-surface-ink">{activeRelease.createdBy || '—'}</div>
            </div>
            <div>
              <div className="text-surface-muted">{t('policy.approvedBy')}</div>
              <div className="mt-1 font-medium text-surface-ink">{activeRelease.approvedBy || '—'}</div>
            </div>
          </div>
        ) : !releasesLoading && !releasesError ? (
          <EmptyState
            variant="empty"
            compact
            title={t('policy.noActiveRelease')}
            description={t('policy.noActiveReleaseHint', { defaultValue: 'No active policy release exists yet. Create a draft from the template, validate it, get independent approval, prepare and activate it.' })}
          />
        ) : null}
      </section>

      {actionError && (
        <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">{actionError}</div>
      )}
      {actionMessage && (
        <div role="status" className="rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-sm text-status-success flex items-center gap-2">
          <CheckCircle2 className="w-4 h-4" aria-hidden="true" /> {actionMessage}
        </div>
      )}

      <div role="tablist" aria-label={t('policy.workspaceTabs', { defaultValue: 'Policy workspace sections' })} className="flex flex-wrap items-center gap-1.5 rounded-md border border-surface-border bg-surface-card p-1.5">
        {([
          { key: 'simulate', label: t('policy.tabSimulation', { defaultValue: 'Simulation' }) },
          { key: 'edit', label: t('policy.tabEditor', { defaultValue: 'Draft editor' }) },
          { key: 'releases', label: t('policy.tabReleases', { defaultValue: 'Releases & publishing' }) },
        ] as const).map((tab) => (
          <button
            key={tab.key}
            id={`policy-tab-${tab.key}`}
            type="button"
            role="tab"
            aria-selected={activeTab === tab.key}
            aria-controls={`policy-panel-${tab.key}`}
            onClick={() => setActiveTab(tab.key)}
            className={`min-h-[36px] rounded-md px-3 py-1.5 text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/40 ${
              activeTab === tab.key
                ? 'bg-primary-700 text-white'
                : 'text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      <div id="policy-panel-simulate" role="tabpanel" aria-labelledby="policy-tab-simulate" className={activeTab === 'simulate' ? 'space-y-6' : 'hidden'}>
      <section className="space-y-3">
        <div>
          <h2 className="text-sm font-semibold text-surface-ink">{t('policy.simulation')}</h2>
          <p className="text-xs text-surface-muted mt-0.5">{t('policy.simulationHint')}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <label htmlFor="preview-release" className="text-surface-muted">{t('policy.previewRelease')}</label>
          <NativeSelect
            id="preview-release"
            value={previewReleaseNo}
            onChange={(e) => {
              setPreviewReleaseNo(e.target.value)
              setResult(null)
              setBaseline(null)
              setChannelResults([])
              setChannelErrors([])
              setCompareMeta(null)
              setDirty(false)
            }}
            className="min-h-[36px] rounded-md border border-surface-border bg-surface-card px-2 py-1.5 text-xs text-surface-ink"
          >
            <option value="">{t('policy.activeRelease')}</option>
            <option value={EDITOR_PREVIEW}>{t('policy.editorDraftOption', { defaultValue: 'Current editor content (unsaved draft)' })}</option>
            {previewOptions.map((r) => (
              <option key={r.releaseNo} value={r.releaseNo}>
                {r.releaseNo} · {t(`policy.statuses.${r.status}`, { defaultValue: r.status })}
              </option>
            ))}
          </NativeSelect>
          {previewReleaseNo === EDITOR_PREVIEW && (
            <span className="text-surface-muted">{t('policy.editorPreviewHint', { defaultValue: 'Evaluating current editor content without creating or changing any release.' })}</span>
          )}
          {previewReleaseNo && previewReleaseNo !== EDITOR_PREVIEW && (
            <span className="text-surface-muted">{t('policy.compareHint')}</span>
          )}
        </div>
        <PolicyInputForm
          onSimulate={(input) => void handleSimulate(input)}
          onReset={handleReset}
          onChange={() => { if (result && !dirty) setDirty(true) }}
          loading={loading}
          disabled={!canSimulate}
          channels={channels}
          disabledReason={!canSimulate
            ? (editorSimulationBlocked
                ? t('policy.invalidDraftCannotSimulate', { defaultValue: 'Fix JSON or form validation errors before simulating the editor draft.' })
                : t('policy.noActiveReleaseHint', { defaultValue: 'No active policy release. Create or select a preview release before simulating.' }))
            : undefined}
          currency={form.currency}
        />
        {simError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">{simError}</div>
        )}
      </section>

      {result && (
        <section className="space-y-4">
          <h2 className="text-sm font-semibold text-surface-ink">{t('policy.result')}</h2>
          <ResultCard result={result} dirty={dirty} />
          {compareMeta && (
            <div className="rounded-md border border-surface-border bg-surface-subtle px-3 py-2 text-xs text-surface-secondary space-y-1">
              <div>
                {t('policy.sideEffects')}: {compareMeta.sideEffects === 'NONE' ? t('policy.noSideEffects') : compareMeta.sideEffects}
                {' · '}
                {t('policy.differences')}: {compareMeta.differences.filter((d: any) => d.changed !== false).length}
              </div>
              {compareMeta.differences.filter((d: any) => d.changed !== false).length > 0 && (
                <ul className="list-disc pl-4 space-y-0.5">
                  {compareMeta.differences.filter((d: any) => d.changed !== false).slice(0, 8).map((diff: any, idx: number) => (
                    <li key={idx} className="break-words">
                      {diff.field || diff.key || 'field'}: {String(diff.baseline ?? diff.before ?? '—')} → {String(diff.draft ?? diff.after ?? '—')}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
          {channelErrors.length > 0 && (
            <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
              {t('policy.partialChannelFailure', { channels: channelErrors.join(', '), defaultValue: 'Some channels could not be evaluated: {{channels}}' })}
            </div>
          )}
          {channelResults.length > 0 && (
            <div className="rounded-md border border-surface-border bg-surface-card overflow-x-auto">
              <div className="px-4 py-3 border-b border-surface-border text-sm font-medium text-surface-ink">
                {t('policy.channelComparison')}
              </div>
              <table className="w-full text-xs min-w-[640px]">
                <thead className="bg-surface-subtle">
                  <tr>
                    <th scope="col" className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.channel')}</th>
                    <th scope="col" className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.eligibility')}</th>
                    <th scope="col" className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.discount')}</th>
                    <th scope="col" className="px-4 py-2 text-right font-medium text-surface-muted">{t('policy.finalPrice')}</th>
                    <th scope="col" className="px-4 py-2 text-left font-medium text-surface-muted">{t('policy.reason')}</th>
                  </tr>
                </thead>
                <tbody>
                  {channels.map((channel) => {
                    const found = channelResults.find((item) => item.channel === channel)
                    if (!found) return null
                    const channelResult = found.result
                    return (
                      <tr key={channel} className="border-t border-surface-border/60">
                        <td className="px-4 py-2 font-medium text-surface-ink">{t(`policy.channels.${channel}`)}</td>
                        <td className={`px-4 py-2 ${channelResult.eligible ? 'text-status-success' : 'text-status-warning'}`}>
                          {channelResult.eligible ? t('policy.eligible') : t('policy.ineligible')}
                        </td>
                        <td className="px-4 py-2 tabular-nums">{formatPercent(channelResult.discountRate)}</td>
                        <td className="px-4 py-2 text-right tabular-nums">{formatMoney(channelResult.finalPrice, channelResult.currency || 'CNY')}</td>
                        <td className="px-4 py-2 text-surface-muted break-words">{channelResult.reason || '—'}</td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      {baseline && result && (
        <section>
          <h2 className="text-sm font-semibold text-surface-ink mb-3">{t('policy.comparisonTitle')}</h2>
          <PolicyComparison baseline={baseline} current={result} />
        </section>
      )}
      </div>

      <div id="policy-panel-edit" role="tabpanel" aria-labelledby="policy-tab-edit" className={activeTab === 'edit' ? 'space-y-4' : 'hidden'}>
        <div className="rounded-md border border-surface-border bg-surface-card p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-sm font-medium text-surface-ink">{t('policy.editorTitle')}</h3>
              {!activeRelease && <Badge tone="warning">{t('policy.templateNotActive', { defaultValue: 'Template — no active release' })}</Badge>}
              <Badge tone={editorDirty ? 'warning' : 'success'}>
                {editorDirty
                  ? t('policy.unsavedDraftBadge', { defaultValue: 'Unsaved draft' })
                  : t('policy.editorCleanBadge', { defaultValue: 'Saved / clean' })}
              </Badge>
              {editorSourceReleaseNo && (
                <span className="text-xs text-surface-muted">
                  {t('policy.editorBasedOn', { defaultValue: 'Based on {{releaseNo}}', releaseNo: editorSourceReleaseNo })}
                </span>
              )}
            </div>
            <div className="flex items-center gap-2">
              <Button variant="secondary" size="sm" onClick={handleResetToActive}>
                <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" /> {t('policy.resetToActive')}
              </Button>
              <Button variant="secondary" size="sm" aria-expanded={advancedOpen} onClick={() => setAdvancedOpen((v) => !v)}>
                {advancedOpen ? <ChevronUp className="w-3.5 h-3.5" aria-hidden="true" /> : <ChevronDown className="w-3.5 h-3.5" aria-hidden="true" />}
                {t('policy.advancedJson')}
              </Button>
            </div>
          </div>

          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            <div className="rounded-md border border-surface-border p-4 space-y-3">
              <h4 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">{t('policy.paymentSectionTitle')}</h4>
              <div>
                <span className="block text-xs text-surface-muted mb-1.5">{t('policy.allowedMethods')}</span>
                <div className="flex flex-wrap gap-2">
                  {ALL_PAYMENT_METHODS.map((method) => {
                    const checked = form.allowedMethods.includes(method)
                    const allowed = constraints.allowedMethods.includes(method)
                    return (
                      <label
                        key={method}
                        title={!allowed ? t('policy.groupConstraintLocked', { defaultValue: 'Locked by Group hard constraint' }) : undefined}
                        className={`inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-md border text-xs ${
                          !allowed ? 'border-surface-border text-surface-disabled cursor-not-allowed' : checked ? 'border-primary-300 bg-status-info-bg text-status-info cursor-pointer' : 'border-surface-border text-surface-muted cursor-pointer'
                        }`}
                      >
                        <input
                          type="checkbox"
                          className="accent-primary-600"
                          checked={checked}
                          disabled={!allowed}
                          onChange={() => updateForm({ allowedMethods: toggleArrayValue(form.allowedMethods, method) })}
                        />
                        {t(`policy.methods.${method}`, { defaultValue: method })}
                        {!allowed && <span className="text-xs">🔒</span>}
                      </label>
                    )
                  })}
                </div>
                {formErrors.allowedMethods && <p role="alert" className="mt-1 text-xs text-status-error">{formErrorText('allowedMethods')}</p>}
                <p className="mt-1 text-xs text-surface-muted">{t('policy.groupConstraintAllowedHint', { methods: constraints.allowedMethods.join(', '), defaultValue: 'Group allowed methods: {{methods}}' })}</p>
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label htmlFor="policy-max-amount" className="block text-xs text-surface-muted mb-1">{t('policy.maxAmountWithCurrency', { currency: form.currency, defaultValue: `Max amount (${form.currency})` })}</label>
                  <input
                    id="policy-max-amount"
                    type="number"
                    min={0}
                    value={form.maxAmount}
                    aria-invalid={formErrors.maxAmount ? true : undefined}
                    aria-describedby={formErrors.maxAmount ? 'policy-max-amount-error' : undefined}
                    onChange={(e) => updateForm({ maxAmount: e.target.value })}
                    className={`w-full min-h-[40px] rounded-md border bg-surface-card px-3 py-2 text-sm ${formErrors.maxAmount ? 'border-status-error' : 'border-surface-border-strong'}`}
                  />
                  {formErrors.maxAmount && <p id="policy-max-amount-error" role="alert" className="mt-1 text-xs text-status-error">{formErrorText('maxAmount')}</p>}
                </div>
                <div>
                  <label htmlFor="policy-currency" className="block text-xs text-surface-muted mb-1">{t('policy.currency')}</label>
                  <NativeSelect
                    id="policy-currency"
                    value={form.currency}
                    onChange={(e) => updateForm({ currency: e.target.value })}
                    className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm"
                  >
                    {constraints.currencies.map((currency) => <option key={currency} value={currency}>{currency}</option>)}
                  </NativeSelect>
                  {formErrors.currency && <p role="alert" className="mt-1 text-xs text-status-error">{formErrorText('currency')}</p>}
                </div>
              </div>
              <div>
                <span className="block text-xs text-surface-muted mb-1.5">{t('policy.paymentChannels')}</span>
                <div className="flex flex-wrap gap-3">
                  {channels.map((ch) => (
                    <label key={ch} className="inline-flex items-center gap-1.5 text-xs text-surface-ink">
                      <input
                        type="checkbox"
                        className="accent-primary-600"
                        checked={form.paymentChannels[ch as PolicyChannel]}
                        onChange={(e) => updateForm({ paymentChannels: { ...form.paymentChannels, [ch]: e.target.checked } })}
                      />
                      {t(`policy.channels.${ch}`)}
                    </label>
                  ))}
                </div>
              </div>
            </div>

            <div className="rounded-md border border-surface-border p-4 space-y-3">
              <h4 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">{t('policy.discountSectionTitle')}</h4>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <div>
                  <label htmlFor="policy-gold-rate" className="block text-xs text-surface-muted mb-1">{t('policy.goldRate')} (%)</label>
                  <input
                    id="policy-gold-rate"
                    type="number"
                    min={0}
                    max={constraints.maxRatePercent}
                    value={form.goldRate}
                    aria-invalid={formErrors.goldRate ? true : undefined}
                    onChange={(e) => updateForm({ goldRate: e.target.value })}
                    className={`w-full min-h-[40px] rounded-md border bg-surface-card px-3 py-2 text-sm ${formErrors.goldRate ? 'border-status-error' : 'border-surface-border-strong'}`}
                  />
                  {formErrors.goldRate && <p role="alert" className="mt-1 text-xs text-status-error">{formErrorText('goldRate')}</p>}
                </div>
                <div>
                  <label htmlFor="policy-platinum-rate" className="block text-xs text-surface-muted mb-1">{t('policy.platinumRate')} (%)</label>
                  <input
                    id="policy-platinum-rate"
                    type="number"
                    min={0}
                    max={constraints.maxRatePercent}
                    value={form.platinumRate}
                    aria-invalid={formErrors.platinumRate ? true : undefined}
                    onChange={(e) => updateForm({ platinumRate: e.target.value })}
                    className={`w-full min-h-[40px] rounded-md border bg-surface-card px-3 py-2 text-sm ${formErrors.platinumRate ? 'border-status-error' : 'border-surface-border-strong'}`}
                  />
                  {formErrors.platinumRate && <p role="alert" className="mt-1 text-xs text-status-error">{formErrorText('platinumRate')}</p>}
                </div>
                <div>
                  <label htmlFor="policy-max-rate" className="block text-xs text-surface-muted mb-1">{t('policy.maxRate')} (%)</label>
                  <input
                    id="policy-max-rate"
                    type="number"
                    min={0}
                    max={constraints.maxRatePercent}
                    value={form.maxRate}
                    aria-invalid={formErrors.maxRate ? true : undefined}
                    onChange={(e) => updateForm({ maxRate: e.target.value })}
                    className={`w-full min-h-[40px] rounded-md border bg-surface-card px-3 py-2 text-sm ${formErrors.maxRate ? 'border-status-error' : 'border-surface-border-strong'}`}
                  />
                  {formErrors.maxRate && <p role="alert" className="mt-1 text-xs text-status-error">{formErrorText('maxRate')}</p>}
                </div>
              </div>
              <p className="text-xs text-surface-muted">{t('policy.groupMaxRateHint', { max: constraints.maxRatePercent, defaultValue: 'Group hard constraint: maximum discount rate is {{max}}%.' })}</p>
              <div>
                <span className="block text-xs text-surface-muted mb-1.5">{t('policy.discountChannels')}</span>
                <div className="flex flex-wrap gap-2">
                  {channels.map((ch) => {
                    const checked = form.discountChannels.includes(ch)
                    return (
                      <label key={ch} className={`inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-md border text-xs cursor-pointer ${checked ? 'border-primary-300 bg-status-info-bg text-status-info' : 'border-surface-border text-surface-muted'}`}>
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
              <label className="inline-flex items-center gap-2 text-xs text-surface-ink">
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
              <label htmlFor="policy-content" className="block text-xs font-medium text-surface-muted">{t('policy.advancedJson')}</label>
              <textarea
                id="policy-content"
                rows={10}
                value={draftContent}
                aria-invalid={jsonError ? true : undefined}
                aria-describedby={jsonError ? 'policy-content-error' : undefined}
                onChange={(e) => handleDraftContentChange(e.target.value)}
                className={`w-full rounded-md border bg-surface-subtle p-3 font-mono text-xs text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30 ${jsonError ? 'border-status-error' : 'border-surface-border-strong'}`}
                spellCheck={false}
              />
              {jsonError && <p id="policy-content-error" role="alert" className="text-xs text-status-error">{jsonError}</p>}
              <p className="text-xs text-surface-muted">{t('policy.jsonLiveHint', { defaultValue: 'JSON and form stay in sync; unknown sections such as continuity are preserved.' })}</p>
            </div>
          )}

          <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
            <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
              <Badge tone={editorDirty ? 'warning' : 'success'}>
                {editorDirty
                  ? t('policy.unsavedDraftBadge', { defaultValue: 'Unsaved draft' })
                  : t('policy.editorCleanBadge', { defaultValue: 'Saved / clean' })}
              </Badge>
              <span>{activeFormChanged ? t('policy.draftDiffers') : t('policy.draftMatchesActive')}</span>
              {Object.keys(formErrors).length > 0 && <span className="text-status-error"> · {t('policy.fixValidationErrors', { defaultValue: 'Fix validation errors before creating a draft' })}</span>}
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <div className="w-32">
                <Input
                  id="policy-release-channel"
                  label={t('policy.releaseChannel', { defaultValue: 'Channel scope' })}
                  value={releaseChannel}
                  onChange={(e) => setReleaseChannel(e.target.value)}
                  placeholder="web"
                />
              </div>
              <div className="w-36">
                <Input
                  id="policy-release-store-code"
                  label={t('policy.releaseStoreCode', { defaultValue: 'Store scope' })}
                  value={releaseStoreCode}
                  onChange={(e) => setReleaseStoreCode(e.target.value)}
                  placeholder="SH001"
                />
              </div>
              <Button
                disabled={!canSimulate}
                variant="secondary"
                onClick={() => setActiveTab('simulate')}
              >
                {t('policy.goToSimulation', { defaultValue: 'Go to simulation' })}
              </Button>
              <Button
                disabled={busy !== null || !draftContent.trim() || Object.keys(formErrors).length > 0 || (jsonError !== null && jsonError !== '') || !can('policy:release:create')}
                loading={busy === 'create'}
                title={!can('policy:release:create') ? t('errors.permissionDenied') : undefined}
                onClick={() => {
                  const error = validatePolicyJson(draftContent)
                  if (error) {
                    setJsonError(t('policy.invalidJsonWithDetail', { detail: error, defaultValue: 'Invalid JSON: {{detail}}' }))
                    return
                  }
                  void runReleaseAction('create', 'new', () =>
                    policyReleaseApi.createDraft({
                      tenantId,
                      maisonId,
                      contentJson: draftContent,
                      channel: releaseChannel.trim() || undefined,
                      storeCode: releaseStoreCode.trim() || undefined,
                    }),
                    'policy.createdDraft')
                    .then((created) => {
                      if (created?.releaseNo) {
                        setReleases((prev) => prev.some((r) => r.releaseNo === created.releaseNo) ? prev : [{ ...created, status: created.status || 'DRAFT' }, ...prev])
                        setPreviewReleaseNo(created.releaseNo)
                        setEditorBaselineContent(created.contentJson || draftContent)
                        setEditorSourceReleaseNo(created.releaseNo)
                        setActionMessage(t('policy.createdDraftPreview', {
                          releaseNo: created.releaseNo,
                          defaultValue: 'Draft created and selected as simulation preview: {{releaseNo}}',
                        }))
                      }
                    })
                }}
              >
                {busy === 'create' ? t('common.processing') : t('policy.createDraft')}
              </Button>
            </div>
          </div>
        </div>
      </div>

      <div id="policy-panel-releases" role="tabpanel" aria-labelledby="policy-tab-releases" className={activeTab === 'releases' ? 'space-y-3' : 'hidden'}>
        <div>
          <h2 className="text-sm font-semibold text-surface-ink">{t('policy.releaseLifecycle')}</h2>
          <p className="text-xs text-surface-muted mt-0.5">{t('policy.releaseLifecycleHint')}</p>
        </div>
        {verifyResult && (
          <div className="rounded-md border border-surface-border bg-surface-card p-3 text-xs space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <ShieldCheck className="w-3.5 h-3.5 text-status-success" aria-hidden="true" />
              <span>{t('policy.verifyResult')}: {verifyResult.valid ? t('common.yes') : t('common.no')}</span>
              <span>· {t('policy.signature')}: {verifyResult.signatureValid ? t('common.yes') : t('common.no')}</span>
              <span>· {t('policy.hash')}: {verifyResult.hashValid ? t('common.yes') : t('common.no')}</span>
              <span>· {t('policy.expired')}: {verifyResult.expired ? t('common.yes') : t('common.no')}</span>
            </div>
            {verifyResult.reason && <div className="text-status-error break-words">{verifyResult.reason}</div>}
          </div>
        )}

        {releases.length === 0 && !releasesLoading && !releasesError && (
          <div className="rounded-md border border-surface-border bg-surface-card p-5 text-sm text-surface-muted">{t('policy.noReleases')}</div>
        )}

        {releases.length > 0 && (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <div className="relative flex-1 min-w-[200px] max-w-sm">
                <Search className="w-4 h-4 text-surface-muted absolute left-3 top-1/2 -translate-y-1/2" aria-hidden="true" />
                <input
                  type="search"
                  aria-label={t('common.search')}
                  value={releaseSearch}
                  onChange={(e) => setReleaseSearch(e.target.value)}
                  placeholder={t('policy.searchReleases', { defaultValue: 'Search release, author, reviewer or hash...' })}
                  className="w-full min-h-[40px] rounded-md border border-surface-border bg-surface-card pl-9 pr-3 py-2 text-sm text-surface-ink"
                />
              </div>
              <NativeSelect
                aria-label={t('policy.status')}
                value={releaseStatusFilter}
                onChange={(e) => setReleaseStatusFilter(e.target.value)}
                className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
              >
                <option value="">{t('common.all')}</option>
                {['DRAFT', 'VALIDATED', 'APPROVED', 'PREPARED', 'ACTIVE', 'EXPIRED', 'REVOKED', 'REJECTED', 'DISCARDED'].map((status) => (
                  <option key={status} value={status}>{t(`policy.statuses.${status}`, { defaultValue: status })}</option>
                ))}
              </NativeSelect>
              <span className="text-xs text-surface-muted" role="status">
                {t('policy.releaseCount', { count: filteredReleases.length, total: releases.length, defaultValue: '{{count}} of {{total}} releases' })}
              </span>
            </div>
            {filteredReleases.length === 0 ? (
              <EmptyState variant="empty" compact description={t('common.noData')} />
            ) : (
              <div className="bg-surface-card border border-surface-border rounded-md overflow-x-auto">
                <table className="w-full text-sm min-w-[1040px]">
                  <caption className="sr-only">{t('policy.releaseLifecycle')}</caption>
                  <thead className="bg-surface-subtle border-b border-surface-border">
                    <tr>
                      <th scope="col" className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.releaseNo')}</th>
                      <th scope="col" className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.status')}</th>
                      <th scope="col" className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.scopeValidity', { defaultValue: 'Scope & validity' })}</th>
                      <th scope="col" className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.reviewers', { defaultValue: 'Author & reviewers' })}</th>
                      <th scope="col" className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.integrity', { defaultValue: 'Integrity' })}</th>
                      <th scope="col" className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.actions')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredReleases.map((release) => {
                      const selfCreated = Boolean(release.createdBy && currentUser && release.createdBy === currentUser)
                      const approvals = Array.isArray(release.approvals) ? release.approvals : []
                      const approvalCount = release.approvalCount ?? approvals.length
                      const requiredApprovals = Math.max(1, Number(release.requiredApprovals || 1))
                      const alreadyApproved = approvals.some((item: any) => item?.actor === currentUser)
                      const canDiscard = ['DRAFT', 'VALIDATED', 'APPROVED', 'PREPARED', 'REJECTED'].includes(release.status)
                      return (
                        <tr key={release.releaseNo} className="border-b border-surface-border/60 align-top">
                          <td className="px-4 py-3">
                            <button
                              type="button"
                              onClick={() => setDetailRelease(release)}
                              className="font-mono text-xs font-medium text-status-info hover:underline break-all text-left"
                            >
                              {release.releaseNo}
                            </button>
                            <div className="text-xs text-surface-muted mt-0.5">{formatDateTime(release.createdAt)}</div>
                          </td>
                          <td className="px-4 py-3">
                            <StatusBadge
                              tone={STATUS_TONE[release.status] || 'default'}
                              label={t(`policy.statuses.${release.status}`, { defaultValue: release.status })}
                              size="sm"
                            />
                            {release.status === 'VALIDATED' && requiredApprovals > 1 && (
                              <div className="mt-1 text-xs text-surface-muted">
                                {t('policy.approvalProgress', { count: approvalCount, required: requiredApprovals, defaultValue: 'Approvals {{count}}/{{required}}' })}
                              </div>
                            )}
                            {release.status === 'REJECTED' && release.rejectedBy && (
                              <div className="mt-1 text-xs text-status-error">{t('policy.rejectedByShort', { actor: release.rejectedBy, defaultValue: 'Rejected by {{actor}}' })}</div>
                            )}
                          </td>
                          <td className="px-4 py-3 text-xs text-surface-secondary">
                            <div>{release.tenantId || '—'} / {release.maisonId || '—'}</div>
                            {(release.marketId || release.sellingEntityId || release.channel || release.storeCode) && (
                              <div className="text-surface-muted mt-0.5">{[release.marketId, release.sellingEntityId, release.channel, release.storeCode].filter(Boolean).join(' · ')}</div>
                            )}
                            <div className="text-surface-muted mt-0.5">
                              {release.expiresAt
                                ? `${t('policy.expiresAt')}: ${formatDateTime(release.expiresAt)}`
                                : t('policy.noExpiryYet', { defaultValue: 'No expiry yet' })}
                            </div>
                          </td>
                          <td className="px-4 py-3 text-xs text-surface-ink">
                            <div>{t('policy.createdBy')}: {release.createdBy || '—'}</div>
                            {release.approvedBy && <div className="mt-0.5 text-surface-secondary">{t('policy.approvedBy')}: {release.approvedBy}</div>}
                            {release.rejectedBy && <div className="mt-0.5 text-status-error">{t('policy.rejectedBy')}: {release.rejectedBy}</div>}
                          </td>
                          <td className="px-4 py-3 text-xs">
                            <div className="font-mono text-xs text-surface-muted break-all" title={release.contentHash || ''}>{release.contentHash ? `${release.contentHash.slice(0, 12)}…` : '—'}</div>
                            <div className="mt-1">
                              <Badge tone={release.manifestSignature ? 'success' : 'default'} size="sm">
                                {release.manifestSignature ? t('policy.signed', { defaultValue: 'Signed' }) : t('policy.unsigned', { defaultValue: 'Unsigned' })}
                              </Badge>
                            </div>
                          </td>
                          <td className="px-4 py-3">
                            <div className="flex max-w-[320px] flex-wrap gap-1.5">
                              {release.status === 'DRAFT' && can('policy:release:validate') && (
                                <ActionButton
                                  label={t('policy.validate')}
                                  size="sm"
                                  loading={busyFor('validate', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => void runReleaseAction('validate', release.releaseNo, () => policyReleaseApi.validate(release.releaseNo), 'policy.validated', release)}
                                />
                              )}
                              {release.status === 'VALIDATED' && can('policy:release:approve') && (
                                <ActionButton
                                  label={t('policy.approve')}
                                  size="sm"
                                  disabled={busy !== null || selfCreated || alreadyApproved}
                                  disabledReason={selfCreated ? t('errors.selfApproval') : alreadyApproved ? t('policy.alreadyApprovedByUser') : undefined}
                                  onClick={() => openApproval(release)}
                                />
                              )}
                              {release.status === 'APPROVED' && can('policy:release:prepare') && (
                                <ActionButton
                                  label={t('policy.prepare')}
                                  size="sm"
                                  loading={busyFor('prepare', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => void runReleaseAction('prepare', release.releaseNo, () => policyReleaseApi.prepare(release.releaseNo), 'policy.prepared', release)}
                                />
                              )}
                              {release.status === 'PREPARED' && can('policy:release:activate') && (
                                <ActionButton
                                  label={t('policy.activate')}
                                  size="sm"
                                  loading={busyFor('activate', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => requestConfirm(
                                    t('policy.activate'),
                                    t('policy.confirmActivate'),
                                    false,
                                    async (expiresAt) => {
                                      const resultValue = await runReleaseAction('activate', release.releaseNo, () => policyReleaseApi.activate(release.releaseNo, expiresAt || undefined), 'policy.activated', release)
                                      return Boolean(resultValue)
                                    },
                                    true,
                                  )}
                                />
                              )}
                              {release.status === 'ACTIVE' && can('policy:release:revoke') && (
                                <ActionButton
                                  label={t('policy.revoke')}
                                  size="sm"
                                  variant="danger"
                                  loading={busyFor('revoke', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => requestConfirm(
                                    t('policy.revoke'),
                                    t('policy.confirmRevoke'),
                                    true,
                                    async () => {
                                      const resultValue = await runReleaseAction('revoke', release.releaseNo, () => policyReleaseApi.revoke(release.releaseNo), 'policy.revoked', release)
                                      return Boolean(resultValue)
                                    },
                                  )}
                                />
                              )}
                              {['ACTIVE', 'EXPIRED', 'REVOKED'].includes(release.status) && can('policy:release:rollback') && (
                                <ActionButton
                                  label={t('policy.rollback')}
                                  size="sm"
                                  loading={busyFor('rollback', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => requestConfirm(
                                    t('policy.rollback'),
                                    t('policy.confirmRollback'),
                                    false,
                                    async () => {
                                      const created = await runReleaseAction('rollback', release.releaseNo, () => policyReleaseApi.rollback({ tenantId, maisonId, targetReleaseNo: release.releaseNo }), 'policy.rollbackDraft', release)
                                      if (created?.releaseNo) setPreviewReleaseNo(created.releaseNo)
                                      return Boolean(created)
                                    },
                                  )}
                                />
                              )}
                              {canDiscard && can('policy:release:revoke') && (
                                <ActionButton
                                  label={t('policy.discard', { defaultValue: 'Discard' })}
                                  size="sm"
                                  variant="ghost"
                                  loading={busyFor('discard', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => requestConfirm(
                                    t('policy.discard', { defaultValue: 'Discard' }),
                                    t('policy.confirmDiscard', { defaultValue: 'Discard release {{releaseNo}}? The audit trail is preserved.', releaseNo: release.releaseNo }),
                                    true,
                                    async () => {
                                      const resultValue = await runReleaseAction('discard', release.releaseNo, () => policyReleaseApi.discard(release.releaseNo), 'policy.discarded', release)
                                      return Boolean(resultValue)
                                    },
                                  )}
                                />
                              )}
                              <ActionButton
                                label={t('policy.details', { defaultValue: 'Details' })}
                                size="sm"
                                variant="ghost"
                                disabled={busy !== null}
                                onClick={() => setDetailRelease(release)}
                              />
                              <ActionButton
                                label={t('policy.history', { defaultValue: 'History' })}
                                size="sm"
                                variant="ghost"
                                disabled={busy !== null}
                                onClick={() => void openHistory(release)}
                              />
                              {!['DRAFT', 'REJECTED', 'DISCARDED'].includes(release.status) && can('policy:release:verify') && (
                                <ActionButton
                                  label={t('policy.verify')}
                                  size="sm"
                                  variant="ghost"
                                  loading={busyFor('verify', release.releaseNo)}
                                  disabled={busy !== null}
                                  onClick={() => void runReleaseAction('verify', release.releaseNo, async () => {
                                    const response = await policyReleaseApi.verify(release.releaseNo, { tenantId, maisonId })
                                    setVerifyResult(response)
                                    return response
                                  }, 'policy.verifyDone', release)}
                                />
                              )}
                            </div>
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        )}
      </div>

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
          void (async () => {
            const ok = await current.run(current.expiresAt || undefined)
            if (ok) setConfirmState(null)
          })()
        }}
      >
        {confirmState?.requiresExpiry && (
          <div className="mt-3">
            <label htmlFor="confirm-expires-at" className="block text-xs font-medium text-surface-secondary mb-1">
              {t('policy.expiresAtOptional', { defaultValue: 'Expiration time (optional)' })}
            </label>
            <input
              id="confirm-expires-at"
              type="datetime-local"
              value={confirmState.expiresAt || ''}
              onChange={(e) => setConfirmState((prev) => prev ? { ...prev, expiresAt: e.target.value } : prev)}
              className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink"
            />
            <p className="text-xs text-surface-muted mt-1">{t('policy.expiresAtHint', { defaultValue: 'Leave blank to use the default policy expiry.' })}</p>
          </div>
        )}
      </ConfirmDialog>

      <Dialog
        open={!!approvalTarget}
        onClose={() => !approvalBusy && setApprovalTarget(null)}
        title={t('policy.reviewTitle', { defaultValue: 'Review policy release' })}
        description={approvalTarget ? `${approvalTarget.releaseNo} · ${t('policy.createdBy')}: ${approvalTarget.createdBy || '—'} · ${t('policy.currentUser', { defaultValue: 'Current user' })}: ${currentUser || '—'}` : undefined}
        size="lg"
        busy={approvalBusy}
        footer={
          (() => {
            const selfCreated = Boolean(approvalTarget?.createdBy && currentUser && approvalTarget.createdBy === currentUser)
            const alreadyApproved = (approvalTarget?.approvals || []).some((item: any) => item?.actor === currentUser)
            const blocked = approvalBusy || selfCreated || alreadyApproved
            return (
              <>
                <Button variant="secondary" disabled={approvalBusy} onClick={() => setApprovalTarget(null)}>{t('common.cancel')}</Button>
                <Button
                  variant="danger"
                  disabled={blocked || !approvalComment.trim()}
                  loading={approvalBusy}
                  onClick={() => void submitRejection()}
                >
                  {t('policy.reject', { defaultValue: 'Reject' })}
                </Button>
                <Button
                  disabled={blocked || !approvalComment.trim()}
                  loading={approvalBusy}
                  onClick={() => void submitApproval()}
                >
                  {t('policy.approve')}
                </Button>
              </>
            )
          })()
        }
      >
        <div className="space-y-4">
          <div className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            {t('policy.sodHint', { defaultValue: 'Separation of duties: the creator cannot approve this release. Another authorized user must review it.' })}
          </div>

          {approvalTarget && (
            <div className="rounded-md border border-surface-border bg-surface-subtle/40 p-3 text-xs space-y-2">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="font-semibold text-surface-ink">{t('policy.approvalProgressTitle', { defaultValue: 'Approval progress' })}</span>
                <Badge tone={(approvalTarget.approvalCount ?? (approvalTarget.approvals || []).length) >= (approvalTarget.requiredApprovals || 1) ? 'success' : 'warning'}>
                  {t('policy.approvalProgress', {
                    count: approvalTarget.approvalCount ?? (approvalTarget.approvals || []).length,
                    required: approvalTarget.requiredApprovals || 1,
                    defaultValue: 'Approvals {{count}}/{{required}}',
                  })}
                </Badge>
              </div>
              <div className="flex flex-wrap gap-x-4 gap-y-1 text-surface-muted">
                {approvalTarget.validatedBy && <span>{t('policy.validatedByLabel', { defaultValue: 'Validated by' })}: {approvalTarget.validatedBy}</span>}
                {approvalTarget.baselineReleaseNo && <span>{t('policy.baselineRelease', { defaultValue: 'Baseline' })}: {approvalTarget.baselineReleaseNo}</span>}
              </div>
              {(approvalTarget.approvals || []).length > 0 ? (
                <ul className="space-y-1.5">
                  {(approvalTarget.approvals || []).map((item: any, index: number) => (
                    <li key={`${item.actor}-${index}`} className="rounded-md border border-surface-border bg-surface-card px-2.5 py-2 text-xs">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-medium text-surface-ink">{item.actor || '—'}</span>
                        {item.createdAt && <span className="text-surface-muted">{formatDateTime(item.createdAt)}</span>}
                      </div>
                      {item.comment && <div className="mt-1 text-surface-secondary break-words">{item.comment}</div>}
                    </li>
                  ))}
                </ul>
              ) : (
                <p className="text-surface-muted">{t('policy.noApprovalsYet', { defaultValue: 'No independent approvals recorded yet.' })}</p>
              )}
            </div>
          )}

          <div className="rounded-md border border-surface-border bg-surface-card p-3 space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-xs font-semibold text-surface-ink">{t('policy.changeSummary', { defaultValue: 'Changes vs active release' })}</span>
              {activeRelease && <span className="text-xs text-surface-muted">{t('policy.comparedWithActive', { releaseNo: activeRelease.releaseNo, defaultValue: 'Compared with active {{releaseNo}}' })}</span>}
            </div>
            {!activeRelease ? (
              <p className="text-xs text-surface-muted">{t('policy.noActiveBaseline', { defaultValue: 'No active release exists for this scope; this is the first publication baseline.' })}</p>
            ) : approvalDiff.length === 0 ? (
              <p className="text-xs text-surface-muted">{t('policy.noContentDiff', { defaultValue: 'Content is identical to the active release.' })}</p>
            ) : (
              <div className="max-h-56 overflow-y-auto rounded-md border border-surface-border">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-muted">
                    <tr>
                      <th scope="col" className="px-2.5 py-2 text-left font-medium">{t('policy.diffField', { defaultValue: 'Field' })}</th>
                      <th scope="col" className="px-2.5 py-2 text-left font-medium">{t('policy.diffBefore', { defaultValue: 'Active' })}</th>
                      <th scope="col" className="px-2.5 py-2 text-left font-medium">{t('policy.diffAfter', { defaultValue: 'Draft' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {approvalDiff.map((item: JsonDiffItem) => (
                      <tr key={item.path} className="border-t border-surface-border/60 align-top">
                        <td className="px-2.5 py-2 font-mono text-xs text-surface-ink break-all">{item.path}</td>
                        <td className="px-2.5 py-2 text-status-error break-all">{item.before}</td>
                        <td className="px-2.5 py-2 text-status-success break-all">{item.after}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div>
            <label htmlFor="approval-comment" className="block text-xs font-medium text-surface-secondary mb-1">
              {t('policy.reviewComment', { defaultValue: 'Review comment / rejection reason' })} <span className="text-status-error" aria-hidden="true">*</span>
            </label>
            <textarea
              id="approval-comment"
              rows={4}
              required
              value={approvalComment}
              onChange={(e) => {
                setApprovalComment(e.target.value)
                if (approvalError) setApprovalError(null)
              }}
              aria-invalid={approvalError ? true : undefined}
              aria-describedby={approvalError ? 'approval-error' : undefined}
              className="w-full rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink"
              placeholder={t('policy.reviewCommentPlaceholder', { defaultValue: 'Describe why this release is approved or rejected...' })}
            />
          </div>
          {approvalError && (
            <div id="approval-error" role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
              {approvalError}
            </div>
          )}
        </div>
      </Dialog>

      <Drawer
        open={!!detailRelease}
        onClose={() => setDetailRelease(null)}
        title={detailRelease ? t('policy.releaseDetailTitle', { releaseNo: detailRelease.releaseNo, defaultValue: 'Release {{releaseNo}}' }) : ''}
        description={detailRelease?.status ? t(`policy.statuses.${detailRelease.status}`, { defaultValue: detailRelease.status }) : undefined}
        width={760}
        footer={detailRelease ? (
          <div className="flex flex-wrap justify-end gap-2">
            {!['ACTIVE', 'DISCARDED'].includes(detailRelease.status) && (
              <Button variant="secondary" onClick={() => simulateReleaseVersion(detailRelease)}>
                {t('policy.simulateThisRelease', { defaultValue: 'Simulate this version' })}
              </Button>
            )}
            {detailRelease.contentJson && (
              <Button variant="secondary" onClick={() => loadReleaseIntoEditor(detailRelease)}>
                {t('policy.loadIntoEditor', { defaultValue: 'Load into editor' })}
              </Button>
            )}
            <Button variant="secondary" onClick={() => setDetailRelease(null)}>{t('common.close')}</Button>
          </div>
        ) : undefined}
      >
        {detailRelease && (
          <div className="space-y-4 text-xs">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              {[
                [t('policy.status'), t(`policy.statuses.${detailRelease.status}`, { defaultValue: detailRelease.status })],
                [t('policy.scope'), `${detailRelease.tenantId || '—'} / ${detailRelease.maisonId || '—'}${detailRelease.marketId ? ` · ${detailRelease.marketId}` : ''}${detailRelease.sellingEntityId ? ` · ${detailRelease.sellingEntityId}` : ''}${detailRelease.channel ? ` · ${detailRelease.channel}` : ''}${detailRelease.storeCode ? ` · ${detailRelease.storeCode}` : ''}`],
                [t('policy.contentHash'), detailRelease.contentHash || '—'],
                [t('policy.baselineRelease', { defaultValue: 'Baseline' }), detailRelease.baselineReleaseNo || '—'],
                [t('policy.createdBy'), detailRelease.createdBy || '—'],
                [t('policy.createdAt'), detailRelease.createdAt ? formatDateTime(detailRelease.createdAt) : '—'],
                [t('policy.validatedByLabel', { defaultValue: 'Validated by' }), detailRelease.validatedBy || '—'],
                [t('policy.approvedBy'), detailRelease.approvedBy || '—'],
                [t('policy.rejectedBy'), detailRelease.rejectedBy || '—'],
                [t('policy.activatedAt', { defaultValue: 'Activated at' }), detailRelease.activatedAt ? formatDateTime(detailRelease.activatedAt) : '—'],
                [t('policy.expiresAt'), detailRelease.expiresAt ? formatDateTime(detailRelease.expiresAt) : '—'],
                [t('policy.revokedAt', { defaultValue: 'Revoked at' }), detailRelease.revokedAt ? formatDateTime(detailRelease.revokedAt) : '—'],
              ].map(([label, value]) => (
                <div key={String(label)} className="rounded-md border border-surface-border bg-surface-subtle/40 p-2.5">
                  <div className="text-surface-muted">{label}</div>
                  <div className="mt-0.5 break-all font-medium text-surface-ink">{value}</div>
                </div>
              ))}
            </div>
            {detailRelease.rejectionReason && (
              <div className="rounded-md border border-status-error-border bg-status-error-bg p-3 text-status-error">
                <div className="font-semibold">{t('policy.rejectionReasonLabel', { defaultValue: 'Rejection reason' })}</div>
                <div className="mt-1 break-words">{detailRelease.rejectionReason}</div>
              </div>
            )}
            {detailDiff.length > 0 && (
              <div className="rounded-md border border-surface-border bg-surface-card p-3 space-y-2">
                <div className="font-semibold text-surface-ink">{t('policy.changeSummary', { defaultValue: 'Changes vs active release' })}</div>
                <div className="max-h-52 overflow-y-auto rounded-md border border-surface-border">
                  <table className="w-full text-xs">
                    <thead className="bg-surface-subtle text-surface-muted">
                      <tr>
                        <th scope="col" className="px-2.5 py-2 text-left font-medium">{t('policy.diffField', { defaultValue: 'Field' })}</th>
                        <th scope="col" className="px-2.5 py-2 text-left font-medium">{t('policy.diffBefore', { defaultValue: 'Active' })}</th>
                        <th scope="col" className="px-2.5 py-2 text-left font-medium">{t('policy.diffAfter', { defaultValue: 'Draft' })}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {detailDiff.map((item: JsonDiffItem) => (
                        <tr key={item.path} className="border-t border-surface-border/60 align-top">
                          <td className="px-2.5 py-2 font-mono text-xs break-all">{item.path}</td>
                          <td className="px-2.5 py-2 text-status-error break-all">{item.before}</td>
                          <td className="px-2.5 py-2 text-status-success break-all">{item.after}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            )}
            {detailRelease.contentJson && (
              <details className="rounded-md border border-surface-border bg-surface-subtle/30 p-3">
                <summary className="cursor-pointer font-medium text-surface-ink">{t('policy.rawContent', { defaultValue: 'Policy content JSON' })}</summary>
                <pre className="mt-2 max-h-64 overflow-auto whitespace-pre-wrap break-all font-mono text-xs text-surface-secondary">{detailRelease.contentJson}</pre>
              </details>
            )}
          </div>
        )}
      </Drawer>

      <Drawer
        open={!!historyTarget}
        onClose={() => setHistoryTarget(null)}
        title={t('policy.historyTitle', { releaseNo: historyTarget?.releaseNo || '', defaultValue: 'Approval history · {{releaseNo}}' })}
        description={historyTarget?.status ? t(`policy.statuses.${historyTarget.status}`, { defaultValue: historyTarget.status }) : undefined}
        width={640}
        footer={
          <Button variant="secondary" onClick={() => setHistoryTarget(null)}>
            {t('common.close')}
          </Button>
        }
      >
        {historyLoading ? (
          <EmptyState variant="loading" description={t('common.loading')} />
        ) : historyError ? (
          <EmptyState
            variant="error"
            description={historyError}
            onRetry={() => historyTarget && void openHistory(historyTarget)}
          />
        ) : historyRows.length === 0 ? (
          <EmptyState variant="empty" description={t('policy.historyEmpty', { defaultValue: 'No approval or lifecycle actions recorded yet.' })} />
        ) : (
          <ApprovalChainViewer
            chainId={historyTarget?.releaseNo || ''}
            steps={historySteps()}
            currentStepIndex={Math.max(0, historyRows.length - 1)}
          />
        )}
      </Drawer>
    </div>
  )
}
