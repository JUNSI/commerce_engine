import { useEffect, useState, useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import {
  CheckCircle, XCircle, AlertTriangle, Activity, RefreshCw,
  Shield,
  Edit2, Save, Database, History, ArrowLeftRight,
  BarChart3, Settings, Gauge, ShieldCheck, Plus, FileCode, Trash2, Play
} from 'lucide-react'
import {
  adapterApi, fieldMappingApi, callLogApi, mqApi, configEntryApi, pendingEventApi
} from '@/services/api'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Input from '@/components/ui/Input'
import Switch from '@/components/ui/Switch'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import EmptyState from '@/components/EmptyState'

/* ─── Helper: 状态Badge ─── */
function useHealthBadge(t: any) {
  return useCallback((s: string) => {
    const tone = s === 'UP' ? 'success' : s === 'DEGRADED' ? 'warning' : s === 'DISABLED' ? 'default' : 'danger'
    const label = s === 'UP' ? t('ic.statusUp') : s === 'DEGRADED' ? t('ic.statusDegraded') : s === 'DISABLED' ? t('ic.statusDisabled') : s === 'DOWN' ? t('ic.statusDown') : s
    return <Badge tone={tone}>{label}</Badge>
  }, [t])
}

function useStatusBadge(t: any) {
  return useCallback((s: string) => {
    const tone = s === 'SUCCESS' || s === 'ACTIVE' || s === 'PASS' ? 'success' : s === 'FAILED' || s === 'DOWN' ? 'danger' : 'warning'
    const label = s === 'SUCCESS' ? t('ic.statusSuccess') : s === 'FAILED' ? t('ic.statusFailed') : s === 'ACTIVE' ? t('ic.statusActive') : s === 'PASS' ? t('ic.statusSuccess') : s
    return <Badge tone={tone}>{label}</Badge>
  }, [t])
}

/* ─── 能力标签翻译 ─── */
const CAPABILITY_LABELS: Record<string, string> = {
  handoff: '订单下发',
  cancel: '订单取消',
  return: '退货处理',
  'status-normalizer': '状态标准化',
  initiate: '支付发起',
  confirm: '支付确认',
  callback: '异步回调',
  refund: '退款',
  qrcode: '二维码',
  'confirm-by-store': '门店确认',
  waybill: '运单创建',
  tracking: '物流追踪',
  pickup: '自提',
  'address-check': '地址校验',
  timeslots: '时段选择',
}

/* ─── OMS 健康趋势迷你图 ─── */
function OmsHealthTrend({ vendor }: { vendor: string }) {
  const { data: healthHistory } = useQuery({
    queryKey: ['adapterHealthHistory', vendor],
    queryFn: () => adapterApi.listHealthHistory(vendor),
    enabled: !!vendor,
  })

  const items = (healthHistory?.data || []).slice(0, 15).reverse()
  if (items.length === 0) return null

  return (
    <div className="flex items-center gap-1.5 mt-1.5">
      <span className="text-[10px] text-slate-400">{items.length}次探测:</span>
      <div className="flex items-center gap-0.5">
        {items.map((h: any, idx: number) => (
          <div
            key={idx}
            className={`w-1.5 h-3 rounded-sm ${h.result === 'PASS' ? 'bg-emerald-400' : 'bg-red-400'}`}
            title={`${h.result}: ${h.resultDetail} (${h.responseTimeMs}ms)`}
          />
        ))}
      </div>
    </div>
  )
}

/* ═══════════════════════════════════════
   OMS 切换向导（三步骤：选择→评估→确认）
   ═══════════════════════════════════════ */
function OmsSwitchWizard({ currentVendor, omsAdapters, onClose, onSwitch }: {
  currentVendor: string
  omsAdapters: any[]
  onClose: () => void
  onSwitch: (toVendor: string, reason: string) => void
}) {
  const { t } = useTranslation()
  const [step, setStep] = useState(1)
  const [targetVendor, setTargetVendor] = useState('')
  const [reason, setReason] = useState('')
  const [confirmText, setConfirmText] = useState('')
  const [checking, setChecking] = useState(false)

  const currentAdapter = omsAdapters.find((a: any) => a.vendor === currentVendor)
  const targetAdapter = omsAdapters.find((a: any) => a.vendor === targetVendor)

  const canSelectTarget = (a: any) => a.vendor !== currentVendor && a.healthStatus === 'UP' && a.active

  // 预检数据
  const { data: currentSyncSummary } = useQuery({
    queryKey: ['syncSummary', currentVendor],
    queryFn: () => adapterApi.syncSummary(currentVendor),
    enabled: !!currentVendor && step >= 2,
  })
  const { data: targetInterfaces } = useQuery({
    queryKey: ['adapterInterfaces', targetVendor],
    queryFn: () => adapterApi.listInterfaces(targetVendor),
    enabled: !!targetVendor && step >= 2,
  })
  const pendingOrders = (currentSyncSummary?.pending || 0) + (currentSyncSummary?.failed || 0) + (currentSyncSummary?.retrying || 0)
  const activeInterfaces = (targetInterfaces?.data || []).filter((i: any) => i.status === 'ACTIVE').length
  const totalInterfaces = (targetInterfaces?.data || []).length
  const precheckOk = pendingOrders === 0 && activeInterfaces > 0 && targetAdapter?.healthStatus === 'UP'

  const handleNext = () => {
    if (step === 1 && targetVendor) setStep(2)
    else if (step === 2 && reason.trim().length >= 5 && precheckOk) setStep(3)
  }

  const handleSwitch = async () => {
    if (confirmText.trim() !== t('ic.switchConfirmText')) return
    setChecking(true)
    try {
      await onSwitch(targetVendor, reason.trim())
    } finally {
      setChecking(false)
    }
  }

  const StepIndicator = () => (
    <div className="flex items-center gap-2 mb-6">
      {[1, 2, 3].map((s) => (
        <div key={s} className="flex items-center gap-2">
          <div className={`w-7 h-7 rounded-full flex items-center justify-center text-xs font-bold ${
            s === step ? 'bg-primary-600 text-white' : s < step ? 'bg-emerald-500 text-white' : 'bg-slate-200 text-slate-500'
          }`}>
            {s < step ? '✓' : s}
          </div>
          <span className={`text-xs ${s === step ? 'text-primary-700 font-medium' : 'text-slate-400'}`}>
            {s === 1 ? t('ic.stepSelectTarget') : s === 2 ? t('ic.stepImpactCheck') : t('ic.stepConfirm')}
          </span>
          {s < 3 && <div className="w-8 h-px bg-slate-200" />}
        </div>
      ))}
    </div>
  )

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50">
      <div className="bg-white rounded-xl shadow-xl w-full max-w-xl p-6 mx-4 max-h-[85vh] overflow-y-auto">
        <div className="flex items-center justify-between mb-4">
          <h3 className="text-lg font-bold text-slate-800">{t('ic.omsSwitchWizard')}</h3>
          <button onClick={onClose} className="text-slate-400 hover:text-slate-600">✕</button>
        </div>

        <StepIndicator />

        {/* 步骤1：选择目标OMS */}
        {step === 1 && (
          <div className="space-y-4">
            <div className="bg-slate-50 rounded-lg p-3 text-sm">
              <span className="text-slate-500">{t('ic.currentOms')}:</span>
              <span className="font-medium text-slate-700 ml-2">{currentAdapter?.displayName || currentVendor}</span>
              <span className="text-xs text-slate-400 ml-2">({currentAdapter?.version})</span>
            </div>
            <p className="text-sm text-slate-600">{t('ic.selectTargetOmsDesc')}</p>
            <div className="grid grid-cols-1 gap-3">
              {omsAdapters.map((a: any) => {
                const isCurrent = a.vendor === currentVendor
                const selectable = canSelectTarget(a)
                return (
                  <button
                    key={a.vendor}
                    onClick={() => selectable && setTargetVendor(a.vendor)}
                    disabled={!selectable}
                    className={`flex items-center justify-between p-3 rounded-lg border text-left transition-all ${
                      targetVendor === a.vendor
                        ? 'border-primary-400 bg-primary-50 ring-1 ring-primary-200'
                        : selectable
                        ? 'border-slate-200 hover:border-slate-300 hover:bg-slate-50'
                        : 'border-slate-100 bg-slate-50 opacity-60 cursor-not-allowed'
                    }`}
                  >
                    <div className="flex items-center gap-3">
                      <div className={`w-8 h-8 rounded-full flex items-center justify-center text-sm ${
                        a.healthStatus === 'UP' ? 'bg-emerald-100' : 'bg-amber-100'
                      }`}>
                        {a.healthStatus === 'UP' ? '✓' : '!'}
                      </div>
                      <div>
                        <div className="font-medium text-slate-800">{a.displayName || a.vendor}</div>
                        <div className="text-xs text-slate-400">{a.vendor} | {a.version} | {a.protocol}</div>
                      </div>
                    </div>
                    <div className="flex items-center gap-2">
                      {isCurrent && <Badge tone="info">{t('ic.currentRunning')}</Badge>}
                      {!a.active && <Badge tone="default">{t('ic.inactive')}</Badge>}
                      {a.healthStatus !== 'UP' && !isCurrent && <Badge tone="warning">{a.healthStatus}</Badge>}
                      {selectable && targetVendor === a.vendor && <CheckCircle className="w-5 h-5 text-primary-600" />}
                    </div>
                  </button>
                )
              })}
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <Button size="sm" variant="secondary" onClick={onClose}>{t('common.cancel')}</Button>
              <Button size="sm" variant="primary" onClick={handleNext} disabled={!targetVendor}>{t('common.next')}</Button>
            </div>
          </div>
        )}

        {/* 步骤2：影响评估 + 预检 */}
        {step === 2 && (
          <div className="space-y-4">
            <div className="bg-red-50 border border-red-200 rounded-lg p-4">
              <h4 className="text-sm font-bold text-red-700 mb-2">⚠️ {t('ic.switchRiskWarning')}</h4>
              <ul className="text-sm text-red-600 space-y-1 list-disc list-inside">
                <li>{t('ic.riskOrders')}</li>
                <li>{t('ic.riskDataSync')}</li>
                <li>{t('ic.riskDowntime')}</li>
                <li>{t('ic.riskRollback')}</li>
              </ul>
            </div>

            {/* 预检结果 */}
            <div className="bg-slate-50 rounded-lg p-4 space-y-2">
              <h4 className="text-sm font-semibold text-slate-700 mb-2">{t('ic.precheck') || 'Pre-check'}</h4>
              <div className="flex items-center justify-between text-sm">
                <span className="text-slate-500">{t('ic.pendingOrders') || 'Pending orders'}</span>
                <span className={pendingOrders === 0 ? 'text-emerald-600 font-medium' : 'text-red-600 font-medium'}>
                  {pendingOrders === 0 ? '✓ 0' : `✗ ${pendingOrders}`}
                </span>
              </div>
              <div className="flex items-center justify-between text-sm">
                <span className="text-slate-500">{t('ic.targetHealth') || 'Target OMS health'}</span>
                <span className={targetAdapter?.healthStatus === 'UP' ? 'text-emerald-600 font-medium' : 'text-red-600 font-medium'}>
                  {targetAdapter?.healthStatus === 'UP' ? '✓ UP' : `✗ ${targetAdapter?.healthStatus}`}
                </span>
              </div>
              <div className="flex items-center justify-between text-sm">
                <span className="text-slate-500">{t('ic.targetInterfaces') || 'Active interfaces'}</span>
                <span className={activeInterfaces > 0 ? 'text-emerald-600 font-medium' : 'text-red-600 font-medium'}>
                  {activeInterfaces > 0 ? `✓ ${activeInterfaces}/${totalInterfaces}` : `✗ 0/${totalInterfaces}`}
                </span>
              </div>
              {!precheckOk && (
                <p className="text-xs text-red-500 mt-1">{t('ic.precheckFailed') || 'Pre-check failed. Please resolve issues before switching.'}</p>
              )}
            </div>

            <div className="grid grid-cols-2 gap-3">
              <div className="bg-slate-50 rounded-lg p-3">
                <div className="text-xs text-slate-500 mb-1">{t('ic.fromOms')}</div>
                <div className="font-medium text-slate-800">{currentAdapter?.displayName || currentVendor}</div>
                <div className="text-xs text-slate-400">{currentAdapter?.healthStatus}</div>
              </div>
              <div className="bg-primary-50 rounded-lg p-3">
                <div className="text-xs text-primary-600 mb-1">{t('ic.toOms')}</div>
                <div className="font-medium text-slate-800">{targetAdapter?.displayName || targetVendor}</div>
                <div className="text-xs text-primary-500">{targetAdapter?.healthStatus}</div>
              </div>
            </div>

            <div>
              <label className="block text-sm font-medium text-slate-700 mb-1">
                {t('ic.switchReason')} <span className="text-red-500">*</span>
              </label>
              <textarea
                className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-primary-500"
                rows={3}
                value={reason}
                onChange={e => setReason(e.target.value)}
                placeholder={t('ic.switchPlaceholder')}
              />
              {reason.trim().length > 0 && reason.trim().length < 5 && (
                <p className="text-xs text-red-500 mt-1">{t('ic.reasonTooShort')}</p>
              )}
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <Button size="sm" variant="secondary" onClick={() => setStep(1)}>{t('common.back')}</Button>
              <Button size="sm" variant="primary" onClick={handleNext} disabled={reason.trim().length < 5 || !precheckOk}>{t('common.next')}</Button>
            </div>
          </div>
        )}

        {/* 步骤3：确认执行 */}
        {step === 3 && (
          <div className="space-y-4">
            <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 text-center">
              <div className="text-2xl mb-2">🔒</div>
              <h4 className="text-sm font-bold text-amber-800 mb-1">{t('ic.finalConfirm')}</h4>
              <p className="text-sm text-amber-700">{t('ic.finalConfirmDesc')}</p>
            </div>

            <div className="bg-slate-50 rounded-lg p-4 space-y-2 text-sm">
              <div className="flex justify-between">
                <span className="text-slate-500">{t('ic.fromOms')}</span>
                <span className="font-medium text-slate-800">{currentAdapter?.displayName || currentVendor}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-slate-500">{t('ic.toOms')}</span>
                <span className="font-medium text-primary-600">{targetAdapter?.displayName || targetVendor}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-slate-500">{t('ic.switchReason')}</span>
                <span className="font-medium text-slate-800">{reason}</span>
              </div>
            </div>

            <div>
              <label className="block text-sm font-medium text-slate-700 mb-1">
                {t('ic.typeToConfirm')} <span className="text-red-500">*</span>
              </label>
              <Input
                value={confirmText}
                onChange={(e) => setConfirmText(e.target.value)}
                placeholder={t('ic.switchConfirmText')}
                className="w-full"
              />
              {confirmText && confirmText.trim() !== t('ic.switchConfirmText') && (
                <p className="text-xs text-red-500 mt-1">{t('ic.confirmTextMismatch')}</p>
              )}
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <Button size="sm" variant="secondary" onClick={() => setStep(2)}>{t('common.back')}</Button>
              <Button
                size="sm"
                variant="primary"
                onClick={handleSwitch}
                disabled={confirmText.trim() !== t('ic.switchConfirmText') || checking}
              >
                {checking ? t('ic.switching') : t('ic.confirmSwitch')}
              </Button>
            </div>
          </div>
        )}
      </div>
    </div>
  )
}

/* ═══════════════════════════════════════
   ① 当前 OMS 状态面板（核心）
   ═══════════════════════════════════════ */
function CurrentOmsPanel({ currentVendor, onVendorChange }: { currentVendor: string; onVendorChange: (v: string) => void }) {
  const { t } = useTranslation()
  const healthBadge = useHealthBadge(t)
  const qc = useQueryClient()

  const { data: allAdaptersRes } = useQuery({ queryKey: ['adapters'], queryFn: () => adapterApi.list() })
  const allAdapters = allAdaptersRes?.data || []
  const { data: omsDetail } = useQuery({
    queryKey: ['adapterDetail', currentVendor],
    queryFn: () => adapterApi.get(currentVendor),
    enabled: !!currentVendor,
  })

  const omsAdapters = allAdapters.filter((a: any) => a.type === 'OMS')
  const current = omsDetail || {}

  // 切换向导状态
  const [showWizard, setShowWizard] = useState(false)

  // 心跳测试
  const heartbeatMut = useMutation({
    mutationFn: () => adapterApi.heartbeat(currentVendor),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['adapterDetail', currentVendor] })
      qc.invalidateQueries({ queryKey: ['adapters'] })
    },
  })

  // 启用/停用
  const toggleMut = useMutation({
    mutationFn: ({ vendor, active }: any) => adapterApi.update(vendor, { active, healthStatus: active ? 'UP' : 'DOWN' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['adapters'] }),
  })

  // 状态机展示
  const getStatusState = () => {
    if (!currentVendor) return 'disconnected'
    if (!current.active) return 'inactive'
    if (current.healthStatus === 'UP') return 'running'
    if (current.healthStatus === 'DEGRADED') return 'degraded'
    return 'error'
  }

  const state = getStatusState()
  const stateConfig: Record<string, { icon: any; title: string; desc: string; tone: string }> = {
    disconnected: { icon: Database, title: t('ic.omsNotConnected'), desc: t('ic.omsNotConnectedDesc'), tone: 'default' },
    inactive: { icon: XCircle, title: t('ic.omsInactive'), desc: t('ic.omsInactiveDesc'), tone: 'danger' },
    running: { icon: CheckCircle, title: t('ic.omsRunning'), desc: t('ic.omsRunningDesc'), tone: 'success' },
    degraded: { icon: AlertTriangle, title: t('ic.omsDegraded'), desc: t('ic.omsDegradedDesc'), tone: 'warning' },
    error: { icon: XCircle, title: t('ic.omsError'), desc: t('ic.omsErrorDesc'), tone: 'danger' },
  }
  const sc = stateConfig[state]
  const StateIcon = sc.icon

  const handleSwitch = async (toVendor: string, reason: string) => {
    try {
      await adapterApi.atomicSwitch({ fromVendor: currentVendor, toVendor, reason })
      toast.success(t('ic.switchSuccess'))
      onVendorChange(toVendor)
      qc.invalidateQueries({ queryKey: ['adapters'] })
      qc.invalidateQueries({ queryKey: ['switchHistory'] })
      setShowWizard(false)
    } catch (err: any) {
      toast.error(t('ic.switchFailed') + ': ' + (err?.response?.data?.message || err.message))
      throw err
    }
  }

  return (
    <>
      <Card>
        <div className="flex items-start justify-between">
          <div className="flex items-center gap-4">
            <div className={`w-12 h-12 rounded-full flex items-center justify-center ${
              state === 'running' ? 'bg-emerald-50' : state === 'degraded' ? 'bg-amber-50' : 'bg-slate-100'
            }`}>
              <StateIcon className={`w-6 h-6 ${
                state === 'running' ? 'text-emerald-500' : state === 'degraded' ? 'text-amber-500' : 'text-slate-400'
              }`} />
            </div>
            <div>
              <div className="flex items-center gap-2">
                <h2 className="text-lg font-bold text-slate-800">
                  {currentVendor ? current.displayName || currentVendor : t('ic.omsNotConnected')}
                </h2>
                {currentVendor && healthBadge(current.healthStatus)}
              </div>
              <p className="text-sm text-slate-500 mt-0.5">
                {currentVendor
                  ? `${t('ic.version')}: ${current.version || '-'}  |  ${t('ic.protocol')}: ${current.protocol || '-'}  |  ${t('ic.lastHeartbeat')}: ${current.lastHeartbeat ? new Date(current.lastHeartbeat).toLocaleString() : '-'}`
                  : sc.desc}
              </p>
              {currentVendor && <OmsHealthTrend vendor={currentVendor} />}
            </div>
          </div>
          <div className="flex items-center gap-2">
            {currentVendor && (
              <>
                <Button size="sm" variant="secondary" onClick={() => heartbeatMut.mutate()} disabled={heartbeatMut.isPending}>
                  <RefreshCw className="w-3.5 h-3.5 mr-1" />{t('ic.testConnection')}
                </Button>
                <Button size="sm" variant={current.active ? 'danger' : 'primary'} onClick={() => toggleMut.mutate({ vendor: currentVendor, active: !current.active })} disabled={toggleMut.isPending}>
                  {current.active ? t('ic.deactivate') : t('ic.activate')}
                </Button>
              </>
            )}
            {omsAdapters.length > 1 && (
              <Button size="sm" variant="primary" onClick={() => setShowWizard(true)}>
                <ArrowLeftRight className="w-3.5 h-3.5 mr-1" />{t('ic.initiateSwitch')}
              </Button>
            )}
          </div>
        </div>

        {/* OMS 信息展示（只读） */}
        {omsAdapters.length > 0 && (
          <div className="mt-4 pt-4 border-t border-slate-100">
            <div className="flex items-center gap-4 text-sm">
              <span className="text-slate-500">{t('ic.allOms')}:</span>
              <div className="flex items-center gap-2 flex-wrap">
                {omsAdapters.map((a: any) => (
                  <span
                    key={a.vendor}
                    className={`px-2 py-1 rounded-md text-xs font-medium ${
                      a.vendor === currentVendor
                        ? 'bg-primary-50 text-primary-700 border border-primary-200'
                        : 'bg-slate-50 text-slate-500 border border-slate-200'
                    }`}
                  >
                    {a.displayName || a.vendor}
                    {a.vendor === currentVendor && <span className="ml-1">●</span>}
                  </span>
                ))}
              </div>
              {currentVendor && (
                <span className="text-xs text-slate-400 ml-auto">
                  {t('ic.capabilities')}: {(current.capabilities || []).map((c: string) => CAPABILITY_LABELS[c] || c).join(', ')}
                </span>
              )}
            </div>
          </div>
        )}
      </Card>

      {/* OMS 切换向导 */}
      {showWizard && (
        <OmsSwitchWizard
          currentVendor={currentVendor}
          omsAdapters={omsAdapters}
          onClose={() => setShowWizard(false)}
          onSwitch={handleSwitch}
        />
      )}
    </>
  )
}

/* ═══════════════════════════════════════
   ② OMS 配置管理（可编辑）— 含结构化认证
   ═══════════════════════════════════════ */
function OmsConfigPanel({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [isEditing, setIsEditing] = useState(false)

  const { data, isLoading } = useQuery({
    queryKey: ['adapterDetail', vendor],
    queryFn: () => adapterApi.get(vendor),
    enabled: !!vendor,
  })

  const [form, setForm] = useState<any>({})
  const [authConfig, setAuthConfig] = useState<any>({})
  const [showSecret, setShowSecret] = useState(false)
  const [diffModalOpen, setDiffModalOpen] = useState(false)

  useEffect(() => {
    if (data) {
      setForm({ ...data })
      try { setAuthConfig(data.authConfigHint ? JSON.parse(data.authConfigHint) : {}) }
      catch { setAuthConfig({}) }
    }
  }, [data])

  const updateMut = useMutation({
    mutationFn: (body: any) => adapterApi.update(vendor, body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['adapterDetail', vendor] })
      qc.invalidateQueries({ queryKey: ['adapters'] })
      setIsEditing(false)
      setDiffModalOpen(false)
    },
  })

  // URL 格式校验
  const isValidUrl = (url: string) => {
    if (!url) return true
    try { new URL(url); return true } catch { return false }
  }

  const hasChanges = () => {
    const fields = ['endpointUrl', 'timeoutMs', 'retryPolicy', 'authType', 'circuitBreakerEnabled', 'circuitBreakerConfig', 'rateLimitQps', 'slaMs']
    for (const f of fields) {
      if (form[f] !== undefined && form[f] !== data?.[f]) return true
    }
    const authJson = JSON.stringify(authConfig)
    if (authJson !== (data?.authConfigHint || '{}')) return true
    return false
  }

  const buildPayload = () => {
    const payload: any = {}
    const fields = ['endpointUrl', 'timeoutMs', 'retryPolicy', 'authType', 'circuitBreakerEnabled', 'circuitBreakerConfig', 'rateLimitQps', 'slaMs']
    fields.forEach(f => {
      if (form[f] !== undefined && form[f] !== data?.[f]) payload[f] = form[f]
    })
    const authJson = JSON.stringify(authConfig)
    if (authJson !== (data?.authConfigHint || '{}')) payload.authConfigHint = authJson
    return payload
  }

  const buildDiff = () => {
    const payload = buildPayload()
    const diffs: { field: string; oldVal: string; newVal: string }[] = []
    Object.entries(payload).forEach(([field, newVal]) => {
      if (field === 'authConfigHint') {
        diffs.push({ field: t('ic.authConfig'), oldVal: t('ic.configured'), newVal: t('ic.configured') })
      } else {
        diffs.push({ field, oldVal: String(data?.[field] ?? '-'), newVal: String(newVal as any) })
      }
    })
    return diffs
  }

  const handleSave = () => {
    if (!isValidUrl(form.endpointUrl)) {
      toast.error(t('ic.urlInvalid'))
      return
    }
    const payload = buildPayload()
    if (Object.keys(payload).length > 0) {
      setDiffModalOpen(true)
    } else {
      setIsEditing(false)
    }
  }

  const confirmSave = () => {
    updateMut.mutate(buildPayload())
  }

  const handleCancelEdit = () => {
    if (hasChanges()) {
      if (!window.confirm(t('ic.unsavedChangesDesc'))) return
    }
    setIsEditing(false)
    setForm({ ...data })
    try { setAuthConfig(data.authConfigHint ? JSON.parse(data.authConfigHint) : {}) }
    catch { setAuthConfig({}) }
  }

  const InfoRow = ({ label, field, type = 'text', editable = true }: any) => (
    <div className="flex justify-between py-2 border-b border-slate-100 text-sm items-center">
      <span className="text-slate-500 w-32 shrink-0">{label}</span>
      {isEditing && editable ? (
        type === 'switch' ? (
          <Switch checked={!!form[field]} onChange={(v) => setForm((prev: any) => ({ ...prev, [field]: v }))} />
        ) : type === 'number' ? (
          <Input type="number" value={form[field] || ''} onChange={(e) => setForm((prev: any) => ({ ...prev, [field]: parseInt(e.target.value) || 0 }))} className="w-48" />
        ) : (
          <div className="w-96">
            <Input value={form[field] || ''} onChange={(e) => setForm((prev: any) => ({ ...prev, [field]: e.target.value }))} />
            {field === 'endpointUrl' && form.endpointUrl && !isValidUrl(form.endpointUrl) && (
              <p className="text-xs text-red-500 mt-1">{t('ic.urlInvalid')}</p>
            )}
          </div>
        )
      ) : (
        <span className="text-slate-800 font-medium">{field === 'circuitBreakerEnabled' ? (form[field] ? t('ic.enabled') : t('ic.disabled')) : (form[field] ?? '-')}</span>
      )}
    </div>
  )

  if (!vendor) return null
  if (isLoading) return <Card><div className="text-center py-8 text-slate-400">{t('common.loading')}</div></Card>

  const authType = form.authType || 'NONE'
  const authTypeOptions = ['NONE', 'API_KEY', 'OAUTH2']

  return (
    <Card title={t('ic.connectionConfig')} extra={
      isEditing ? (
        <div className="flex items-center gap-2">
          <Button size="sm" variant="secondary" onClick={handleCancelEdit}>{t('common.cancel')}</Button>
          <Button size="sm" variant="primary" onClick={handleSave} disabled={updateMut.isPending || !isValidUrl(form.endpointUrl)}>
            <Save className="w-3.5 h-3.5 mr-1" />{t('common.save')}
          </Button>
        </div>
      ) : (
        <Button size="sm" variant="secondary" onClick={() => setIsEditing(true)}>
          <Edit2 className="w-3.5 h-3.5 mr-1" />{t('common.edit')}
        </Button>
      )
    }>
      <div className="space-y-1">
        <InfoRow label={t('ic.endpointUrl')} field="endpointUrl" />
        <InfoRow label={t('ic.timeout')} field="timeoutMs" type="number" />
        <InfoRow label={t('ic.retryPolicy')} field="retryPolicy" />

        {/* 认证类型 — 结构化选择 */}
        <div className="flex justify-between py-2 border-b border-slate-100 text-sm items-center">
          <span className="text-slate-500 w-32 shrink-0">{t('ic.authType')}</span>
          {isEditing ? (
            <select
              value={authType}
              onChange={(e) => setForm((prev: any) => ({ ...prev, authType: e.target.value }))}
              className="border border-slate-200 rounded-lg px-3 py-1.5 text-sm w-48 focus:outline-none focus:ring-2 focus:ring-primary-500"
            >
              {authTypeOptions.map(o => <option key={o} value={o}>{o}</option>)}
            </select>
          ) : (
            <span className="text-slate-800 font-medium">{authType}</span>
          )}
        </div>

        {/* 结构化认证配置 */}
        {isEditing && authType === 'API_KEY' && (
          <div className="bg-slate-50 rounded-lg p-3 space-y-2 mt-2">
            <div className="text-xs font-medium text-slate-500 mb-1">API Key</div>
            <Input label={t('ic.apiKeyLabel')} value={authConfig.apiKey || ''} onChange={e => setAuthConfig({ ...authConfig, apiKey: e.target.value })} />
            <Input label={t('ic.apiSecretLabel')} type="password" value={authConfig.apiSecret || ''} onChange={e => setAuthConfig({ ...authConfig, apiSecret: e.target.value })} />
            <Input label={t('ic.headerNameLabel')} value={authConfig.headerName || 'X-API-Key'} onChange={e => setAuthConfig({ ...authConfig, headerName: e.target.value })} />
          </div>
        )}
        {isEditing && authType === 'OAUTH2' && (
          <div className="bg-slate-50 rounded-lg p-3 space-y-2 mt-2">
            <div className="text-xs font-medium text-slate-500 mb-1">OAuth2</div>
            <Input label={t('ic.clientIdLabel')} value={authConfig.clientId || ''} onChange={e => setAuthConfig({ ...authConfig, clientId: e.target.value })} />
            <Input label={t('ic.clientSecretLabel')} type="password" value={authConfig.clientSecret || ''} onChange={e => setAuthConfig({ ...authConfig, clientSecret: e.target.value })} />
            <Input label={t('ic.tokenUrlLabel')} value={authConfig.tokenUrl || ''} onChange={e => setAuthConfig({ ...authConfig, tokenUrl: e.target.value })} />
            <Input label={t('ic.scopeLabel')} value={authConfig.scope || ''} onChange={e => setAuthConfig({ ...authConfig, scope: e.target.value })} />
          </div>
        )}
        {!isEditing && authType !== 'NONE' && (
          <div className="bg-slate-50 rounded-lg p-3 text-xs text-slate-500 mt-2 flex items-center justify-between">
            <span>{t('ic.authConfig')}: {authConfig.apiKey || authConfig.clientId ? t('ic.configured') : t('ic.notConfigured')}</span>
            <Button size="sm" variant="ghost" onClick={() => setShowSecret(!showSecret)}>
              {showSecret ? t('ic.hideSecret') : t('ic.viewSecret')}
            </Button>
          </div>
        )}
        {!isEditing && showSecret && authType !== 'NONE' && (
          <div className="bg-slate-50 rounded-lg p-3 text-xs text-slate-600 mt-1 space-y-1">
            {authType === 'API_KEY' && (
              <>
                <div>API Key: {authConfig.apiKey || '-'}</div>
                <div>API Secret: {authConfig.apiSecret ? '••••••' : '-'}</div>
                <div>Header: {authConfig.headerName || '-'}</div>
              </>
            )}
            {authType === 'OAUTH2' && (
              <>
                <div>Client ID: {authConfig.clientId || '-'}</div>
                <div>Client Secret: {authConfig.clientSecret ? '••••••' : '-'}</div>
                <div>Token URL: {authConfig.tokenUrl || '-'}</div>
                <div>Scope: {authConfig.scope || '-'}</div>
              </>
            )}
          </div>
        )}
      </div>

      <div className="mt-6">
        <h3 className="text-sm font-semibold text-slate-700 mb-3 flex items-center gap-2">
          <Shield className="w-4 h-4 text-primary-500" />{t('ic.resilienceConfig')}
        </h3>
        <div className="space-y-1">
          <InfoRow label={t('ic.circuitBreaker')} field="circuitBreakerEnabled" type="switch" />
          <InfoRow label={t('ic.cbConfig')} field="circuitBreakerConfig" />
          <InfoRow label={t('ic.rateLimit')} field="rateLimitQps" type="number" />
          <InfoRow label={t('ic.slaTarget')} field="slaMs" type="number" />
        </div>
      </div>

      {/* Diff 预览 Modal */}
      <Modal open={diffModalOpen} title={t('ic.diffPreview')} onClose={() => setDiffModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setDiffModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" variant="primary" onClick={confirmSave} disabled={updateMut.isPending}>{t('common.confirm')}</Button>
        </div>
      }>
        <div className="space-y-2">
          {buildDiff().length === 0 ? (
            <p className="text-sm text-slate-500">{t('ic.noChanges')}</p>
          ) : (
            buildDiff().map((d, i) => (
              <div key={i} className="flex items-center gap-3 text-sm py-2 border-b border-slate-100">
                <span className="text-slate-500 w-32 shrink-0">{d.field}</span>
                <span className="text-slate-400 line-through">{d.oldVal}</span>
                <span className="text-slate-400">→</span>
                <span className="text-primary-600 font-medium">{d.newVal}</span>
              </div>
            ))
          )}
        </div>
      </Modal>
    </Card>
  )
}

/* ═══════════════════════════════════════
   ③ 字段映射配置（当前OMS）— 完整CRUD
   ═══════════════════════════════════════ */
function OmsFieldMappingPanel({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const statusBadge = useStatusBadge(t)
  const [page, setPage] = useState(0)
  const [size] = useState(10)

  const { data } = useQuery({
    queryKey: ['fieldMappings', vendor, page, size],
    queryFn: () => fieldMappingApi.list({ vendor, page, size }),
    enabled: !!vendor,
  })

  const toggleMut = useMutation({
    mutationFn: ({ id, active }: any) => fieldMappingApi.update(id, { active }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['fieldMappings', vendor] }),
  })

  const [fmModalOpen, setFmModalOpen] = useState(false)
  const [editingFm, setEditingFm] = useState<any>(null)
  const [fmForm, setFmForm] = useState<any>({})

  const saveFmMut = useMutation({
    mutationFn: (body: any) => fieldMappingApi.save(body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['fieldMappings', vendor] })
      setFmModalOpen(false)
      setEditingFm(null)
      setFmForm({})
      toast.success(t('ic.fieldMappingSaved'))
    },
  })

  const deleteFmMut = useMutation({
    mutationFn: (id: number) => fieldMappingApi.delete(id),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['fieldMappings', vendor] })
      toast.success(t('ic.fieldMappingDeleted'))
    },
  })

  const transformRuleOptions = ['NONE', 'UPPER', 'LOWER', 'TRIM', 'JSON_PARSE', 'DATE_FORMAT']

  const openFmCreate = () => {
    setEditingFm(null)
    setFmForm({ vendor, adapterType: 'OMS', status: 'ACTIVE', active: true, sortOrder: 0 })
    setFmModalOpen(true)
  }
  const openFmEdit = (row: any) => {
    setEditingFm(row)
    setFmForm({ ...row })
    setFmModalOpen(true)
  }
  const handleFmSave = () => {
    saveFmMut.mutate(fmForm)
  }

  const columns = [
    { title: t('ic.sourceField'), dataIndex: 'sourceField', key: 'sourceField' },
    { title: t('ic.targetField'), dataIndex: 'targetField', key: 'targetField' },
    { title: t('ic.transform'), dataIndex: 'transformRule', key: 'transformRule', render: (v: string) => v || '-' },
    { title: t('ic.status'), dataIndex: 'status', key: 'status', render: statusBadge },
    { title: t('ic.active'), dataIndex: 'active', key: 'active', render: (a: boolean, row: any) => (
      <Switch checked={a} disabled={toggleMut.isPending} onChange={(checked) => toggleMut.mutate({ id: row.id, active: checked })} />
    )},
    { title: t('common.actions'), key: 'actions', render: (_: any, row: any) => (
      <div className="flex items-center gap-2">
        <Button size="sm" variant="ghost" onClick={() => openFmEdit(row)}><Edit2 className="w-3.5 h-3.5" /></Button>
        <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.delete') || 'Delete', content: t('common.confirmDelete') || 'Are you sure?', onOk: () => deleteFmMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
      </div>
    )},
  ]

  if (!vendor) return null

  return (
    <>
      <Card title={t('ic.fieldMappingsTitle')} extra={
        <Button size="sm" onClick={openFmCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button>
      }>
        <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={false} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
      </Card>

      <Modal open={fmModalOpen} title={editingFm ? t('common.edit') : t('common.add')} onClose={() => setFmModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setFmModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleFmSave} disabled={saveFmMut.isPending || !fmForm.sourceField?.trim() || !fmForm.targetField?.trim()}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={`${t('ic.sourceField')} *`} value={fmForm.sourceField || ''} onChange={e => setFmForm({ ...fmForm, sourceField: e.target.value })} />
          <Input label={`${t('ic.targetField')} *`} value={fmForm.targetField || ''} onChange={e => setFmForm({ ...fmForm, targetField: e.target.value })} />
          <div>
            <label className="block text-sm font-medium text-slate-700 mb-1">{t('ic.transform')}</label>
            <select
              value={fmForm.transformRule || 'NONE'}
              onChange={e => setFmForm({ ...fmForm, transformRule: e.target.value })}
              className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-primary-500"
            >
              {transformRuleOptions.map(r => <option key={r} value={r}>{t(`ic.transformRules.${r}`)}</option>)}
            </select>
          </div>
          <Input label={t('ic.sortOrder')} type="number" value={fmForm.sortOrder || 0} onChange={e => setFmForm({ ...fmForm, sortOrder: Math.max(0, parseInt(e.target.value) || 0) })} />
          <div className="flex items-center gap-3"><Switch checked={!!fmForm.active} onChange={v => setFmForm({ ...fmForm, active: v })} /><span className="text-sm text-slate-700">{t('ic.active')}</span></div>
        </div>
      </Modal>
    </>
  )
}

/* ─── 指标趋势迷你条形图 ─── */
function MetricsBarChart({ data, color = 'bg-primary-400', label }: { data: number[]; color?: string; label: string }) {
  if (!data || data.length === 0) return null
  const max = Math.max(...data, 1)
  return (
    <div className="space-y-2">
      <div className="text-xs text-slate-500">{label}</div>
      <div className="flex items-end gap-1 h-16">
        {data.map((v, i) => (
          <div key={i} className="flex-1 flex flex-col justify-end">
            <div
              className={`w-full rounded-sm ${color} opacity-80`}
              style={{ height: `${(v / max) * 100}%`, minHeight: 2 }}
              title={`${v.toFixed(1)}`}
            />
          </div>
        ))}
      </div>
    </div>
  )
}

/* ═══════════════════════════════════════
   ④-① 接口契约（独立 Tab）— 完整CRUD + 测试
   ═══════════════════════════════════════ */
function InterfaceContractPanel({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const { data: interfaces } = useQuery({
    queryKey: ['adapterInterfaces', vendor],
    queryFn: () => adapterApi.listInterfaces(vendor),
    enabled: !!vendor,
  })

  // 接口契约 CRUD
  const [ifaceModalOpen, setIfaceModalOpen] = useState(false)
  const [editingIface, setEditingIface] = useState<any>(null)
  const [ifaceForm, setIfaceForm] = useState<any>({})

  const saveIfaceMut = useMutation({
    mutationFn: (body: any) => editingIface ? adapterApi.updateInterface(vendor, editingIface.id, body) : adapterApi.createInterface(vendor, body),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapterInterfaces', vendor] }); setIfaceModalOpen(false); setEditingIface(null); setIfaceForm({}); toast.success(t('ic.interfaceSaved')) },
  })
  const deleteIfaceMut = useMutation({
    mutationFn: (id: number) => adapterApi.deleteInterface(vendor, id),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapterInterfaces', vendor] }); toast.success(t('ic.interfaceDeleted')) },
  })

  // 接口测试
  const [testModalOpen, setTestModalOpen] = useState(false)
  const [testingIface, setTestingIface] = useState<any>(null)
  const [testBody, setTestBody] = useState('')
  const [testResult, setTestResult] = useState<any>(null)
  const testMut = useMutation({
    mutationFn: (body: any) => adapterApi.testInterface(vendor, body),
    onSuccess: (res) => { setTestResult(res); toast.success(t('ic.testCompleted')) },
    onError: (err: any) => { setTestResult({ success: false, responseBody: err?.message }); toast.error(t('ic.testFailed')) },
  })

  const openIfaceCreate = () => { setEditingIface(null); setIfaceForm({ httpMethod: 'GET', status: 'ACTIVE' }); setIfaceModalOpen(true) }
  const openIfaceEdit = (row: any) => { setEditingIface(row); setIfaceForm({ ...row }); setIfaceModalOpen(true) }
  const openTest = (iface: any) => { setTestingIface(iface); setTestBody(''); setTestResult(null); setTestModalOpen(true) }
  const handleTest = () => {
    // DELETE/PUT 危险方法二次确认
    const method = testingIface.httpMethod
    if ((method === 'DELETE' || method === 'PUT') && !window.confirm(t('ic.dangerousMethodConfirm', { method }))) {
      return
    }
    testMut.mutate({ path: testingIface.path, httpMethod: testingIface.httpMethod, requestBody: testBody })
  }

  const httpMethodOptions = ['GET', 'POST', 'PUT', 'DELETE', 'PATCH']
  const statusOptions = ['ACTIVE', 'INACTIVE']

  if (!vendor) return null

  return (
    <>
      <Card title={t('ic.interfaceContracts')} extra={
        <Button size="sm" onClick={openIfaceCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button>
      }>
        {(interfaces?.data || []).length === 0 ? (
          <EmptyState variant="empty" icon={FileCode} title={t('ic.noInterfacesRegistered')} />
        ) : (
          <div className="space-y-2">
            {(interfaces?.data || []).map((iface: any) => (
              <div key={iface.id} className="flex items-center justify-between bg-slate-50 rounded-lg p-3 text-sm">
                <div className="flex items-center gap-3">
                  <Badge tone="info" size="sm">{iface.httpMethod}</Badge>
                  <span className="font-mono text-slate-700">{iface.path}</span>
                  <span className="text-slate-500">{iface.interfaceName}</span>
                </div>
                <div className="flex items-center gap-2">
                  <Badge tone={iface.status === 'ACTIVE' ? 'success' : 'default'} size="sm">{iface.status}</Badge>
                  <Button size="sm" variant="ghost" onClick={() => openTest(iface)} title="Test"><Play className="w-3.5 h-3.5 text-primary-600" /></Button>
                  <Button size="sm" variant="ghost" onClick={() => openIfaceEdit(iface)}><Edit2 className="w-3.5 h-3.5" /></Button>
                  <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.delete'), content: t('ic.interfaceDeleteConfirm', { path: iface.path }), onOk: () => deleteIfaceMut.mutate(iface.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
                </div>
              </div>
            ))}
          </div>
        )}
      </Card>

      {/* 接口契约 Modal */}
      <Modal open={ifaceModalOpen} title={editingIface ? t('common.edit') : t('common.add')} onClose={() => setIfaceModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setIfaceModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={() => saveIfaceMut.mutate(ifaceForm)} disabled={saveIfaceMut.isPending || !ifaceForm.path || !ifaceForm.httpMethod}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <div>
            <label className="block text-sm font-medium text-slate-700 mb-1">{t('ic.httpMethod')} <span className="text-red-500">*</span></label>
            <select
              value={ifaceForm.httpMethod || 'GET'}
              onChange={e => setIfaceForm({ ...ifaceForm, httpMethod: e.target.value })}
              className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-primary-500"
            >
              {httpMethodOptions.map(m => <option key={m} value={m}>{m}</option>)}
            </select>
          </div>
          <Input label={`${t('ic.path')} *`} value={ifaceForm.path || ''} onChange={e => setIfaceForm({ ...ifaceForm, path: e.target.value })} placeholder="/orders/handoff" />
          <Input label={t('ic.interfaceName')} value={ifaceForm.interfaceName || ''} onChange={e => setIfaceForm({ ...ifaceForm, interfaceName: e.target.value })} placeholder={t('ic.orderNo')} />
          <div>
            <label className="block text-sm font-medium text-slate-700 mb-1">{t('ic.status')}</label>
            <select
              value={ifaceForm.status || 'ACTIVE'}
              onChange={e => setIfaceForm({ ...ifaceForm, status: e.target.value })}
              className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-primary-500"
            >
              {statusOptions.map(s => <option key={s} value={s}>{s}</option>)}
            </select>
          </div>
        </div>
      </Modal>

      {/* 接口测试 Modal */}
      <Modal open={testModalOpen} title={`${t('ic.testConnection')}: ${testingIface?.path}`} onClose={() => setTestModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setTestModalOpen(false)}>{t('common.close')}</Button>
          <Button size="sm" onClick={handleTest} disabled={testMut.isPending}>{testMut.isPending ? t('ic.testing') : t('ic.send')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <div className="flex items-center justify-between bg-amber-50 rounded px-2 py-1.5">
            <span className="text-xs text-amber-700 font-medium">{t('ic.sandboxNotice')}</span>
            <span className="text-xs text-emerald-600 font-medium">Real service call</span>
          </div>
          {testingIface?.httpMethod === 'POST' || testingIface?.httpMethod === 'PUT' ? (
            <div>
              <label className="block text-sm font-medium text-slate-700 mb-1">{t('ic.requestBodyJson')}</label>
              <textarea className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm font-mono focus:outline-none focus:ring-2 focus:ring-primary-500" rows={4} value={testBody} onChange={e => setTestBody(e.target.value)} placeholder='{"orderNo":"ORD001"}' />
            </div>
          ) : null}
          {testResult && (
            <div className={`rounded-lg p-3 text-sm ${testResult.success ? 'bg-emerald-50 border border-emerald-200' : 'bg-red-50 border border-red-200'}`}>
              <div className="flex items-center gap-2 mb-1">
                <Badge tone={testResult.success ? 'success' : 'danger'}>{testResult.statusCode || (testResult.success ? 'OK' : 'FAIL')}</Badge>
                <span className="text-slate-500">{testResult.durationMs}ms</span>
              </div>
              <pre className="text-xs text-slate-700 whitespace-pre-wrap break-all max-h-40 overflow-y-auto">{testResult.responseBody}</pre>
            </div>
          )}
        </div>
      </Modal>
    </>
  )
}

/* ═══════════════════════════════════════
   ④-② 同步监控（同步摘要 + 记录列表 + 指标趋势 + 操作）
   ═══════════════════════════════════════ */
function SyncMonitorPanel({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const statusBadge = useStatusBadge(t)
  const [page, setPage] = useState(0)
  const [size] = useState(10)

  const { data: summary } = useQuery({
    queryKey: ['syncSummary', vendor],
    queryFn: () => adapterApi.syncSummary(vendor),
    enabled: !!vendor,
    refetchInterval: 5000,
    refetchIntervalInBackground: false,
  })

  const { data: records } = useQuery({
    queryKey: ['syncRecords', vendor, page, size],
    queryFn: () => adapterApi.listSyncRecords(vendor, { page, size }),
    enabled: !!vendor,
    refetchInterval: 5000,
    refetchIntervalInBackground: false,
  })

  const { data: metrics } = useQuery({
    queryKey: ['adapterMetrics', vendor],
    queryFn: () => adapterApi.listMetrics(vendor),
    enabled: !!vendor,
  })

  // 重试 + 手动触发
  const retryMut = useMutation({
    mutationFn: (id: number) => adapterApi.retrySync(vendor, id),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['syncRecords', vendor] }); qc.invalidateQueries({ queryKey: ['syncSummary', vendor] }); toast.success(t('ic.retryTriggered')) },
  })
  const triggerMut = useMutation({
    mutationFn: (body: any) => adapterApi.triggerSync(vendor, body),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['syncRecords', vendor] }); qc.invalidateQueries({ queryKey: ['syncSummary', vendor] }); toast.success(t('ic.syncTriggered')) },
  })

  const [triggerModalOpen, setTriggerModalOpen] = useState(false)
  const [triggerForm, setTriggerForm] = useState({ orderNo: '', syncType: 'ORDER_PUSH' })
  const syncTypeOptions = ['ORDER_PUSH', 'CANCEL', 'RETURN', 'STATUS_SYNC']

  if (!vendor) return null

  const summaryCards = [
    { key: 'pending', label: t('ic.pendingCount') },
    { key: 'syncing', label: t('ic.syncingCount') },
    { key: 'failed', label: t('ic.failedCount') },
    { key: 'success', label: t('ic.successCount') },
    { key: 'retrying', label: t('ic.retryingCount') },
  ]

  // 指标数据反转（从早到晚）
  const metricItems = (metrics?.data || []).slice().reverse()
  const successRates = metricItems.map((m: any) => m.successRate || 0)
  const avgLatencies = metricItems.map((m: any) => m.avgLatencyMs || 0)
  const qpsList = metricItems.map((m: any) => m.qps || 0)

  return (
    <>
      <Card title={t('ic.syncMonitorTitle')} extra={
        <Button size="sm" onClick={() => setTriggerModalOpen(true)}><Plus className="w-3.5 h-3.5 mr-1" />{t('ic.triggerSync') || 'Trigger Sync'}</Button>
      }>
        <div className="space-y-6">
          {/* 同步摘要统计 */}
          <div>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('ic.syncSummary')}</h3>
            <div className="grid grid-cols-5 gap-3">
              {summaryCards.map(({ key, label }) => (
                <div key={key} className="bg-slate-50 rounded-lg p-3 text-center">
                  <div className="text-xl font-bold text-slate-800">{(summary as any)?.[key] ?? 0}</div>
                  <div className="text-xs text-slate-500 mt-1">{label}</div>
                </div>
              ))}
            </div>
            <div className="mt-2 text-right text-xs text-slate-400">
              {t('ic.totalCount')}: <span className="font-medium text-slate-600">{(summary as any)?.total ?? 0}</span>
            </div>
          </div>

          {/* 运行时指标趋势 */}
          {metricItems.length > 0 && (
            <div className="grid grid-cols-3 gap-4">
              <MetricsBarChart data={successRates} color="bg-emerald-400" label={`${t('ic.successRate')} (%)`} />
              <MetricsBarChart data={avgLatencies} color="bg-amber-400" label={`${t('ic.avgLatency')} (ms)`} />
              <MetricsBarChart data={qpsList} color="bg-sky-400" label="QPS" />
            </div>
          )}

          {/* 同步记录列表 */}
          <div>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('ic.syncRecords')}</h3>
            {(records?.data || []).length === 0 ? (
              <EmptyState variant="empty" icon={Database} title={t('ic.noSyncRecords')} />
            ) : (
              <DataTable
                columns={[
                  { title: t('ic.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
                  { title: t('ic.syncType'), dataIndex: 'syncType', key: 'syncType' },
                  { title: t('ic.status'), dataIndex: 'status', key: 'status', render: statusBadge },
                  { title: t('ic.retryCount'), dataIndex: 'retryCount', key: 'retryCount' },
                  { title: t('ic.errorMessage'), dataIndex: 'errorMessage', key: 'errorMessage', render: (v: string) => <span className="text-red-500 text-xs">{v || '-'}</span> },
                  { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
                  { title: t('common.actions'), key: 'actions', render: (_: any, row: any) => (
                    <Button size="sm" variant="secondary" disabled={retryMut.isPending || row.status === 'PENDING'} onClick={() => retryMut.mutate(row.id)}>
                      <RefreshCw className="w-3 h-3 mr-1" />{t('ic.retry') || 'Retry'}
                    </Button>
                  )},
                ]}
                dataSource={records?.data || []}
                rowKey="id"
                loading={false}
                pagination={{ current: page + 1, pageSize: size, total: records?.total || 0, onChange: (p) => setPage(p - 1) }}
              />
            )}
          </div>
        </div>
      </Card>

      {/* 手动触发同步 Modal */}
      <Modal open={triggerModalOpen} title={t('ic.triggerSync')} onClose={() => setTriggerModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setTriggerModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={() => triggerMut.mutate(triggerForm)} disabled={triggerMut.isPending || !triggerForm.orderNo || !triggerForm.syncType}>{t('common.confirm')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={`${t('ic.orderNo')} *`} value={triggerForm.orderNo} onChange={e => setTriggerForm({ ...triggerForm, orderNo: e.target.value })} placeholder="ORD20241127001" />
          <div>
            <label className="block text-sm font-medium text-slate-700 mb-1">{t('ic.syncType')} <span className="text-red-500">*</span></label>
            <select
              value={triggerForm.syncType}
              onChange={e => setTriggerForm({ ...triggerForm, syncType: e.target.value })}
              className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-primary-500"
            >
              {syncTypeOptions.map(s => <option key={s} value={s}>{t(`ic.syncTypes.${s}`)}</option>)}
            </select>
          </div>
        </div>
      </Modal>
    </>
  )
}

/* ═══════════════════════════════════════
   ⑤ OMS 治理（切换历史 + 订单对账）
   ═══════════════════════════════════════ */
function OmsGovernancePanel({ vendor }: { vendor?: string }) {
  const { t } = useTranslation()
  const statusBadge = useStatusBadge(t)
  const [activeSubTab, setActiveSubTab] = useState<'history' | 'reconcile'>('history')

  const { data: history } = useQuery({
    queryKey: ['switchHistory'],
    queryFn: () => adapterApi.listSwitchHistory(),
  })

  // 对账数据 — 后端化
  const { data: reconcileRes } = useQuery({
    queryKey: ['reconcile', vendor],
    queryFn: () => adapterApi.reconcile(vendor!, { page: 0, size: 100 }),
    enabled: activeSubTab === 'reconcile' && !!vendor,
  })
  const reconcileItems = reconcileRes || []

  const subTabs = [
    { key: 'history', label: t('ic.switchHistory'), icon: History },
    { key: 'reconcile', label: t('ic.reconcile'), icon: ShieldCheck },
  ]

  return (
    <Card title={t('ic.governance')}>
      <div className="flex items-center gap-2 mb-4 border-b border-slate-100 pb-2">
        {subTabs.map((tab) => {
          const Icon = tab.icon
          return (
            <button
              key={tab.key}
              onClick={() => setActiveSubTab(tab.key as any)}
              className={`flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-sm font-medium transition-colors ${
                activeSubTab === tab.key ? 'bg-primary-50 text-primary-700' : 'text-slate-500 hover:bg-slate-50'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />{tab.label}
            </button>
          )
        })}
      </div>

      {activeSubTab === 'history' && (
        (history?.data || []).length === 0 ? (
          <EmptyState variant="empty" icon={History} title={t('ic.noSwitchHistory')} />
        ) : (
          <div className="space-y-3">
            {(history?.data || []).map((h: any) => (
              <div key={h.id} className="flex items-start gap-3 bg-slate-50 rounded-lg p-3 text-sm">
                <div className="w-8 h-8 rounded-full bg-primary-50 flex items-center justify-center shrink-0">
                  <ArrowLeftRight className="w-4 h-4 text-primary-500" />
                </div>
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span className="font-medium text-slate-700">{h.fromVendor || t('ic.omsNotConnected')}</span>
                    <span className="text-slate-400">→</span>
                    <span className="font-medium text-slate-700">{h.toVendor}</span>
                  </div>
                  <div className="text-slate-500 mt-1">{h.reason || '-'}</div>
                  <div className="text-xs text-slate-400 mt-1">
                    {t('ic.operatedBy')}: {h.operatedBy}  |  {t('ic.switchedAt')}: {h.switchedAt ? new Date(h.switchedAt).toLocaleString() : '-'}
                  </div>
                </div>
              </div>
            ))}
          </div>
        )
      )}

      {activeSubTab === 'reconcile' && (
        !vendor ? (
          <div className="flex flex-col items-center justify-center py-8 text-slate-400">
            <ShieldCheck className="w-8 h-8 mb-2" />
            <p className="text-sm">{t('ic.omsNotConnectedDesc')}</p>
          </div>
        ) : reconcileItems.length === 0 ? (
          <EmptyState variant="empty" icon={CheckCircle} title={t('ic.allSynced')} description={t('ic.allSyncedDesc') || ''} />
        ) : (
          <DataTable
            columns={[
              { title: t('ic.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
              { title: 'CE Status', dataIndex: 'ceStatus', key: 'ceStatus', render: (v: string) => <Badge tone="info">{v}</Badge> },
              { title: 'OMS Status', dataIndex: 'omsStatus', key: 'omsStatus', render: (v: string) => statusBadge(v) },
              { title: t('ic.syncType'), dataIndex: 'syncType', key: 'syncType' },
            ]}
            dataSource={reconcileItems}
            rowKey="orderNo"
            loading={false}
          />
        )
      )}
    </Card>
  )
}

/* ═══════════════════════════════════════
   ⑥ 运行时监控（调用日志 + 队列 + DLQ）— 按OMS隔离
   ═══════════════════════════════════════ */
function RuntimeMonitorPanel({ vendor }: { vendor?: string }) {
  const { t } = useTranslation()
  const statusBadge = useStatusBadge(t)
  const [activeSubTab, setActiveSubTab] = useState<'logs' | 'queues' | 'dlq'>('logs')

  // Call Logs — 按 vendor 隔离
  const [logsPage, setLogsPage] = useState(0)
  const [logsSize] = useState(10)
  const [logDetailOpen, setLogDetailOpen] = useState(false)
  const [selectedLog, setSelectedLog] = useState<any>(null)
  const { data: callLogsRes, isLoading: logsLoading } = useQuery({
    queryKey: ['callLogs', vendor, logsPage, logsSize],
    queryFn: () => vendor ? callLogApi.listByVendor(vendor, { page: logsPage, size: logsSize }) : callLogApi.list({ page: logsPage, size: logsSize }),
    enabled: true,
  })
  const callLogs = callLogsRes?.data

  // Queue Monitor — 改用 useQuery
  const [queuePage, setQueuePage] = useState(0)
  const [queueSize] = useState(10)
  const { data: queueRes, isLoading: queueLoading, error: queueError } = useQuery({
    queryKey: ['mqQueues', queuePage, queueSize],
    queryFn: () => mqApi.queues({ page: queuePage, size: queueSize }),
    enabled: activeSubTab === 'queues',
  })
  const queueData = queueRes?.data || []
  const queueTotal = queueRes?.total || 0

  // DLQ — 调用真实 DLQ 端点（含 RabbitMQ DLX 探测 + call_log 失败回退）
  const [dlqPage, setDlqPage] = useState(0)
  const [dlqSize] = useState(10)
  const { data: dlqRes, isLoading: dlqLoading } = useQuery({
    queryKey: ['mqDlq', dlqPage, dlqSize],
    queryFn: () => mqApi.dlqs({ page: dlqPage, size: dlqSize }),
    enabled: activeSubTab === 'dlq',
  })
  const dlqData = dlqRes?.data || []
  const dlqTotal = dlqRes?.total || 0

  const subTabs = [
    { key: 'logs', label: t('menu.callLogs'), icon: Activity },
    { key: 'queues', label: t('menu.queueMonitor'), icon: Database },
    { key: 'dlq', label: t('menu.dlq'), icon: AlertTriangle },
  ]

  return (
    <Card title={t('ic.runtimeMonitorTitle')}>
      <div className="flex items-center gap-2 mb-4 border-b border-slate-100 pb-2">
        {subTabs.map((tab) => {
          const Icon = tab.icon
          return (
            <button
              key={tab.key}
              onClick={() => setActiveSubTab(tab.key as any)}
              className={`flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-sm font-medium transition-colors ${
                activeSubTab === tab.key ? 'bg-primary-50 text-primary-700' : 'text-slate-500 hover:bg-slate-50'
              }`}
            >
              <Icon className="w-3.5 h-3.5" />{tab.label}
            </button>
          )
        })}
      </div>

      {activeSubTab === 'logs' && (
        <>
          <DataTable
            columns={[
              { title: t('ic.vendor'), dataIndex: 'adapterVendor', key: 'adapterVendor' },
              { title: t('ic.type'), dataIndex: 'adapterType', key: 'adapterType' },
              { title: t('ic.method'), dataIndex: 'method', key: 'method' },
              { title: t('ic.status'), dataIndex: 'status', key: 'status', render: statusBadge },
              { title: t('ic.duration'), dataIndex: 'durationMs', key: 'durationMs', render: (v: number) => `${v}ms` },
              { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt' },
              { title: t('common.actions'), key: 'actions', render: (_: any, row: any) => (
                <Button size="sm" variant="ghost" onClick={() => { setSelectedLog(row); setLogDetailOpen(true) }}>{t('common.view')}</Button>
              )},
            ]}
            dataSource={callLogs || []} rowKey="id" loading={logsLoading}
            pagination={{ current: logsPage + 1, pageSize: logsSize, total: callLogsRes?.total || 0, onChange: (p) => setLogsPage(p - 1) }}
          />
          <Modal open={logDetailOpen} title={t('ic.logDetail')} onClose={() => setLogDetailOpen(false)} footer={
            <div className="flex justify-end">
              <Button size="sm" variant="secondary" onClick={() => setLogDetailOpen(false)}>{t('common.close')}</Button>
            </div>
          }>
            {selectedLog && (
              <div className="space-y-3 text-sm">
                <div className="grid grid-cols-2 gap-3">
                  <div className="bg-slate-50 rounded p-2"><span className="text-slate-500">{t('ic.vendor')}:</span> {selectedLog.adapterVendor}</div>
                  <div className="bg-slate-50 rounded p-2"><span className="text-slate-500">{t('ic.method')}:</span> {selectedLog.method}</div>
                  <div className="bg-slate-50 rounded p-2"><span className="text-slate-500">{t('ic.status')}:</span> {selectedLog.status}</div>
                  <div className="bg-slate-50 rounded p-2"><span className="text-slate-500">{t('ic.duration')}:</span> {selectedLog.durationMs}ms</div>
                </div>
                {selectedLog.requestBody && (
                  <div>
                    <div className="text-xs font-medium text-slate-500 mb-1">{t('ic.requestBody')}</div>
                    <pre className="bg-slate-50 rounded p-2 text-xs text-slate-700 whitespace-pre-wrap break-all max-h-32 overflow-y-auto">{selectedLog.requestBody}</pre>
                  </div>
                )}
                {selectedLog.responseBody && (
                  <div>
                    <div className="text-xs font-medium text-slate-500 mb-1">{t('ic.responseBody')}</div>
                    <pre className="bg-slate-50 rounded p-2 text-xs text-slate-700 whitespace-pre-wrap break-all max-h-32 overflow-y-auto">{selectedLog.responseBody}</pre>
                  </div>
                )}
                {selectedLog.errorMessage && (
                  <div className="bg-red-50 rounded p-2 text-red-600 text-xs">{selectedLog.errorMessage}</div>
                )}
              </div>
            )}
          </Modal>
        </>
      )}

      {activeSubTab === 'queues' && (
        <>
          {queueError && <p className="text-sm text-red-500 mb-3">{(queueError as any)?.message || t('common.failed')}</p>}
          <DataTable
            columns={[
              { title: t('ic.queueName'), dataIndex: 'name', key: 'name' },
              { title: t('ic.messages'), dataIndex: 'messages', key: 'messages', render: (v: number) => <Badge tone={v > 5000 ? 'danger' : v > 1000 ? 'warning' : 'info'}>{v}</Badge> },
              { title: t('ic.consumers'), dataIndex: 'consumers', key: 'consumers' },
              { title: t('ic.status'), dataIndex: 'status', key: 'status', render: statusBadge },
            ]}
            dataSource={queueData} rowKey="name" loading={queueLoading}
            pagination={{ current: queuePage + 1, pageSize: queueSize, total: queueTotal, onChange: (p) => setQueuePage(p - 1) }}
          />
        </>
      )}

      {activeSubTab === 'dlq' && (
        dlqData.length === 0 && !dlqLoading ? (
          <EmptyState variant="empty" icon={CheckCircle} title={t('ic.noDLQItems')} />
        ) : (
          <DataTable
            columns={[
              { title: t('oc.id'), dataIndex: 'id', key: 'id' },
              { title: t('ic.queueName'), dataIndex: 'queue', key: 'queue', render: (v: string, row: any) => (
                <div className="flex items-center gap-2">
                  <span>{v}</span>
                  {row.simulated && <Badge tone="warning" size="sm">模拟</Badge>}
                </div>
              )},
              { title: t('ic.messages'), dataIndex: 'messageCount', key: 'messageCount', render: (v: number) => <Badge tone={v > 0 ? 'danger' : 'info'}>{v}</Badge> },
              { title: t('ic.source'), dataIndex: 'source', key: 'source', render: (v: string) => <span className="text-xs text-slate-500">{v || '-'}</span> },
              { title: t('ic.error'), dataIndex: 'error', key: 'error', render: (v: string) => <span className="text-red-500 text-xs">{v || '-'}</span> },
              { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            ]}
            dataSource={dlqData} rowKey="id" loading={dlqLoading}
            pagination={{ current: dlqPage + 1, pageSize: dlqSize, total: dlqTotal, onChange: (p) => setDlqPage(p - 1) }}
          />
        )
      )}
    </Card>
  )
}

/* ═══════════════════════════════════════
   ⑥ 待处理事件监控
   ═══════════════════════════════════════ */
function PendingEventsPanel() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [page, setPage] = useState(1)
  const [statusFilter, setStatusFilter] = useState('')
  const [modalOpen, setModalOpen] = useState(false)
  const pageSize = 10

  const { data: summaryData } = useQuery({ queryKey: ['pendingEventSummary'], queryFn: () => pendingEventApi.summary() })
  const { data: eventData, isLoading } = useQuery({
    queryKey: ['pendingEvents', page, statusFilter],
    queryFn: () => pendingEventApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined }),
  })

  const createMut = useMutation({ mutationFn: (body: any) => pendingEventApi.create(body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['pendingEvents'] }); qc.invalidateQueries({ queryKey: ['pendingEventSummary'] }); toast.success(t('common.createSuccess')); setModalOpen(false) } })
  const retryMut = useMutation({ mutationFn: (id: number) => pendingEventApi.retry(id), onSuccess: () => { qc.invalidateQueries({ queryKey: ['pendingEvents'] }); qc.invalidateQueries({ queryKey: ['pendingEventSummary'] }); toast.success(t('ic.eventRetried')) } })
  const cancelMut = useMutation({ mutationFn: (id: number) => pendingEventApi.cancel(id), onSuccess: () => { qc.invalidateQueries({ queryKey: ['pendingEvents'] }); qc.invalidateQueries({ queryKey: ['pendingEventSummary'] }); toast.success(t('ic.eventCancelled')) } })

  const handleSave = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const fd = new FormData(e.currentTarget)
    const body: any = {
      eventType: fd.get('eventType') as string,
      businessKey: fd.get('businessKey') as string,
      stepName: fd.get('stepName') as string || null,
      payload: fd.get('payload') as string || null,
    }
    createMut.mutate(body)
  }

  const events = eventData?.data || []
  const total = eventData?.total || 0
  const summary = summaryData?.data || {}

  const statusTone = (s: string) => {
    switch (s) {
      case 'PENDING': return 'warning'
      case 'RETRYING': return 'info'
      case 'FAILED': return 'danger'
      case 'CANCELLED': return 'default'
      case 'SUCCESS': return 'success'
      default: return 'default'
    }
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-amber-700">{summary.pending || 0}</div><div className="text-xs text-slate-500">{t('ic.pendingEvents')}</div></Card>
        <Card className="p-0"><div className="text-xl font-bold text-blue-700">{summary.retrying || 0}</div><div className="text-xs text-slate-500">{t('ic.retryingEvents')}</div></Card>
        <Card className="p-0"><div className="text-xl font-bold text-red-700">{summary.failed || 0}</div><div className="text-xs text-slate-500">{t('ic.failedEvents')}</div></Card>
        <Card className="p-0"><div className="text-xl font-bold text-slate-600">{summary.cancelled || 0}</div><div className="text-xs text-slate-500">{t('ic.cancelledEvents')}</div></Card>
      </div>

      <div className="flex items-center gap-3">
        <select value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('ic.allStatus')}</option>
          <option value="PENDING">PENDING</option>
          <option value="RETRYING">RETRYING</option>
          <option value="FAILED">FAILED</option>
          <option value="CANCELLED">CANCELLED</option>
        </select>
        <Button size="sm" onClick={() => setModalOpen(true)}>{t('common.add')}</Button>
      </div>

      <DataTable
        columns={[
          { title: t('ic.eventId'), key: 'id', dataIndex: 'id', render: (v: number) => <span className="font-mono text-xs">{v}</span> },
          { title: t('ic.eventType'), key: 'eventType', dataIndex: 'eventType', render: (v: string) => <Badge tone="info" className="text-xs">{v}</Badge> },
          { title: t('ic.businessKey'), key: 'businessKey', dataIndex: 'businessKey', render: (v: string) => <span className="text-xs">{v}</span> },
          { title: t('ic.stepName'), key: 'stepName', dataIndex: 'stepName', render: (v: string) => <span className="text-xs text-slate-600">{v || '—'}</span> },
          { title: t('ic.status'), key: 'status', dataIndex: 'status', render: (v: string) => <Badge tone={statusTone(v)} className="text-xs">{v}</Badge> },
          { title: t('ic.retryCount'), key: 'retryCount', dataIndex: 'retryCount', render: (v: number, r: any) => <span className="text-xs">{v}/{r.maxRetry}</span> },
          { title: t('ic.failureReason'), key: 'failureReason', dataIndex: 'failureReason', render: (v: string) => <span className="text-xs text-slate-500 max-w-[150px] truncate">{v || '—'}</span> },
          { title: t('ic.nextRetryAt'), key: 'nextRetryAt', dataIndex: 'nextRetryAt', render: (v: string) => <span className="text-xs text-slate-500">{v ? v.replace('T', ' ').substring(0, 19) : '—'}</span> },
          { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => (
            <div className="flex items-center gap-1">
              {r.status === 'PENDING' && <Button size="sm" variant="secondary" onClick={() => retryMut.mutate(r.id)} disabled={retryMut.isPending}>{t('ic.retry')}</Button>}
              {(r.status === 'PENDING' || r.status === 'RETRYING') && <Button size="sm" variant="ghost" onClick={() => cancelMut.mutate(r.id)} disabled={cancelMut.isPending}>{t('common.cancel')}</Button>}
            </div>
          )},
        ]}
        dataSource={events}
        rowKey="id"
        loading={isLoading}
        pagination={{ current: page, pageSize, total, onChange: setPage }}
      />

      <Modal open={modalOpen} onClose={() => setModalOpen(false)} title={t('common.add') + ' Pending Event'}>
        <form onSubmit={handleSave} className="space-y-4 w-[400px]">
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('ic.eventType')}</label>
            <Input name="eventType" defaultValue="ORDER_CREATE" required />
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('ic.businessKey')}</label>
            <Input name="businessKey" required />
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('ic.stepName') || 'Step Name'}</label>
            <Input name="stepName" />
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">Payload (JSON)</label>
            <Input name="payload" />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
            <Button type="submit" disabled={createMut.isPending}>{t('common.save')}</Button>
          </div>
        </form>
      </Modal>
    </div>
  )
}

/* ═══════════════════════════════════════
   主页面：固定 OMS Header + Tab 内容区
   ═══════════════════════════════════════ */
export default function ICPage() {
  const { t } = useTranslation()

  // 从配置项读取当前 OMS（后端旧数据兼容：默认选中第一个启用的 OMS）
  const { data: configEntriesRes } = useQuery({ queryKey: ['configEntries'], queryFn: () => configEntryApi.list() })
  const configEntries = configEntriesRes?.data || []
  const { data: allAdaptersRes } = useQuery({ queryKey: ['adapters'], queryFn: () => adapterApi.list() })
  const allAdapters = allAdaptersRes?.data || []
  const currentOmsConfig = configEntries.find((c: any) => c.configKey === 'current.oms.vendor')
  const [currentVendor, setCurrentVendor] = useState(currentOmsConfig?.configValue || '')

  useEffect(() => {
    if (currentOmsConfig?.configValue) {
      setCurrentVendor(currentOmsConfig.configValue)
    } else if (!currentVendor && allAdapters) {
      const firstActiveOms = allAdapters.find((a: any) => a.type === 'OMS' && a.active)
      if (firstActiveOms) setCurrentVendor(firstActiveOms.vendor)
    }
  }, [currentOmsConfig, allAdapters, currentVendor])

  const qc = useQueryClient()
  const updateConfigMut = useMutation({
    mutationFn: ({ id, body }: any) => configEntryApi.update(id, body),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['configEntries'] }),
  })

  const handleVendorChange = (vendor: string) => {
    setCurrentVendor(vendor)
    if (currentOmsConfig?.id) {
      updateConfigMut.mutate({ id: currentOmsConfig.id, body: { ...currentOmsConfig, configValue: vendor } })
    }
  }

  // 页面内 Tab 状态
  const [activeInnerTab, setActiveInnerTab] = useState<'sync' | 'interfaces' | 'config' | 'runtime' | 'governance' | 'pending-events'>('sync')

  // 新增 OMS 接入
  const [createModalOpen, setCreateModalOpen] = useState(false)
  const [createForm, setCreateForm] = useState<any>({ type: 'OMS', protocol: 'HTTP', active: true })
  const createMut = useMutation({
    mutationFn: adapterApi.create,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['adapters'] })
      setCreateModalOpen(false)
      setCreateForm({ type: 'OMS', protocol: 'HTTP', active: true })
      toast.success(t('ic.createOmsAdapter'))
    },
  })

  // URL 格式校验
  const isValidUrl = (url: string) => {
    if (!url) return true
    try { new URL(url); return true } catch { return false }
  }
  // vendor 唯一性预检
  const vendorExists = (v: string) => allAdapters.some((a: any) => a.vendor === v)

  const tabs = [
    { key: 'sync', label: t('ic.tabSyncMonitor'), icon: BarChart3 },
    { key: 'interfaces', label: t('ic.tabInterfaceContracts'), icon: FileCode },
    { key: 'config', label: t('ic.tabConnectionConfig'), icon: Settings },
    { key: 'runtime', label: t('ic.tabRuntime'), icon: Gauge },
    { key: 'governance', label: t('ic.tabGovernance'), icon: ShieldCheck },
    { key: 'pending-events', label: t('ic.tabPendingEvents'), icon: Activity },
  ] as const

  return (
    <div className="space-y-6">
      <div className="flex items-start justify-end">
        <Button size="sm" onClick={() => setCreateModalOpen(true)}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')} OMS</Button>
      </div>

      {/* 固定：当前 OMS 状态面板 */}
      <CurrentOmsPanel currentVendor={currentVendor} onVendorChange={handleVendorChange} />

      {/* Tab 导航 */}
      <div className="flex items-center gap-1 border-b border-slate-200 pb-0">
        {tabs.map((tab) => {
          const Icon = tab.icon
          const isActive = activeInnerTab === tab.key
          return (
            <button
              key={tab.key}
              onClick={() => setActiveInnerTab(tab.key)}
              className={`flex items-center gap-1.5 px-4 py-2.5 text-sm font-medium border-b-2 transition-colors -mb-[1px] ${
                isActive
                  ? 'border-primary-500 text-primary-700'
                  : 'border-transparent text-slate-500 hover:text-slate-700 hover:border-slate-300'
              }`}
            >
              <Icon className="w-4 h-4" />
              {tab.label}
            </button>
          )
        })}
      </div>

      {/* Tab 内容区 */}
      <div className="space-y-6">
        {activeInnerTab === 'sync' && (
          <>
            {currentVendor && <SyncMonitorPanel vendor={currentVendor} />}
            {!currentVendor && (
              <Card>
                <div className="flex flex-col items-center justify-center py-12 text-slate-400">
                  <Database className="w-10 h-10 mb-3" />
                  <p className="text-sm">{t('ic.omsNotConnectedDesc')}</p>
                </div>
              </Card>
            )}
          </>
        )}

        {activeInnerTab === 'interfaces' && (
          <>
            {currentVendor && <InterfaceContractPanel vendor={currentVendor} />}
            {!currentVendor && (
              <Card>
                <div className="flex flex-col items-center justify-center py-12 text-slate-400">
                  <FileCode className="w-10 h-10 mb-3" />
                  <p className="text-sm">{t('ic.omsNotConnectedDesc')}</p>
                </div>
              </Card>
            )}
          </>
        )}

        {activeInnerTab === 'config' && (
          <>
            {currentVendor && <OmsConfigPanel vendor={currentVendor} />}
            {currentVendor && <OmsFieldMappingPanel vendor={currentVendor} />}
            {!currentVendor && (
              <Card>
                <div className="flex flex-col items-center justify-center py-12 text-slate-400">
                  <Database className="w-10 h-10 mb-3" />
                  <p className="text-sm">{t('ic.omsNotConnectedDesc')}</p>
                </div>
              </Card>
            )}
          </>
        )}

        {activeInnerTab === 'runtime' && (
          <>
            {currentVendor && <RuntimeMonitorPanel vendor={currentVendor} />}
            {!currentVendor && (
              <Card>
                <div className="flex flex-col items-center justify-center py-12 text-slate-400">
                  <Activity className="w-10 h-10 mb-3" />
                  <p className="text-sm">{t('ic.omsNotConnectedDesc')}</p>
                </div>
              </Card>
            )}
          </>
        )}

        {activeInnerTab === 'governance' && (
          <OmsGovernancePanel vendor={currentVendor} />
        )}

        {activeInnerTab === 'pending-events' && (
          <PendingEventsPanel />
        )}
      </div>

      {/* 新增 OMS 接入 Modal */}
      <Modal open={createModalOpen} title={t('ic.createOmsAdapter')} onClose={() => setCreateModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setCreateModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={() => createMut.mutate(createForm)} disabled={createMut.isPending || !createForm.vendor?.trim() || vendorExists(createForm.vendor) || !isValidUrl(createForm.endpointUrl)}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={`${t('ic.vendorCode')} *`} value={createForm.vendor || ''} onChange={e => setCreateForm({ ...createForm, vendor: e.target.value })} placeholder="e.g. oms-baison" />
          {createForm.vendor && vendorExists(createForm.vendor) && (
            <p className="text-xs text-red-500">{t('ic.vendorExists')}</p>
          )}
          <Input label={t('ic.displayName')} value={createForm.displayName || ''} onChange={e => setCreateForm({ ...createForm, displayName: e.target.value })} placeholder="e.g. Baison OMS" />
          <Input label={t('ic.protocol')} value={createForm.protocol || ''} onChange={e => setCreateForm({ ...createForm, protocol: e.target.value })} placeholder="HTTP, GRPC, SOAP..." />
          <Input label={t('ic.version')} value={createForm.version || ''} onChange={e => setCreateForm({ ...createForm, version: e.target.value })} placeholder="1.0" />
          <Input label={t('ic.endpointUrl')} value={createForm.endpointUrl || ''} onChange={e => setCreateForm({ ...createForm, endpointUrl: e.target.value })} placeholder="https://api.example.com" />
          {createForm.endpointUrl && !isValidUrl(createForm.endpointUrl) && (
            <p className="text-xs text-red-500">{t('ic.urlInvalid')}</p>
          )}
          <Input label={t('ic.capabilities')} value={createForm.capabilities || ''} onChange={e => setCreateForm({ ...createForm, capabilities: e.target.value })} placeholder="handoff,cancel,return" />
          <Input label={t('common.description')} value={createForm.description || ''} onChange={e => setCreateForm({ ...createForm, description: e.target.value })} />
          <div className="flex items-center gap-3"><Switch checked={!!createForm.active} onChange={v => setCreateForm({ ...createForm, active: v })} /><span className="text-sm text-slate-700">{t('ic.activeLabel')}</span></div>
        </div>
      </Modal>
    </div>
  )
}
