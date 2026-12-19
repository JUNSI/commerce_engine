import { useTranslation } from 'react-i18next'
import Drawer from '@/components/ui/Drawer'
import type { IntegrationCardProps } from './IntegrationCard'

interface IntegrationDetailDrawerProps {
  integration: IntegrationCardProps | null
  open: boolean
  onClose: () => void
}

export default function IntegrationDetailDrawer({
  integration,
  open,
  onClose,
}: IntegrationDetailDrawerProps) {
  const { t } = useTranslation()

  if (!integration) return null

  return (
    <Drawer open={open} onClose={onClose} title={integration.name}>
      <div className="space-y-6">
        <section>
          <h4 className="text-xs font-semibold text-surface-muted uppercase tracking-wider mb-3">
            {t('integration.detail')}
          </h4>
          <div className="space-y-2 text-sm">
            <div className="flex justify-between gap-4">
              <span className="text-surface-muted">{t('integration.type')}</span>
              <span className="font-medium uppercase">{integration.type}</span>
            </div>
            <div className="flex justify-between gap-4">
              <span className="text-surface-muted">{t('integration.version')}</span>
              <span className="font-medium">{integration.version}</span>
            </div>
            <div className="flex justify-between gap-4">
              <span className="text-surface-muted">{t('integration.healthStatus')}</span>
              <span className="font-medium capitalize">{t(`integration.${integration.status}`)}</span>
            </div>
            <div className="flex justify-between gap-4">
              <span className="text-surface-muted">{t('integration.owner')}</span>
              <span className="font-medium">{integration.owner || 'INTEGRATION'}</span>
            </div>
            <div className="flex justify-between gap-4">
              <span className="text-surface-muted">{t('integration.source')}</span>
              <span className="font-medium">
                {integration.simulated ? t('integration.simulated') : t('integration.live')}
              </span>
            </div>
            {integration.environment && (
              <div className="flex justify-between gap-4">
                <span className="text-surface-muted">{t('integration.environment')}</span>
                <span className="font-medium">{integration.environment}</span>
              </div>
            )}
            {integration.instanceId && (
              <div className="flex justify-between gap-4">
                <span className="text-surface-muted">{t('integration.instance')}</span>
                <span className="font-mono text-xs">{integration.instanceId}</span>
              </div>
            )}
            {integration.description && (
              <p className="text-xs text-surface-muted pt-1">{integration.description}</p>
            )}
          </div>
        </section>

        {integration.lastOperation && (
          <section>
            <h4 className="text-xs font-semibold text-surface-muted uppercase tracking-wider mb-3">
              {t('integration.operationLogs')}
            </h4>
            <div className="space-y-2">
              <div className="flex items-center justify-between p-2 rounded-lg bg-surface-page dark:bg-slate-800 text-sm">
                <span>{integration.lastOperation.action}</span>
                <span className="text-xs text-surface-muted">{integration.lastOperation.timestamp}</span>
              </div>
              <div className={`text-xs ${integration.lastOperation.success ? 'text-status-success' : 'text-status-error'}`}>
                {integration.lastOperation.success ? t('integration.operationSucceeded') : t('integration.operationFailed')}
              </div>
            </div>
          </section>
        )}
      </div>
    </Drawer>
  )
}
