import { useRef } from 'react'
import { AlertTriangle } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import Dialog from './Dialog'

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
  children?: React.ReactNode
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
  children,
}: ConfirmDialogProps) {
  const { t } = useTranslation()
  const cancelRef = useRef<HTMLButtonElement>(null)

  return (
    <Dialog
      open={open}
      onClose={onCancel}
      title={
        <span className="flex items-start gap-3">
          <span
            className={`mt-0.5 w-9 h-9 rounded-full flex items-center justify-center flex-shrink-0 ${
              danger ? 'bg-status-error-bg text-status-error' : 'bg-status-info-bg text-status-info'
            }`}
          >
            <AlertTriangle className="w-4 h-4" />
          </span>
          <span>{title}</span>
        </span>
      }
      description={message}
      size="md"
      busy={busy}
      initialFocusRef={cancelRef}
      footer={
        <>
          <button
            ref={cancelRef}
            type="button"
            disabled={busy}
            onClick={onCancel}
            className="inline-flex min-h-[40px] items-center justify-center px-4 py-2 rounded-md border border-surface-border bg-surface-card text-sm font-medium text-surface-ink hover:bg-surface-subtle disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
          >
            {cancelLabel || t('common.cancel')}
          </button>
          <button
            type="button"
            disabled={busy}
            onClick={onConfirm}
            className={`inline-flex min-h-[40px] items-center justify-center px-4 py-2 rounded-md text-sm font-medium text-white disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 ${
              danger ? 'bg-status-error-solid hover:opacity-90' : 'bg-primary-700 hover:bg-primary-800'
            }`}
          >
            {busy ? t('common.processing') : (confirmLabel || t('common.confirm'))}
          </button>
        </>
      }
    >
      {children}
    </Dialog>
  )
}
