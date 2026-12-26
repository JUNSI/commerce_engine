import React, { useId } from 'react'

interface InputProps extends React.InputHTMLAttributes<HTMLInputElement> {
  label?: string
  error?: string
  hint?: string
}

const Input = React.forwardRef<HTMLInputElement, InputProps>(
  ({ label, error, hint, className = '', id, ...props }, ref) => {
    const generatedId = useId()
    const inputId = id || generatedId
    const errorId = `${inputId}-error`
    const hintId = `${inputId}-hint`
    const describedBy = [error ? errorId : null, hint ? hintId : null, props['aria-describedby']].filter(Boolean).join(' ') || undefined
    return (
      <div className="w-full">
        {label && (
          <label htmlFor={inputId} className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
            {label}
            {props.required && <span className="text-status-error ml-0.5" aria-hidden="true">*</span>}
          </label>
        )}
        <input
          ref={ref}
          id={inputId}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          className={`w-full min-h-[40px] rounded-md border bg-surface-card px-3 py-2 text-sm text-surface-ink transition-colors placeholder:text-surface-muted/70 hover:border-surface-border-strong focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 ${
            error ? 'border-status-error focus:border-status-error focus:ring-status-error/30' : 'border-surface-border'
          } ${className}`}
          {...props}
        />
        {hint && !error && <p id={hintId} className="mt-1 text-xs text-surface-muted">{hint}</p>}
        {error && <p id={errorId} role="alert" className="mt-1 text-xs text-status-error">{error}</p>}
      </div>
    )
  },
)
Input.displayName = 'Input'
export default Input
