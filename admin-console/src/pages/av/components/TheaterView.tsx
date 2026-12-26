import { useTranslation } from 'react-i18next'
import { Play } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { LabNotice, SampleDataBadge } from './SampleData'

interface Scene {
  id: string
  nameKey: string
  nameFallback: string
  descriptionKey: string
  descriptionFallback: string
  durationSec: number
}

// Static onboarding scenes. No timers, no simulated "playing" or success state.
const MOCK_SCENES: Scene[] = [
  { id: 'TH-001', nameKey: 'av.labData.theater001', nameFallback: 'Customer places order', descriptionKey: 'av.labData.theater001Desc', descriptionFallback: 'Full checkout flow from cart to order confirmation', durationSec: 15 },
  { id: 'TH-002', nameKey: 'av.labData.theater002', nameFallback: 'Payment succeeds', descriptionKey: 'av.labData.theater002Desc', descriptionFallback: 'Alipay callback and order status transition to PAID', durationSec: 10 },
  { id: 'TH-003', nameKey: 'av.labData.theater003', nameFallback: 'Inventory allocated', descriptionKey: 'av.labData.theater003Desc', descriptionFallback: 'OMS allocation and stock reservation conversion', durationSec: 12 },
  { id: 'TH-004', nameKey: 'av.labData.theater004', nameFallback: 'Order shipped', descriptionKey: 'av.labData.theater004Desc', descriptionFallback: 'Logistics update and tracking number assignment', durationSec: 8 },
]

export default function TheaterView() {
  const { t } = useTranslation()

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <LabNotice
        description={t('av.lab.theaterNotice', {
          defaultValue: 'Demo Theater is a static frontend-only reference for onboarding. Playback is not connected, no timers run, and every scene stays in the sample state.',
        })}
      />

      <Card
        title={t('av.theaterTitle', { defaultValue: 'Demo Theater' })}
        extra={<SampleDataBadge />}
      >
        <div className="space-y-3">
          {MOCK_SCENES.map((scene, index) => (
            <div
              key={scene.id}
              className="flex flex-col gap-3 sm:flex-row sm:items-center p-3 sm:p-4 bg-surface-subtle rounded-md border border-surface-border"
            >
              <div className="flex items-start gap-3 min-w-0 flex-1">
                <div className="flex-shrink-0 w-8 h-8 rounded-full bg-surface-card border border-surface-border flex items-center justify-center text-sm font-bold text-surface-secondary">
                  {index + 1}
                </div>
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-medium text-surface-ink break-words">
                      {t(scene.nameKey, { defaultValue: scene.nameFallback })}
                    </span>
                    <Badge tone="default" size="sm">
                      {t('av.lab.sampleScene', { defaultValue: 'Sample scene' })}
                    </Badge>
                    <SampleDataBadge />
                  </div>
                  <p className="text-xs text-surface-secondary mt-1 break-words">
                    {t(scene.descriptionKey, { defaultValue: scene.descriptionFallback })}
                  </p>
                </div>
              </div>
              <div className="flex items-center gap-3 shrink-0 pl-11 sm:pl-0">
                <span className="text-xs text-surface-muted font-mono whitespace-nowrap">{scene.durationSec}s</span>
                <button
                  type="button"
                  disabled
                  title={t('av.lab.theaterPlayDisabled', { defaultValue: 'Playback is not connected in this environment' })}
                  className="inline-flex items-center gap-1.5 min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-muted opacity-70 cursor-not-allowed"
                >
                  <Play className="w-3.5 h-3.5" aria-hidden="true" />
                  {t('av.lab.playDisabled', { defaultValue: 'Play (disabled)' })}
                </button>
                <span className="text-xs text-surface-muted max-w-[160px]">
                  {t('av.lab.theaterPlayDisabled', { defaultValue: 'Playback is not connected in this environment' })}
                </span>
              </div>
            </div>
          ))}
        </div>
      </Card>
    </div>
  )
}
