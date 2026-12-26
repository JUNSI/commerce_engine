import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, Clock, AlertTriangle, HelpCircle } from 'lucide-react'
import type { TraceStatus } from './traceLocalization'
import { serviceDomainLabel } from '@/utils/serviceLabel'

export type { TraceStatus } from './traceLocalization'

export interface TraceEvent {
  id: string
  stage: string
  stageKey: string
  status: TraceStatus
  timestamp: string
  message?: string
  source?: string
  referenceId?: string
  details?: Record<string, string>
}

interface TraceTimelineProps {
  events: TraceEvent[]
  currentEventId?: string
}

const statusConfig: Record<TraceStatus, {
  icon: React.ReactNode
  iconWrapClass: string
  iconClass: string
  badgeClass: string
}> = {
  success: {
    icon: <CheckCircle2 className="w-5 h-5" aria-hidden="true" />,
    iconWrapClass: 'bg-status-success-bg border-status-success-border',
    iconClass: 'text-status-success',
    badgeClass: 'bg-status-success-bg text-status-success border-status-success-border',
  },
  failure: {
    icon: <XCircle className="w-5 h-5" aria-hidden="true" />,
    iconWrapClass: 'bg-status-error-bg border-status-error-border',
    iconClass: 'text-status-error',
    badgeClass: 'bg-status-error-bg text-status-error border-status-error-border',
  },
  pending: {
    icon: <Clock className="w-5 h-5" aria-hidden="true" />,
    iconWrapClass: 'bg-status-warning-bg border-status-warning-border',
    iconClass: 'text-status-warning',
    badgeClass: 'bg-status-warning-bg text-status-warning border-status-warning-border',
  },
  timeout: {
    icon: <AlertTriangle className="w-5 h-5" aria-hidden="true" />,
    iconWrapClass: 'bg-status-warning-bg border-status-warning-border',
    iconClass: 'text-status-warning',
    badgeClass: 'bg-status-warning-bg text-status-warning border-status-warning-border',
  },
  unknown: {
    icon: <HelpCircle className="w-5 h-5" aria-hidden="true" />,
    iconWrapClass: 'bg-surface-subtle border-surface-border',
    iconClass: 'text-surface-muted',
    badgeClass: 'bg-surface-subtle text-surface-secondary border-surface-border',
  },
}

export default function TraceTimeline({ events, currentEventId }: TraceTimelineProps) {
  const { t } = useTranslation()

  if (events.length === 0) {
    return (
      <div className="bg-surface-subtle border border-surface-border rounded-md p-5 text-center">
        <p className="text-sm text-surface-muted">{t('trace.noEvents')}</p>
      </div>
    )
  }

  return (
    <div
      className="bg-surface-card border border-surface-border rounded-md p-4 sm:p-5"
      role="list"
      aria-label={t('trace.timeline')}
    >
      <div className="space-y-0">
        {events.map((event, index) => {
          const config = statusConfig[event.status] || statusConfig.unknown
          const isLast = index === events.length - 1
          const isCurrent = currentEventId === event.id
          const stageLabel = t(`trace.stages.${event.stageKey}`, { defaultValue: event.stage })
          const detailEntries = event.details ? Object.entries(event.details) : []

          return (
            <div
              key={event.id}
              className="relative flex gap-3 sm:gap-4"
              role="listitem"
              aria-current={isCurrent ? 'step' : 'false'}
              aria-label={`${stageLabel}: ${t(`trace.${event.status}`)}`}
            >
              {!isLast && (
                <div
                  className="absolute left-[19px] top-10 bottom-[-16px] w-0.5 bg-surface-border"
                  aria-hidden="true"
                />
              )}

              <div
                className={`relative z-10 w-10 h-10 rounded-full border flex items-center justify-center flex-shrink-0 ${config.iconWrapClass} ${config.iconClass}`}
                aria-hidden="true"
              >
                {config.icon}
              </div>

              <div className="flex-1 min-w-0 pb-6">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-2">
                  <div className="flex flex-wrap items-center gap-2 min-w-0">
                    <h4 className="text-sm font-semibold text-surface-ink break-words">{stageLabel}</h4>
                    <span className={`text-xs px-2 py-0.5 rounded-full font-medium border ${config.badgeClass}`}>
                      {t(`trace.${event.status}`)}
                    </span>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    {event.source && (
                      <span className="text-xs text-surface-muted break-all" title={event.source}>
                        {serviceDomainLabel(event.source, t)}
                      </span>
                    )}
                    <span className="text-xs text-surface-muted font-mono break-words">{event.timestamp}</span>
                  </div>
                </div>
                {event.message && (
                  <p className="text-sm text-surface-secondary mt-1 break-words">{event.message}</p>
                )}
                {detailEntries.length > 0 && (
                  <dl className="mt-2 space-y-1">
                    {detailEntries.map(([key, value]) => (
                      <div key={key} className="flex flex-col sm:flex-row gap-0.5 sm:gap-2 text-xs min-w-0">
                        <dt className="text-surface-muted sm:min-w-[100px] break-all">{key}:</dt>
                        <dd className="text-surface-ink font-mono break-all">{value}</dd>
                      </div>
                    ))}
                  </dl>
                )}
              </div>
            </div>
          )
        })}
      </div>
    </div>
  )
}
