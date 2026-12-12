import { CheckCircle2, XCircle, Clock, User, ArrowRight } from 'lucide-react'

interface ApprovalStep {
  id: string
  role: string
  actor?: string
  status: 'pending' | 'approved' | 'rejected' | 'escalated'
  timestamp?: string
  sodBlocked?: boolean
  sodReason?: string
}

interface ApprovalChainViewerProps {
  chainId: string
  steps: ApprovalStep[]
  currentStepIndex?: number
}

/**
 * Approval chain visualization (RP-C6).
 * Shows SoD gray-out, countdown, and step status.
 */
export default function ApprovalChainViewer({
  chainId,
  steps,
  currentStepIndex = 0,
}: ApprovalChainViewerProps) {
  return (
    <div className="bg-white rounded-xl border border-slate-200 p-4">
      <div className="flex items-center justify-between mb-3">
        <h4 className="text-sm font-semibold text-slate-800">Approval Chain</h4>
        <span className="text-[10px] text-slate-400 font-mono">{chainId}</span>
      </div>

      <div className="space-y-3" role="list" aria-label="Approval chain steps">
        {steps.map((step, idx) => {
          const isCurrent = idx === currentStepIndex
          const isFuture = idx > currentStepIndex
          const statusLabel =
            step.status === 'approved'
              ? 'Approved'
              : step.status === 'rejected'
              ? 'Rejected'
              : step.status === 'escalated'
              ? 'Escalated'
              : 'Pending'

          const statusIcon =
            step.status === 'approved' ? (
              <CheckCircle2 className="w-4 h-4 text-emerald-500" aria-label={`${statusLabel}`} />
            ) : step.status === 'rejected' ? (
              <XCircle className="w-4 h-4 text-rose-500" aria-label={`${statusLabel}`} />
            ) : step.status === 'escalated' ? (
              <Clock className="w-4 h-4 text-amber-500" aria-label={`${statusLabel}`} />
            ) : (
              <Clock className="w-4 h-4 text-slate-300" aria-label={`${statusLabel}`} />
            )

          const rowBg = step.sodBlocked
            ? 'bg-slate-50 opacity-60'
            : isCurrent
            ? 'bg-primary-50 border-primary-200'
            : 'bg-white'

          const sodDescId = step.sodBlocked && step.sodReason ? `sod-reason-${step.id}` : undefined

          return (
            <div
              key={step.id}
              className={`flex items-center gap-3 p-2.5 rounded-lg border ${rowBg} ${
                isFuture ? 'border-slate-100' : 'border-slate-200'
              }`}
              role="listitem"
              aria-current={isCurrent ? 'step' : undefined}
              aria-describedby={sodDescId}
            >
              <div className="flex-shrink-0">{statusIcon}</div>
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2">
                  <span className="text-xs font-medium text-slate-700">
                    Step {idx + 1}: {step.role}
                  </span>
                  {step.sodBlocked && (
                    <span className="text-[10px] text-slate-400 bg-slate-100 px-1.5 py-0.5 rounded">
                      SoD blocked
                    </span>
                  )}
                  {isCurrent && step.status === 'pending' && (
                    <span className="text-[10px] text-primary-700 bg-primary-100 px-1.5 py-0.5 rounded animate-pulse">
                      Awaiting
                    </span>
                  )}
                </div>
                {step.actor && (
                  <div className="flex items-center gap-1 mt-0.5">
                    <User className="w-3 h-3 text-slate-400" />
                    <span className="text-[11px] text-slate-500">{step.actor}</span>
                    {step.timestamp && (
                      <span className="text-[10px] text-slate-400 ml-1">{step.timestamp}</span>
                    )}
                  </div>
                )}
                {step.sodBlocked && step.sodReason && (
                  <p id={sodDescId} className="text-[10px] text-slate-400 mt-0.5">{step.sodReason}</p>
                )}
              </div>
              {idx < steps.length - 1 && (
                <ArrowRight className="w-3.5 h-3.5 text-slate-300 flex-shrink-0" />
              )}
            </div>
          )
        })}
      </div>
    </div>
  )
}
