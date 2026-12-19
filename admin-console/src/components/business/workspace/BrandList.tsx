import { Fragment, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, ChevronRight } from 'lucide-react'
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
  const [expanded, setExpanded] = useState<Record<string, boolean>>({})

  const toggle = (id: string) => {
    setExpanded(prev => ({ ...prev, [id]: !prev[id] }))
  }

  return (
    <div className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl overflow-hidden">
      <table className="w-full text-sm">
        <thead className="bg-slate-50 dark:bg-slate-800 border-b border-slate-200 dark:border-slate-700">
          <tr>
            <th className="px-4 py-3 text-left font-medium text-slate-500 w-8"></th>
            <th className="px-4 py-3 text-left font-medium text-slate-500">{t('workspace.brand')}</th>
            <th className="px-4 py-3 text-left font-medium text-slate-500">{t('workspace.channel')}</th>
            <th className="px-4 py-3 text-left font-medium text-slate-500">{t('workspace.authorization')}</th>
          </tr>
        </thead>
        <tbody>
          {brands.map((brand) => (
            <Fragment key={brand.id}>
              <tr
                className={`border-b border-slate-100 dark:border-slate-800 hover:bg-slate-50 dark:hover:bg-slate-800/50 cursor-pointer ${!brand.authorized ? 'opacity-50' : ''}`}
                onClick={() => onSelectBrand(brand.id)}
              >
                <td className="px-4 py-3">
                  <button
                    onClick={(e) => {
                      e.stopPropagation()
                      toggle(brand.id)
                    }}
                    className="p-1 rounded hover:bg-slate-200 dark:hover:bg-slate-700"
                  >
                    {expanded[brand.id] ? <ChevronDown className="w-4 h-4" /> : <ChevronRight className="w-4 h-4" />}
                  </button>
                </td>
                <td className="px-4 py-3 font-medium text-slate-800 dark:text-slate-100">{brand.name}</td>
                <td className="px-4 py-3">
                  <div className="flex gap-1">
                    {brand.channels.map((ch) => (
                      <Badge key={ch.channel} tone={ch.status === 'active' ? 'success' : ch.status === 'restricted' ? 'warning' : 'default'}>
                        {ch.channel} · {t(`workspace.status_${ch.status}`)}
                      </Badge>
                    ))}
                  </div>
                </td>
                <td className="px-4 py-3">
                  <Badge tone={brand.authorized ? 'success' : 'default'}>
                    {brand.authorized ? t('workspace.authorized') : t('workspace.disabled')}
                  </Badge>
                </td>
              </tr>
              {expanded[brand.id] && (
                <tr className="bg-slate-50/50 dark:bg-slate-800/30">
                  <td colSpan={4} className="px-4 py-3">
                    <div className="ml-8 space-y-1 text-xs text-slate-500">
                      {brand.channels.map((ch) => (
                        <div key={ch.channel} className="flex justify-between py-1">
                          <span className="capitalize">{ch.channel}</span>
                          <span className={ch.status === 'active' ? 'text-emerald-600' : ch.status === 'restricted' ? 'text-amber-600' : 'text-slate-400'}>
                            {t(`workspace.status_${ch.status}`)}
                          </span>
                        </div>
                      ))}
                    </div>
                  </td>
                </tr>
              )}
            </Fragment>
          ))}
        </tbody>
      </table>
    </div>
  )
}
