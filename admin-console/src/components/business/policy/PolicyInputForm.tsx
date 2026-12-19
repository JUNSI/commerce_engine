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
  disabled?: boolean
}

const FIELD_CLASS = 'w-full px-3 py-2 rounded-lg border border-surface-border dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-surface-ink dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500 disabled:opacity-60'

export default function PolicyInputForm({ onSimulate, onReset, onChange, loading = false, disabled = false }: PolicyInputFormProps) {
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
    if (!disabled) onSimulate(input)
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
    <form onSubmit={handleSubmit} className="bg-white dark:bg-slate-900 border border-surface-border dark:border-slate-700 rounded-xl p-5 space-y-4">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        <div>
          <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="policy-tier">
            {t('policy.customerTier')}
          </label>
          <select
            id="policy-tier"
            disabled={disabled}
            value={input.customerTier}
            onChange={(e) => handleChange('customerTier', e.target.value)}
            className={FIELD_CLASS}
          >
            <option value="standard">{t('policy.tiers.standard')}</option>
            <option value="silver">{t('policy.tiers.silver')}</option>
            <option value="gold">{t('policy.tiers.gold')}</option>
            <option value="platinum">{t('policy.tiers.platinum')}</option>
          </select>
        </div>

        <div>
          <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="policy-region">
            {t('policy.region')}
          </label>
          <select
            id="policy-region"
            disabled={disabled}
            value={input.region}
            onChange={(e) => handleChange('region', e.target.value)}
            className={FIELD_CLASS}
          >
            <option value="CN">{t('policy.regions.CN')}</option>
            <option value="EU">{t('policy.regions.EU')}</option>
            <option value="US">{t('policy.regions.US')}</option>
            <option value="APAC">{t('policy.regions.APAC')}</option>
          </select>
        </div>

        <div>
          <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="policy-channel">
            {t('policy.channel')}
          </label>
          <select
            id="policy-channel"
            disabled={disabled}
            value={input.channel}
            onChange={(e) => handleChange('channel', e.target.value)}
            className={FIELD_CLASS}
          >
            <option value="web">{t('policy.channels.web')}</option>
            <option value="crc">{t('policy.channels.crc')}</option>
            <option value="retail">{t('policy.channels.retail')}</option>
          </select>
        </div>

        <div>
          <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="policy-sku">
            {t('policy.sku')}
          </label>
          <input
            id="policy-sku"
            type="text"
            disabled={disabled}
            value={input.sku}
            onChange={(e) => handleChange('sku', e.target.value)}
            placeholder="RING-001"
            className={FIELD_CLASS}
          />
        </div>

        <div>
          <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="policy-price">
            {t('policy.price')}
          </label>
          <input
            id="policy-price"
            type="number"
            min={0}
            step={0.01}
            disabled={disabled}
            value={input.price || ''}
            onChange={(e) => handleChange('price', parseFloat(e.target.value) || 0)}
            placeholder="0.00"
            className={FIELD_CLASS}
          />
        </div>

        <div>
          <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="policy-quantity">
            {t('policy.quantity')}
          </label>
          <input
            id="policy-quantity"
            type="number"
            min={1}
            step={1}
            disabled={disabled}
            value={input.quantity}
            onChange={(e) => handleChange('quantity', parseInt(e.target.value) || 1)}
            className={FIELD_CLASS}
          />
        </div>
      </div>

      <div className="flex items-center gap-3 pt-2">
        <button
          type="submit"
          disabled={loading || disabled}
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
          disabled={disabled}
          onClick={handleReset}
          className="inline-flex items-center gap-2 px-4 py-2 border border-surface-border dark:border-slate-600 text-surface-ink dark:text-slate-200 text-sm font-medium rounded-lg hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors disabled:opacity-60"
        >
          <RotateCcw className="w-4 h-4" />
          {t('common.reset')}
        </button>
      </div>
    </form>
  )
}
