import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle } from 'lucide-react'
import Button from '@/components/ui/Button'
import Dialog from '@/components/ui/Dialog'
import TextArea from '@/components/ui/TextArea'
import type { IntegrationConnector } from './integrationUtils'

export interface LifecyclePrompt {
  action: 'enable' | 'disable' | 'retire' | 'restore'
  connector?: IntegrationConnector
  connectorIds?: string[]
}

interface ConnectorLifecycleDialogProps {
  prompt: LifecyclePrompt | null
  submitting?: boolean
  onClose: () => void
  onSubmit: (reason: string, acknowledgeUnhealthy: boolean) => void
}

/**
 * Confirmation dialog for connector lifecycle transitions (enable/disable/retire/restore,
 * single or bulk). Reason is mandatory; enabling a non-healthy connector requires an explicit
 * acknowledgement; disabling warns about active bindings; retiring makes the connector read-only.
 */
export default function ConnectorLifecycleDialog({ prompt, submitting = false, onClose, onSubmit }: ConnectorLifecycleDialogProps) {
  const { t } = useTranslation()
  const [reason, setReason] = useState('')
  const [ack, setAck] = useState(false)

  useEffect(() => {
    setReason('')
    setAck(false)
  }, [prompt])

  if (!prompt) return null
  const bulk = Boolean(prompt.connectorIds && prompt.connectorIds.length > 0)
  const count = bulk ? prompt.connectorIds!.length : 1
  const name = prompt.connector?.name || prompt.connector?.id || ''
  const isEnable = prompt.action === 'enable'
  const isDisable = prompt.action === 'disable'
  const isRetire = prompt.action === 'retire'

  const titleKey = bulk
    ? (isEnable ? 'integration.lifecycleBulkEnableTitle' : 'integration.lifecycleBulkDisableTitle')
    : (isEnable ? 'integration.lifecycleEnableTitle'
      : isDisable ? 'integration.lifecycleDisableTitle'
        : isRetire ? 'integration.lifecycleRetireTitle' : 'integration.lifecycleRestoreTitle')
  const title = t(titleKey, {
    name,
    count,
    defaultValue: isEnable ? 'Enable connector' : isDisable ? 'Disable connector' : isRetire ? 'Retire connector' : 'Restore connector',
  })

  const confirmLabel = isEnable
    ? t('integration.lifecycleConfirmEnable', { defaultValue: 'Enable' })
    : isDisable
      ? t('integration.lifecycleConfirmDisable', { defaultValue: 'Disable' })
      : isRetire
        ? t('integration.lifecycleConfirmRetire', { defaultValue: 'Retire' })
        : t('integration.lifecycleConfirmRestore', { defaultValue: 'Restore' })

  const canSubmit = reason.trim().length > 0 && (!isEnable || ack) && !submitting

  return (
    <Dialog
      open
      onClose={onClose}
      title={title}
      description={t('integration.lifecycleDesc', {
        defaultValue: 'Lifecycle changes are audited. Provide a reason; the change takes effect immediately.',
      })}
      size="md"
      busy={submitting}
      footer={(
        <>
          <Button type="button" variant="secondary" onClick={onClose} disabled={submitting}>
            {t('common.cancel', { defaultValue: 'Cancel' })}
          </Button>
          <Button
            type="button"
            variant={isDisable || isRetire ? 'danger' : 'primary'}
            disabled={!canSubmit}
            loading={submitting}
            onClick={() => onSubmit(reason.trim(), ack)}
          >
            {confirmLabel}
          </Button>
        </>
      )}
    >
      <div className="space-y-3">
        {bulk && (
          <p className="text-sm text-surface-secondary">
            {t('integration.lifecycleBulkCount', { count, defaultValue: 'Applies to {{count}} connectors in the current filter.' })}
          </p>
        )}
        {isEnable && (
          <div className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <label className="flex min-w-0 items-start gap-2">
              <input
                type="checkbox"
                checked={ack}
                onChange={(event) => setAck(event.target.checked)}
                className="mt-0.5 h-4 w-4"
              />
              <span className="min-w-0 break-words">
                {t('integration.lifecycleAckUnhealthy', {
                  defaultValue: 'I acknowledge the connector may not be probe-healthy and still want to enable it.',
                })}
              </span>
            </label>
          </div>
        )}
        {isDisable && (
          <p className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            {t('integration.lifecycleDisableWarn', {
              defaultValue: 'Disabling skips probes/switches for this connector. An active OMS binding cannot be disabled — switch the binding first.',
            })}
          </p>
        )}
        {isRetire && (
          <p className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            {t('integration.lifecycleRetireWarn', {
              defaultValue: 'Retiring makes the connector a read-only archive entry: it cannot be enabled, switched, probed or reconfigured until restored.',
            })}
          </p>
        )}
        <TextArea
          id="lifecycle-reason"
          label={t('integration.lifecycleReason', { defaultValue: 'Reason (required)' })}
          value={reason}
          rows={3}
          maxLength={500}
          onChange={(event) => setReason(event.target.value)}
        />
      </div>
    </Dialog>
  )
}
