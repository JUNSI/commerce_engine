import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Play, RotateCcw } from 'lucide-react'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Button from '@/components/ui/Button'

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
  currency?: string
  disabledReason?: string
  /** Selectable simulation channels; extended channels are passed only when the platform gate is on. */
  channels?: string[]
}

export default function PolicyInputForm({
  onSimulate,
  onReset,
  onChange,
  loading = false,
  disabled = false,
  currency = 'CNY',
  disabledReason,
  channels = ['web', 'crc', 'retail'],
}: PolicyInputFormProps) {
  const { t } = useTranslation()
  const [input, setInput] = useState<PolicyInput>({
    customerTier: 'standard',
    region: 'CN',
    channel: 'web',
    sku: '',
    price: 0,
    quantity: 1,
  })
  const [errors, setErrors] = useState<{ sku?: string; price?: string; quantity?: string }>({})

  const handleChange = (field: keyof PolicyInput, value: string | number) => {
    setInput((prev) => ({ ...prev, [field]: value }))
    setErrors((prev) => ({ ...prev, [field]: undefined }))
    onChange?.()
  }

  const validate = () => {
    const next: { sku?: string; price?: string; quantity?: string } = {}
    if (!input.sku.trim()) next.sku = t('policy.skuRequired', { defaultValue: 'SKU is required' })
    if (!Number.isFinite(input.price) || input.price < 0) next.price = t('policy.priceInvalid', { defaultValue: 'Enter a non-negative price' })
    if (!Number.isFinite(input.quantity) || input.quantity < 1) next.quantity = t('policy.quantityInvalid', { defaultValue: 'Quantity must be at least 1' })
    setErrors(next)
    return Object.keys(next).length === 0
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    if (disabled || loading) return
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

  return (
    <form onSubmit={handleSubmit} className="bg-surface-card border border-surface-border rounded-md p-5 space-y-4" noValidate>
      {disabled && disabledReason && (
        <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
          {disabledReason}
        </div>
      )}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        <Select
          label={t('policy.customerTier')}
          id="policy-tier"
          disabled={disabled}
          value={input.customerTier}
          onChange={(value) => handleChange('customerTier', value)}
          options={[
            { value: 'standard', label: t('policy.tiers.standard') },
            { value: 'silver', label: t('policy.tiers.silver') },
            { value: 'gold', label: t('policy.tiers.gold') },
            { value: 'platinum', label: t('policy.tiers.platinum') },
          ]}
        />
        <Select
          label={t('policy.region')}
          id="policy-region"
          disabled={disabled}
          value={input.region}
          onChange={(value) => handleChange('region', value)}
          options={[
            { value: 'CN', label: t('policy.regions.CN') },
            { value: 'EU', label: t('policy.regions.EU') },
            { value: 'US', label: t('policy.regions.US') },
            { value: 'APAC', label: t('policy.regions.APAC') },
          ]}
        />
        <Select
          label={t('policy.channel')}
          id="policy-channel"
          disabled={disabled}
          value={input.channel}
          onChange={(value) => handleChange('channel', value)}
          options={channels.map((value) => ({
            value,
            label: t(`policy.channels.${value}`, { defaultValue: value }),
          }))}
        />
        <Input
          label={t('policy.sku')}
          id="policy-sku"
          disabled={disabled}
          value={input.sku}
          error={errors.sku}
          onChange={(e) => handleChange('sku', e.target.value)}
          placeholder="RING-001"
        />
        <Input
          label={t('policy.priceWithCurrency', { currency, defaultValue: `Price (${currency})` })}
          id="policy-price"
          type="number"
          min={0}
          step={0.01}
          disabled={disabled}
          value={input.price || ''}
          error={errors.price}
          onChange={(e) => handleChange('price', parseFloat(e.target.value) || 0)}
          placeholder="0.00"
        />
        <Input
          label={t('policy.quantity')}
          id="policy-quantity"
          type="number"
          min={1}
          step={1}
          disabled={disabled}
          value={input.quantity}
          error={errors.quantity}
          onChange={(e) => handleChange('quantity', parseInt(e.target.value, 10) || 1)}
        />
      </div>

      <div className="flex flex-wrap items-center gap-3 pt-2">
        <Button type="submit" loading={loading} disabled={loading || disabled}>
          {loading ? t('policy.simulating') : (
            <>
              <Play className="w-4 h-4" aria-hidden="true" />
              {t('policy.simulate')}
            </>
          )}
        </Button>
        <Button type="button" variant="secondary" disabled={disabled} onClick={handleReset}>
          <RotateCcw className="w-4 h-4" aria-hidden="true" />
          {t('common.reset')}
        </Button>
      </div>
    </form>
  )
}
