import { useId } from 'react'
import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, Clock, User, ArrowRight } from 'lucide-react'

export interface ApprovalStep {
  id: string
  role: string
  actor?: string
  status: 'pending' | 'approved' | 'rejected' | 'escalated'
  timestamp?: string
  sodBlocked?: boolean
  sodReason?: string
  rejectionReason?: string
  note?: string
}

interface ApprovalChainViewerProps {
  chainId: string
  steps: ApprovalStep[]
  currentStepIndex?: number
}

/**
 * Approval chain visualization with full ARIA support.
 * Accessible tree: list > listitem, with aria-current, aria-label, aria-describedby.
 */
export default function ApprovalChainViewer({
  chainId,
  steps,
  currentStepIndex = 0,
}: ApprovalChainViewerProps) {
  const { t } = useTranslation()
  const instanceId = useId()
  const statusLabel = (status: ApprovalStep['status']) => {
    switch (status) {
      case 'approved':
        return t('approvalChain.status.approved', { defaultValue: 'approved' })
      case 'rejected':
        return t('approvalChain.status.rejected', { defaultValue: 'rejected' })
      case 'escalated':
        return t('approvalChain.status.escalated', { defaultValue: 'escalated' })
      default:
        return t('approvalChain.status.pending', { defaultValue: 'pending' })
    }
  }

  return (
    <div
      className="bg-surface-card rounded-md border border-surface-border p-4 text-surface-ink"
      role="region"
      aria-label={t('approvalChain.ariaLabel', { chainId, defaultValue: 'Approval chain {{chainId}}' })}
    >
      <div className="flex items-center justify-between mb-3 gap-2">
        <h4 className="text-sm font-semibold text-surface-ink">
          {t('approvalChain.title', { defaultValue: 'Approval Chain' })}
        </h4>
        <span className="text-xs text-surface-muted font-mono break-all" aria-hidden="true">
          {chainId}
        </span>
      </div>

      <div className="space-y-3" role="list" aria-label={t('approvalChain.stepsLabel', { defaultValue: 'Approval steps' })}>
        {steps.map((step, idx) => {
          const isCurrent = idx === currentStepIndex
          const isFuture = idx > currentStepIndex
          const isRejected = step.status === 'rejected'
          const rejectionId = isRejected ? `${instanceId}-rejection-${chainId}-${step.id}` : undefined

          const statusIcon =
            step.status === 'approved' ? (
              <CheckCircle2 className="w-4 h-4 text-status-success" aria-hidden="true" />
            ) : step.status === 'rejected' ? (
              <XCircle className="w-4 h-4 text-status-error" aria-hidden="true" />
            ) : step.status === 'escalated' ? (
              <Clock className="w-4 h-4 text-status-warning" aria-hidden="true" />
            ) : (
              <Clock className="w-4 h-4 text-surface-muted" aria-hidden="true" />
            )

          const rowBg = step.sodBlocked
            ? 'bg-surface-subtle opacity-60'
            : isCurrent
              ? 'bg-status-info-bg border-primary-500'
              : 'bg-surface-card'

          const ariaLabel = t('approvalChain.stepAria', {
            defaultValue: '{{role}}, {{status}}{{sod}}{{rejection}}',
            role: step.role,
            status: statusLabel(step.status),
            sod: step.sodBlocked ? `, ${t('approvalChain.sodBlocked', { defaultValue: 'SoD blocked' })}` : '',
            rejection: isRejected && step.rejectionReason
              ? `, ${t('approvalChain.rejectedWithReason', { reason: step.rejectionReason, defaultValue: 'rejected: {{reason}}' })}`
              : '',
          })

          return (
            <div
              key={step.id}
              role="listitem"
              aria-current={isCurrent ? 'step' : undefined}
              aria-label={ariaLabel}
              aria-describedby={rejectionId}
              className={`flex items-center gap-3 p-2.5 rounded-md border ${rowBg} ${
                isFuture ? 'border-surface-border/60' : 'border-surface-border'
              }`}
            >
              <div className="flex-shrink-0" aria-hidden="true">
                {statusIcon}
              </div>
              <div className="flex-1 min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="text-xs font-medium text-surface-ink">
                    {t('approvalChain.step', { index: idx + 1, role: step.role, defaultValue: 'Step {{index}}: {{role}}' })}
                  </span>
                  {step.sodBlocked && (
                    <span className="text-xs text-surface-muted bg-surface-subtle px-1.5 py-0.5 rounded">
                      {t('approvalChain.sodBlocked', { defaultValue: 'SoD blocked' })}
                    </span>
                  )}
                  {isCurrent && step.status === 'pending' && (
                    <span className="text-xs text-status-info bg-status-info-bg px-1.5 py-0.5 rounded animate-pulse">
                      {t('approvalChain.awaiting', { defaultValue: 'Awaiting' })}
                    </span>
                  )}
                  {step.status === 'escalated' && (
                    <span className="text-xs text-status-warning bg-status-warning-bg px-1.5 py-0.5 rounded font-medium">
                      {t('approvalChain.escalated', { defaultValue: 'Escalated' })}
                    </span>
                  )}
                  {isRejected && (
                    <span className="text-xs text-status-error bg-status-error-bg px-1.5 py-0.5 rounded font-medium">
                      {t('approvalChain.rejected', { defaultValue: 'Rejected' })}
                    </span>
                  )}
                </div>
                {step.actor && (
                  <div className="flex flex-wrap items-center gap-1 mt-0.5">
                    <User className="w-3 h-3 text-surface-muted" aria-hidden="true" />
                    <span className="text-xs text-surface-secondary">{step.actor}</span>
                    {step.timestamp && (
                      <span className="text-xs text-surface-muted ml-1">{step.timestamp}</span>
                    )}
                  </div>
                )}
                {step.note && !(isRejected && step.rejectionReason) && (
                  <p className="text-xs text-surface-secondary mt-0.5 break-words">{step.note}</p>
                )}
                {step.sodBlocked && step.sodReason && (
                  <p className="text-xs text-surface-muted mt-0.5 break-words">{step.sodReason}</p>
                )}
                {isRejected && step.rejectionReason && (
                  <p id={rejectionId} className="text-xs text-status-error mt-0.5 font-medium break-words">
                    {t('approvalChain.reason', { reason: step.rejectionReason, defaultValue: 'Reason: {{reason}}' })}
                  </p>
                )}
              </div>
              {idx < steps.length - 1 && (
                <ArrowRight className="w-3.5 h-3.5 text-surface-muted flex-shrink-0 hidden sm:block" aria-hidden="true" />
              )}
            </div>
          )
        })}
      </div>
    </div>
  )
}
