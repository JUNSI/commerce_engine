import { AlertTriangle } from 'lucide-react'
import { useTranslation } from 'react-i18next'

interface DegradedBannerProps {
  source: string
  traceId?: string
}

export default function DegradedBanner({ source, traceId }: DegradedBannerProps) {
  const { t } = useTranslation()
  return (
    <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 mb-4 flex items-start gap-3">
      <AlertTriangle className="w-5 h-5 text-amber-600 mt-0.5 shrink-0" />
      <div className="flex-1">
        <p className="text-sm font-medium text-amber-800">
          {t('common.partialDataUnavailable')}
        </p>
        <p className="text-xs text-amber-700 mt-1">
          {source} {t('common.serviceUnavailableMsg')}
          {traceId && (
            <span className="font-mono ml-1">traceId: {traceId}</span>
          )}
        </p>
      </div>
    </div>
  )
}
