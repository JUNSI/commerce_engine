import { useEffect, useRef } from 'react'
import { X } from 'lucide-react'

interface DrawerProps {
  open: boolean
  onClose: () => void
  title: string
  children: React.ReactNode
  width?: string
  footer?: React.ReactNode
}

export default function Drawer({ open, onClose, title, children, width = '400px', footer }: DrawerProps) {
  const previousFocusRef = useRef<HTMLElement | null>(null)
  const closeButtonRef = useRef<HTMLButtonElement>(null)

  // Remember previously focused element when opening
  useEffect(() => {
    if (open) {
      previousFocusRef.current = document.activeElement as HTMLElement
      // Focus the close button when drawer opens
      setTimeout(() => closeButtonRef.current?.focus(), 100)
    }
  }, [open])

  // Restore focus when closing
  useEffect(() => {
    return () => {
      if (!open && previousFocusRef.current) {
        previousFocusRef.current.focus()
      }
    }
  }, [open])

  if (!open) return null

  // Support both Tailwind classes (e.g. 'w-[720px]') and pixel values (e.g. '400px')
  const isTailwindClass = width.startsWith('w-')
  const widthClass = isTailwindClass ? width : undefined
  const widthStyle = isTailwindClass ? undefined : width

  return (
    <div className="fixed inset-0 z-50 flex justify-end">
      {/* Backdrop */}
      <div
        className="absolute inset-0 bg-black/30 transition-opacity"
        onClick={onClose}
        aria-hidden="true"
      />

      {/* Drawer Panel */}
      <div
        className={`relative h-full bg-white dark:bg-slate-900 shadow-xl flex flex-col animate-in slide-in-from-right duration-200 ${widthClass || ''}`}
        style={widthStyle ? { width: widthStyle, maxWidth: '100vw' } : { maxWidth: '100vw' }}
        role="dialog"
        aria-modal="true"
        aria-label={title}
      >
        {/* Header */}
        <div className="flex items-center justify-between px-4 py-3 border-b border-slate-200 dark:border-slate-700">
          <h3 className="text-base font-semibold text-slate-800 dark:text-slate-100">{title}</h3>
          <button
            ref={closeButtonRef}
            onClick={onClose}
            className="p-1.5 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
            aria-label="Close drawer"
          >
            <X className="w-4 h-4 text-slate-500" />
          </button>
        </div>

        {/* Content */}
        <div className="flex-1 overflow-y-auto p-4">
          {children}
        </div>

        {/* Footer */}
        {footer && (
          <div className="px-4 py-3 border-t border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/50">
            {footer}
          </div>
        )}
      </div>
    </div>
  )
}
