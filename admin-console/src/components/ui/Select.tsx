import React, { useId } from 'react'
import SelectBase from './SelectBase'

export interface SelectOption {
  value: string
  label: string
}

interface SelectProps extends Omit<React.SelectHTMLAttributes<HTMLSelectElement>, 'onChange' | 'size'> {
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
    const stringValue = value === undefined || value === null ? '' : String(value)
    return (
      <div className="w-full">
        {label && (
          <label htmlFor={selectId} className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
            {label}
            {props.required && <span className="text-status-error ml-0.5" aria-hidden="true">*</span>}
          </label>
        )}
        <SelectBase
          id={selectId}
          value={stringValue}
          onChange={(next) => onChange?.(next)}
          options={options}
          disabled={props.disabled}
          name={props.name}
          required={props.required}
          ariaLabel={(props['aria-label'] as string | undefined) || label}
          ariaDescribedBy={[error ? errorId : null, hint ? hintId : null, props['aria-describedby']].filter(Boolean).join(' ') || undefined}
          className="w-full"
          title={props.title as string | undefined}
        />
        {hint && !error && <p id={hintId} className="mt-1 text-xs text-surface-muted">{hint}</p>}
        {error && <p id={errorId} role="alert" className="mt-1 text-xs text-status-error">{error}</p>}
        {ref && <span ref={ref as any} className="hidden" aria-hidden="true" />}
      </div>
    )
  },
)
Select.displayName = 'Select'
export default Select
