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
          <label htmlFor={inputId} className="block text-xs font-medium tracking-wide text-surface-secondary mb-1.5">
            {label}
            {props.required && <span className="text-status-error ml-0.5" aria-hidden="true">*</span>}
          </label>
        )}
        <input
          ref={ref}
          id={inputId}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          className={`w-full min-h-[40px] px-3 py-2 rounded-md border text-sm text-surface-ink placeholder:text-surface-muted/70 bg-surface-card hover:border-surface-border-strong focus:outline-none focus:ring-2 focus:ring-gold-600/70 focus:border-gold-600 transition-colors ${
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
Input.displayName = 'Input'
export default Input
