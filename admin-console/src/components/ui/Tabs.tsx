import { useRef, type ReactNode } from 'react'
import { cn } from '@/utils/cn'

export interface TabItem<K extends string = string> {
  key: K
  label: ReactNode
  icon?: ReactNode
  count?: number
}

interface TabsProps<K extends string> {
  items: Array<TabItem<K>>
  value: K
  onChange: (key: K) => void
  ariaLabel: string
  className?: string
  idPrefix?: string
  controlsPrefix?: string
}

/** Quiet enterprise tab bar: navy underline for active, ink text, roving focus + arrow keys. */
export default function Tabs<K extends string>({
  items,
  value,
  onChange,
  ariaLabel,
  className,
  idPrefix,
  controlsPrefix,
}: TabsProps<K>) {
  const refs = useRef<Record<string, HTMLButtonElement | null>>({})

  const selectAt = (index: number) => {
    const item = items[index]
    if (!item) return
    onChange(item.key)
    window.requestAnimationFrame(() => refs.current[item.key]?.focus())
  }

  const onKeyDown = (event: React.KeyboardEvent<HTMLButtonElement>, index: number) => {
    let next: number | null = null
    if (event.key === 'ArrowRight') next = (index + 1) % items.length
    else if (event.key === 'ArrowLeft') next = (index - 1 + items.length) % items.length
    else if (event.key === 'Home') next = 0
    else if (event.key === 'End') next = items.length - 1
    if (next === null) return
    event.preventDefault()
    selectAt(next)
  }

  return (
    <div
      role="tablist"
      aria-label={ariaLabel}
      className={cn('flex flex-wrap gap-1 border-b border-surface-border', className)}
    >
      {items.map((item, index) => {
        const selected = item.key === value
        return (
          <button
            key={item.key}
            ref={(el) => { refs.current[item.key] = el }}
            id={idPrefix ? `${idPrefix}-${item.key}` : undefined}
            type="button"
            role="tab"
            aria-selected={selected}
            aria-controls={controlsPrefix ? `${controlsPrefix}-${item.key}` : undefined}
            tabIndex={selected ? 0 : -1}
            onClick={() => onChange(item.key)}
            onKeyDown={(event) => onKeyDown(event, index)}
            className={cn(
              'inline-flex min-h-[44px] items-center gap-1.5 border-b-2 px-4 py-2.5 text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50',
              selected
                ? 'border-primary-700 font-semibold text-surface-ink'
                : 'border-transparent text-surface-secondary hover:text-surface-ink',
            )}
          >
            {item.icon}
            <span>{item.label}</span>
            {typeof item.count === 'number' && item.count > 0 && (
              <span className="rounded bg-surface-subtle px-1.5 py-0.5 text-xs text-surface-secondary">{item.count}</span>
            )}
          </button>
        )
      })}
    </div>
  )
}
