import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Check, Copy, AlertCircle } from 'lucide-react'
import { copyToClipboard } from './devportalUtils'

interface CopyButtonProps {
  text: string
  label?: string
  copiedLabel?: string
  errorLabel?: string
  disabled?: boolean
  className?: string
}

type CopyState = 'idle' | 'copied' | 'error'

export default function CopyButton({
  text,
  label,
  copiedLabel,
  errorLabel,
  disabled = false,
  className = '',
}: CopyButtonProps) {
  const { t } = useTranslation()
  const [state, setState] = useState<CopyState>('idle')
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null)

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current)
    }
  }, [])

  const resetLater = () => {
    if (timerRef.current) clearTimeout(timerRef.current)
    timerRef.current = setTimeout(() => setState('idle'), 2000)
  }

  const handleCopy = async () => {
    const ok = await copyToClipboard(text)
    setState(ok ? 'copied' : 'error')
    resetLater()
  }

  const idleLabel = label || t('common.copy', { defaultValue: '复制' })
  const successLabel = copiedLabel || t('common.copied', { defaultValue: '已复制' })
  const failureLabel = errorLabel || t('devportal.copyFailed', { defaultValue: '复制失败，请手动复制' })
  const currentLabel = state === 'copied' ? successLabel : state === 'error' ? failureLabel : idleLabel

  return (
    <span className={`inline-flex items-center gap-1.5 ${className}`}>
      <button
        type="button"
        onClick={() => void handleCopy()}
        disabled={disabled || !text}
        className={`inline-flex items-center justify-center gap-1.5 min-h-[40px] px-3 py-1.5 rounded-md border text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 disabled:cursor-not-allowed ${
          state === 'error'
            ? 'border-status-error-border bg-status-error-bg text-status-error'
            : state === 'copied'
              ? 'border-status-success-border bg-status-success-bg text-status-success'
              : 'border-surface-border bg-surface-card text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
        }`}
      >
        {state === 'copied' ? (
          <Check className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
        ) : state === 'error' ? (
          <AlertCircle className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
        ) : (
          <Copy className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
        )}
        <span>{currentLabel}</span>
      </button>
      <span className="sr-only" role="status" aria-live="polite">
        {state === 'copied' ? successLabel : state === 'error' ? failureLabel : ''}
      </span>
    </span>
  )
}
