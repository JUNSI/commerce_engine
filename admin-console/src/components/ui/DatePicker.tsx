import React, { useId } from 'react'

interface DatePickerProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'type' | 'value'> {
  label?: string
  error?: string
  hint?: string
  value?: string
  onChange?: (value: string) => void
  includeTime?: boolean
}

const DatePicker = React.forwardRef<HTMLInputElement, DatePickerProps>(
  ({ label, error, hint, className = '', onChange, value, includeTime, id, ...props }, ref) => {
    const generatedId = useId()
    const inputId = id || generatedId
    const errorId = `${inputId}-error`
    const hintId = `${inputId}-hint`
    const describedBy = [error ? errorId : null, hint ? hintId : null, props['aria-describedby']].filter(Boolean).join(' ') || undefined
    return (
      <div className="w-full">
        {label && (
          <label htmlFor={inputId} className="block text-sm font-medium text-surface-secondary mb-1.5">
            {label}
          </label>
        )}
        <input
          ref={ref}
          id={inputId}
          type={includeTime ? 'datetime-local' : 'date'}
          value={value || ''}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          onChange={(e) => onChange?.(e.target.value)}
          className={`w-full min-h-[40px] px-3 py-2 rounded-md border text-sm text-surface-ink bg-surface-card focus:outline-none focus:ring-2 focus:ring-status-info/30 focus:border-primary-500 transition-colors ${
            error ? 'border-status-error focus:ring-status-error focus:border-status-error' : 'border-surface-border-strong'
          } ${className}`}
          {...props}
        />
        {hint && !error && <p id={hintId} className="mt-1 text-xs text-surface-muted">{hint}</p>}
        {error && <p id={errorId} role="alert" className="mt-1 text-xs text-status-error">{error}</p>}
      </div>
    )
  },
)
DatePicker.displayName = 'DatePicker'
export default DatePicker
