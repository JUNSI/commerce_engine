import { useEffect, useRef } from 'react'
import { X } from 'lucide-react'
import { useTranslation } from 'react-i18next'

interface DrawerProps {
  open: boolean
  onClose: () => void
  title: string
  children: React.ReactNode
  width?: string
  footer?: React.ReactNode
}

function clampWidth(width: string) {
  if (width.startsWith('w-')) return undefined
  const numeric = Number.parseInt(width, 10)
  if (Number.isNaN(numeric)) return width
  return `${Math.min(560, Math.max(440, numeric))}px`
}

export default function Drawer({ open, onClose, title, children, width = '480px', footer }: DrawerProps) {
  const { t } = useTranslation()
  const previousFocusRef = useRef<HTMLElement | null>(null)
  const panelRef = useRef<HTMLDivElement>(null)
  const closeButtonRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    previousFocusRef.current = document.activeElement as HTMLElement | null
    const focusTimer = window.setTimeout(() => closeButtonRef.current?.focus(), 30)

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        onClose()
        return
      }
      if (event.key !== 'Tab' || !panelRef.current) return
      const focusable = panelRef.current.querySelectorAll<HTMLElement>(
        'button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'
      )
      if (focusable.length === 0) return
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      window.clearTimeout(focusTimer)
      document.removeEventListener('keydown', onKeyDown)
      previousFocusRef.current?.focus?.()
    }
  }, [open, onClose])

  if (!open) return null

  const isTailwindClass = width.startsWith('w-')
  const widthClass = isTailwindClass ? width : undefined
  const widthStyle = clampWidth(width)

  return (
    <div className="fixed inset-0 z-50 flex justify-end">
      <div
        className="absolute inset-0 bg-black/30 transition-opacity"
        onClick={onClose}
        aria-hidden="true"
      />

      <div
        ref={panelRef}
        className={`relative h-full bg-white dark:bg-slate-900 shadow-xl flex flex-col animate-in slide-in-from-right duration-200 ${widthClass || ''}`}
        style={widthStyle ? { width: widthStyle, maxWidth: '100vw' } : { maxWidth: '100vw' }}
        role="dialog"
        aria-modal="true"
        aria-label={title}
      >
        <div className="flex items-center justify-between px-4 py-3 border-b border-surface-border dark:border-slate-700">
          <h3 className="text-base font-semibold text-surface-ink dark:text-slate-100">{title}</h3>
          <button
            ref={closeButtonRef}
            onClick={onClose}
            className="p-1.5 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
            aria-label={t('common.close')}
          >
            <X className="w-4 h-4 text-surface-muted" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-4">
          {children}
        </div>

        {footer && (
          <div className="px-4 py-3 border-t border-surface-border dark:border-slate-700 bg-surface-page dark:bg-slate-800/50">
            {footer}
          </div>
        )}
      </div>
    </div>
  )
}
