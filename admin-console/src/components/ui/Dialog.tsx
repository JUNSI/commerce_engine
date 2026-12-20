import { useEffect, useId, useRef, type ReactNode, type RefObject } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'
import { useTranslation } from 'react-i18next'

export type DialogSize = 'sm' | 'md' | 'lg' | 'xl' | '2xl' | '3xl' | '4xl'

const SIZE_MAP: Record<DialogSize, string> = {
  sm: 'sm:max-w-sm',
  md: 'sm:max-w-md',
  lg: 'sm:max-w-lg',
  xl: 'sm:max-w-xl',
  '2xl': 'sm:max-w-2xl',
  '3xl': 'sm:max-w-3xl',
  '4xl': 'sm:max-w-4xl',
}

const FOCUSABLE =
  'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])'

let scrollLockCount = 0
let previousBodyOverflow = ''

function lockBodyScroll() {
  if (typeof document === 'undefined') return
  if (scrollLockCount === 0) {
    previousBodyOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
  }
  scrollLockCount += 1
}

function unlockBodyScroll() {
  if (typeof document === 'undefined') return
  scrollLockCount = Math.max(0, scrollLockCount - 1)
  if (scrollLockCount === 0) {
    document.body.style.overflow = previousBodyOverflow
  }
}

export interface DialogProps {
  open: boolean
  onClose: () => void
  title: ReactNode
  description?: ReactNode
  children: ReactNode
  footer?: ReactNode
  size?: DialogSize
  variant?: 'center' | 'drawer'
  width?: string | number
  busy?: boolean
  hideClose?: boolean
  className?: string
  bodyClassName?: string
  initialFocusRef?: RefObject<HTMLElement>
  testId?: string
  role?: 'dialog' | 'alertdialog'
}

export default function Dialog({
  open,
  onClose,
  title,
  description,
  children,
  footer,
  size = 'lg',
  variant = 'center',
  width,
  busy = false,
  hideClose = false,
  className = '',
  bodyClassName = '',
  initialFocusRef,
  testId,
  role = 'dialog',
}: DialogProps) {
  const { t } = useTranslation()
  const titleId = useId()
  const descriptionId = useId()
  const panelRef = useRef<HTMLDivElement>(null)
  const closeRef = useRef<HTMLButtonElement>(null)
  const previousFocusRef = useRef<HTMLElement | null>(null)
  const onCloseRef = useRef(onClose)
  const busyRef = useRef(busy)
  onCloseRef.current = onClose
  busyRef.current = busy

  useEffect(() => {
    if (!open) return
    previousFocusRef.current = document.activeElement as HTMLElement | null
    lockBodyScroll()

    const focusTarget =
      initialFocusRef?.current ||
      panelRef.current?.querySelector<HTMLElement>(FOCUSABLE) ||
      closeRef.current ||
      panelRef.current
    const focusTimer = window.setTimeout(() => focusTarget?.focus?.(), 0)

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        if (!busyRef.current) {
          event.preventDefault()
          event.stopPropagation()
          onCloseRef.current()
        }
        return
      }
      if (event.key !== 'Tab' || !panelRef.current) return
      const focusable = Array.from(panelRef.current.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(
        (el) => !el.hasAttribute('disabled') && el.getAttribute('aria-hidden') !== 'true' && el.offsetParent !== null,
      )
      if (focusable.length === 0) {
        event.preventDefault()
        panelRef.current.focus()
        return
      }
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      const active = document.activeElement as HTMLElement | null
      if (event.shiftKey) {
        if (active === first || active === panelRef.current || !panelRef.current.contains(active)) {
          event.preventDefault()
          last.focus()
        }
      } else if (active === last || !panelRef.current.contains(active)) {
        event.preventDefault()
        first.focus()
      }
    }

    document.addEventListener('keydown', onKeyDown, true)
    return () => {
      window.clearTimeout(focusTimer)
      document.removeEventListener('keydown', onKeyDown, true)
      unlockBodyScroll()
      const previous = previousFocusRef.current
      if (previous && document.contains(previous)) {
        previous.focus?.()
      }
    }
  }, [open, initialFocusRef])

  if (!open || typeof document === 'undefined') return null

  const isDrawer = variant === 'drawer'
  const panelStyle = isDrawer
    ? { width: typeof width === 'number' ? `${width}px` : (width || '480px'), maxWidth: '100vw' }
    : undefined

  return createPortal(
    <div className={`fixed inset-0 z-[80] ${isDrawer ? 'flex justify-end' : 'flex items-center justify-center p-2 sm:p-4'}`}>
      <div
        className="absolute inset-0 bg-primary-900/45 backdrop-blur-[2px]"
        onClick={() => !busy && onClose()}
        aria-hidden="true"
      />
      <div
        ref={panelRef}
        role={role}
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={description ? descriptionId : undefined}
        tabIndex={-1}
        data-testid={testId}
        className={`relative flex flex-col border border-surface-border bg-surface-card text-surface-ink shadow-overlay focus:outline-none ${
          isDrawer
            ? 'h-full w-full rounded-l-md sm:rounded-l-md rounded-r-none'
            : `w-full max-h-[90dvh] rounded-md ${SIZE_MAP[size]} mx-2 sm:mx-0`
        } ${className}`}
        style={panelStyle}
      >
        <div className="flex shrink-0 items-start justify-between gap-3 border-b border-surface-border px-5 py-4">
          <div className="min-w-0">
            <h2 id={titleId} className="break-words text-[17px] font-semibold leading-snug text-surface-ink sm:text-[18px]">
              {title}
            </h2>
            {description && (
              <p id={descriptionId} className="text-xs sm:text-sm text-surface-muted mt-1">
                {description}
              </p>
            )}
          </div>
          {!hideClose && (
            <button
              ref={closeRef}
              type="button"
              onClick={() => !busy && onClose()}
              disabled={busy}
              aria-label={t('common.close')}
              className="inline-flex h-10 w-10 sm:h-9 sm:w-9 -mr-1 -mt-1 items-center justify-center rounded-md text-surface-muted hover:bg-surface-subtle hover:text-surface-ink disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 shrink-0"
            >
              <X className="w-5 h-5" />
            </button>
          )}
        </div>
        <div className={`min-h-0 flex-1 overflow-y-auto px-5 py-4 ${bodyClassName}`}>{children}</div>
        {footer && (
          <div className="flex shrink-0 flex-wrap justify-end gap-2 border-t border-surface-border bg-surface-subtle/50 px-5 py-3">
            {footer}
          </div>
        )}
      </div>
    </div>,
    document.body,
  )
}
