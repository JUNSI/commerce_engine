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

  const handleChange = (field: keyof PolicyInput, value: string | number) => {
    setInput((prev) => ({ ...prev, [field]: value }))
    onChange?.()
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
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
    onReset?.()
  }

  return (
    <form onSubmit={handleSubmit} className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl p-5 space-y-4">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        {/* Customer Tier */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            Customer Tier
          </label>
          <select
            value={input.customerTier}
            onChange={(e) => handleChange('customerTier', e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            <option value="standard">Standard</option>
            <option value="silver">Silver</option>
            <option value="gold">Gold</option>
            <option value="platinum">Platinum</option>
          </select>
        </div>

        {/* Region */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            Region
          </label>
          <select
            value={input.region}
            onChange={(e) => handleChange('region', e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            <option value="CN">China (CN)</option>
            <option value="EU">Europe (EU)</option>
            <option value="US">United States (US)</option>
            <option value="APAC">Asia Pacific (APAC)</option>
          </select>
        </div>

        {/* Channel */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            Channel
          </label>
          <select
            value={input.channel}
            onChange={(e) => handleChange('channel', e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            <option value="web">Web</option>
            <option value="crc">CRC</option>
            <option value="retail">Retail</option>
          </select>
        </div>

        {/* SKU */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            SKU
          </label>
          <input
            type="text"
            value={input.sku}
            onChange={(e) => handleChange('sku', e.target.value)}
            placeholder="e.g. RING-001"
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>

        {/* Price */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            Price (CNY)
          </label>
          <input
            type="number"
            min={0}
            step={0.01}
            value={input.price || ''}
            onChange={(e) => handleChange('price', parseFloat(e.target.value) || 0)}
            placeholder="0.00"
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>

        {/* Quantity */}
        <div>
          <label className="block text-xs font-medium text-slate-500 mb-1.5">
            Quantity
          </label>
          <input
            type="number"
            min={1}
            step={1}
            value={input.quantity}
            onChange={(e) => handleChange('quantity', parseInt(e.target.value) || 1)}
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>
      </div>

      {/* Actions */}
      <div className="flex items-center gap-3 pt-2">
        <button
          type="submit"
          disabled={loading}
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
          className="inline-flex items-center gap-2 px-4 py-2 border border-slate-300 dark:border-slate-600 text-slate-700 dark:text-slate-200 text-sm font-medium rounded-lg hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors"
        >
          <RotateCcw className="w-4 h-4" />
          {t('common.reset')}
        </button>
      </div>
    </form>
  )
}
