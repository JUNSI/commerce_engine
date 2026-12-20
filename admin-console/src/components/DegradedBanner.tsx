import { AlertTriangle, RefreshCw, X } from 'lucide-react'
import { useTranslation } from 'react-i18next'

interface DegradedBannerProps {
  source: string
  traceId?: string
  onRetry?: () => void
  onDismiss?: () => void
}

export default function DegradedBanner({ source, traceId, onRetry, onDismiss }: DegradedBannerProps) {
  const { t } = useTranslation()
  return (
    <div role="status" aria-live="polite" className="bg-status-warning-bg border border-status-warning-border rounded-md px-4 py-3 mb-4 flex items-start gap-3 text-status-warning">
      <AlertTriangle className="w-5 h-5 mt-0.5 shrink-0" aria-hidden="true" />
      <div className="flex-1 min-w-0">
        <p className="text-sm font-medium">{t('common.partialDataUnavailable')}</p>
        <p className="text-xs mt-1 break-words">
          {source} {t('common.serviceUnavailableMsg')}
          {traceId && <span className="font-mono ml-1">traceId: {traceId}</span>}
        </p>
      </div>
      <div className="flex items-center gap-1 shrink-0">
        {onRetry && (
          <button type="button" onClick={onRetry} className="inline-flex items-center gap-1 min-h-[36px] px-2.5 py-1.5 rounded-md text-xs font-medium hover:bg-black/5" aria-label={t('common.retry')}>
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
            <span className="hidden sm:inline">{t('common.retry')}</span>
          </button>
        )}
        {onDismiss && (
          <button type="button" onClick={onDismiss} className="inline-flex h-9 w-9 items-center justify-center rounded-md hover:bg-black/5" aria-label={t('common.close')}>
            <X className="w-4 h-4" aria-hidden="true" />
          </button>
        )}
      </div>
    </div>
  )
}
