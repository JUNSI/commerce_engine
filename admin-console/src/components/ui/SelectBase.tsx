import { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { Check, ChevronDown } from 'lucide-react'
import { cn } from '@/utils/cn'

export interface SelectOptionItem {
  value: string
  label: ReactNode
  disabled?: boolean
}

interface SelectBaseProps {
  id?: string
  value: string
  onChange: (value: string) => void
  options: SelectOptionItem[]
  disabled?: boolean
  placeholder?: string
  ariaLabel?: string
  ariaDescribedBy?: string
  name?: string
  required?: boolean
  title?: string
  className?: string
  variant?: 'default' | 'sidebar'
  nativeChildren?: ReactNode
  nativeProps?: Record<string, unknown>
}

function layoutOnly(className?: string) {
  if (!className) return ''
  return className
    .split(/\s+/)
    .filter((token) => /^(hidden$|w-|min-w-|max-w-|flex|shrink|grow|self-|col-|row-|order-|basis-|ml-|mr-|mt-|mb-|mx-|my-|sm:w-|sm:min-w-|sm:max-w-|md:w-|lg:w-|xl:w-|w-fit)/.test(token))
    .join(' ')
}

/** Custom accessible dropdown trigger/listbox with a transparent native select proxy for form/test compatibility. */
export default function SelectBase({
  id,
  value,
  onChange,
  options,
  disabled = false,
  placeholder,
  ariaLabel,
  ariaDescribedBy,
  name,
  required,
  title,
  className,
  variant = 'default',
  nativeChildren,
  nativeProps,
}: SelectBaseProps) {
  const listId = useId()
  const rootRef = useRef<HTMLDivElement>(null)
  const innerTriggerRef = useRef<HTMLButtonElement>(null)
  const [open, setOpen] = useState(false)
  const [activeIndex, setActiveIndex] = useState(-1)
  const [alignRight, setAlignRight] = useState(false)

  const selected = options.find((option) => option.value === value)

  useEffect(() => {
    if (!open) return
    const onMouseDown = (event: MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) setOpen(false)
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false)
        innerTriggerRef.current?.focus()
      }
    }
    document.addEventListener('mousedown', onMouseDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onMouseDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  useEffect(() => {
    if (!open) {
      setActiveIndex(-1)
      return
    }
    const index = options.findIndex((option) => option.value === value)
    setActiveIndex(index >= 0 ? index : options.findIndex((option) => !option.disabled))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open])

  const updateAlign = () => {
    const trigger = innerTriggerRef.current
    if (!trigger) return
    const rect = trigger.getBoundingClientRect()
    setAlignRight(rect.left + Math.max(rect.width, 180) > window.innerWidth - 8)
  }

  const openList = () => {
    updateAlign()
    setOpen(true)
  }

  const selectValue = (nextValue: string) => {
    setOpen(false)
    onChange(nextValue)
  }

  const moveActive = (direction: 1 | -1) => {
    if (options.length === 0) return
    let index = activeIndex < 0 ? (direction === 1 ? -1 : 0) : activeIndex
    for (let step = 0; step < options.length; step += 1) {
      index = (index + direction + options.length) % options.length
      if (!options[index]?.disabled) {
        setActiveIndex(index)
        return
      }
    }
  }

  const onTriggerKeyDown = (event: React.KeyboardEvent<HTMLButtonElement>) => {
    if (disabled) return
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      if (!open) {
        openList()
      } else moveActive(event.key === 'ArrowDown' ? 1 : -1)
    } else if (event.key === 'Enter' || event.key === ' ') {
      if (open && activeIndex >= 0 && options[activeIndex] && !options[activeIndex].disabled) {
        event.preventDefault()
        selectValue(options[activeIndex].value)
      } else {
        event.preventDefault()
        if (open) setOpen(false)
        else openList()
      }
    } else if (event.key === 'Escape') {
      setOpen(false)
    }
  }

  const isSidebar = variant === 'sidebar'
  const triggerClass = isSidebar
    ? 'w-full min-h-[40px] flex items-center justify-between gap-2 rounded-md border border-sidebar-border bg-sidebar-alt px-2.5 py-2 text-left text-sm text-sidebar-ink transition-colors hover:border-sidebar-gold/60 focus:outline-none focus:ring-2 focus:ring-gold-300 disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted'
    : 'w-full min-h-[40px] flex items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-left text-sm text-surface-ink transition-colors hover:border-surface-border-strong focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted'

  return (
    <div ref={rootRef} className={cn('relative', layoutOnly(className))}>
      <button
        ref={innerTriggerRef}
        type="button"
        disabled={disabled}
        aria-label={ariaLabel}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={listId}
        aria-describedby={ariaDescribedBy}
        title={title || (typeof selected?.label === 'string' ? selected.label : undefined)}
        onClick={() => {
          if (disabled) return
          if (open) setOpen(false)
          else openList()
        }}
        onKeyDown={onTriggerKeyDown}
        className={triggerClass}
      >
        <span className={cn('min-w-0 flex-1 truncate', !selected && 'text-surface-muted')}>
          {selected ? selected.label : (placeholder || '—')}
        </span>
        <ChevronDown className={cn('h-4 w-4 shrink-0 transition-transform', open && 'rotate-180', isSidebar ? 'text-sidebar-muted' : 'text-surface-muted')} aria-hidden="true" />
      </button>

      {open && (
        <div
          id={listId}
          role="listbox"
          aria-label={ariaLabel}
          className={cn(
            'absolute top-full z-[70] mt-1 max-h-64 w-full min-w-[180px] max-w-[min(360px,calc(100vw-16px))] overflow-y-auto rounded-md border border-surface-border bg-surface-card p-1.5 text-sm text-surface-ink shadow-overlay',
            alignRight ? 'left-auto right-0' : 'left-0',
          )}
        >
          {options.length === 0 ? (
            <div className="px-2.5 py-2 text-xs text-surface-muted">—</div>
          ) : options.map((option, index) => {
            const isSelected = option.value === value
            const isActive = index === activeIndex
            return (
              <button
                key={`${option.value}-${index}`}
                type="button"
                role="option"
                aria-selected={isSelected}
                disabled={option.disabled}
                onMouseDown={(event) => event.preventDefault()}
                onMouseEnter={() => !option.disabled && setActiveIndex(index)}
                onClick={() => !option.disabled && selectValue(option.value)}
                className={cn(
                  'flex min-h-[36px] w-full items-center justify-between gap-2 rounded-md px-2.5 py-1.5 text-left text-[13px] transition-colors focus:outline-none',
                  isSelected
                    ? 'bg-status-info-bg font-semibold text-status-info'
                    : isActive
                      ? 'bg-surface-subtle text-surface-ink'
                      : 'text-surface-ink hover:bg-surface-subtle',
                  option.disabled && 'cursor-not-allowed text-surface-muted',
                )}
              >
                <span className="min-w-0 flex-1 whitespace-normal break-words leading-snug">{option.label}</span>
                {isSelected && <Check className="h-4 w-4 shrink-0" aria-hidden="true" />}
              </button>
            )
          })}
        </div>
      )}

      <select
        {...nativeProps}
        id={id}
        name={name}
        required={required}
        disabled={disabled}
        value={value}
        onChange={(event) => selectValue(event.target.value)}
        aria-label={ariaLabel}
        aria-describedby={ariaDescribedBy}
        aria-hidden="true"
        tabIndex={-1}
        className="pointer-events-none absolute inset-0 h-full w-full opacity-0"
      >
        {nativeChildren ?? options.map((option) => (
          <option key={option.value} value={option.value} disabled={option.disabled}>
            {typeof option.label === 'string' ? option.label : option.value}
          </option>
        ))}
      </select>
    </div>
  )
}
