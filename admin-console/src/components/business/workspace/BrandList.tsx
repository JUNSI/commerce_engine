import { useTranslation } from 'react-i18next'
import { ChevronRight } from 'lucide-react'
import Button from '@/components/ui/Button'
import StatusInline from '@/components/ui/StatusInline'
import type { BadgeTone } from '@/components/ui/Badge'

export interface Brand {
  id: string
  name: string
  logo?: string
  channels: ChannelSummary[]
  authorized: boolean
}

interface ChannelSummary {
  channel: 'web' | 'crc' | 'retail' | 'mini_program' | 'popup' | 'family'
  status: 'active' | 'inactive' | 'restricted'
}

interface BrandListProps {
  brands: Brand[]
  onSelectBrand: (id: string) => void
}

const channelTone: Record<ChannelSummary['status'], BadgeTone> = {
  active: 'success',
  restricted: 'warning',
  inactive: 'default',
}

export default function BrandList({ brands, onSelectBrand }: BrandListProps) {
  const { t } = useTranslation()

  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[640px] text-left text-sm">
        <caption className="sr-only">{t('workspace.brandListCaption', { defaultValue: 'Brands and channel authorization' })}</caption>
        <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
          <tr>
            <th scope="col" className="border-b border-surface-border px-5 py-3 text-left font-semibold">{t('workspace.brand')}</th>
            <th scope="col" className="border-b border-surface-border px-4 py-3 text-left font-semibold">{t('workspace.channel')}</th>
            <th scope="col" className="border-b border-surface-border px-4 py-3 text-left font-semibold">{t('workspace.authorization')}</th>
            <th scope="col" className="border-b border-surface-border px-5 py-3 text-right font-semibold">{t('common.actions')}</th>
          </tr>
        </thead>
        <tbody>
          {brands.map((brand) => (
            <tr key={brand.id} className="border-b border-surface-border/60 last:border-b-0 hover:bg-surface-subtle/40">
              <td className="px-5 py-3.5 font-semibold text-surface-ink">{brand.name}</td>
              <td className="px-4 py-3.5">
                <div className="flex flex-wrap items-center gap-x-5 gap-y-1.5">
                  {brand.channels.map((ch) => (
                    <StatusInline
                      key={ch.channel}
                      tone={channelTone[ch.status]}
                      label={`${t(`policy.channels.${ch.channel}`, { defaultValue: ch.channel })} · ${t(`workspace.status_${ch.status}`)}`}
                    />
                  ))}
                </div>
              </td>
              <td className="px-4 py-3.5">
                <div className="flex flex-col gap-1">
                  <StatusInline
                    tone={brand.authorized ? 'success' : 'default'}
                    label={brand.authorized ? t('workspace.authorized') : t('workspace.unauthorized', { defaultValue: 'Not authorized' })}
                  />
                  {!brand.authorized && (
                    <span className="text-xs text-surface-muted">
                      {t('workspace.unauthorizedBrandHint', { defaultValue: 'Brand is not authorized in this workspace.' })}
                    </span>
                  )}
                </div>
              </td>
              <td className="px-5 py-3.5 text-right">
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={!brand.authorized}
                  onClick={() => onSelectBrand(brand.id)}
                >
                  {t('workspace.viewCapabilities', { defaultValue: 'View capabilities' })}
                  <ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />
                </Button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
