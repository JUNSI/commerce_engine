import { useTranslation } from 'react-i18next'
import Badge from '@/components/ui/Badge'

export interface Brand {
  id: string
  name: string
  logo?: string
  channels: ChannelSummary[]
  authorized: boolean
}

interface ChannelSummary {
  channel: 'web' | 'crc' | 'retail'
  status: 'active' | 'inactive' | 'restricted'
}

interface BrandListProps {
  brands: Brand[]
  onSelectBrand: (id: string) => void
}

export default function BrandList({ brands, onSelectBrand }: BrandListProps) {
  const { t } = useTranslation()

  return (
    <div className="bg-surface-card border border-surface-border rounded-xl overflow-x-auto">
      <table className="w-full text-sm min-w-[640px]">
        <caption className="sr-only">{t('workspace.brandListCaption', { defaultValue: 'Brands and channel authorization' })}</caption>
        <thead className="bg-surface-subtle border-b border-surface-border">
          <tr>
            <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.brand')}</th>
            <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.channel')}</th>
            <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.authorization')}</th>
            <th scope="col" className="px-4 py-3 text-right font-medium text-surface-muted">{t('common.actions')}</th>
          </tr>
        </thead>
        <tbody>
          {brands.map((brand) => (
            <tr key={brand.id} className="border-b border-surface-border/70 hover:bg-surface-subtle/50">
              <td className="px-4 py-3 font-medium text-surface-ink">{brand.name}</td>
              <td className="px-4 py-3">
                <div className="flex flex-wrap gap-1">
                  {brand.channels.map((ch) => (
                    <Badge key={ch.channel} tone={ch.status === 'active' ? 'success' : ch.status === 'restricted' ? 'warning' : 'default'} size="sm">
                      {t(`policy.channels.${ch.channel}`, { defaultValue: ch.channel })} · {t(`workspace.status_${ch.status}`)}
                    </Badge>
                  ))}
                </div>
              </td>
              <td className="px-4 py-3">
                <Badge tone={brand.authorized ? 'success' : 'default'} size="sm">
                  {brand.authorized ? t('workspace.authorized') : t('workspace.unauthorized', { defaultValue: 'Not authorized' })}
                </Badge>
                {!brand.authorized && (
                  <div className="text-xs text-surface-muted mt-1">{t('workspace.unauthorizedBrandHint', { defaultValue: 'Brand is not authorized in this workspace.' })}</div>
                )}
              </td>
              <td className="px-4 py-3 text-right">
                <button
                  type="button"
                  disabled={!brand.authorized}
                  onClick={() => onSelectBrand(brand.id)}
                  className="min-h-[36px] px-3 py-1.5 rounded-lg border border-surface-border text-xs font-medium text-status-info hover:bg-surface-subtle disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  {t('workspace.viewCapabilities', { defaultValue: 'View capabilities' })}
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
