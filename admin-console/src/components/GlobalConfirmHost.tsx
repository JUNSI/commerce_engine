import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import type { ConfirmRequest } from '@/utils/confirm'

export default function GlobalConfirmHost() {
  const { t } = useTranslation()
  const [queue, setQueue] = useState<ConfirmRequest[]>([])
  const [busy, setBusy] = useState(false)
  const current = queue[0] || null

  useEffect(() => {
    const handler = (event: Event) => {
      const detail = (event as CustomEvent<ConfirmRequest>).detail
      if (!detail) return
      setQueue((prev) => [...prev, detail])
    }
    window.addEventListener('ce-confirm', handler)
    return () => window.removeEventListener('ce-confirm', handler)
  }, [])

  const closeCurrent = () => setQueue((prev) => prev.slice(1))

  const handleConfirm = async () => {
    if (!current || busy) return
    setBusy(true)
    try {
      const result = await current.onOk()
      if (result !== false) closeCurrent()
    } catch {
      // Keep the dialog open so the caller can surface the error in its own UI.
    } finally {
      setBusy(false)
    }
  }

  const contentIsString = typeof current?.content === 'string'
  return (
    <ConfirmDialog
      open={Boolean(current)}
      title={current?.title || ''}
      message={contentIsString ? String(current?.content) : ''}
      confirmLabel={current?.okText || t('common.confirm')}
      cancelLabel={current?.cancelText || t('common.cancel')}
      danger={Boolean(current?.okButtonProps?.danger)}
      busy={busy}
      onCancel={() => { if (!busy) closeCurrent() }}
      onConfirm={() => void handleConfirm()}
    >
      {!contentIsString && current?.content ? <div className="text-sm text-surface-secondary whitespace-pre-line">{current.content as React.ReactNode}</div> : null}
    </ConfirmDialog>
  )
}
