import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Check, Copy } from 'lucide-react'

export async function copyTextToClipboard(value: string): Promise<void> {
  if (!value) return
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(value)
    return
  }
  const textarea = document.createElement('textarea')
  textarea.value = value
  textarea.setAttribute('readonly', '')
  textarea.style.position = 'fixed'
  textarea.style.opacity = '0'
  document.body.appendChild(textarea)
  textarea.select()
  try {
    const ok = document.execCommand('copy')
    if (!ok) throw new Error('Copy command was rejected')
  } finally {
    document.body.removeChild(textarea)
  }
}

interface TraceCopyButtonProps {
  value: string
  /** Accessible description of what is being copied, e.g. "Order No ORD-1". */
  label?: string
  className?: string
}

/**
 * Local accessible copy action for trace identifiers. No shared CopyButton
 * primitive exists yet; this stays scoped to the trace feature.
 */
export default function TraceCopyButton({ value, label, className = '' }: TraceCopyButtonProps) {
  const { t } = useTranslation()
  const [copied, setCopied] = useState(false)
  const [failed, setFailed] = useState(false)
  const timerRef = useRef<number | null>(null)

  useEffect(() => () => {
    if (timerRef.current !== null) window.clearTimeout(timerRef.current)
  }, [])

  if (!value) return null

  const handleCopy = () => {
    if (timerRef.current !== null) window.clearTimeout(timerRef.current)
    void copyTextToClipboard(value)
      .then(() => {
        setFailed(false)
        setCopied(true)
        timerRef.current = window.setTimeout(() => setCopied(false), 1600)
      })
      .catch(() => {
        setCopied(false)
        setFailed(true)
        timerRef.current = window.setTimeout(() => setFailed(false), 2000)
      })
  }

  const tooltip = failed
    ? t('trace.copyFailed', { defaultValue: 'Copy failed' })
    : copied
      ? t('common.copied')
      : t('common.copy')

  return (
    <span className={`inline-flex items-center ${className}`}>
      <button
        type="button"
        onClick={handleCopy}
        aria-label={label ? `${tooltip}: ${label}` : tooltip}
        title={tooltip}
        className="inline-flex h-11 w-11 sm:h-8 sm:w-8 items-center justify-center rounded-md text-surface-muted hover:bg-surface-subtle hover:text-surface-ink transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
      >
        {copied ? (
          <Check className="h-4 w-4 text-status-success" aria-hidden="true" />
        ) : (
          <Copy className="h-4 w-4" aria-hidden="true" />
        )}
      </button>
      <span className="sr-only" role="status" aria-live="polite">
        {copied ? t('common.copied') : failed ? t('trace.copyFailed', { defaultValue: 'Copy failed' }) : ''}
      </span>
    </span>
  )
}
