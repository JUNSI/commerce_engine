import React, { useId } from 'react'

export interface SelectOption {
  value: string
  label: string
}

interface SelectProps extends Omit<React.SelectHTMLAttributes<HTMLSelectElement>, 'onChange'> {
  label?: string
  error?: string
  hint?: string
  options: SelectOption[]
  onChange?: (value: string) => void
}

const Select = React.forwardRef<HTMLSelectElement, SelectProps>(
  ({ label, error, hint, options, className = '', onChange, id, value, ...props }, ref) => {
    const generatedId = useId()
    const selectId = id || generatedId
    const errorId = `${selectId}-error`
    const hintId = `${selectId}-hint`
    const describedBy = [error ? errorId : null, hint ? hintId : null, props['aria-describedby']].filter(Boolean).join(' ') || undefined
    return (
      <div className="w-full">
        {label && (
          <label htmlFor={selectId} className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
            {label}
            {props.required && <span className="text-status-error ml-0.5" aria-hidden="true">*</span>}
          </label>
        )}
        <select
          ref={ref}
          id={selectId}
          value={value}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          onChange={(e) => onChange?.(e.target.value)}
          className={`w-full min-h-[40px] cursor-pointer appearance-none rounded-md border bg-surface-card px-3 py-2 text-sm text-surface-ink transition-colors hover:border-surface-border-strong focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 ${
            error ? 'border-status-error focus:border-status-error focus:ring-status-error/30' : 'border-surface-border'
          } ${className}`}
          style={{ backgroundImage: "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='16' height='16' viewBox='0 0 24 24' fill='none' stroke='%23616D7A' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='m6 9 6 6 6-6'/%3E%3C/svg%3E\")", backgroundRepeat: 'no-repeat', backgroundPosition: 'right 10px center', paddingRight: '36px' }}
          {...props}
        >
          {options.map((opt) => (
            <option key={opt.value} value={opt.value}>
              {opt.label}
            </option>
          ))}
        </select>
        {hint && !error && <p id={hintId} className="mt-1 text-xs text-surface-muted">{hint}</p>}
        {error && <p id={errorId} role="alert" className="mt-1 text-xs text-status-error">{error}</p>}
      </div>
    )
  },
)
Select.displayName = 'Select'
export default Select
