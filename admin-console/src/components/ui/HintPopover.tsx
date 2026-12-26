import { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import { Info } from 'lucide-react'
import IconButton from './IconButton'

interface HintPopoverProps {
  /** Accessible button label and popover title. */
  label: string
  /** Popover body (policy explanation, badges, …). */
  children: ReactNode
  align?: 'left' | 'right'
  /** Trigger size; use md when aligned with 40px form controls. */
  size?: 'sm' | 'md'
}

/**
 * Small info button that reveals contextual policy text on demand, replacing
 * always-visible inline banners. Non-modal popover: Escape and outside click
 * close it and focus returns to the trigger.
 */
export default function HintPopover({ label, children, align = 'left', size = 'sm' }: HintPopoverProps) {
  const [open, setOpen] = useState(false)
  const id = useId()
  const wrapperRef = useRef<HTMLSpanElement>(null)
  const buttonRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    const onMouseDown = (event: MouseEvent) => {
      if (wrapperRef.current && !wrapperRef.current.contains(event.target as Node)) setOpen(false)
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false)
        buttonRef.current?.focus()
      }
    }
    document.addEventListener('mousedown', onMouseDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onMouseDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  return (
    <span ref={wrapperRef} className="relative inline-flex">
      <IconButton
        ref={buttonRef}
        label={label}
        size={size}
        variant="ghost"
        aria-expanded={open}
        aria-controls={id}
        aria-haspopup="dialog"
        onClick={() => setOpen((value) => !value)}
      >
        <Info className="h-4 w-4" aria-hidden="true" />
      </IconButton>
      {open && (
        <span
          id={id}
          role="dialog"
          aria-label={label}
          className={`absolute top-full z-30 mt-1 block w-72 max-w-[calc(100vw-2rem)] rounded-md border border-surface-border bg-surface-card p-3 text-left shadow-md sm:w-96 ${align === 'right' ? 'right-0' : 'left-0'}`}
        >
          <span className="block text-xs font-medium text-surface-ink">{label}</span>
          <span className="mt-1 block text-xs leading-relaxed text-surface-secondary">{children}</span>
        </span>
      )}
    </span>
  )
}
