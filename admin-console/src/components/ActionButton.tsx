import { useId, useState } from 'react'
import { Loader2, AlertCircle, RefreshCw } from 'lucide-react'

interface ActionButtonProps {
  label: string
  onClick?: () => void
  disabled?: boolean
  disabledReason?: string
  conflict?: boolean
  conflictReason?: string
  loading?: boolean
  variant?: 'primary' | 'danger' | 'ghost'
  size?: 'sm' | 'md'
  type?: 'button' | 'submit'
}

/**
 * ActionButton with explicit normal/disabled/conflict/loading states.
 */
export default function ActionButton({
  label,
  onClick,
  disabled = false,
  disabledReason,
  conflict = false,
  conflictReason,
  loading = false,
  variant = 'primary',
  size = 'md',
  type = 'button',
}: ActionButtonProps) {
  const [showTooltip, setShowTooltip] = useState(false)
  const tooltipId = useId()
  const base = size === 'sm'
    ? 'min-h-[36px] sm:min-h-[32px] px-2.5 py-1 text-xs rounded-md'
    : 'min-h-[40px] px-4 py-1.5 text-sm rounded-md'
  const variantClass = conflict
    ? 'bg-status-error-bg text-status-error border border-status-error-border hover:opacity-90'
    : disabled
    ? 'bg-surface-subtle text-surface-disabled cursor-not-allowed border border-surface-border'
    : variant === 'primary'
    ? 'bg-primary-700 text-white hover:bg-primary-800'
    : variant === 'danger'
    ? 'bg-status-error-solid text-white hover:opacity-90'
    : 'bg-surface-card text-surface-ink border border-surface-border hover:bg-surface-subtle'
  const isClickable = !disabled && !loading && !conflict
  const tooltip = conflict ? (conflictReason || disabledReason) : disabledReason

  return (
    <div
      className="relative inline-block"
      onMouseEnter={() => setShowTooltip(true)}
      onMouseLeave={() => setShowTooltip(false)}
      onFocus={() => setShowTooltip(true)}
      onBlur={() => setShowTooltip(false)}
    >
      <button
        type={type}
        onClick={isClickable ? onClick : undefined}
        disabled={disabled || loading}
        aria-disabled={!isClickable || undefined}
        aria-busy={loading || undefined}
        aria-describedby={tooltip ? tooltipId : undefined}
        title={tooltip || undefined}
        className={`inline-flex items-center gap-1.5 font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${base} ${variantClass}`}
      >
        {loading && <Loader2 className="w-3.5 h-3.5 animate-spin" aria-hidden="true" />}
        {conflict && <AlertCircle className="w-3.5 h-3.5" aria-hidden="true" />}
        <span>{label}</span>
      </button>
      {showTooltip && tooltip && (
        <div id={tooltipId} role="tooltip" className="absolute bottom-full left-1/2 -translate-x-1/2 mb-2 px-2.5 py-1.5 bg-primary-900 text-white text-xs rounded-md whitespace-nowrap z-50 shadow-md">
          {tooltip}
        </div>
      )}
      {conflict && (
        <RefreshCw className="w-3 h-3 text-status-error inline ml-1" aria-hidden="true" />
      )}
    </div>
  )
}
