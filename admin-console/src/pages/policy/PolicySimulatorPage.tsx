import { useState, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { FlaskConical } from 'lucide-react'
import PolicyInputForm, { type PolicyInput } from '@/components/business/policy/PolicyInputForm'
import ResultCard, { type PolicyResult } from '@/components/business/policy/ResultCard'
import PolicyComparison from '@/components/business/policy/PolicyComparison'
import ApprovalChainViewer from '@/components/ApprovalChainViewer'

// Demo policy engine simulation
function simulatePolicy(input: PolicyInput): PolicyResult {
  const price = input.price * input.quantity

  // Gold/Platinum customers get discounts on web/crc
  if (['gold', 'platinum'].includes(input.customerTier) && ['web', 'crc'].includes(input.channel)) {
    const discountRate = input.customerTier === 'platinum' ? 0.15 : 0.10
    const tierMap: Record<string, string> = { gold: '金牌', platinum: '铂金' }
    const channelMap: Record<string, string> = { web: '官网', crc: '客户关系' }
    return {
      eligible: true,
      policyId: `DISC-${input.customerTier.toUpperCase()}-001`,
      policyName: `${tierMap[input.customerTier]}会员折扣`,
      reason: `${tierMap[input.customerTier]}客户通过${channelMap[input.channel]}渠道可享受 ${(discountRate * 100).toFixed(0)}% 折扣`,
      restriction: '限定版商品不适用',
      channelConflict: input.channel === 'crc' && input.region !== 'CN',
      matchedChannels: [input.channel],
      discountRate,
      finalPrice: price * (1 - discountRate),
    }
  }

  // Retail channel has no online discounts
  if (input.channel === 'retail') {
    return {
      eligible: false,
      policyId: 'RETAIL-001',
      policyName: '门店渠道政策',
      reason: '门店渠道不支持线上促销折扣',
      restriction: '请使用店内 POS 系统进行折扣操作',
      matchedChannels: ['retail'],
      finalPrice: price,
    }
  }

  // Standard customers: no discount
  return {
    eligible: false,
    policyId: 'BASE-001',
    policyName: '基础定价政策',
    reason: '标准定价适用 — 未匹配到促销折扣',
    restriction: '满 ¥500 免运费',
    matchedChannels: [input.channel],
    finalPrice: price,
  }
}

export default function PolicySimulatorPage() {
  const { t } = useTranslation()
  const [result, setResult] = useState<PolicyResult | null>(null)
  const [baseline, setBaseline] = useState<PolicyResult | null>(null)
  const [loading, setLoading] = useState(false)
  const [dirty, setDirty] = useState(false)
  const lastInputRef = useRef<PolicyInput | null>(null)

  const handleSimulate = (input: PolicyInput) => {
    setLoading(true)
    setDirty(false)

    // Simulate async API call
    setTimeout(() => {
      const newResult = simulatePolicy(input)

      // Save previous result as baseline if exists and input changed meaningfully
      if (result && lastInputRef.current) {
        const prev = lastInputRef.current
        const meaningfulChange =
          prev.customerTier !== input.customerTier ||
          prev.channel !== input.channel ||
          prev.region !== input.region
        if (meaningfulChange) {
          setBaseline(result)
        }
      }

      setResult(newResult)
      lastInputRef.current = input
      setLoading(false)
    }, 600)
  }

  const handleReset = () => {
    setResult(null)
    setBaseline(null)
    setDirty(false)
    lastInputRef.current = null
  }

  const handleInputChange = () => {
    if (result && !dirty) {
      setDirty(true)
    }
  }

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex items-center gap-3">
        <div className="w-10 h-10 rounded-lg bg-primary-50 dark:bg-primary-900/30 flex items-center justify-center">
          <FlaskConical className="w-5 h-5 text-primary-600" />
        </div>
        <div>
          <h1 className="text-xl font-semibold text-slate-800 dark:text-slate-100">
            {t('policy.title')}
          </h1>
          <p className="text-sm text-slate-500">
            {t('policy.subtitle')}
          </p>
        </div>
      </div>

      {/* Input Form */}
      <PolicyInputForm
        onSimulate={handleSimulate}
        onReset={handleReset}
        onChange={handleInputChange}
        loading={loading}
      />

      {/* Result */}
      {result && (
        <section data-testid="policy-result-section">
          <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
            {t('policy.result')}
          </h2>
          <ResultCard result={result} dirty={dirty} />
        </section>
      )}

      {/* Comparison */}
      {baseline && result && (
        <section data-testid="policy-comparison-section">
          <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
            {t('policy.comparisonTitle')}
          </h2>
          <PolicyComparison baseline={baseline} current={result} />
        </section>
      )}

      {/* Approval Chain Reference */}
      {result && (
        <section>
          <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
            {t('policy.approvalChain') || 'Approval Status'}
          </h2>
          <ApprovalChainViewer
            chainId={`POLICY-${result.policyId}`}
            steps={[
              { id: 'a1', role: 'Policy Owner', actor: 'System', status: 'approved', timestamp: new Date().toISOString().slice(0, 16).replace('T', ' ') },
              { id: 'a2', role: 'Compliance Review', status: result.eligible ? 'approved' : 'pending', sodBlocked: !result.eligible, sodReason: !result.eligible ? 'Awaiting eligibility confirmation' : undefined },
              { id: 'a3', role: 'Channel Admin', status: 'pending' },
            ]}
            currentStepIndex={1}
          />
        </section>
      )}
    </div>
  )
}
