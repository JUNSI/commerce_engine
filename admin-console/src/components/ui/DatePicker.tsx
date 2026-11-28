import React from 'react'

interface DatePickerProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'type' | 'value'> {
  label?: string
  error?: string
  value?: string
  onChange?: (value: string) => void
  includeTime?: boolean
}

const DatePicker = React.forwardRef<HTMLInputElement, DatePickerProps>(
  ({ label, error, className = '', onChange, value, includeTime, ...props }, ref) => {
    return (
      <div className="w-full">
        {label && (
          <label className="block text-sm font-medium text-slate-700 dark:text-slate-300 mb-1.5">
            {label}
          </label>
        )}
        <input
          ref={ref}
          type={includeTime ? 'datetime-local' : 'date'}
          value={value || ''}
          onChange={(e) => onChange?.(e.target.value)}
          className={`w-full px-3 py-2 rounded-lg border text-sm text-slate-800 dark:text-slate-200 bg-white dark:bg-slate-800 focus:outline-none focus:ring-2 focus:ring-primary-500 focus:border-primary-500 transition-colors ${
            error ? 'border-red-300 dark:border-red-700 focus:ring-red-500 focus:border-red-500' : 'border-slate-300 dark:border-slate-600'
          } ${className}`}
          {...props}
        />
        {error && <p className="mt-1 text-xs text-red-600">{error}</p>}
      </div>
    )
  }
)
DatePicker.displayName = 'DatePicker'
export default DatePicker
