import { useId } from 'react'

interface SwitchProps {
  checked: boolean
  onChange: (checked: boolean) => void
  disabled?: boolean
  label?: string
  'aria-label'?: string
  'aria-labelledby'?: string
  id?: string
}

export default function Switch({ checked, onChange, disabled, label, id, ...aria }: SwitchProps) {
  const generatedId = useId()
  const switchId = id || generatedId
  const hasExternalLabel = !!aria['aria-label'] || !!aria['aria-labelledby']
  if (label) {
    return (
      <label htmlFor={switchId} className="inline-flex items-center gap-2 text-sm text-surface-ink cursor-pointer select-none">
        <button
          id={switchId}
          type="button"
          role="switch"
          aria-checked={checked}
          aria-label={label}
          disabled={disabled}
          onClick={() => onChange(!checked)}
          className={`relative inline-flex h-6 w-11 items-center rounded-full transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 ${
            checked ? 'bg-primary-700' : 'bg-surface-border-strong'
          } ${disabled ? 'cursor-not-allowed' : 'cursor-pointer'}`}
        >
          <span
            className={`inline-block h-4 w-4 transform rounded-full bg-surface-card shadow-xs transition-transform ${
              checked ? 'translate-x-6' : 'translate-x-1'
            }`}
          />
        </button>
        <span>{label}</span>
      </label>
    )
  }
  return (
    <button
      id={switchId}
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={hasExternalLabel ? aria['aria-label'] : 'Toggle'}
      aria-labelledby={aria['aria-labelledby']}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={`relative inline-flex h-6 w-11 items-center rounded-full transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 focus-visible:ring-offset-2 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 ${
        checked ? 'bg-primary-700' : 'bg-surface-border-strong'
      } ${disabled ? 'cursor-not-allowed' : 'cursor-pointer'}`}
    >
      <span
        className={`inline-block h-4 w-4 transform rounded-full bg-surface-card shadow-xs transition-transform ${
          checked ? 'translate-x-6' : 'translate-x-1'
        }`}
      />
    </button>
  )
}
