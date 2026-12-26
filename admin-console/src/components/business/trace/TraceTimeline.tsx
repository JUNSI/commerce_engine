import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, Clock, AlertTriangle, HelpCircle } from 'lucide-react'
import { colors } from '@/tokens/colors'

export type TraceStatus = 'success' | 'failure' | 'pending' | 'timeout' | 'unknown'

export interface TraceEvent {
  id: string
  stage: string
  stageKey: string
  status: TraceStatus
  timestamp: string
  message?: string
  details?: Record<string, string>
}

interface TraceTimelineProps {
  events: TraceEvent[]
  currentEventId?: string
}

const statusConfig: Record<TraceStatus, { icon: React.ReactNode; color: string; bg: string }> = {
  success: {
    icon: <CheckCircle2 className="w-5 h-5" />,
    color: colors.trace.success,
    bg: 'bg-emerald-50 dark:bg-emerald-900/20',
  },
  failure: {
    icon: <XCircle className="w-5 h-5" />,
    color: colors.trace.failure,
    bg: 'bg-rose-50 dark:bg-rose-900/20',
  },
  pending: {
    icon: <Clock className="w-5 h-5" />,
    color: colors.trace.pending,
    bg: 'bg-amber-50 dark:bg-amber-900/20',
  },
  timeout: {
    icon: <AlertTriangle className="w-5 h-5" />,
    color: colors.trace.timeout,
    bg: 'bg-orange-50 dark:bg-orange-900/20',
  },
  unknown: {
    icon: <HelpCircle className="w-5 h-5" />,
    color: colors.trace.unknown,
    bg: 'bg-slate-50 dark:bg-slate-800',
  },
}

export default function TraceTimeline({ events, currentEventId }: TraceTimelineProps) {
  const { t } = useTranslation()

  if (events.length === 0) {
    return (
      <div className="bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-700 rounded-xl p-5 text-center" data-testid="trace-timeline-empty">
        <p className="text-sm text-slate-400">{t('trace.noEvents')}</p>
      </div>
    )
  }

  return (
    <div
      className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl p-5"
      role="list"
      aria-label={t('trace.timeline')}
      data-testid="trace-timeline"
    >
      <div className="space-y-0">
        {events.map((event, index) => {
          const config = statusConfig[event.status]
          const isLast = index === events.length - 1
          const isCurrent = currentEventId === event.id

          return (
            <div
              key={event.id}
              className="relative flex gap-4"
              role="listitem"
              aria-current={isCurrent ? 'step' : 'false'}
              aria-label={`${t(`trace.${event.stageKey}`) || event.stage}: ${event.status}`}
            >
              {/* Timeline line — hidden on mobile */}
              {!isLast && (
                <div className="absolute left-[19px] top-10 bottom-[-16px] w-0.5 bg-slate-200 dark:bg-slate-700 hidden sm:block" />
              )}

              {/* Icon */}
              <div
                className={`relative z-10 w-10 h-10 rounded-full flex items-center justify-center flex-shrink-0 ${config.bg}`}
                style={{ color: config.color }}
                aria-hidden="true"
              >
                {config.icon}
              </div>

              {/* Content */}
              <div className="flex-1 pb-6">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-1 sm:gap-2">
                  <h4 className="text-sm font-semibold text-slate-800 dark:text-slate-100">
                    {t(`trace.${event.stageKey}`) || event.stage}
                  </h4>
                  <span className="text-xs text-slate-400">{event.timestamp}</span>
                </div>
                {event.message && (
                  <p className="text-sm text-slate-500 mt-1">{event.message}</p>
                )}
                {/* Details — hidden on mobile, shown on desktop */}
                {event.details && (
                  <div className="mt-2 space-y-1 hidden sm:block">
                    {Object.entries(event.details).map(([key, value]) => (
                      <div key={key} className="flex gap-2 text-xs">
                        <span className="text-slate-400 min-w-[80px]">{key}:</span>
                        <span className="text-slate-600 dark:text-slate-300 font-mono">{value}</span>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>
          )
        })}
      </div>
    </div>
  )
}
