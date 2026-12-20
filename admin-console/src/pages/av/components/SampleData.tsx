import { Construction } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import Badge from '@/components/ui/Badge'

/** Row-level marker for the Lab/sample views that are not connected to backend APIs. */
export function SampleDataBadge({ className = '' }: { className?: string }) {
  const { t } = useTranslation()
  return (
    <Badge tone="warning" size="sm" className={className}>
      {t('av.lab.sampleBadge', { defaultValue: 'Sample data (not connected)' })}
    </Badge>
  )
}

interface LabNoticeProps {
  title?: string
  description: string
}

/** Consistent, dark-mode-safe notice for Lab/sample views. */
export function LabNotice({ title, description }: LabNoticeProps) {
  const { t } = useTranslation()
  return (
    <div
      role="note"
      className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-sm text-status-warning"
    >
      <Construction className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
      <div className="min-w-0">
        <p className="font-medium">
          {title || t('av.lab.noticeTitle', { defaultValue: 'Lab preview — sample data (not connected)' })}
        </p>
        <p className="text-xs mt-0.5 break-words opacity-90">{description}</p>
      </div>
    </div>
  )
}
