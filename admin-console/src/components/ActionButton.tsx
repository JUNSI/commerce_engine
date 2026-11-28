import { useState } from 'react'
import { Loader2, AlertCircle } from 'lucide-react'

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
}

/**
 * ActionButton with four states (RP-C4):
 * - Normal: clickable
 * - Disabled: gray with tooltip reason
 * - Conflict: red with refresh hint
 * - Loading: spinner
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
}: ActionButtonProps) {
  const [showTooltip, setShowTooltip] = useState(false)

  const base =
    size === 'sm'
      ? 'px-2.5 py-1 text-xs rounded-md'
      : 'px-4 py-1.5 text-sm rounded-lg'

  const variantClass = conflict
    ? 'bg-red-50 text-red-700 border border-red-200 hover:bg-red-100'
    : disabled
    ? 'bg-slate-100 text-slate-400 cursor-not-allowed border border-slate-200'
    : variant === 'primary'
    ? 'bg-primary-600 text-white hover:bg-primary-700'
    : variant === 'danger'
    ? 'bg-rose-600 text-white hover:bg-rose-700'
    : 'bg-white text-slate-700 border border-slate-200 hover:bg-slate-50'

  const isClickable = !disabled && !loading && !conflict

  return (
    <div className="relative inline-block">
      <button
        onClick={isClickable ? onClick : undefined}
        onMouseEnter={() => setShowTooltip(true)}
        onMouseLeave={() => setShowTooltip(false)}
        className={`inline-flex items-center gap-1.5 font-medium transition-colors ${base} ${variantClass}`}
      >
        {loading && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
        {conflict && <AlertCircle className="w-3.5 h-3.5" />}
        <span>{label}</span>
      </button>

      {showTooltip && (disabledReason || conflictReason) && (
        <div className="absolute bottom-full left-1/2 -translate-x-1/2 mb-2 px-2.5 py-1.5 bg-slate-800 text-white text-[11px] rounded-md whitespace-nowrap z-50 shadow-lg">
          {conflict ? conflictReason : disabledReason}
          <div className="absolute top-full left-1/2 -translate-x-1/2 border-4 border-transparent border-t-slate-800" />
        </div>
      )}
    </div>
  )
}
