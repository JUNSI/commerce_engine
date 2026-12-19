import { useEffect, useRef } from 'react'
import { AlertTriangle, X } from 'lucide-react'
import { useTranslation } from 'react-i18next'

interface ConfirmDialogProps {
  open: boolean
  title: string
  message: string
  confirmLabel?: string
  cancelLabel?: string
  danger?: boolean
  busy?: boolean
  onConfirm: () => void
  onCancel: () => void
}

export default function ConfirmDialog({
  open,
  title,
  message,
  confirmLabel,
  cancelLabel,
  danger = false,
  busy = false,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const { t } = useTranslation()
  const dialogRef = useRef<HTMLDivElement>(null)
  const cancelRef = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    if (!open) return
    const previous = document.activeElement as HTMLElement | null
    cancelRef.current?.focus()
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !busy) {
        event.preventDefault()
        onCancel()
      }
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('keydown', onKeyDown)
      previous?.focus?.()
    }
  }, [open, busy, onCancel])

  if (!open) return null

  return (
    <div className="fixed inset-0 z-[70] flex items-center justify-center p-4">
      <div className="absolute inset-0 bg-black/35" onClick={() => !busy && onCancel()} aria-hidden="true" />
      <div
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby="confirm-dialog-title"
        aria-describedby="confirm-dialog-message"
        className="relative w-full max-w-md rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 shadow-xl"
      >
        <div className="flex items-start gap-3 p-5">
          <div className={`mt-0.5 w-9 h-9 rounded-full flex items-center justify-center flex-shrink-0 ${
            danger ? 'bg-rose-50 text-status-error' : 'bg-primary-50 text-primary-600'
          }`}>
            <AlertTriangle className="w-4 h-4" />
          </div>
          <div className="flex-1 min-w-0">
            <h3 id="confirm-dialog-title" className="text-base font-semibold text-surface-ink dark:text-slate-100">
              {title}
            </h3>
            <p id="confirm-dialog-message" className="text-sm text-surface-muted mt-1.5 whitespace-pre-line">
              {message}
            </p>
          </div>
          <button
            type="button"
            onClick={() => !busy && onCancel()}
            className="p-1 rounded-md text-surface-muted hover:bg-slate-100 dark:hover:bg-slate-800"
            aria-label={t('common.close')}
          >
            <X className="w-4 h-4" />
          </button>
        </div>
        <div className="flex justify-end gap-2 px-5 py-3 border-t border-surface-border dark:border-slate-700 bg-surface-page dark:bg-slate-800/60 rounded-b-xl">
          <button
            ref={cancelRef}
            type="button"
            disabled={busy}
            onClick={onCancel}
            className="px-3 py-1.5 rounded-lg border border-surface-border bg-white text-sm font-medium text-surface-ink hover:bg-slate-50 disabled:opacity-50"
          >
            {cancelLabel || t('common.cancel')}
          </button>
          <button
            type="button"
            disabled={busy}
            onClick={onConfirm}
            className={`px-3 py-1.5 rounded-lg text-sm font-medium text-white disabled:opacity-50 ${
              danger ? 'bg-status-error hover:bg-red-800' : 'bg-primary-600 hover:bg-primary-700'
            }`}
          >
            {busy ? t('common.processing') : (confirmLabel || t('common.confirm'))}
          </button>
        </div>
      </div>
    </div>
  )
}
