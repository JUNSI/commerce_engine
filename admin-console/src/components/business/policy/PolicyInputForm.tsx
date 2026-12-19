import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Play, RotateCcw } from 'lucide-react'

export interface PolicyInput {
  customerTier: string
  region: string
  channel: string
  sku: string
  price: number
  quantity: number
}

interface PolicyInputFormProps {
  onSimulate: (input: PolicyInput) => void
  onReset?: () => void
  onChange?: () => void
  loading?: boolean
}

export default function PolicyInputForm({ onSimulate, onReset, onChange, loading = false }: PolicyInputFormProps) {
  const { t } = useTranslation()
  const [input, setInput] = useState<PolicyInput>({
    customerTier: 'standard',
    region: 'CN',
    channel: 'web',
    sku: '',
    price: 0,
    quantity: 1,
  })
  const [errors, setErrors] = useState<Record<string, string>>({})

  const validate = (): boolean => {
    const next: Record<string, string> = {}
    if (input.price <= 0) next.price = t('policy.validationPricePositive')
    if (input.quantity < 1) next.quantity = t('policy.validationQtyMin')
    setErrors(next)
    return Object.keys(next).length === 0
  }

  const handleChange = (field: keyof PolicyInput, value: string | number) => {
    setInput((prev) => ({ ...prev, [field]: value }))
    setErrors((prev) => { const n = { ...prev }; delete n[field]; return n })
    onChange?.()
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    if (!validate()) return
    onSimulate(input)
  }

  const handleReset = () => {
    setInput({
      customerTier: 'standard',
      region: 'CN',
      channel: 'web',
      sku: '',
      price: 0,
      quantity: 1,
    })
    setErrors({})
    onReset?.()
  }

  const tierOptions = [
    { value: 'standard', label: t('policy.standard') },
    { value: 'silver', label: t('policy.silver') },
    { value: 'gold', label: t('policy.gold') },
    { value: 'platinum', label: t('policy.platinum') },
  ]

  const regionOptions = [
    { value: 'CN', label: t('policy.china') },
    { value: 'EU', label: t('policy.europe') },
    { value: 'US', label: t('policy.us') },
    { value: 'APAC', label: t('policy.apac') },
  ]

  const channelOptions = [
    { value: 'web', label: t('policy.web') },
    { value: 'crc', label: t('policy.crc') },
    { value: 'retail', label: t('policy.retail') },
  ]

  return (
    <form onSubmit={handleSubmit} className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl p-5 space-y-4">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        {/* Customer Tier */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            {t('policy.customerTier')}
          </label>
          <select
            value={input.customerTier}
            onChange={(e) => handleChange('customerTier', e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            {tierOptions.map(opt => <option key={opt.value} value={opt.value}>{opt.label}</option>)}
          </select>
        </div>

        {/* Region */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            {t('policy.region')}
          </label>
          <select
            value={input.region}
            onChange={(e) => handleChange('region', e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            {regionOptions.map(opt => <option key={opt.value} value={opt.value}>{opt.label}</option>)}
          </select>
        </div>

        {/* Channel */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            {t('policy.channel')}
          </label>
          <select
            value={input.channel}
            onChange={(e) => handleChange('channel', e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            {channelOptions.map(opt => <option key={opt.value} value={opt.value}>{opt.label}</option>)}
          </select>
        </div>

        {/* SKU */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            {t('policy.sku')}
          </label>
          <input
            type="text"
            value={input.sku}
            onChange={(e) => handleChange('sku', e.target.value)}
            placeholder={t('policy.skuPlaceholder')}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>

        {/* Price */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            {t('policy.price')}
          </label>
          <input
            type="number"
            min={0}
            step={0.01}
            value={input.price || ''}
            onChange={(e) => handleChange('price', parseFloat(e.target.value) || 0)}
            placeholder={t('policy.pricePlaceholder')}
            data-testid="policy-price-input"
            className={`w-full px-3 py-2 rounded-lg border text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500 ${
              errors.price ? 'border-red-300 dark:border-red-700 focus:ring-red-500' : 'border-slate-300 dark:border-slate-600'
            } bg-white dark:bg-slate-800`}
          />
          {errors.price && <p className="mt-1 text-xs text-red-600" data-testid="policy-price-error">{errors.price}</p>}
        </div>

        {/* Quantity */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            {t('policy.quantity')}
          </label>
          <input
            type="number"
            min={1}
            step={1}
            value={input.quantity}
            onChange={(e) => handleChange('quantity', parseInt(e.target.value) || 1)}
            data-testid="policy-quantity-input"
            className={`w-full px-3 py-2 rounded-lg border text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500 ${
              errors.quantity ? 'border-red-300 dark:border-red-700 focus:ring-red-500' : 'border-slate-300 dark:border-slate-600'
            } bg-white dark:bg-slate-800`}
          />
          {errors.quantity && <p className="mt-1 text-xs text-red-600" data-testid="policy-quantity-error">{errors.quantity}</p>}
        </div>
      </div>

      {/* Actions */}
      <div className="flex items-center gap-3 pt-2">
        <button
          type="submit"
          disabled={loading}
          data-testid="policy-simulate-btn"
          className="inline-flex items-center gap-2 px-4 py-2 bg-primary-600 hover:bg-primary-700 disabled:bg-primary-300 text-white text-sm font-medium rounded-lg transition-colors"
        >
          {loading ? (
            <>
              <span className="w-4 h-4 border-2 border-white/30 border-t-white rounded-full animate-spin" />
              {t('policy.simulating')}
            </>
          ) : (
            <>
              <Play className="w-4 h-4" />
              {t('policy.simulate')}
            </>
          )}
        </button>
        <button
          type="button"
          onClick={handleReset}
          data-testid="policy-reset-btn"
          className="inline-flex items-center gap-2 px-4 py-2 border border-slate-300 dark:border-slate-600 text-slate-700 dark:text-slate-200 text-sm font-medium rounded-lg hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors"
        >
          <RotateCcw className="w-4 h-4" />
          {t('common.reset')}
        </button>
      </div>
    </form>
  )
}
